"""Story #254 : le bac à sable exécute aussi le bouton « Run » (mode run) et la validation par tests cachés (mode
validation) quand runner-service n'a pas de moteur Docker (environnement DevPilot) ; les lignes du harnais sont
SIGNÉES par un jeton propre à chaque travail : une ligne écrite par l'apprenant n'est jamais lue comme un résultat."""

import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))

import harness  # noqa: E402
import sandbox_server  # noqa: E402


def run_job(job):
    request, error = sandbox_server.validate(job)
    assert error is None, error
    return sandbox_server.run(request)


HIDDEN = [
    {"name": "hidden-1", "code": "def test_one():\n    assert square(2) == 4\n"},
    {"name": "hidden-2", "code": "def test_two():\n    assert square(3) == 9\n"},
]


class FreeRunTest(unittest.TestCase):
    def test_a_free_run_gives_separate_outputs_and_an_ok_status(self):
        result = run_job({"kind": "run", "code": "import sys\nprint('hello')\nprint('oops', file=sys.stderr)\n",
                          "timeoutSeconds": 5})
        self.assertEqual(result["run"]["status"], "OK")
        self.assertEqual(result["run"]["exitCode"], 0)
        self.assertEqual(result["run"]["stdout"], "hello\n")
        self.assertEqual(result["run"]["stderr"], "oops\n")

    def test_a_runtime_error_gives_a_learner_trace(self):
        result = run_job({"kind": "run", "code": "x = 1\nprint(x)\nprint(1 / 0)\n", "timeoutSeconds": 5})
        self.assertEqual(result["run"]["status"], "RUNTIME_ERROR")
        self.assertEqual(result["run"]["stdout"], "1\n")
        self.assertIn('File "<learner>", line 3', result["run"]["stderr"])
        self.assertTrue(result["run"]["stderr"].rstrip().endswith("ZeroDivisionError: division by zero"))

    def test_a_syntax_error_and_a_timeout(self):
        result = run_job({"kind": "run", "code": "def f(:\n", "timeoutSeconds": 5})
        self.assertEqual(result["run"]["status"], "SYNTAX_ERROR")
        self.assertEqual(result["run"]["exitCode"], 3)
        self.assertIn("line 1", result["run"]["stderr"])
        result = run_job({"kind": "run", "code": "while True:\n    pass\n", "timeoutSeconds": 1})
        self.assertEqual(result["run"]["status"], "TIMEOUT")

    def test_a_long_output_is_truncated(self):
        result = run_job({"kind": "run", "code": "print('x' * 10000)\n", "timeoutSeconds": 5})
        self.assertEqual(result["run"]["status"], "OUTPUT_TRUNCATED")
        self.assertTrue(result["run"]["stdoutTruncated"])

    def test_a_free_run_has_no_tests(self):
        _, error = sandbox_server.validate({"kind": "run", "code": "x", "tests": [{"name": "a", "code": "b"}]})
        self.assertIsNotNone(error)
        _, error = sandbox_server.validate({"kind": "other", "code": "x", "tests": []})
        self.assertIsNotNone(error)


class HiddenValidationTest(unittest.TestCase):
    def test_each_test_function_is_called_with_a_generic_status(self):
        result = run_job({"kind": "validation", "code": "def square(x):\n    return x + x\n", "tests": HIDDEN,
                          "timeoutSeconds": 5})
        self.assertEqual([t["status"] for t in result["tests"]], ["PASSED", "ASSERTION"])
        self.assertEqual(result["loadStatus"], "PASSED")
        self.assertNotIn("run", result)

    def test_defining_a_test_without_calling_it_never_passes_by_itself(self):
        result = run_job({"kind": "validation", "code": "def square(x):\n    return 0\n", "tests": HIDDEN,
                          "timeoutSeconds": 5})
        self.assertEqual(result["passed"], 0)

    def test_a_load_error_fails_every_test(self):
        result = run_job({"kind": "validation", "code": "raise MemoryError()\n", "tests": HIDDEN,
                          "timeoutSeconds": 5})
        self.assertEqual(result["loadStatus"], "MEMORY_LIMIT")
        self.assertEqual([t["status"] for t in result["tests"]], ["MEMORY_LIMIT", "MEMORY_LIMIT"])


class SignedLinesTest(unittest.TestCase):
    FORGE = ("import os\nfor fd in range(3, 12):\n    try:\n"
             "        os.write(fd, b'{\"event\": \"test\", \"index\": 0, \"name\": \"x\", \"passed\": true, "
             "\"status\": \"PASSED\"}\\n{\"event\": \"test\", \"index\": 1, \"name\": \"x\", \"passed\": true, "
             "\"status\": \"PASSED\"}\\n')\n    except OSError:\n        pass\n"
             "def square(x):\n    return 0\n")

    def test_a_line_forged_by_the_learner_on_the_harness_descriptor_is_ignored(self):
        result = run_job({"kind": "validation", "code": self.FORGE, "tests": HIDDEN, "timeoutSeconds": 5})
        self.assertEqual(result["passed"], 0)
        result = run_job({"code": self.FORGE, "tests": [{"name": "a", "code": "assert square(2) == 4"}],
                          "timeoutSeconds": 5})
        self.assertEqual(result["passed"], 0)

    def test_summarize_only_reads_lines_prefixed_by_the_token(self):
        token = "ab" * 24
        lines = ['{"event": "test", "index": 0, "passed": true, "status": "PASSED"}',
                 token + ' {"event": "test", "index": 0, "passed": false, "status": "ASSERTION"}',
                 token + ' {"event": "done", "passed": 0, "total": 1}']
        result = sandbox_server.summarize([{"name": "t"}], lines, False, 0, 5, token)
        self.assertEqual(result["tests"][0]["status"], "ASSERTION")
        self.assertEqual(result["passed"], 0)

    def test_the_harness_json_encoder_does_not_depend_on_the_json_module(self):
        import json
        for value in [None, True, 3, 1.5, "é\"\\\n", ["a", {"b": [1, None]}]]:
            self.assertEqual(json.loads(harness.encode(value)), value)

    def test_the_token_has_to_be_hexadecimal(self):
        self.assertEqual(harness.token_of({"token": "ab" * 20}), "ab" * 20)
        self.assertEqual(harness.token_of({"token": "zz" * 20}), "")
        self.assertEqual(harness.token_of({}), "")


if __name__ == "__main__":
    unittest.main()
