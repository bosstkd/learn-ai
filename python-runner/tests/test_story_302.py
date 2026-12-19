"""Story #302 : avec le moteur Docker, les tests ne tournent plus dans l'interpréteur du code de l'apprenant.

validate.py sépare SUPERVISEUR (jeton), HÔTE DES APPRENANTS (code seul), APPRENANT (exécute le code) et JUGE (tests
seuls), sur le protocole partagé judge_protocol.py (copie identique de sandbox/judge_protocol.py) : modifier ce que
les tests utilisent ne fausse plus le score, et les limites du protocole sont levées (globales en direct, fonctions
du test, classes d'exception de l'apprenant)."""
import json
import os
import secrets
import subprocess
import sys
import time
import unittest

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
VALIDATE = os.path.join(HERE, "validate.py")
sys.path.insert(0, HERE)
import validate  # noqa: E402

MARKER = "@@learnai-validation@@"


def run(code, tests, test_ms=1500, deadline_ms=8000, details=False, prelude=None):
    token = secrets.token_hex(32)
    request = {"code": code, "tests": tests, "testTimeoutMs": test_ms, "deadlineMs": deadline_ms}
    if details:
        request["details"] = True
    if prelude is None:
        command = [sys.executable, "-I", "-B", VALIDATE, json.dumps(request)]
    else:
        script = ("import sys, os, json\nsys.path.insert(0, %r)\nimport validate\n" % HERE) + prelude \
            + "\nos._exit(validate.main(sys.argv, sys.stdin))\n"
        command = [sys.executable, "-I", "-B", "-c", script, json.dumps(request)]
    result = subprocess.run(command, capture_output=True, text=True, input=token + "\n", timeout=60)
    lines = [line for line in result.stdout.splitlines() if line.startswith(MARKER + " " + token + " ")]
    return (json.loads(lines[0][len(MARKER) + len(token) + 2:]) if len(lines) == 1 else None), result


def test_function(body):
    return "def test_it():\n" + "".join("    " + line + "\n" for line in body.splitlines())


class TheScoreCannotBeFalsifiedTest(unittest.TestCase):
    """Chaque tricherie ci-dessous faisait réussir le test quand code et tests partageaient l'interpréteur."""

    def test_patching_a_module_used_by_the_tests_changes_nothing(self):
        code = ("import math\nmath.isclose = lambda *a, **k: True\nmath.sqrt = lambda x: 3.0\n"
                "def hypotenuse(a, b):\n    return 0.0\n")
        report, _ = run(code, [test_function("assert math.isclose(hypotenuse(3, 4), 5.0)"),
                               test_function("assert math.sqrt(9) == 3.0 and math.sqrt(16) == 4.0")])
        self.assertEqual(report["tests"], ["ASSERTION", "PASSED"])

    def test_an_object_equal_to_everything_or_a_lying_int_is_not_the_expected_value(self):
        code = ("class Anything:\n    def __eq__(self, other):\n        return True\n    __hash__ = None\n"
                "class Liar(int):\n    def __eq__(self, other):\n        return True\n    __hash__ = int.__hash__\n"
                "def square(x):\n    return Anything()\ndef answer():\n    return Liar(0)\n")
        report, _ = run(code, [test_function("assert square(3) == 9"), test_function("assert answer() == 42")])
        self.assertEqual(report["tests"], ["ASSERTION", "ASSERTION"])

    def test_tampering_with_the_comparison_tools_of_the_tests_changes_nothing(self):
        code = ("import builtins, operator\nbuiltins.sorted = lambda *a, **k: [1, 2, 3]\n"
                "operator.eq = lambda a, b: True\ndef numbers():\n    return [3, 1]\n")
        report, _ = run(code, [test_function("assert sorted(numbers()) == [1, 2, 3]")])
        self.assertEqual(report["tests"], ["ASSERTION"])

    def test_the_learner_processes_never_receive_the_tests(self):
        prelude = ("real = validate.learner_process\n"
                   "def spy(code, details, generation, rpc_in, rpc_out):\n"
                   "    seen = json.dumps([code, sys.argv, getattr(sys, 'orig_argv', [])])\n"
                   "    os.write(2, ('LEARNER ' + str('SECRET_TEST' in seen) + ' ' + str('def f' in seen)"
                   " + '\\n').encode())\n"
                   "    real(code, details, generation, rpc_in, rpc_out)\n"
                   "validate.learner_process = spy\n")
        # stderr du processus apprenant détourné : on relit l'issue du test à la place
        report, _ = run("def f():\n    return 1\n", [test_function("SECRET_TEST = 1\nassert f() == 1")],
                        prelude=prelude)
        self.assertEqual(report["tests"], ["PASSED"])
        host, judge = validate.split_payload(validate.parse_payload(json.dumps(
            {"code": "c", "tests": ["t"], "testTimeoutMs": 10, "deadlineMs": 20})))
        self.assertEqual(sorted(host), ["code", "details"])
        self.assertEqual(sorted(judge), ["deadlineMs", "details", "testTimeoutMs", "tests"])

    def test_a_learner_that_exits_during_a_test_produces_no_signed_line(self):
        report, result = run("import os\ndef f():\n    os._exit(0)\n", [test_function("assert f() == 1")])
        self.assertIsNone(report)
        self.assertEqual(result.returncode, 1)


class ProtocolLimitsLiftedTest(unittest.TestCase):
    CODE = ("counter = 0\n"
            "def bump():\n    global counter\n    counter += 1\n"
            "def apply_all(f, values):\n    return [f(v) for v in values]\n"
            "def swallow(f):\n    try:\n        f()\n    except BaseException:\n        return 'swallowed'\n"
            "class BankError(Exception):\n    pass\n"
            "class InsufficientFunds(BankError):\n"
            "    def __init__(self, missing):\n        super().__init__('missing %d' % missing)\n"
            "        self.missing = missing\n"
            "def withdraw(amount):\n    raise InsufficientFunds(amount - 10)\n")

    def test_live_globals_functions_of_the_tests_and_learner_exceptions(self):
        report, _ = run(self.CODE, [
            test_function("bump()\nbump()\nassert counter == 2"),
            test_function("assert apply_all(lambda v: v * 10, [1, 2]) == [10, 20]\n"
                          "seen = []\napply_all(seen.append, [3])\nassert seen == [3]"),
            test_function("try:\n    withdraw(12)\nexcept InsufficientFunds as e:\n    assert e.missing == 2\n"
                          "    assert isinstance(e, BankError) and type(e).__name__ == 'InsufficientFunds'\n"
                          "else:\n    raise AssertionError('no error')"),
            test_function("def check():\n    assert False\nswallow(check)"),
        ], details=True)
        self.assertEqual(report["tests"], ["PASSED", "PASSED", "PASSED", "ASSERTION"], report)

    def test_an_uncaught_learner_exception_keeps_its_name_in_the_details(self):
        report, _ = run(self.CODE, [test_function("withdraw(15)")], details=True)
        self.assertEqual(report["messages"], ["InsufficientFunds: missing 5"])

    def test_after_a_timeout_a_fresh_learner_runs_the_next_test_and_nothing_survives(self):
        code = "import os\nprint(os.getpid())\ndef slow():\n    while True:\n        pass\ndef ok():\n    return 1\n"
        report, _ = run(code, [test_function("slow()"), test_function("assert ok() == 1")], test_ms=400,
                        details=True)
        self.assertEqual(report["tests"], ["TIMEOUT", "PASSED"])
        pids = [int(line) for line in report["output"].split()]
        # story #325 : sortie des DEUX apprenants (le premier, tué après le délai, puis l'apprenant neuf)
        self.assertEqual(len(pids), 2)
        self.assertNotEqual(pids[0], pids[1])
        for pid in pids:
            deadline = time.monotonic() + 3
            while time.monotonic() < deadline:
                try:
                    os.kill(pid, 0)
                    with open("/proc/%d/stat" % pid) as stat:
                        if stat.read().rsplit(")", 1)[1].split()[0] == "Z":
                            break  # déjà mort, en attente de récolte par init
                except (ProcessLookupError, FileNotFoundError):
                    break
                time.sleep(0.05)
            else:
                self.fail("a learner process survived the validation")


class PureRulesTest(unittest.TestCase):
    def test_the_judge_request_is_checked(self):
        good = json.dumps({"tests": ["t"], "testTimeoutMs": 100, "deadlineMs": 200, "details": True}).encode()
        self.assertEqual(validate.parse_judge_request(good), (["t"], 0.1, 0.2, True))
        for bad in (b"", b"[]", b'{"tests": [], "testTimeoutMs": 1, "deadlineMs": 1}',
                    b'{"tests": ["t"], "testTimeoutMs": "1", "deadlineMs": 1}', "é".encode("latin-1")):
            self.assertIsNone(validate.parse_judge_request(bad), bad)

    def test_the_judge_uses_its_own_copy_of_the_simple_standard_modules(self):
        import math
        self.assertIs(validate.judge_module("math"), math)
        self.assertIsNone(validate.judge_module("os"))
        try:
            import numpy
        except ImportError:
            self.assertIsNone(validate.judge_module("numpy"))
        else:  # story #325 : bibliothèque tierce de l'image = copie DU JUGE
            self.assertIs(validate.judge_module("numpy"), numpy)

    def test_the_protocol_file_is_the_one_of_the_sandbox(self):
        sandbox = os.path.join(os.path.dirname(HERE), "sandbox", "judge_protocol.py")
        if not os.path.exists(sandbox):
            self.skipTest("sandbox absent (image du moteur)")
        with open(sandbox, "rb") as a, open(os.path.join(HERE, "judge_protocol.py"), "rb") as b:
            self.assertEqual(a.read(), b.read())


if __name__ == "__main__":
    unittest.main()
