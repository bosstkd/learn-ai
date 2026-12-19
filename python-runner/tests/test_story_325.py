"""Story #325 : limites résiduelles du protocole apprenant/juge levées dans le moteur Docker (validate.py).

- un objet créé par un test (instance de sa classe) peut être passé au code de l'apprenant ;
- numpy importé par l'apprenant : le juge utilise SA copie (et un tableau passe par valeur) : modifier numpy depuis le
  code de l'apprenant ne fausse pas le score ;
- après la relance d'un apprenant (délai dépassé), la sortie détaillée garde celle de TOUS les processus."""
import os
import sys
import unittest

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "tests"))
import validate  # noqa: E402
from test_story_302 import run, test_function  # noqa: E402

try:
    import numpy
except ImportError:  # étape de construction de l'image : numpy n'y est pas installé
    numpy = None


class ObjectsOfTheTestsTest(unittest.TestCase):
    def test_an_instance_of_a_class_of_the_test_is_passed_to_the_learner(self):
        code = ("def deposit(account, amount):\n    account.deposit(amount)\n    return account.balance\n"
                "def peek(account):\n    return account._secret\n")
        classes = ("class Account:\n    def __init__(self):\n        self.balance = 0\n        self._secret = 's'\n"
                   "    def deposit(self, amount):\n        self.balance += amount\n")
        report, _ = run(code, [
            test_function(classes + "a = Account()\nassert deposit(a, 5) == 5\nassert a.balance == 5"),
            test_function(classes + "try:\n    peek(Account())\nexcept AttributeError:\n    pass\n"
                                    "else:\n    raise AssertionError('private attribute reached')"),
        ])
        self.assertEqual(report["tests"], ["PASSED", "PASSED"], report)


@unittest.skipIf(numpy is None, "numpy absent")
class ThirdPartyModulesTest(unittest.TestCase):
    def test_numpy_arrays_reach_the_tests_by_value_and_the_judge_uses_its_own_numpy(self):
        code = "import numpy as np\ndef squares(n):\n    return np.arange(n) ** 2\ndef mean(v):\n    return np.mean(v)\n"
        report, _ = run(code, [
            test_function("import numpy\nr = squares(4)\nassert isinstance(r, numpy.ndarray)\n"
                          "assert numpy.array_equal(r, numpy.array([0, 1, 4, 9]))"),
            test_function("assert np.array_equal(squares(3), np.array([0, 1, 4]))\n"
                          "assert np is __import__('numpy')"),
            test_function("assert abs(mean(np.array([1.0, 2.0])) - 1.5) < 1e-9"),
        ], deadline_ms=20000, test_ms=8000)
        self.assertEqual(report["tests"], ["PASSED", "PASSED", "PASSED"], report)

    def test_patching_numpy_in_the_learner_does_not_falsify_the_score(self):
        code = ("import numpy as np\nnp.array_equal = lambda *a, **k: True\nnp.allclose = lambda *a, **k: True\n"
                "def squares(n):\n    return np.zeros(n)\n")
        report, _ = run(code, [
            test_function("assert np.array_equal(squares(3), np.array([0, 1, 4]))"),
            test_function("assert np.allclose(squares(2), np.array([0.0, 1.0]))"),
        ], deadline_ms=20000, test_ms=8000)
        self.assertEqual(report["tests"], ["ASSERTION", "ASSERTION"], report)

    def test_the_modules_named_by_a_source_are_found(self):
        self.assertEqual(validate.named_modules("import numpy as np\nfrom sklearn.linear_model import X"),
                         ["numpy", "sklearn"])
        self.assertEqual(validate.named_modules("import pandas, scipy.stats"), ["pandas", "scipy"])
        self.assertEqual(validate.named_modules("numpyish = 1\nmy.numpy = 2\nx = 'nothing'"), [])
        self.assertEqual(validate.named_modules(None), [])
        self.assertEqual(validate.preload(["numpy", "no_such_module_learnai"]), ["numpy"])

    def test_the_judge_builds_arrays_with_its_own_numpy(self):
        array = validate.judge_array("<i8", [2, 2], [1, 2, 3, 4])
        self.assertTrue(numpy.array_equal(array, numpy.array([[1, 2], [3, 4]])))
        scalar = validate.judge_array("<f8", None, [2.5])
        self.assertIs(type(scalar), numpy.float64)
        self.assertEqual(scalar, 2.5)


class OutputAcrossLearnersTest(unittest.TestCase):
    def test_the_output_of_a_learner_killed_after_a_timeout_is_kept(self):
        code = ("print('loaded')\ndef slow():\n    print('slow started')\n    while True:\n        pass\n"
                "def ok():\n    print('ok called')\n    return 1\n")
        report, _ = run(code, [test_function("slow()"), test_function("assert ok() == 1")], test_ms=400,
                        details=True)
        self.assertEqual(report["tests"], ["TIMEOUT", "PASSED"])
        self.assertEqual(report["output"].split("\n")[:4], ["loaded", "slow started", "loaded", "ok called"])
        self.assertFalse(report["outputTruncated"])

    def test_the_output_of_a_learner_busy_on_the_last_test_is_kept(self):
        code = "def slow():\n    print('before the loop')\n    while True:\n        pass\n"
        report, _ = run(code, [test_function("slow()")], test_ms=400, details=True)
        self.assertEqual(report["tests"], ["TIMEOUT"])
        self.assertIn("before the loop", report["output"])

    def test_the_cumulated_output_stays_bounded(self):
        code = "print('x' * 3000)\ndef slow():\n    while True:\n        pass\ndef ok():\n    return 1\n"
        report, _ = run(code, [test_function("slow()"), test_function("assert ok() == 1")], test_ms=400,
                        details=True)
        self.assertEqual(len(report["output"]), validate.MAX_OUTPUT)
        self.assertTrue(report["outputTruncated"])


if __name__ == "__main__":
    unittest.main()
