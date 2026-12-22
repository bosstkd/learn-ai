"""Story #339 : tables de dates et de catégories dans le protocole commun (copie du bac à sable).

Le bac à sable de repli ne fournit AUCUNE bibliothèque tierce (ni numpy ni pandas : `harness.ALLOWED_MODULES`) :
le code de l'apprenant ne peut pas y créer de table pandas ; une forme "p" (dates, catégories) reçue par son juge y
reste une RÉFÉRENCE, et le contrôle strict de la forme est le même que dans le moteur Docker (copie identique)."""

import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SANDBOX = os.path.dirname(HERE)
sys.path.insert(0, SANDBOX)

import harness  # noqa: E402

P = harness.protocol


class DatesAndCategoriesInTheSandboxTest(unittest.TestCase):
    def test_no_third_party_library_is_available_to_the_learner(self):
        self.assertFalse({"numpy", "pandas", "sklearn", "scipy"} & set(harness.ALLOWED_MODULES))

    def test_the_judge_of_the_sandbox_keeps_a_reference_for_dates_and_categories(self):
        link = P.JudgeLink(None, {})
        body = ["frame", [["s", "day"], [["i", "0"]], "<M8[D]"],
                [[["s", "c"], "category", [["i", "0"]], [[["s", "a"]], False]]], 5]
        self.assertIs(type(link.special("p", body)), P.Remote)
        with self.assertRaises(P.WireError):
            link.special("p", ["series", None, [[["s", "c"], "category", [["i", "4"]], [[["s", "a"]], False]]], 5])


if __name__ == "__main__":
    unittest.main()
