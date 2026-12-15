"""Tests du point d'entrée de l'image learnai-python-runner (story #248) : codes de sortie stables.

Exécutés par devpilot-verify.sh, la CI et la construction de l'image (RUN_TESTS=true) ; le vrai conteneur (limites
Docker) est testé par scripts/python-runner-isolation-tests.sh.
"""
import os
import subprocess
import sys
import unittest

RUN = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "run.py")


def run(code, timeout=20):
    return subprocess.run([sys.executable, "-I", "-B", RUN, code], capture_output=True, text=True, timeout=timeout)


class EntryPointTest(unittest.TestCase):
    def test_ok_prints_and_exits_0(self):
        result = run("print('ok')")
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stdout, "ok\n")
        self.assertEqual(result.stderr, "")

    def test_a_syntax_error_exits_3_without_internal_frames(self):
        result = run("print('ok'")
        self.assertEqual(result.returncode, 3)
        self.assertIn("SyntaxError", result.stderr)
        self.assertNotIn("run.py", result.stderr)

    def test_an_indentation_error_is_a_syntax_error(self):
        self.assertEqual(run("if True:\nprint(1)").returncode, 3)

    def test_an_uncaught_exception_exits_1_with_the_learner_traceback_only(self):
        result = run("print('before')\n1 / 0")
        self.assertEqual(result.returncode, 1)
        self.assertEqual(result.stdout, "before\n")
        self.assertIn("ZeroDivisionError", result.stderr)
        self.assertIn('File "<learner>", line 2', result.stderr)
        self.assertNotIn("run.py", result.stderr)

    def test_a_memory_error_exits_4(self):
        self.assertEqual(run("raise MemoryError()").returncode, 4)

    def test_sys_exit_keeps_its_status(self):
        self.assertEqual(run("import sys\nsys.exit()").returncode, 0)
        self.assertEqual(run("import sys\nsys.exit(2)").returncode, 2)
        self.assertEqual(run("import sys\nsys.exit('bye')").returncode, 1)

    def test_the_code_runs_as_a_main_module(self):
        self.assertEqual(run("print(__name__)").stdout, "__main__\n")

    def test_an_empty_program_is_ok(self):
        self.assertEqual(run("").returncode, 0)


class ImageFilesTest(unittest.TestCase):
    ROOT = os.path.dirname(RUN)

    def read(self, name):
        with open(os.path.join(self.ROOT, name), encoding="utf-8") as handle:
            return handle.read()

    def test_requirements_pin_exact_versions_of_numpy_pandas_and_scikit_learn(self):
        lines = [l.strip() for l in self.read("requirements.txt").splitlines() if l.strip() and not l.startswith("#")]
        names = {line.split("==")[0] for line in lines}
        self.assertTrue({"numpy", "pandas", "scikit-learn"} <= names)
        for line in lines:
            self.assertRegex(line, r"^[A-Za-z0-9_.-]+==[0-9][0-9A-Za-z.]*$", line)

    def test_the_image_is_versioned_non_root_and_based_on_python_3_12_slim(self):
        dockerfile = self.read("Dockerfile")
        self.assertRegex(self.read("VERSION").strip(), r"^\d+\.\d+\.\d+$")
        self.assertIn("FROM python:3.12-slim", dockerfile)
        self.assertIn("USER 65534:65534", dockerfile)
        self.assertIn("--no-deps", dockerfile)
        self.assertIn("pip check", dockerfile)


if __name__ == "__main__":
    unittest.main()
