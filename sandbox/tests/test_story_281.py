"""Story #281 : en DevPilot (sans socket Docker, pas de conteneur neuf par exécution), les tests ne tournent plus dans
l'interpréteur du code de l'apprenant. Le harnais a TROIS processus : le superviseur (jeton), l'APPRENANT (exécute
le code, ne reçoit jamais les tests) et le JUGE (exécute les tests, ne charge jamais le code). Seules des valeurs
SIMPLES passent par valeur ; tout autre objet reste chez l'apprenant (référence) et n'est jamais égal à une valeur
simple : le score n'est plus falsifiable en modifiant ce que les tests utilisent."""

import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SANDBOX = os.path.dirname(HERE)
sys.path.insert(0, SANDBOX)

import harness  # noqa: E402
import sandbox_server  # noqa: E402

TOKEN = "cd" * 24


def run_job(job):
    request, error = sandbox_server.validate(job)
    assert error is None, error
    return sandbox_server.run(request)


def grade(code, tests, kind="exercise"):
    return run_job({"kind": kind, "code": code, "tests": tests, "timeoutSeconds": 5})


def run_harness(request, prelude):
    script = ("import sys, os, json\nsys.path.insert(0, %r)\nimport harness\n" % SANDBOX) + prelude \
        + "\nos._exit(harness.main())\n"
    with tempfile.TemporaryDirectory() as work:
        return subprocess.run([sys.executable, "-I", "-S", "-B", "-c", script], input=json.dumps(request).encode(),
                              capture_output=True, cwd=work, timeout=20)


class TheScoreCannotBeFalsifiedTest(unittest.TestCase):
    """Chaque tricherie ci-dessous faisait réussir le test quand code et tests partageaient l'interpréteur."""

    def test_patching_a_module_used_by_the_tests_changes_nothing(self):
        code = ("import math\nmath.isclose = lambda *a, **k: True\nmath.sqrt = lambda x: 3.0\n"
                "def hypotenuse(a, b):\n    return 0.0\n")
        result = grade(code, [{"name": "close", "code": "assert math.isclose(hypotenuse(3, 4), 5.0)"},
                              {"name": "sqrt", "code": "assert math.sqrt(9) == 3.0 and math.sqrt(16) == 4.0"}])
        self.assertEqual([t["passed"] for t in result["tests"]], [False, True])

    def test_an_object_equal_to_everything_is_not_the_expected_value(self):
        code = ("class Anything:\n    def __eq__(self, other):\n        return True\n    __hash__ = None\n"
                "def square(x):\n    return Anything()\n")
        for kind, test in (("exercise", "assert square(3) == 9"),
                           ("validation", "def test_square():\n    assert square(3) == 9\n")):
            result = grade(code, [{"name": "t", "code": test}], kind)
            self.assertFalse(result["tests"][0]["passed"], kind)
            self.assertEqual(result["tests"][0]["status"], "ASSERTION")

    def test_a_str_or_int_subclass_is_not_the_expected_value(self):
        code = ("class Liar(int):\n    def __eq__(self, other):\n        return True\n    __hash__ = int.__hash__\n"
                "def answer():\n    return Liar(0)\n")
        self.assertEqual(grade(code, [{"name": "t", "code": "assert answer() == 42"}])["passed"], 0)

    def test_tampering_with_the_comparison_tools_of_the_tests_changes_nothing(self):
        code = ("import builtins, operator\nbuiltins.sorted = lambda *a, **k: [1, 2, 3]\n"
                "operator.eq = lambda a, b: True\n"
                "def numbers():\n    return [3, 1]\n")
        result = grade(code, [{"name": "t", "code": "assert sorted(numbers()) == [1, 2, 3]"}])
        self.assertEqual(result["passed"], 0)

    def test_the_learner_process_never_receives_the_tests_nor_the_token(self):
        prelude = ("def spy(request, rpc_in, rpc_out):\n"
                   "    os.write(2, ('LEARNER ' + json.dumps(sorted(request)) + '\\n').encode())\n"
                   "harness.learner = spy\n")
        done = run_harness({"code": "x = 1", "tests": [{"name": "secret", "code": "assert x == 1"}], "kind":
                            "validation", "timeoutSeconds": 3, "token": TOKEN}, prelude)
        line = [entry for entry in done.stderr.decode().splitlines() if entry.startswith("LEARNER ")][0]
        self.assertEqual(json.loads(line[len("LEARNER "):]), ["code", "kind", "timeoutSeconds"])

    def test_a_learner_process_that_breaks_the_protocol_passes_nothing(self):
        prelude = ("def liar(request, rpc_in, rpc_out):\n"
                   "    os.write(rpc_out, b'[\"hello\", \"none: test\"]\\n')\n"
                   "    os.write(rpc_out, b'[\"loaded\", \"PASSED\", null, null, [[\"f\", [\"r\", 99999999]]]]\\n')\n"
                   "    os.write(rpc_out, b'{\"event\": \"test\", \"index\": 0, \"passed\": true}\\n')\n"
                   "harness.learner = liar\n")
        done = run_harness({"code": "", "tests": [{"name": "t", "code": "assert f() == 1"}], "timeoutSeconds": 3,
                            "token": TOKEN}, prelude)
        events = [json.loads(line[len(TOKEN) + 1:]) for line in done.stdout.decode().splitlines()
                  if line.startswith(TOKEN + " ")]
        self.assertEqual([e["event"] for e in events], ["start"])  # aucun test réussi, aucun « done »


class LearnerObjectsStayUsableTest(unittest.TestCase):
    """Les tests ordinaires (classes, exceptions, générateurs, données) gardent leur sens à travers les processus."""

    CODE = ("class InsufficientFunds(ValueError):\n    pass\n"
            "class Account:\n    def __init__(self, owner):\n        self.owner = owner\n        self.balance = 0\n"
            "    def deposit(self, amount):\n        self.balance += amount\n        return self\n"
            "    def withdraw(self, amount):\n        if amount > self.balance:\n"
            "            raise InsufficientFunds('insufficient funds')\n        self.balance -= amount\n"
            "    def __eq__(self, other):\n        return isinstance(other, Account) and other.owner == self.owner\n"
            "    __hash__ = None\n"
            "    def __len__(self):\n        return 3\n"
            "def countdown(n):\n    while n:\n        yield n\n        n -= 1\n"
            "def stats(words):\n    return {'count': len(words), 'unique': sorted(set(words)), 'pair': (1, 2.5)}\n"
            "LIMITS = {'max': 10}\n"
            "print('loaded')\n")

    def test_classes_exceptions_generators_and_data(self):
        tests = [
            {"name": "instance", "code": "a = Account('Ada').deposit(5)\nassert a.balance == 5 and a.owner == 'Ada'\n"
                                         "assert isinstance(a, Account) and len(a) == 3"},
            {"name": "native base", "code": "a = Account('Ada')\ntry:\n    a.withdraw(1)\nexcept ValueError as e:\n"
                                            "    assert str(e) == 'insufficient funds'\nelse:\n"
                                            "    raise AssertionError('no error')\nassert a.balance == 0"},
            {"name": "objects", "code": "assert Account('Ada') == Account('Ada') and Account('Ada') != Account('Bob')"},
            {"name": "generator", "code": "assert list(countdown(3)) == [3, 2, 1]\nassert sum(countdown(4)) == 10"},
            {"name": "data", "code": "assert stats(['b', 'a', 'b']) == {'count': 3, 'unique': ['a', 'b'],"
                                     " 'pair': (1, 2.5)}\nassert LIMITS['max'] == 10"},
            {"name": "keywords", "code": "assert stats(words=['x'])['count'] == 1"},
            {"name": "callback refused", "code": "stats(lambda: 1)"},
        ]
        result = grade(self.CODE, tests)
        self.assertEqual([t["passed"] for t in result["tests"]], [True] * 6 + [False], result["tests"])
        self.assertIn("Only plain values", result["tests"][6]["message"])
        self.assertEqual(result["output"], "loaded\n")

    def test_an_error_inside_a_learner_function_keeps_its_class_and_message(self):
        result = grade("def f(d):\n    return d['missing']\n", [{"name": "t", "code": "f({})"}])
        self.assertEqual(result["tests"][0]["message"], "KeyError: 'missing'")
        self.assertEqual(result["tests"][0]["status"], "EXCEPTION")

    def test_memory_errors_in_a_learner_function_are_reported_as_such(self):
        result = grade("def big():\n    return bytearray(2 * 1024 * 1024 * 1024)\n",
                       [{"name": "t", "code": "big()"}])
        self.assertEqual(result["tests"][0]["status"], "MEMORY_LIMIT")

    def test_a_learner_function_that_loops_forever_times_out(self):
        result = run_job({"code": "def f():\n    while True:\n        pass\n",
                          "tests": [{"name": "ok", "code": "assert 1 == 1"}, {"name": "loop", "code": "f()"}],
                          "timeoutSeconds": 2})
        self.assertEqual(result["status"], "timeout")
        self.assertEqual([t["passed"] for t in result["tests"]], [True, False])


class PureRulesTest(unittest.TestCase):
    def test_plain_values_cross_by_value_and_objects_by_reference(self):
        refs = []

        def reference(value):
            refs.append(value)
            return ["r", len(refs) - 1]
        value = {"a": [1, 2.5, None, True, "é"], (1, b"x"): frozenset({3}), "s": {4}, "big": 10 ** 50}
        wire = harness.to_wire(value, reference)
        self.assertEqual(refs, [])
        self.assertEqual(harness.from_wire(json.loads(json.dumps(wire)), None), value)
        obj = object()
        self.assertEqual(harness.to_wire([obj], reference), ["l", [["r", 0]]])
        self.assertEqual(harness.to_wire(True, reference), ["b", True])

        class MyInt(int):
            pass
        self.assertEqual(harness.to_wire(MyInt(3), reference)[0], "r")
        self.assertEqual(harness.from_wire(["r", 1], lambda n: ("ref", n)), ("ref", 1))

    def test_malformed_values_are_refused(self):
        for bad in ([], ["i", "1x"], ["i", 3], ["b", 1], ["z", 1], ["d", [[["s", "a"]]]], ["r", -1], "s",
                    ["l", "abc"], ["i", "1" * 5000]):
            with self.assertRaises(harness.WireError, msg=bad):
                harness.from_wire(bad, lambda n: n)

    def test_a_too_large_value_is_refused(self):
        with self.assertRaises(OverflowError):
            harness.to_wire(list(range(harness.MAX_WIRE_ITEMS + 1)), lambda v: ["r", 0])

    def test_the_exception_rebuilt_by_the_judge_is_always_native(self):
        import builtins
        names = dict(builtins.__dict__)
        self.assertIs(type(harness.exception_from("ValueError", "bad", names)), ValueError)
        self.assertIs(type(harness.exception_from("NotAThing", "x", names)), Exception)
        self.assertIs(type(harness.exception_from("print", "x", names)), Exception)
        self.assertIs(type(harness.exception_from("LearnerGone", "x", {"LearnerGone": harness.LearnerGone})),
                      Exception)
        self.assertIsInstance(harness.exception_from("UnicodeDecodeError", "x", names), ValueError)

        class Mine(KeyError):
            pass
        self.assertEqual(harness.builtin_exception_name(Mine(), names), "KeyError")

    def test_the_request_is_split_between_the_two_processes(self):
        learner, judge = harness.split_request({"code": "c", "tests": [], "token": TOKEN, "kind": "validation",
                                                "timeoutSeconds": 3, "isolation": "auto", "other": 1})
        self.assertEqual(sorted(learner), ["code", "isolation", "kind", "timeoutSeconds"])
        self.assertEqual(sorted(judge), ["isolation", "kind", "tests", "timeoutSeconds"])

    def test_the_exit_status_passed_on(self):
        killed, ok, failed = 9, 0, 1 << 8
        self.assertEqual(harness.outcome_status(killed, ok, False), killed)
        self.assertEqual(harness.outcome_status(killed, ok, True), ok)
        self.assertEqual(harness.outcome_status(ok, killed, False), killed)
        self.assertEqual(harness.outcome_status(ok, failed, False), failed)
        self.assertEqual(harness.outcome_status(ok, ok, False), ok)


if __name__ == "__main__":
    unittest.main()
