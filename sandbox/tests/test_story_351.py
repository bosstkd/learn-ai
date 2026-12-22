"""Story #351 : dates avec fuseau et colonnes nullables dans le protocole commun (copie du bac à sable).

Le bac à sable de repli ne fournit AUCUNE bibliothèque tierce (`harness.ALLOWED_MODULES`) : une forme "p" de dates
avec fuseau ou de colonnes nullables reçue par son juge y reste une RÉFÉRENCE ; le contrôle strict de la forme est
le même que dans le moteur Docker (copie identique de judge_protocol.py)."""

import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SANDBOX = os.path.dirname(HERE)
sys.path.insert(0, SANDBOX)

import harness  # noqa: E402

P = harness.protocol


class ZonedDatesAndNullableColumnsInTheSandboxTest(unittest.TestCase):
    def test_the_judge_of_the_sandbox_keeps_a_reference(self):
        link = P.JudgeLink(None, {})
        body = ["frame", [["s", "at"], [["i", "0"], ["i", "60"]], "<M8[s]", "Europe/Paris"],
                [[["s", "n"], "Int64", [["i", "1"], ["n"]]]], 5]
        self.assertIs(type(link.special("p", body)), P.Remote)
        with self.assertRaises(P.WireError):
            link.special("p", ["series", None, [[["s", "n"], "UInt8", [["i", "256"]]]], 5])
        with self.assertRaises(P.WireError):
            link.special("p", ["series", None, [[["s", "d"], "<M8[s]", [["i", "1"]], "../x"]], 5])

    def test_without_pandas_the_values_are_plain(self):
        parts = P.frame_parts(["series", None, [[["s", "ok"], "boolean", [["b", True], ["n"]]]], 0])
        self.assertEqual(P.pandas_object(*parts[:3], modules={}), [True, None])


if __name__ == "__main__":
    unittest.main()
