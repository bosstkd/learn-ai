"""Story #302 : limites du protocole apprenant/juge levées (bac à sable, harness.py + judge_protocol.py).

- les globales du code de l'apprenant sont relues EN DIRECT (plus de copie figée au début de chaque test) ;
- un test peut passer une FONCTION au code de l'apprenant (exécutée dans le juge, rappels imbriqués) ;
- une exception de l'apprenant garde sa CLASSE (miroir de même nom, hiérarchie et attributs) chez le juge.
Le score reste infalsifiable : une assertion d'un rappel « avalée » par l'apprenant fait échouer le test, une
fonction native dangereuse n'est jamais exportée."""

import builtins
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SANDBOX = os.path.dirname(HERE)
sys.path.insert(0, SANDBOX)

import harness  # noqa: E402
import sandbox_server  # noqa: E402

P = harness.protocol


def grade(code, tests, kind="exercise"):
    request, error = sandbox_server.validate({"kind": kind, "code": code, "tests": tests, "timeoutSeconds": 5})
    assert error is None, error
    return sandbox_server.run(request)


def outcome(result):
    return [(t["passed"], t["message"]) for t in result["tests"]]


class LiveGlobalsTest(unittest.TestCase):
    CODE = ("counter = 0\nitems = []\n"
            "def bump():\n    global counter\n    counter += 1\n    items.append(counter)\n"
            "def create():\n    global created\n    created = 'yes'\n"
            "def forget():\n    global counter\n    del counter\n")

    def test_a_global_changed_by_a_learner_function_is_seen_by_the_test(self):
        result = grade(self.CODE, [
            {"name": "live", "code": "bump()\nbump()\nassert counter == 2\nassert items == [1, 2]"},
            {"name": "fresh test", "code": "bump()\nassert counter == 3"},  # même processus apprenant
            {"name": "created", "code": "create()\nassert created == 'yes'"},
            {"name": "inside a test function", "code": "def check():\n    bump()\n    return counter\n"
                                                       "assert check() == 4"},
            {"name": "deleted", "code": "forget()\ntry:\n    counter\nexcept NameError:\n    pass\n"
                                        "else:\n    raise AssertionError('still there')"},
        ])
        self.assertEqual([t["passed"] for t in result["tests"]], [True] * 5, result["tests"])

    def test_a_name_assigned_by_the_test_belongs_to_the_test(self):
        result = grade(self.CODE, [{"name": "own", "code": "counter = 100\nbump()\nassert counter == 100"},
                                   {"name": "unknown", "code": "try:\n    nothing_here\nexcept NameError:\n"
                                                               "    pass\nelse:\n    raise AssertionError()"}])
        self.assertEqual([t["passed"] for t in result["tests"]], [True, True], result["tests"])

    def test_validation_tests_see_live_globals_too(self):
        result = grade(self.CODE, [{"name": "t", "code": "def test_live():\n    bump()\n    assert counter >= 1\n"}],
                       "validation")
        self.assertEqual(result["passed"], 1, result["tests"])


class FunctionsOfTheTestsTest(unittest.TestCase):
    CODE = ("def apply(f, x):\n    return f(x)\n"
            "def apply_all(f, values):\n    return [f(v) for v in values]\n"
            "def keep(predicate, values):\n    return [v for v in values if predicate(v)]\n"
            "def collect(sink):\n    for v in (1, 2, 3):\n        sink(v)\n"
            "class Box:\n    def __init__(self, v):\n        self.v = v\n"
            "def visit(f):\n    return f(Box(7))\n"
            "def swallow(f):\n    try:\n        f()\n    except BaseException:\n        return 'swallowed'\n"
            "def call_with_kwargs(f):\n    return f(1, scale=10)\n"
            "def twice(x):\n    return 2 * x\n")

    def test_lambdas_bound_methods_and_natives_are_called_in_the_judge(self):
        result = grade(self.CODE, [
            {"name": "lambda", "code": "assert apply(lambda x: x + 1, 41) == 42"},
            {"name": "native", "code": "assert apply_all(len, ['a', 'bb']) == [1, 2]\n"
                                       "assert apply_all(str.upper, ['a']) == ['A']\nassert apply(int, '7') == 7"},
            {"name": "predicate", "code": "assert keep(lambda v: v % 2 == 0, [1, 2, 3, 4]) == [2, 4]"},
            {"name": "append", "code": "seen = []\ncollect(seen.append)\nassert seen == [1, 2, 3]"},
            {"name": "nested", "code": "assert visit(lambda box: box.v * twice(1)) == 14"},
            {"name": "kwargs", "code": "assert call_with_kwargs(lambda a, scale: a * scale) == 10"},
            {"name": "def", "code": "def square(v):\n    return v * v\nassert apply_all(square, [2, 3]) == [4, 9]"},
        ])
        self.assertEqual([t["passed"] for t in result["tests"]], [True] * 7, result["tests"])

    def test_an_assertion_of_a_callback_swallowed_by_the_learner_still_fails_the_test(self):
        result = grade(self.CODE, [{"name": "t", "code": "def check():\n    assert False, 'callback check'\n"
                                                         "assert swallow(check) == 'swallowed'"}])
        self.assertEqual(outcome(result), [(False, "callback check")])
        self.assertEqual(result["tests"][0]["status"], "ASSERTION")

    def test_an_error_of_a_callback_reaches_the_learner_as_a_native_exception(self):
        code = "def guard(f):\n    try:\n        return f()\n    except ZeroDivisionError:\n        return 'caught'\n"
        result = grade(code, [{"name": "t", "code": "assert guard(lambda: 1 / 0) == 'caught'"}])
        self.assertEqual(result["passed"], 1, result["tests"])

    def test_dangerous_natives_and_plain_objects_are_never_exported(self):
        code = "def run(f, arg):\n    return f(arg)\n"
        for passed in ("eval", "exec", "open", "getattr", "__import__", "object()", "print"):
            result = grade(code, [{"name": "t", "code": f"run({passed}, '1')"}])
            self.assertFalse(result["tests"][0]["passed"], passed)
            self.assertIn("Only plain values", result["tests"][0]["message"], passed)

    def test_recursive_callbacks_are_bounded(self):
        code = "def bounce(f, n):\n    return f(n)\n"
        test = "def back(n):\n    return bounce(back, n + 1)\nbounce(back, 0)"
        result = grade(code, [{"name": "t", "code": test}])
        self.assertFalse(result["tests"][0]["passed"])
        self.assertIn("RecursionError", result["tests"][0]["message"])


class LearnerExceptionsTest(unittest.TestCase):
    CODE = ("class BankError(Exception):\n    pass\n"
            "class InsufficientFunds(BankError, ValueError):\n"
            "    def __init__(self, missing):\n        super().__init__(f'missing {missing}')\n"
            "        self.missing = missing\n"
            "def withdraw(amount):\n    raise InsufficientFunds(amount - 10)\n"
            "def lookup(d, k):\n    return d[k]\n"
            "def make_error():\n    return InsufficientFunds(1)\n")

    def test_the_class_name_hierarchy_and_attributes_are_kept(self):
        result = grade(self.CODE, [
            {"name": "except own class", "code": "try:\n    withdraw(15)\nexcept InsufficientFunds as e:\n"
                                                 "    assert e.missing == 5 and str(e) == 'missing 5'\n"
                                                 "    assert type(e).__name__ == 'InsufficientFunds'\n"
                                                 "else:\n    raise AssertionError('no error')"},
            {"name": "parent class", "code": "try:\n    withdraw(15)\nexcept BankError:\n    pass"},
            {"name": "native base", "code": "try:\n    withdraw(15)\nexcept ValueError as e:\n"
                                            "    assert isinstance(e, InsufficientFunds)"},
            {"name": "native error", "code": "try:\n    lookup({}, 'k')\nexcept KeyError as e:\n"
                                             "    assert type(e) is KeyError and e.args == ('k',)"},
            {"name": "returned instance", "code": "assert isinstance(make_error(), InsufficientFunds)\n"
                                                  "assert isinstance(make_error(), BankError)"},
        ])
        self.assertEqual([t["passed"] for t in result["tests"]], [True] * 5, result["tests"])

    def test_an_uncaught_learner_exception_is_reported_under_its_own_name(self):
        result = grade(self.CODE, [{"name": "t", "code": "withdraw(15)"}])
        self.assertEqual(outcome(result), [(False, "InsufficientFunds: missing 5")])


class EveryRunStartsFreshTest(unittest.TestCase):
    """DevPilot n'a pas de socket Docker : pas de conteneur NEUF par exécution. Ce qui le remplace dans le conteneur
    `sandbox` partagé est vérifié ici : dossier de travail neuf et supprimé, processus neufs (aucun ne survit),
    rien d'écrit hors du dossier, aucune trace d'une exécution visible par la suivante."""

    def run_code(self, code):
        request, error = sandbox_server.validate({"kind": "run", "code": code, "tests": [], "timeoutSeconds": 5})
        assert error is None, error
        return sandbox_server.run(request)["run"]

    def test_nothing_of_a_run_is_visible_to_the_next_one(self):
        first = self.run_code("import os\nopen('state.txt', 'w').write('secret')\nprint(os.getcwd(), os.getpid())\n"
                              "import json\njson.LEAK = 'x'\n")
        workdir, pid = first["stdout"].split()
        self.assertFalse(os.path.exists(workdir), "the working folder of a run is removed")
        with self.assertRaises(ProcessLookupError):
            os.kill(int(pid), 0)  # processus de l'exécution terminé et récolté
        second = self.run_code("import os, json\nprint(os.getcwd(), sorted(os.listdir('.')), hasattr(json, 'LEAK'))\n")
        cwd, rest = second["stdout"].split(" ", 1)
        self.assertNotEqual(cwd, workdir)
        self.assertEqual(rest.strip(), "[] False")

    def test_a_run_can_neither_write_outside_its_folder_nor_start_a_process(self):
        for code in ("open('/tmp/learnai-left-behind', 'w').write('x')", "import os\nos.fork()",
                     "import subprocess\n"):
            result = self.run_code(code)
            self.assertEqual(result["status"], "RUNTIME_ERROR", code)
        self.assertFalse(os.path.exists("/tmp/learnai-left-behind"))


class PureRulesTest(unittest.TestCase):
    def test_the_judge_and_the_docker_runner_share_the_same_protocol_file(self):
        runner = os.path.join(os.path.dirname(SANDBOX), "python-runner", "judge_protocol.py")
        if not os.path.exists(runner):
            self.skipTest("python-runner absent (image du bac à sable)")
        with open(runner, "rb") as a, open(os.path.join(SANDBOX, "judge_protocol.py"), "rb") as b:
            self.assertEqual(a.read(), b.read())

    def test_exportable_functions(self):
        names = dict(builtins.__dict__)
        self.assertTrue(P.exportable(lambda: 1, names))
        self.assertTrue(P.exportable([].append, names))
        self.assertTrue(P.exportable(len, names))
        self.assertTrue(P.exportable(str.upper, names))
        self.assertTrue(P.exportable(int, names))
        import functools
        self.assertTrue(P.exportable(functools.partial(max, 1), names))
        for refused in (eval, exec, open, getattr, setattr, print, __import__, object, type, object(), 3,
                        functools.partial(eval, "1"), object.__setattr__):
            self.assertFalse(P.exportable(refused, names), refused)

    def test_the_exception_chain_stops_at_the_nearest_native_class(self):
        class A(KeyError):
            pass

        class Mixin:
            pass

        class B(Mixin, A):
            pass
        numbers = {}
        chain, native = P.exception_chain(B, dict(builtins.__dict__), lambda c: numbers.setdefault(c, len(numbers)))
        self.assertEqual(chain, [[0, "B"], [1, "A"]])
        self.assertEqual(native, "KeyError")
        self.assertEqual(P.exception_chain(ValueError, dict(builtins.__dict__), id), ([], "ValueError"))

    def test_mirror_classes_are_built_once_and_refuse_malformed_chains(self):
        link = P.JudgeLink(None, dict(builtins.__dict__))
        cls = link.exception_class([[[3, "B"], [2, "A"]], "ValueError"])
        self.assertEqual(cls.__name__, "B")
        self.assertTrue(issubclass(cls, link.mirrors[2]) and issubclass(cls, ValueError))
        self.assertIs(link.exception_class([[[3, "B"]], "ValueError"]), cls)
        self.assertIs(link.exception_class([[], "LearnerGone"]), Exception)
        for bad in ([[[1, "not a name"]], "ValueError"], [[["x", "A"]], "ValueError"], [[], 3], "x"):
            with self.assertRaises(P.WireError, msg=bad):
                link.exception_class(bad)

    def test_a_live_scope_refetches_only_after_learner_code_ran(self):
        calls = []

        class FakeLink:
            epoch = 0

            def call(self, op, name, values):
                calls.append(name)
                if name == "gone":
                    raise NameError(name)
                return f"{name}@{self.epoch}"
        link = FakeLink()
        scope = P.LiveScope(link, {"__builtins__": {"len": len}}, [("x", "x@0")])
        self.assertEqual(scope["x"], "x@0")
        self.assertEqual(calls, [])
        link.epoch = 1
        self.assertEqual(scope["x"], "x@1")
        self.assertEqual(scope["x"], "x@1")
        self.assertEqual(scope["new"], "new@1")
        with self.assertRaises(KeyError):
            scope["len"]  # natif : jamais demandé à l'apprenant
        with self.assertRaises(KeyError):
            scope["gone"]
        with self.assertRaises(KeyError):
            scope["gone"]  # absence gardée pour cette époque
        self.assertEqual(calls, ["x", "new", "gone"])
        scope["x"] = "mine"
        link.epoch = 2
        self.assertEqual(scope["x"], "mine")


if __name__ == "__main__":
    unittest.main()
