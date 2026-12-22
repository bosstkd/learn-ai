"""Story #351 : dettes du protocole apprenant/juge et du préchargement (validate.py + judge_protocol.py).

- OBJETS NON SIMPLES : une colonne (ou un index) de dates AVEC FUSEAU nommé et une colonne « nullable » de pandas
  (Int64, UInt8, Float64, boolean...) passent désormais PAR VALEUR (tag "p") et deviennent une table du pandas DU
  JUGE ; un fuseau sans nom (décalage fixe), un modèle scikit-learn ou une instance d'une classe de l'apprenant
  restent des références ;
- PRÉCHARGEMENT MESURÉ PARTOUT : la ligne signée porte "libraryLoadMs" (temps réellement passé par le juge à attendre
  le chargement des bibliothèques tierces) dès que le code en nomme une : le runner-service la relève à chaque
  validation, en recette comme en CI.

pandas n'est pas installé ici : un pandas MINIMAL (dates avec fuseau, colonnes nullables) écrit par le test sert aux
tests de bout en bout ; le vrai pandas est éprouvé sous Docker par RealDockerIsolationTest."""
import json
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

FAKE_PANDAS_351 = '''
import numpy


class _Missing:
    def __repr__(self):
        return "<NA>"


NA = _Missing()


class Zone:
    def __init__(self, key):
        self.key = key


class DatetimeTZDtype:
    kind = "M"

    def __init__(self, unit, tz):
        self.unit, self.tz = unit, tz

    def __eq__(self, other):
        return type(other) is DatetimeTZDtype and (other.unit, other.tz.key) == (self.unit, self.tz.key)


class NullableDtype:
    def __init__(self, name):
        self.name = name

    def __eq__(self, other):
        return type(other) is NullableDtype and other.name == self.name


class _Instants:
    def __init__(self, utc):
        self.asi8 = utc


class Index:
    def __init__(self, data=(), name=None):
        self._array = numpy.array(list(data), dtype=object)
        self.name = name

    @property
    def dtype(self):
        return self._array.dtype

    def tolist(self):
        return self._array.tolist()

    def __len__(self):
        return len(self._array)

    def same(self, other):
        return self.dtype == other.dtype and self.tolist() == other.tolist() and self.name == other.name


class RangeIndex(Index):
    def __init__(self, n):
        super().__init__(range(n))
        self.start, self.step = 0, 1


class DatetimeIndex(Index):
    """Dates (sans fuseau : tableau M8 ; avec fuseau : instants UTC int64 + Zone)."""

    def __init__(self, data=(), name=None, tz=None):
        self._array = numpy.asarray(data)
        self.name, self.tz = name, tz

    @property
    def dtype(self):
        if self.tz is None:
            return self._array.dtype
        return DatetimeTZDtype(numpy.datetime_data(self._array.dtype)[0], self.tz)

    @property
    def array(self):
        return _Instants(self._array.view("<i8"))

    def tz_localize(self, zone):
        assert self.tz is None and zone == "UTC"
        return DatetimeIndex(self._array, self.name, Zone("UTC"))

    def tz_convert(self, zone):
        assert self.tz is not None
        return DatetimeIndex(self._array, self.name, Zone(zone))

    def tolist(self):
        return self._array.view("<i8").tolist()


class Series:
    def __init__(self, values=(), dtype=None, name=None, index=None):
        self._zoned = values if isinstance(values, DatetimeIndex) and values.tz is not None else None
        self._nullable = NullableDtype(dtype) if isinstance(dtype, str) and dtype[:1] in "IUFb" \\
            and dtype not in ("int64", "float64", "bool") else None
        if self._nullable is not None:
            self._values = list(values)
        elif self._zoned is None:
            self._array = numpy.array(list(values), dtype=dtype)
        self.name = name
        self.index = index if index is not None else RangeIndex(len(self))

    def __len__(self):
        if self._zoned is not None:
            return len(self._zoned)
        return len(self._values) if self._nullable is not None else len(self._array)

    @property
    def dtype(self):
        if self._zoned is not None:
            return self._zoned.dtype
        return self._nullable if self._nullable is not None else self._array.dtype

    @property
    def array(self):
        return self._zoned.array

    def isna(self):
        return Series([v is None for v in self._values], dtype="bool")

    def tolist(self):
        if self._zoned is not None:
            return self._zoned.tolist()
        if self._nullable is not None:
            return [NA if v is None else v for v in self._values]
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

    def equals(self, other):
        return type(other) is DataFrame and other._names == self._names and other.index.same(self.index) \\
            and all(a.equals(b) for a, b in zip(self._columns, other._columns))
'''


def fake_pandas_351():
    folder = tempfile.mkdtemp(prefix="learnai-351-")
    os.makedirs(os.path.join(folder, "pandas"))
    with open(os.path.join(folder, "pandas", "core.py"), "w", encoding="utf-8") as handle:
        handle.write(FAKE_PANDAS_351)
    with open(os.path.join(folder, "pandas", "__init__.py"), "w", encoding="utf-8") as handle:
        handle.write("from pandas.core import DataFrame, Series, Index, RangeIndex, DatetimeIndex, Zone, NA\n")
    return folder


ZONED = ("pandas.DatetimeIndex(numpy.array(['2026-03-29T00:30', 'NaT'], dtype='datetime64[ns]'))"
         ".tz_localize('UTC').tz_convert('Europe/Paris')")
EXPECTED_FRAME = (f"pandas.DataFrame({{'at': pandas.Series({ZONED}), "
                  "'count': pandas.Series([3, None], dtype='Int64'), "
                  "'ok': pandas.Series([None, True], dtype='boolean')})")


@unittest.skipIf(numpy is None, "numpy absent")
class ZonedDatesAndNullableColumnsCrossByValueTest(unittest.TestCase):
    def setUp(self):
        self.folder = fake_pandas_351()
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

    def frame(self):
        pandas = self.pandas
        return eval(EXPECTED_FRAME, {"pandas": pandas, "numpy": numpy})  # noqa: S307 : texte du test

    def test_the_wire_form_of_zoned_dates_and_nullable_columns_is_rebuilt_exactly(self):
        frame = self.frame()
        kind, index, columns = protocol.pandas_value(frame)
        self.assertEqual([column[1] for column in columns], ["<M8[ns]", "Int64", "boolean"])
        self.assertEqual(columns[0][3], "Europe/Paris")
        self.assertEqual(columns[0][2][1], ["i", str(protocol.NAT)])
        self.assertEqual(columns[1][2], [["i", "3"], ["n"]])
        self.assertEqual(columns[2][2], [["n"], ["b", True]])
        rebuilt = protocol.pandas_object(*protocol.frame_parts([kind, index, columns, 0])[:3])
        self.assertTrue(rebuilt.equals(frame))

    def test_a_zoned_date_index_is_rebuilt_with_its_zone(self):
        pandas = self.pandas
        zoned = eval(ZONED, {"pandas": pandas, "numpy": numpy})  # noqa: S307
        series = pandas.Series([1.5, 2.5], dtype="float64", name="x", index=zoned)
        kind, index, columns = protocol.pandas_value(series)
        self.assertEqual(index[2:], ["<M8[ns]", "Europe/Paris"])
        rebuilt = protocol.pandas_object(*protocol.frame_parts([kind, index, columns, 0])[:3])
        self.assertTrue(rebuilt.equals(series))
        self.assertEqual(rebuilt.index.tz.key, "Europe/Paris")

    def test_a_zone_without_a_name_stays_a_reference(self):
        pandas = self.pandas
        zoned = eval(ZONED, {"pandas": pandas, "numpy": numpy})  # noqa: S307
        zoned.tz = types.SimpleNamespace(key=None, zone=None)  # décalage fixe : aucun nom IANA
        self.assertIsNone(protocol.pandas_value(pandas.Series(zoned)))

    def test_a_frame_of_zoned_dates_and_nullable_values_of_the_learner_is_a_frame_of_the_judge(self):
        code = "import numpy\nimport pandas\n" + f"def table():\n    return {EXPECTED_FRAME}\n"
        report, result = run(code, [
            test_function("import numpy, pandas\nr = table()\nassert isinstance(r, pandas.DataFrame)\n"
                          f"assert r.equals({EXPECTED_FRAME})"),
            test_function("import numpy, pandas\n"
                          "assert not table().equals(pandas.DataFrame({'count': pandas.Series([3, 4], "
                          "dtype='Int64')}))"),
        ], deadline_ms=20000, test_ms=8000, prelude="sys.path.insert(0, %r)" % self.folder)
        self.assertEqual(report["tests"], ["PASSED", "PASSED"], (report, result.stderr))
        # story #351 : les bibliothèques nommées par le code ont été chargées => durée mesurée dans la ligne signée
        self.assertIsInstance(report["libraryLoadMs"], int)


class FramePartsOfZonedDatesAndNullableColumnsTest(unittest.TestCase):
    def test_valid_zoned_dates_zoned_index_and_nullable_columns(self):
        kind, index, columns, ref = protocol.frame_parts(
            ["frame", [["s", "at"], [["i", "0"]], "<M8[s]", "UTC"],
             [[["s", "when"], "<M8[ns]", [["i", "5"]], "America/New_York"],
              [["s", "n"], "UInt8", [["i", "255"]]],
              [["s", "x"], "Float64", [["n"]]]], 1])
        self.assertEqual(index, ("at", [0], "<M8[s]", "UTC"))
        self.assertEqual(columns, [("when", "<M8[ns]", [5], "America/New_York"), ("n", "UInt8", [255]),
                                   ("x", "Float64", [None])])

    def test_malformed_zoned_dates_and_nullable_columns_are_refused(self):
        bad = [
            ["frame", None, [[["s", "d"], "<m8[ns]", [["i", "1"]], "UTC"]], 0],          # durée avec fuseau
            ["frame", None, [[["s", "d"], "<M8[ns]", [["i", "1"]], "../etc/passwd"]], 0],  # chemin
            ["frame", None, [[["s", "d"], "<M8[ns]", [["i", "1"]], "/UTC"]], 0],
            ["frame", None, [[["s", "d"], "<M8[ns]", [["i", "1"]], "Europe Paris"]], 0],  # caractère interdit
            ["frame", None, [[["s", "d"], "<M8[ns]", [["i", "1"]], "x" * 65]], 0],       # trop long
            ["frame", None, [[["s", "d"], "<M8[ns]", [["i", "1"]], 3]], 0],              # pas un texte
            ["frame", None, [[["s", "n"], "Int8", [["i", "128"]]]], 0],                  # hors bornes
            ["frame", None, [[["s", "n"], "UInt8", [["i", "-1"]]]], 0],
            ["frame", None, [[["s", "n"], "Int64", [["f", "1.5"]]]], 0],                 # pas un entier
            ["frame", None, [[["s", "n"], "Int64", [["b", True]]]], 0],                  # booléen != entier
            ["frame", None, [[["s", "n"], "boolean", [["i", "1"]]]], 0],
            ["frame", None, [[["s", "n"], "Int128", [["i", "1"]]]], 0],                  # type inconnu
            ["frame", None, [[["s", "n"], "Int64", [["i", "1"]], "UTC"]], 0],            # fuseau sur un entier
            ["frame", [["n"], [["i", "1"]], "<m8[s]", "UTC"], [], 0],                    # index de durées + fuseau
        ]
        for body in bad:
            with self.assertRaises(protocol.WireError, msg=body):
                protocol.frame_parts(body)

    def test_without_pandas_nullable_values_are_none_and_dates_stay_utc_integers(self):
        parts = protocol.frame_parts(["frame", None, [
            [["s", "n"], "Int64", [["i", "1"], ["n"]]],
            [["s", "d"], "<M8[s]", [["i", "3"], ["i", str(protocol.NAT)]], "Europe/Paris"]], 0])
        self.assertEqual(protocol.pandas_object(*parts[:3], modules={}), {"n": [1, None], "d": [3, protocol.NAT]})

    def test_with_pandas_the_zone_is_set_on_the_utc_instants(self):
        calls = []

        class Array(list):
            def view(self, dtype):
                return ("dates", dtype, list(self))

        class Dates:
            def __init__(self, data, name=None):
                self.steps = [("index", data, name)]

            def tz_localize(self, zone):
                self.steps.append(("localize", zone))
                return self

            def tz_convert(self, zone):
                self.steps.append(("convert", zone))
                return self

        fake_numpy = types.SimpleNamespace(array=lambda values, dtype=None: Array(values), dtype=lambda d: d)
        fake_pandas = types.SimpleNamespace(
            DatetimeIndex=Dates,
            Series=lambda data, dtype=None, name=None, index=None: calls.append((data, dtype, name)) or "series")
        parts = protocol.frame_parts(["series", None, [[["s", "d"], "<M8[s]", [["i", "7"]], "Asia/Tokyo"]], 0])
        protocol.pandas_object(*parts[:3], modules={"pandas": fake_pandas, "numpy": fake_numpy})
        self.assertEqual(calls[0][0].steps, [("index", ("dates", "<M8[s]", [7]), None), ("localize", "UTC"),
                                             ("convert", "Asia/Tokyo")])
        calls.clear()
        parts = protocol.frame_parts(["series", None, [[["s", "n"], "Int16", [["i", "7"], ["n"]]]], 0])
        protocol.pandas_object(*parts[:3], modules={"pandas": fake_pandas, "numpy": fake_numpy})
        self.assertEqual(calls, [([7, None], "Int16", "n")])

    def test_zone_names(self):
        for good in ("UTC", "Europe/Paris", "Etc/GMT+1", "America/Argentina/Buenos_Aires"):
            self.assertTrue(protocol.valid_zone(good), good)
        for bad in ("", "/etc/x", "a/../b", "Europe Paris", None, 1, "é"):
            self.assertFalse(protocol.valid_zone(bad), bad)

    @unittest.skipIf(numpy is None, "numpy absent")
    def test_numpy_scalars_of_a_nullable_column_become_plain_values(self):
        for scalar, expected in ((numpy.int64(3), 3), (numpy.bool_(True), True), (numpy.float32(0.5), 0.5)):
            value = protocol._python_scalar(scalar)
            self.assertEqual((type(value), value), (type(expected), expected))
        marker = object()
        self.assertIs(protocol._python_scalar(marker), marker)

    def test_a_learner_instance_and_a_model_stay_references(self):
        class Model:  # ni pandas ni numpy : jamais par valeur
            pass
        self.assertIsNone(protocol.pandas_value(Model()))


class LibraryLoadTimeIsReportedTest(unittest.TestCase):
    def setUp(self):
        self.counter = tempfile.mktemp(prefix="learnai-351-count-")
        self.addCleanup(lambda: os.path.exists(self.counter) and os.remove(self.counter))

    def test_the_signed_line_carries_the_library_load_time_only_when_a_library_is_loaded(self):
        token = "ab" * 32
        self.assertEqual(validate.result_line(token, "PASSED", ["PASSED"]),
                         validate.MARKER + " " + token + ' {"load":"PASSED","tests":["PASSED"]}\n')
        self.assertEqual(validate.result_line(token, "PASSED", ["PASSED"], load_ms=1234),
                         validate.MARKER + " " + token + ' {"load":"PASSED","tests":["PASSED"],"libraryLoadMs":1234}\n')
        for bad in (-1, 1.5, True, "3", validate.MAX_LIBRARY_LOAD_MS + 1):
            with self.assertRaises(ValueError):
                validate.result_line(token, "PASSED", [], load_ms=bad)

    def test_the_supervisor_reads_the_load_time_of_the_judge_strictly(self):
        nonce = "cd" * 16
        line = validate.result_line(nonce, "PASSED", ["PASSED"], load_ms=40).encode("ascii")
        self.assertEqual(validate.parse_worker_load_ms(line, nonce), 40)
        self.assertEqual(validate.parse_worker_report(line, nonce, 1, False), ("PASSED", ["PASSED"], None))
        detailed = validate.result_line(nonce, "PASSED", ["PASSED"], {"loadMessage": None, "messages": [None],
                                                                     "output": "", "outputTruncated": False},
                                        load_ms=7).encode("ascii")
        self.assertIsNotNone(validate.parse_worker_report(detailed, nonce, 1, True))
        self.assertEqual(validate.parse_worker_load_ms(detailed, nonce), 7)
        self.assertIsNone(validate.parse_worker_load_ms(validate.result_line(nonce, "PASSED", []).encode(), nonce))
        for forged in ('{"load":"PASSED","tests":[],"libraryLoadMs":-4}', '{"load":"PASSED","tests":[],'
                       '"libraryLoadMs":"9"}', '{"load":"PASSED","tests":[],"libraryLoadMs":true}'):
            data = (validate.MARKER + " " + nonce + " " + forged + "\n").encode()
            self.assertIsNone(validate.parse_worker_report(data, nonce, 0, False), forged)
        unknown = (validate.MARKER + " " + nonce + ' {"load":"PASSED","tests":[],"other":1}\n').encode()
        self.assertIsNone(validate.parse_worker_report(unknown, nonce, 0, False))

    def test_a_real_validation_reports_the_time_spent_waiting_for_the_libraries(self):
        folder = fake_libraries(slow_sklearn_seconds=0.3, counter=self.counter)
        self.addCleanup(shutil.rmtree, folder, True)
        prelude = "sys.path.insert(0, %r)" % folder
        report, result = run("import sklearn\ndef f():\n    return sklearn.VERSION\n",
                             [test_function("assert f() == 'fake'")], prelude=prelude)
        self.assertEqual((report["load"], report["tests"]), ("PASSED", ["PASSED"]), result.stderr)
        self.assertGreaterEqual(report["libraryLoadMs"], 250)
        # sans bibliothèque tierce : ligne inchangée (aucune mesure)
        report, result = run("def f():\n    return 1\n", [test_function("assert f() == 1")], prelude=prelude)
        self.assertEqual(report, {"load": "PASSED", "tests": ["PASSED"]}, result.stderr)

    def test_a_preload_that_exceeds_its_budget_reports_its_time_too(self):
        folder = fake_libraries(slow_sklearn_seconds=1.5, counter=self.counter)
        self.addCleanup(shutil.rmtree, folder, True)
        report, result = run("import sklearn\ndef f():\n    return 1\n", [test_function("assert f() == 1")],
                             test_ms=300, deadline_ms=600, prelude="sys.path.insert(0, %r)" % folder)
        self.assertEqual((report["load"], report["tests"]), ("TIMEOUT", ["TIMEOUT"]), result.stderr)
        self.assertGreaterEqual(report["libraryLoadMs"], 500)
        json.dumps(report)


if __name__ == "__main__":
    unittest.main()
