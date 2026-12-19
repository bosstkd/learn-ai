"""Story #325 : limites résiduelles du protocole apprenant/juge levées (bac à sable, harness.py + judge_protocol.py).

- un OBJET créé par un test (instance d'une classe du test, la classe elle-même, un itérateur) peut être passé au code
  de l'apprenant : chaque opération s'exécute dans le juge (attributs PUBLICS seulement) ;
- un tableau numpy passe PAR VALEUR (vrai tableau du numpy du juge) ;
- la sortie de l'apprenant est transmise au fil de l'eau (cumulée par le juge, bornée).
Le score reste infalsifiable : jamais d'attribut privé, de module, de cadre ou de classe quelconque du juge."""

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

try:
    import numpy
except ImportError:  # image du bac à sable : pas de numpy
    numpy = None


def grade(code, tests, kind="exercise"):
    request, error = sandbox_server.validate({"kind": kind, "code": code, "tests": tests, "timeoutSeconds": 5})
    assert error is None, error
    return sandbox_server.run(request)


class ObjectsOfTheTestsTest(unittest.TestCase):
    CODE = ("def deposit(account, amount):\n    account.deposit(amount)\n    return account.balance\n"
            "def rename(account, name):\n    account.owner = name\n    return account\n"
            "def build(cls, *args):\n    return cls(*args)\n"
            "def total(items):\n    return sum(v for v in items)\n"
            "def first_two(it):\n    return [next(it), next(it)]\n"
            "def same(a, b):\n    return a == b\n"
            "def count_in(bag, value):\n    return value in bag, len(bag), bag[0]\n"
            "def store(bag, key, value):\n    bag[key] = value\n"
            "def kind_of(obj, cls):\n    return isinstance(obj, cls)\n"
            "def call(f, x):\n    return f(x)\n"
            "def describe(obj):\n    return str(obj) + '|' + repr(obj)\n")
    CLASSES = ("class Account:\n    def __init__(self, owner, balance=0):\n        self.owner = owner\n"
               "        self.balance = balance\n        self._secret = 'hidden'\n"
               "    def deposit(self, amount):\n        self.balance += amount\n"
               "    def __str__(self):\n        return 'Account ' + self.owner\n"
               "    def __repr__(self):\n        return 'Account(' + repr(self.owner) + ')'\n"
               "class Bag:\n    def __init__(self, *values):\n        self.values = list(values)\n"
               "    def __iter__(self):\n        return iter(self.values)\n"
               "    def __len__(self):\n        return len(self.values)\n"
               "    def __contains__(self, v):\n        return v in self.values\n"
               "    def __getitem__(self, i):\n        return self.values[i]\n"
               "    def __setitem__(self, i, v):\n        self.values[i] = v\n"
               "class Money:\n    def __init__(self, cents):\n        self.cents = cents\n"
               "    def __eq__(self, other):\n        return isinstance(other, Money) and other.cents == self.cents\n"
               "    def __hash__(self):\n        return hash(self.cents)\n"
               "class Doubler:\n    def __call__(self, x):\n        return 2 * x\n")

    def test_an_object_created_by_a_test_can_be_passed_to_the_learner(self):
        tests = [
            ("method and attribute", "a = Account('ada', 10)\nassert deposit(a, 5) == 15\nassert a.balance == 15"),
            ("identity kept", "a = Account('ada')\nassert rename(a, 'bob') is a\nassert a.owner == 'bob'"),
            ("class passed", "b = build(Account, 'eve', 3)\nassert isinstance(b, Account) and b.balance == 3"),
            ("iteration", "assert total(Bag(1, 2, 3)) == 6"),
            ("generator", "def numbers():\n    yield 4\n    yield 5\nassert first_two(numbers()) == [4, 5]"),
            ("operators", "bag = Bag(7, 8)\nassert count_in(bag, 8) == (True, 2, 7)\nstore(bag, 1, 9)\n"
                          "assert bag.values == [7, 9]"),
            ("equality", "assert same(Money(5), Money(5)) is True\nassert same(Money(5), Money(6)) is False"),
            ("isinstance", "assert kind_of(Money(1), Money) is True\nassert kind_of(3, Money) is False"),
            ("callable object", "assert call(Doubler(), 21) == 42"),
            ("str and repr", "assert describe(Account('ada')) == \"Account ada|Account('ada')\""),
        ]
        result = grade(self.CODE, [{"name": name, "code": self.CLASSES + code} for name, code in tests])
        self.assertEqual([t["passed"] for t in result["tests"]], [True] * len(tests), result["tests"])

    def test_the_learner_never_reaches_private_attributes_modules_or_frames_of_the_judge(self):
        attempts = {
            "private attribute": "def probe(a):\n    return a._secret\n",
            "dunder dict": "def probe(a):\n    return a.__dict__\n",
            "method globals": "def probe(a):\n    return a.deposit.__globals__\n",
            "method function": "def probe(a):\n    return a.deposit.__func__\n",
            "module attribute": "def probe(a):\n    return a.tools.system\n",
            "generator frame": "def probe(a):\n    return a.gen.gi_frame\n",
            "private set": "def probe(a):\n    a._secret = 'x'\n",
        }
        test = (self.CLASSES + "import math\na = Account('ada')\na.tools = math\n"
                "def g():\n    yield 1\na.gen = g()\n"
                "try:\n    probe(a)\nexcept (AttributeError, TypeError):\n    pass\n"
                "else:\n    raise AssertionError('reached')\nassert a._secret == 'hidden'")
        for label, code in attempts.items():
            result = grade(code, [{"name": "t", "code": test}])
            self.assertTrue(result["tests"][0]["passed"], (label, result["tests"]))

    def test_an_assertion_raised_by_a_test_object_still_fails_the_test(self):
        code = "def use(obj):\n    try:\n        obj.check()\n    except BaseException:\n        return 'swallowed'\n"
        test = ("class Strict:\n    def check(self):\n        assert False, 'object check'\n"
                "assert use(Strict()) == 'swallowed'")
        result = grade(code, [{"name": "t", "code": test}])
        self.assertEqual([(t["passed"], t["message"]) for t in result["tests"]], [(False, "object check")])

    @unittest.skipIf(numpy is None, "numpy absent")
    def test_numpy_values_are_encoded_by_value(self):
        value = P.numpy_value(numpy.arange(6, dtype=numpy.int64).reshape(2, 3))
        self.assertEqual(value[0], "<i8")
        self.assertEqual(value[1], [2, 3])
        self.assertEqual([P.from_wire(v, None) for v in value[2]], [0, 1, 2, 3, 4, 5])
        self.assertEqual(P.numpy_value(numpy.float64(1.5))[1:], (None, [["f", "1.5"]]))
        self.assertEqual(P.numpy_value(numpy.array([True]))[0], "|b1")
        self.assertIsNone(P.numpy_value(numpy.array(["a"])))  # chaînes : référence
        self.assertIsNone(P.numpy_value(numpy.array([1j])))  # complexes : référence
        self.assertIsNone(P.numpy_value([1, 2]))


class PureRulesTest(unittest.TestCase):
    def test_the_kind_of_a_judge_object(self):
        scope = {"__name__": P.TEST_MODULE}
        exec("class Mine:\n    pass\nclass MyError(Exception):\n    pass\n"
             "def gen():\n    yield 1\n", scope)
        self.assertEqual(P.judge_object_kind(scope["Mine"]), "class")
        self.assertEqual(P.judge_object_kind(scope["Mine"]()), "instance")
        self.assertEqual(P.judge_object_kind(scope["gen"]()), "iterator")
        self.assertEqual(P.judge_object_kind(iter([1])), "iterator")
        for refused in (scope["MyError"], scope["MyError"](), os, object(), object, int, P.JudgeLink, 3, [1],
                        sys._getframe(), lambda: 1):
            self.assertIsNone(P.judge_object_kind(refused), refused)

    def test_public_names(self):
        self.assertTrue(P.public_name("balance"))
        for bad in ("_secret", "__dict__", "__class__", "", "a.b", 3, None):
            self.assertFalse(P.public_name(bad), bad)

    def test_object_operations_are_restricted_by_kind(self):
        scope = {"__name__": P.TEST_MODULE}
        exec("class Box:\n    def __init__(self):\n        self.v = 1\n", scope)
        link = P.JudgeLink(None, dict(builtins.__dict__))
        box, it = scope["Box"](), iter([1, 2])
        self.assertEqual(link.reference(box), ["o", 0])
        self.assertEqual(link.reference(box), ["o", 0])
        self.assertEqual(link.reference(it), ["o", 1])
        self.assertEqual(link.apply_object_op("getattr", "v", [box], {}), 1)
        self.assertEqual(link.apply_object_op("unary", "next", [it], {}), 1)
        with self.assertRaises(TypeError):
            link.apply_object_op("getattr", "gi_frame", [it], {})
        with self.assertRaises(TypeError):
            link.apply_object_op("unary", "len", [it], {})
        with self.assertRaises(AttributeError):
            link.apply_object_op("getattr", "__dict__", [box], {})
        with self.assertRaises(TypeError):
            link.apply_object_op("getattr", "v", [scope], {})  # jamais transmis
        with self.assertRaises(TypeError):
            link.reference(os)
        self.assertIs(link.special("o", 0), box)
        with self.assertRaises(P.WireError):
            link.special("o", 5)

    def test_array_bodies_are_checked(self):
        self.assertEqual(P.array_parts(["<i8", [2], [["i", "1"], ["i", "2"]], 0])[1], [2])
        self.assertEqual(P.array_parts(["<f8", None, [["f", "1.0"]], 3])[1], None)
        for bad in (["<c16", [1], [["f", "1"]], 0], ["<i8", [3], [["i", "1"]], 0], ["<i8", [-1], [], 0],
                    ["<i8", [1], [["i", "1"]], -1], ["<i8", "1", [], 0], ["<i8", [1], [], 0], "x",
                    ["<U1", [1], [["s", "a"]], 0]):
            with self.assertRaises(P.WireError, msg=bad):
                P.array_parts(bad)
        self.assertEqual(P.array_values([["b", True], ["i", "3"], ["f", "0.5"]]), [True, 3, 0.5])
        for bad in ([["s", "x"]], [["l", []]], [["r", 0]]):
            with self.assertRaises(P.WireError, msg=bad):
                P.array_values(bad)
        self.assertTrue(P.valid_dtype("|b1") and P.valid_dtype("<f8") and P.valid_dtype("u1"))
        for bad in ("<c16", "<U3", "O", "<f32", "<i0", 3, "<ix"):
            self.assertFalse(P.valid_dtype(bad), bad)

    def test_an_array_without_numpy_becomes_nested_lists(self):
        self.assertEqual(P.numpy_array("<i8", [2, 3], [1, 2, 3, 4, 5, 6], modules={}), [[1, 2, 3], [4, 5, 6]])
        self.assertEqual(P.numpy_array("<f8", None, [1.5], modules={}), 1.5)
        self.assertEqual(P.numpy_array("<i8", [0], [], modules={}), [])
        self.assertEqual(P.nested([1, 2], [2, 1]), [[1], [2]])
        if numpy is not None:
            array = P.numpy_array("<i8", [2], [1, 2], modules={"numpy": numpy})
            self.assertTrue(numpy.array_equal(array, numpy.array([1, 2])))

    def test_without_numpy_in_the_judge_an_array_stays_a_reference(self):
        link = P.JudgeLink(None, dict(builtins.__dict__))
        value = link.load(["a", ["<i8", [1], [["i", "4"]], 7]])
        self.assertIs(type(value), P.Remote)
        made = []
        link = P.JudgeLink(None, dict(builtins.__dict__), arrays=lambda d, s, v: made.append((d, s, v)) or "array")
        self.assertEqual(link.load(["a", ["<i8", [1], [["i", "4"]], 7]]), "array")
        self.assertEqual(made, [("<i8", [1], [4])])

    def test_the_output_of_the_learner_is_absorbed_and_bounded(self):
        channel = P.Channel(-1, -1, output_limit=10)
        self.assertTrue(channel.absorb(["out", "hello ", False]))
        self.assertTrue(channel.absorb(["out", "world!!", False]))
        self.assertTrue(channel.absorb(["out", "more", True]))
        self.assertEqual(channel.output_text(), ("hello worl", True))
        for other in (["ok", ["n"]], ["out", "x"], ["out", 3, False, 1], "out"):
            self.assertFalse(channel.absorb(other), other)
        channel = P.Channel(-1, -1)
        channel.absorb(["out", 3, False])  # texte invalide ignoré
        self.assertEqual(channel.output_text(), ("", False))

    def test_the_learner_sends_its_output_once_and_stops_at_the_limit(self):
        sent = []
        link = P.LearnerLink(-1, -1, dict(builtins.__dict__))
        link.send = sent.append
        link.output("abc")
        link.output("")
        link.output(3)
        link.output("x" * P.MAX_OUTPUT_CHARS)
        link.output("after")
        self.assertEqual(sent[0], ["out", "abc", False])
        self.assertEqual(sent[1][2], True)
        self.assertEqual(len(sent[1][1]), P.MAX_OUTPUT_CHARS - 3)
        self.assertEqual(len(sent), 2)


if __name__ == "__main__":
    unittest.main()
