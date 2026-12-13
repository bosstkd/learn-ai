"""Exercices livrés (backend/src/main/resources/exercises/*.json, story #61) exécutés dans le VRAI bac à sable :
la solution de référence réussit tous les tests, le code de départ n'en réussit pas tous (sinon l'exercice ne prouve
rien). Sauté dans l'image du bac à sable (contexte sandbox/ : les exercices du backend n'y sont pas)."""

import glob
import json
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
EXERCISES = os.path.join(HERE, "..", "..", "backend", "src", "main", "resources", "exercises")

import sandbox_server  # noqa: E402


@unittest.skipUnless(os.path.isdir(EXERCISES), "exercices du backend absents (image du bac à sable)")
class ShippedExercisesTest(unittest.TestCase):

    def files(self):
        files = sorted(glob.glob(os.path.join(EXERCISES, "*.json")))
        self.assertGreaterEqual(len(files), 1)
        return files

    def grade(self, exercise, code):
        request, error = sandbox_server.validate({"code": code, "tests": exercise["tests"], "timeoutSeconds": 10})
        self.assertIsNone(error)
        return sandbox_server.run(request)

    def test_the_reference_solution_passes_every_test(self):
        for path in self.files():
            with open(path, encoding="utf-8") as source:
                exercise = json.load(source)
            with self.subTest(exercise=os.path.basename(path)):
                result = self.grade(exercise, exercise["solution"])
                self.assertEqual(result["status"], "ok", result)
                self.assertEqual(result["passed"], result["total"], result["tests"])

    def test_the_starter_code_does_not_pass_every_test(self):
        for path in self.files():
            with open(path, encoding="utf-8") as source:
                exercise = json.load(source)
            with self.subTest(exercise=os.path.basename(path)):
                result = self.grade(exercise, exercise["starterCode"])
                self.assertLess(result["passed"], result["total"])


if __name__ == "__main__":
    unittest.main()
