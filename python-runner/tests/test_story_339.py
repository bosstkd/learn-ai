"""Story #339 : dettes du protocole apprenant/juge et du préchargement (validate.py + judge_protocol.py).

- TABLES DE DATES ET DE CATÉGORIES : une colonne (ou un index) de dates/durées sans fuseau et une colonne de
  catégories de valeurs simples passent désormais PAR VALEUR (tag "p") et deviennent une table du pandas DU JUGE ;
  une table d'un autre type (dates avec fuseau, catégories non simples...) reste une référence ;
- BUDGET DE CHARGEMENT : "preloadMs" donne au chargement des bibliothèques tierces un budget PROPRE ; seul
  l'excédent est retiré de l'échéance des tests.

pandas n'est pas installé ici : un pandas MINIMAL (dates, catégories) écrit par le test sert aux tests de bout en
bout ; le vrai pandas est éprouvé sous Docker par RealDockerIsolationTest."""
import os
import shutil
import sys
import tempfile
import types
import unittest

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "tests"))
import judge_protocol as protocol  # noqa: E402
import validate  # noqa: E402
from test_story_302 import run, test_function  # noqa: E402
from test_story_327 import fake_libraries  # noqa: E402

try:
    import numpy
except ImportError:  # étape de construction de l'image : numpy n'y est pas installé
    numpy = None

FAKE_PANDAS_339 = '''
import numpy


class Index:
    def __init__(self, data=(), name=None):
        if isinstance(data, numpy.ndarray) and data.dtype.kind in "Mm":
            self._array = data
        else:
            self._array = numpy.array(list(data), dtype=object)
        self.name = name

    @property
    def dtype(self):
        return self._array.dtype

    def to_numpy(self):
        return self._array

    def tolist(self):
        return self._array.tolist()

    def __len__(self):
        return len(self._array)

    def same(self, other):
        return self.dtype == other.dtype and self.tolist() == other.tolist() and self.name == other.name


class RangeIndex(Index):
    def __init__(self, n):
        super().__init__(range(n))
        self._array = numpy.arange(n)
        self.start, self.step = 0, 1


class CategoricalDtype:
    def __init__(self, categories, ordered):
        self.categories = Index(categories)
        self.ordered = ordered

    def __eq__(self, other):
        return type(other) is CategoricalDtype and other.categories.tolist() == self.categories.tolist() \\
            and other.ordered == self.ordered


class Categorical:
    def __init__(self, codes, categories, ordered):
        self.codes = numpy.array(codes, dtype="int8")
        self.dtype = CategoricalDtype(categories, ordered)

    @classmethod
    def from_codes(cls, codes, categories=None, ordered=False):
        return cls(codes, categories, ordered)


class _Accessor:
    def __init__(self, series):
        self.codes = Series(series._categorical.codes)


class Series:
    def __init__(self, values=(), dtype=None, name=None, index=None):
        self._categorical = values if isinstance(values, Categorical) else None
        if self._categorical is None:
            self._array = values if isinstance(values, numpy.ndarray) and dtype is None \\
                else numpy.array(list(values), dtype=dtype)
        self.name = name
        self.index = index if index is not None else RangeIndex(len(self))

    def __len__(self):
        return len(self._categorical.codes if self._categorical is not None else self._array)

    @property
    def dtype(self):
        return self._categorical.dtype if self._categorical is not None else self._array.dtype

    @property
    def cat(self):
        return _Accessor(self)

    def to_numpy(self):
        return self._array

    def tolist(self):
        if self._categorical is not None:
            labels = self._categorical.dtype.categories.tolist()
            return [None if c < 0 else labels[c] for c in self._categorical.codes.tolist()]
        return self._array.tolist()

    def equals(self, other):
        return type(other) is Series and other.dtype == self.dtype and other.tolist() == self.tolist() \\
            and other.index.same(self.index)


class _Positions:
    def __init__(self, frame):
        self._frame = frame

    def __getitem__(self, key):
        return self._frame._columns[key[1]]


class DataFrame:
    def __init__(self, data=None, index=None):
        data = data or {}
        self._columns = list(data.values())
        self._names = list(data.keys())
        if index is None:
            index = self._columns[0].index if self._columns else RangeIndex(0)
        self.index = index
        for column in self._columns:
            column.index = index

    @property
    def columns(self):
        return Index(self._names)

    @columns.setter
    def columns(self, value):
        self._names = value.tolist()

    @property
    def iloc(self):
        return _Positions(self)

    def __getitem__(self, name):
        return self._columns[self._names.index(name)]

    def equals(self, other):
        return type(other) is DataFrame and other._names == self._names and other.index.same(self.index) \\
            and all(a.equals(b) for a, b in zip(self._columns, other._columns))
'''


def fake_pandas_339():
    folder = tempfile.mkdtemp(prefix="learnai-339-")
    os.makedirs(os.path.join(folder, "pandas"))
    with open(os.path.join(folder, "pandas", "core.py"), "w", encoding="utf-8") as handle:
        handle.write(FAKE_PANDAS_339)
    with open(os.path.join(folder, "pandas", "__init__.py"), "w", encoding="utf-8") as handle:
        handle.write("from pandas.core import DataFrame, Series, Index, RangeIndex, Categorical, CategoricalDtype\n")
    return folder


def prelude_for(folder):
    return "sys.path.insert(0, %r)" % folder


EXPECTED_FRAME = ("pandas.DataFrame({'day': pandas.Series(numpy.array(['2026-01-01', 'NaT'], dtype='datetime64[ns]')),"
                  " 'level': pandas.Series(pandas.Categorical.from_codes([1, -1], categories=['low', 'high'],"
                  " ordered=True))})")


@unittest.skipIf(numpy is None, "numpy absent")
class DatesAndCategoriesCrossByValueTest(unittest.TestCase):
    def setUp(self):
        self.folder = fake_pandas_339()
        self.addCleanup(shutil.rmtree, self.folder, True)
        sys.path.insert(0, self.folder)
        self.addCleanup(sys.path.remove, self.folder)
        self.forget()
        import pandas
        self.pandas = pandas

    def tearDown(self):
        self.forget()

    @staticmethod
    def forget():
        for name in [m for m in sys.modules if m == "pandas" or m.startswith("pandas.")]:
            del sys.modules[name]

    def test_a_frame_of_dates_and_categories_of_the_learner_is_a_frame_of_the_judge(self):
        code = ("import numpy\nimport pandas\n"
                f"def table():\n    return {EXPECTED_FRAME}\n")
        report, result = run(code, [
            test_function("import numpy, pandas\nr = table()\nassert isinstance(r, pandas.DataFrame)\n"
                          f"assert r.equals({EXPECTED_FRAME})"),
            test_function("import numpy, pandas\n"
                          "assert not table().equals(pandas.DataFrame({'day': pandas.Series(numpy.array("
                          "['2026-01-02', 'NaT'], dtype='datetime64[ns]'))}))"),
        ], deadline_ms=20000, test_ms=8000, prelude=prelude_for(self.folder))
        self.assertEqual(report["tests"], ["PASSED", "PASSED"], (report, result.stderr))

    def test_a_time_series_with_a_date_index_crosses_both_ways(self):
        code = ("import pandas\n"
                "def first_day(series):\n    return str(series.index.tolist()[0])\n"
                "def same(series):\n    return series\n")
        series = ("pandas.Series([1.5, 2.5], dtype='float64', name='x', index=pandas.Index(numpy.array("
                  "['2026-03-01', '2026-03-02'], dtype='datetime64[ns]'), name='day'))")
        report, result = run(code, [
            test_function(f"import numpy, pandas\ns = {series}\nassert first_day(s) == str(s.index.tolist()[0])"),
            test_function(f"import numpy, pandas\ns = {series}\nr = same(s)\n"
                          "assert isinstance(r, pandas.Series) and r.equals(s)"),
        ], deadline_ms=20000, test_ms=8000, prelude=prelude_for(self.folder))
        self.assertEqual(report["tests"], ["PASSED", "PASSED"], (report, result.stderr))

    def test_the_wire_form_of_dates_and_categories_is_rebuilt_exactly(self):
        days = numpy.array(["2026-01-01", "NaT"], dtype="datetime64[ns]")
        frame = self.pandas.DataFrame({
            "day": self.pandas.Series(days),
            "wait": self.pandas.Series(numpy.array([5, 7], dtype="timedelta64[s]")),
            "level": self.pandas.Series(self.pandas.Categorical.from_codes([0, 1], categories=["a", "b"],
                                                                           ordered=False)),
        })
        kind, index, columns = protocol.pandas_value(frame)
        self.assertEqual([column[1] for column in columns], ["<M8[ns]", "<m8[s]", "category"])
        self.assertEqual(columns[0][2][1], ["i", str(protocol.NAT)])  # NaT = plus petit int64
        rebuilt = protocol.pandas_object(*protocol.frame_parts([kind, index, columns, 0])[:3])
        self.assertTrue(rebuilt.equals(frame))

    def test_categories_that_are_not_simple_stay_a_reference(self):
        series = self.pandas.Series(self.pandas.Categorical.from_codes([0], categories=[object()], ordered=False))
        self.assertIsNone(protocol.pandas_value(series))


class FramePartsOfDatesAndCategoriesTest(unittest.TestCase):
    def test_valid_dates_categories_and_date_index(self):
        kind, index, columns, ref = protocol.frame_parts(
            ["frame", [["s", "day"], [["i", "0"], ["i", "86400"]], "<M8[s]"],
             [[["s", "wait"], "<m8[ns]", [["i", "5"], ["i", str(protocol.NAT)]]],
              [["s", "level"], "category", [["i", "1"], ["i", "-1"]], [[["s", "low"], ["s", "high"]], True]]], 3])
        self.assertEqual((kind, ref), ("frame", 3))
        self.assertEqual(index, ("day", [0, 86400], "<M8[s]"))
        self.assertEqual(columns, [("wait", "<m8[ns]", [5, protocol.NAT]),
                                   ("level", "category", [1, -1], (["low", "high"], True))])

    def test_malformed_dates_and_categories_are_refused(self):
        level = [["s", "c"], "category", [["i", "0"]], [[["s", "a"]], False]]
        bad = [
            ["frame", None, [[["s", "d"], ">M8[ns]", [["i", "1"]]]], 0],          # grand-boutiste
            ["frame", None, [[["s", "d"], "<M8[ps]", [["i", "1"]]]], 0],          # unité inconnue
            ["frame", None, [[["s", "d"], "<M8[ns]", [["f", "1.5"]]]], 0],        # pas un entier
            ["frame", None, [[["s", "d"], "<M8[ns]", [["i", str(2 ** 63)]]]], 0],  # hors int64
            ["frame", None, [[["s", "c"], "category", [["i", "0"]]]], 0],         # catégories absentes
            ["frame", None, [[["s", "c"], "<i8", [["i", "0"]], [[], False]]], 0],  # extra sans catégorie
            ["frame", None, [level[:3] + [[[["s", "a"], ["s", "a"]], False]]], 0],  # doublon
            ["frame", None, [level[:3] + [[[["n"]], False]]], 0],                  # None
            ["frame", None, [level[:3] + [[[["s", "a"]], "yes"]]], 0],             # ordonné non booléen
            ["frame", None, [[["s", "c"], "category", [["i", "1"]], [[["s", "a"]], False]]], 0],  # code hors plage
            ["frame", None, [[["s", "c"], "category", [["i", "-2"]], [[["s", "a"]], False]]], 0],
            ["frame", [["n"], [["i", "1"]], "<i8"], [level], 0],                  # index typé non temporel
            ["frame", [["n"], [["s", "x"]], "<M8[ns]"], [level], 0],              # index de dates non entier
        ]
        for body in bad:
            with self.assertRaises(protocol.WireError, msg=body):
                protocol.frame_parts(body)

    def test_without_pandas_categories_are_decoded_and_dates_stay_integers(self):
        parts = protocol.frame_parts(["frame", None, [
            [["s", "c"], "category", [["i", "1"], ["i", "-1"]], [[["s", "a"], ["s", "b"]], False]],
            [["s", "d"], "<M8[D]", [["i", "3"], ["i", str(protocol.NAT)]]]], 0])
        self.assertEqual(protocol.pandas_object(*parts[:3], modules={}), {"c": ["b", None], "d": [3, protocol.NAT]})

    def test_with_pandas_the_table_is_built_by_the_loaded_libraries(self):
        calls = []

        class Array(list):
            def view(self, dtype):
                calls.append(("view", dtype))
                return ("dates", dtype, list(self))

        fake_numpy = types.SimpleNamespace(array=lambda values, dtype=None: Array(values), dtype=lambda d: d)
        fake_pandas = types.SimpleNamespace(
            Index=lambda data, name=None: ("index", data, name),
            Series=lambda data, dtype=None, name=None, index=None: ("series", data, name, index),
            Categorical=types.SimpleNamespace(from_codes=lambda codes, categories, ordered: ("cat", codes, categories,
                                                                                           ordered)))
        parts = protocol.frame_parts(["series", [["s", "day"], [["i", "0"]], "<M8[D]"],
                                      [[["s", "c"], "category", [["i", "0"]], [[["s", "a"]], True]]], 0])
        built = protocol.pandas_object(*parts[:3], modules={"pandas": fake_pandas, "numpy": fake_numpy})
        self.assertEqual(built, ("series", ("cat", [0], ["a"], True), "c", ("index", ("dates", "<M8[D]", [0]), "day")))
        self.assertEqual(calls, [("view", "<M8[D]")])

    def test_time_dtypes(self):
        for good in ("<M8[ns]", "<m8[s]", "=M8[D]", "<M8[Y]"):
            self.assertTrue(protocol.valid_time_dtype(good), good)
        for bad in (">M8[ns]", "M8[ns]", "<i8", "<M8[ps]", "<M8[ns", None, 3, "<M16[ns]"):
            self.assertFalse(protocol.valid_time_dtype(bad), bad)


class PreloadBudgetTest(unittest.TestCase):
    def setUp(self):
        self.counter = tempfile.mktemp(prefix="learnai-339-count-")
        self.addCleanup(lambda: os.path.exists(self.counter) and os.remove(self.counter))

    def test_the_budget_of_the_payload_is_checked(self):
        self.assertEqual(validate.preload_ms({}), 0)
        self.assertEqual(validate.preload_ms({"preloadMs": validate.MAX_PRELOAD_MS}), validate.MAX_PRELOAD_MS)
        for bad in (-1, validate.MAX_PRELOAD_MS + 1, 1.5, "100", True):
            self.assertIsNone(validate.preload_ms({"preloadMs": bad}), bad)
            self.assertIsNone(validate.parse_payload('{"code": "x", "tests": ["t"], "preloadMs": %s}'
                                                     % ('"100"' if bad == "100" else str(bad).lower())))
        self.assertEqual(validate.preload_seconds('{"preloadMs": 2500}'), 2.5)
        self.assertEqual(validate.preload_seconds(b"not json"), 0.0)

    def test_only_the_excess_of_loading_is_taken_from_the_tests(self):
        self.assertEqual(validate.remaining_deadline(9.0, 3.0, 4.0), 9.0)
        self.assertEqual(validate.remaining_deadline(9.0, 5.0, 4.0), 8.0)
        self.assertEqual(validate.remaining_deadline(9.0, 2.0, 0.0), 7.0)

    def test_the_judge_receives_the_budget_but_never_the_code(self):
        parsed = validate.parse_payload('{"code": "x", "tests": ["t"], "preloadMs": 3000}')
        host, judge = validate.split_payload(parsed, 3.0)
        self.assertEqual(judge["preloadMs"], 3000)
        self.assertNotIn("preloadMs", host)
        self.assertNotIn("code", judge)
        self.assertNotIn("preloadMs", validate.split_payload(parsed)[1])
        self.assertIsNotNone(validate.parse_judge_request(b'{"tests": ["t"], "testTimeoutMs": 1, "deadlineMs": 1, '
                                                          b'"preloadMs": 10}'))
        self.assertIsNone(validate.parse_judge_request(b'{"tests": ["t"], "testTimeoutMs": 1, "deadlineMs": 1, '
                                                       b'"preloadMs": -10}'))

    def test_a_slow_library_no_longer_eats_the_deadline_of_the_tests(self):
        folder = fake_libraries(slow_sklearn_seconds=1.2, counter=self.counter)
        self.addCleanup(shutil.rmtree, folder, True)
        code = "import sklearn\ndef f():\n    return sklearn.VERSION\n"
        tests = [test_function("assert f() == 'fake'")]
        # sans budget propre : 1,2 s de chargement > échéance de 1 s => tout TIMEOUT (comportement de la story #327)
        report, result = run(code, tests, test_ms=500, deadline_ms=1000, prelude="sys.path.insert(0, %r)" % folder)
        self.assertEqual((report["load"], report["tests"]), ("TIMEOUT", ["TIMEOUT"]), result.stderr)
        # avec un budget de chargement de 3 s : l'échéance de 1 s reste entière pour les tests
        report, result = self.run_with_budget(code, tests, folder, preload_ms=3000)
        self.assertGreaterEqual(report.pop("libraryLoadMs"), 1000)  # story #351 : chargement mesuré (1,2 s)
        self.assertEqual(report, {"load": "PASSED", "tests": ["PASSED"]}, result.stderr)

    def run_with_budget(self, code, tests, folder, preload_ms):
        import json
        import secrets
        import subprocess
        token = secrets.token_hex(32)
        request = {"code": code, "tests": tests, "testTimeoutMs": 500, "deadlineMs": 1000, "preloadMs": preload_ms}
        script = ("import sys, os, json\nsys.path.insert(0, %r)\nimport validate\n" % HERE) \
            + "sys.path.insert(0, %r)" % folder + "\nos._exit(validate.main(sys.argv, sys.stdin))\n"
        result = subprocess.run([sys.executable, "-I", "-B", "-c", script, json.dumps(request)], capture_output=True,
                                text=True, input=token + "\n", timeout=60)
        lines = [line for line in result.stdout.splitlines() if line.startswith(validate.MARKER + " " + token + " ")]
        return (json.loads(lines[0][len(validate.MARKER) + len(token) + 2:]) if len(lines) == 1 else None), result


if __name__ == "__main__":
    unittest.main()
