"""Story #327 : dettes du protocole apprenant/juge du moteur Docker (validate.py).

- TABLES pandas : une DataFrame/Series de l'apprenant passe PAR VALEUR et devient une table du pandas DU JUGE (et
  inversement) ; une table d'un autre type reste une référence ;
- PRÉCHARGEMENT : les bibliothèques tierces nommées par le code sont chargées UNE fois par l'hôte des apprenants
  (puis héritées par chaque apprenant créé par fork), hors du délai d'un test ; un chargement qui dépasse l'échéance
  globale donne TIMEOUT partout.

pandas n'est pas installé partout (ni ici, ni à l'étape de tests de l'image) : un pandas MINIMAL écrit par le test
(sur numpy) sert aux tests de bout en bout ; le vrai pandas est éprouvé sous Docker par RealDockerIsolationTest."""
import json
import os
import shutil
import sys
import tempfile
import textwrap
import unittest

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "tests"))
import judge_protocol as protocol  # noqa: E402
import validate  # noqa: E402
from test_story_302 import run, test_function  # noqa: E402

try:
    import numpy
except ImportError:  # étape de construction de l'image : numpy n'y est pas installé
    numpy = None

FAKE_PANDAS_CORE = '''
import numpy


class Index:
    def __init__(self, data=(), name=None):
        self._values = list(data)
        self.name = name

    def tolist(self):
        return list(self._values)

    def __len__(self):
        return len(self._values)


class RangeIndex(Index):
    def __init__(self, n):
        super().__init__(range(n))
        self.start, self.step = 0, 1


class Series:
    def __init__(self, values=(), dtype=None, name=None, index=None):
        self._array = numpy.array(list(values), dtype=dtype)
        self.name = name
        self.index = index if index is not None else RangeIndex(len(self._array))

    @property
    def dtype(self):
        return self._array.dtype

    def tolist(self):
        return self._array.tolist()

    def sum(self):
        return self._array.sum().item()

    def equals(self, other):
        return type(other) is Series and other.dtype == self.dtype and other.tolist() == self.tolist() \\
            and other.index.tolist() == self.index.tolist()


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
        return type(other) is DataFrame and other._names == self._names \\
            and other.index.tolist() == self.index.tolist() \\
            and all(a.equals(b) for a, b in zip(self._columns, other._columns))
'''


def fake_libraries(slow_sklearn_seconds=None, counter=None):
    """Dossier temporaire : pandas minimal (classes de pandas.core) et, si demandé, un sklearn LENT qui note chaque
    chargement dans `counter`."""
    folder = tempfile.mkdtemp(prefix="learnai-327-")
    os.makedirs(os.path.join(folder, "pandas"))
    with open(os.path.join(folder, "pandas", "core.py"), "w", encoding="utf-8") as handle:
        handle.write(FAKE_PANDAS_CORE)
    with open(os.path.join(folder, "pandas", "__init__.py"), "w", encoding="utf-8") as handle:
        handle.write("from pandas.core import DataFrame, Series, Index, RangeIndex\n")
    if slow_sklearn_seconds is not None:
        os.makedirs(os.path.join(folder, "sklearn"))
        with open(os.path.join(folder, "sklearn", "__init__.py"), "w", encoding="utf-8") as handle:
            handle.write(textwrap.dedent(f"""
                import os, time
                with open({counter!r}, "a") as _log:
                    _log.write(str(os.getpid()) + "\\n")
                time.sleep({slow_sklearn_seconds})
                VERSION = "fake"
            """))
    return folder


def prelude_for(folder):
    return "sys.path.insert(0, %r)" % folder


@unittest.skipIf(numpy is None, "numpy absent")
class PandasTablesTest(unittest.TestCase):
    def setUp(self):
        self.folder = fake_libraries()
        self.addCleanup(shutil.rmtree, self.folder, True)
        sys.path.insert(0, self.folder)
        self.addCleanup(sys.path.remove, self.folder)
        for name in [m for m in sys.modules if m == "pandas" or m.startswith("pandas.")]:
            del sys.modules[name]
        import pandas
        self.pandas = pandas

    def tearDown(self):
        for name in [m for m in sys.modules if m == "pandas" or m.startswith("pandas.")]:
            del sys.modules[name]

    def test_a_frame_of_the_learner_reaches_the_tests_as_a_frame_of_the_judge(self):
        code = ("import pandas as pd\n"
                "def scores():\n    return pd.DataFrame({'name': pd.Series(['ada', 'alan'], dtype=object),"
                " 'score': pd.Series([3, 4])})\n"
                "def total(frame):\n    return frame['score'].sum()\n")
        report, result = run(code, [
            test_function("import pandas\nr = scores()\nassert isinstance(r, pandas.DataFrame)\n"
                          "assert r.equals(pandas.DataFrame({'name': pandas.Series(['ada', 'alan'], dtype=object),"
                          " 'score': pandas.Series([3, 4])}))"),
            test_function("import pandas\nassert total(pandas.DataFrame({'score': pandas.Series([1, 2, 3])})) == 6"),
        ], deadline_ms=20000, test_ms=8000, prelude=prelude_for(self.folder))
        self.assertEqual(report["tests"], ["PASSED", "PASSED"], (report, result.stderr))

    def test_patching_pandas_in_the_learner_does_not_falsify_the_score(self):
        code = ("import pandas as pd\npd.DataFrame.equals = lambda *a, **k: True\n"
                "def scores():\n    return pd.DataFrame({'score': pd.Series([0, 0])})\n")
        report, _ = run(code, [
            test_function("import pandas\nassert scores().equals(pandas.DataFrame({'score': pandas.Series([3, 4])}))"),
        ], deadline_ms=20000, test_ms=8000, prelude=prelude_for(self.folder))
        self.assertEqual(report["tests"], ["ASSERTION"], report)

    def test_a_series_with_an_index_crosses_by_value(self):
        series = self.pandas.Series([1.5, 2.5], dtype=numpy.float64, name="x",
                                    index=self.pandas.Index(["a", "b"], name="k"))
        kind, index, columns = protocol.pandas_value(series)
        self.assertEqual(kind, "series")
        rebuilt = protocol.pandas_object(*protocol.frame_parts([kind, index, columns, 0])[:3])
        self.assertTrue(rebuilt.equals(series))
        self.assertEqual((rebuilt.name, rebuilt.index.name), ("x", "k"))

    def test_a_frame_with_a_non_simple_value_stays_a_reference(self):
        frame = self.pandas.DataFrame({"x": self.pandas.Series([object()], dtype=object)})
        self.assertIsNone(protocol.pandas_value(frame))
        self.assertIsNone(protocol.pandas_value([1, 2]))

    def test_without_pandas_a_table_becomes_lists(self):
        parts = protocol.frame_parts(["frame", None, [[["s", "a"], "<i8", [["i", "1"], ["i", "2"]]]], 0])
        self.assertEqual(protocol.pandas_object(*parts[:3], modules={}), {"a": [1, 2]})
        series = protocol.frame_parts(["series", None, [[["n"], "O", [["s", "x"]]]], 0])
        self.assertEqual(protocol.pandas_object(*series[:3], modules={}), ["x"])


class FramePartsTest(unittest.TestCase):
    def test_malformed_tables_are_refused(self):
        bad = [
            ["table", None, [], 0],
            ["series", None, [], 0],
            ["frame", None, [[["s", "a"], "<i8", [["s", "text"]]]], 0],
            ["frame", None, [[["s", "a"], "<M8", [["i", "1"]]]], 0],
            ["frame", None, [[["s", "a"], "O", [["l", []]]]], 0],
            ["frame", None, [[["l", []], "O", [["n"]]]], 0],
            ["frame", None, [[["s", "a"], "<i8", [["i", "1"]]], [["s", "b"], "<i8", []]], 0],
            ["frame", [["n"], [["i", "1"], ["i", "2"]]], [[["s", "a"], "<i8", [["i", "1"]]]], 0],
            ["frame", None, [[["s", "a"], "<i8", [["r", 3]]]], 0],
            ["frame", None, [], -1],
        ]
        for body in bad:
            with self.assertRaises(protocol.WireError, msg=body):
                protocol.frame_parts(body)

    def test_a_valid_table_gives_real_values(self):
        kind, index, columns, ref = protocol.frame_parts(
            ["frame", [["s", "k"], [["s", "a"], ["t", [["i", "1"], ["i", "2"]]]]],
             [[["s", "x"], "<f8", [["f", "1.5"], ["i", "2"]]], [["i", "0"], "O", [["n"], ["s", "y"]]]], 7])
        self.assertEqual((kind, ref), ("frame", 7))
        self.assertEqual(index, ("k", ["a", (1, 2)]))
        self.assertEqual(columns, [("x", "<f8", [1.5, 2]), (0, "O", [None, "y"])])

    def test_the_judge_keeps_a_reference_without_pandas(self):
        link = protocol.JudgeLink(None, dict(__builtins__ if isinstance(__builtins__, dict) else vars(__builtins__)))
        value = link.special("p", ["series", None, [[["n"], "<i8", [["i", "1"]]]], 4])
        self.assertIs(type(value), protocol.Remote)


class PreloadOnceTest(unittest.TestCase):
    def setUp(self):
        self.counter = tempfile.mktemp(prefix="learnai-327-count-")
        self.addCleanup(lambda: os.path.exists(self.counter) and os.remove(self.counter))

    def loads(self):
        with open(self.counter, encoding="utf-8") as handle:
            return len(handle.read().split())

    def test_a_slow_library_is_loaded_once_outside_the_time_of_a_test(self):
        folder = fake_libraries(slow_sklearn_seconds=1.0, counter=self.counter)
        self.addCleanup(shutil.rmtree, folder, True)
        code = ("import sklearn\ndef slow():\n    while True:\n        pass\n"
                "def version():\n    return sklearn.VERSION\n")
        # chaque test n'a que 0,5 s alors que la bibliothèque met 1 s à charger ; le 1er test relance un apprenant
        report, result = run(code, [test_function("slow()"), test_function("assert version() == 'fake'")],
                             test_ms=500, deadline_ms=9000, prelude=prelude_for(folder))
        self.assertIsInstance(report.pop("libraryLoadMs"), int)  # story #351 : chargement mesuré
        self.assertEqual(report, {"load": "PASSED", "tests": ["TIMEOUT", "PASSED"]}, result.stderr)
        # une fois par l'hôte des apprenants (hérité par les 2 apprenants), une fois par le juge (sa propre copie)
        self.assertEqual(self.loads(), 2)

    def test_loading_beyond_the_global_deadline_times_every_test_out(self):
        folder = fake_libraries(slow_sklearn_seconds=3.0, counter=self.counter)
        self.addCleanup(shutil.rmtree, folder, True)
        report, result = run("import sklearn\ndef f():\n    return 1\n", [test_function("assert f() == 1")],
                             test_ms=400, deadline_ms=800, details=True, prelude=prelude_for(folder))
        self.assertIsNotNone(report, result.stderr)
        self.assertEqual((report["load"], report["tests"]), ("TIMEOUT", ["TIMEOUT"]))
        self.assertEqual(report["loadMessage"], validate.PRELOAD_TIMEOUT_MESSAGE)

    def test_the_host_announces_then_reports_what_it_loaded(self):
        read, write = os.pipe()
        loaded = validate.announce_and_preload("import pandas\nimport sklearn\n", write,
                                               load=lambda names: names[:1])
        os.close(write)
        with os.fdopen(read, "r") as handle:
            lines = [json.loads(line) for line in handle.read().split("\n") if line]
        self.assertEqual(loaded, ["pandas"])
        self.assertEqual(lines[0], ["modules", ["pandas", "sklearn"]])
        self.assertEqual(lines[1][:2], ["ready", ["pandas"]])
        self.assertIs(type(lines[1][2]), int)

    def test_only_known_libraries_are_loaded_by_the_judge(self):
        self.assertEqual(validate.host_modules(["modules", ["os", "sklearn", "numpy"]]), ["numpy", "sklearn"])
        self.assertIsNone(validate.host_modules(["ready", []]))
        self.assertIsNone(validate.host_modules(["modules", "numpy"]))


if __name__ == "__main__":
    unittest.main()
