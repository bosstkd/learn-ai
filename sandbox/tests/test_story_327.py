"""Story #327 : tables pandas dans le protocole commun (bac à sable, harness.py + judge_protocol.py).

Le bac à sable ne fournit pas pandas au juge : une table de l'apprenant y reste une RÉFÉRENCE (comportement
d'avant) ; un objet qui se fait passer pour une table sans en avoir la forme reste lui aussi une référence et le
score n'en dépend pas. Le contrôle strict d'une table transmise (`frame_parts`) est le même dans les deux copies."""

import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SANDBOX = os.path.dirname(HERE)
sys.path.insert(0, SANDBOX)

import harness  # noqa: E402
import sandbox_server  # noqa: E402

P = harness.protocol


def grade(code, tests):
    request, error = sandbox_server.validate({"kind": "exercise", "code": code, "tests": tests, "timeoutSeconds": 5})
    assert error is None, error
    return sandbox_server.run(request)


class TablesInTheSandboxTest(unittest.TestCase):
    def test_an_object_pretending_to_be_a_frame_stays_a_reference(self):
        code = ("class DataFrame:\n    __module__ = 'pandas.core.frame'\n    index = None\n"
                "    def total(self):\n        return 6\n"
                "def table():\n    return DataFrame()\n")
        result = grade(code, [
            {"name": "total", "code": "def test_total():\n    assert table().total() == 6\n"},
            {"name": "not_a_list", "code": "def test_not_a_list():\n    assert table() != [1, 2, 3]\n"},
        ])
        self.assertEqual([t["passed"] for t in result["tests"]], [True, True], result)

    def test_the_judge_of_the_sandbox_keeps_a_reference_for_a_table(self):
        link = P.JudgeLink(None, {})
        self.assertIs(type(link.special("p", ["series", None, [[["n"], "<i8", [["i", "1"]]]], 2])), P.Remote)
        with self.assertRaises(P.WireError):
            link.special("p", ["series", None, [[["n"], "<i8", [["s", "1"]]]], 2])


if __name__ == "__main__":
    unittest.main()
