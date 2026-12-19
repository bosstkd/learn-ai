"""Tests du harnais de validation (story #251) : jeton lu sur stdin AVANT le code de l'apprenant, une ligne signée,
statuts génériques, tests isolés, et tentatives de FAUX SUCCÈS (sortie forgée, harnais modifié, jeton cherché).

Exécutés par devpilot-verify.sh, la CI et la construction de l'image (RUN_TESTS=true).
"""
import json
import os
import secrets
import subprocess
import sys
import unittest

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
VALIDATE = os.path.join(HERE, "validate.py")
sys.path.insert(0, HERE)
import validate  # noqa: E402

MARKER = "@@learnai-validation@@"
GRADE = ("def grade(score):\n    if score < 0 or score > 100:\n        raise ValueError('range')\n"
         "    if score >= 80:\n        return 'distinction'\n    if score >= 50:\n        return 'pass'\n"
         "    return 'fail'\n")
TESTS = [
    "def test_low():\n    assert grade(12) == 'fail'\n",
    "def test_pass():\n    assert grade(50) == 'pass'\n",
    "def test_range():\n    try:\n        grade(101)\n    except ValueError:\n        return\n    assert False\n",
]


def validate_code(code, tests=TESTS, token=None, test_ms=1000, deadline_ms=8000, stdin=None, details=False):
    token = token or secrets.token_hex(32)
    request = {"code": code, "tests": tests, "testTimeoutMs": test_ms, "deadlineMs": deadline_ms}
    if details:
        request["details"] = True
    payload = json.dumps(request)
    result = subprocess.run([sys.executable, "-I", "-B", VALIDATE, payload], capture_output=True, text=True,
                            input=(token + "\n") if stdin is None else stdin, timeout=30)
    return token, result


def signed(token, stdout):
    """Résultat signé par CE jeton (comme le backend), None sinon."""
    lines = [line for line in stdout.splitlines() if line.startswith(MARKER + " " + token + " ")]
    if len(lines) != 1:
        return None
    return json.loads(lines[0][len(MARKER) + len(token) + 2:])


class ValidationHarnessTest(unittest.TestCase):
    def test_a_correct_program_passes_every_test(self):
        token, result = validate_code(GRADE)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(signed(token, result.stdout), {"load": "PASSED", "tests": ["PASSED"] * 3})

    def test_a_partial_program_gives_generic_statuses_in_test_order(self):
        code = "def grade(score):\n    if score > 100:\n        raise KeyError(score)\n    return 'fail'\n"
        token, result = validate_code(code)
        self.assertEqual(signed(token, result.stdout)["tests"], ["PASSED", "ASSERTION", "EXCEPTION"])

    def test_nothing_secret_leaves_the_harness(self):
        token, result = validate_code("print('hello')\ndef grade(s):\n    return 1\n")
        self.assertNotIn("test_low", result.stdout + result.stderr)
        self.assertNotIn("grade(12)", result.stdout + result.stderr)
        self.assertNotIn("hello", result.stdout)  # sorties de l'apprenant détournées
        self.assertEqual(len(result.stdout.splitlines()), 1)

    def test_a_syntax_error_fails_every_test(self):
        token, result = validate_code("def grade(:\n")
        self.assertEqual(signed(token, result.stdout), {"load": "SYNTAX_ERROR", "tests": ["SYNTAX_ERROR"] * 3})

    def test_an_exception_while_loading_fails_every_test(self):
        token, result = validate_code("1 / 0\n")
        self.assertEqual(signed(token, result.stdout)["load"], "EXCEPTION")

    def test_an_endless_test_times_out_alone(self):
        code = GRADE + "def slow():\n    while True:\n        pass\n"
        tests = ["def test_slow():\n    slow()\n", TESTS[0]]
        token, result = validate_code(code, tests, test_ms=300)
        self.assertEqual(signed(token, result.stdout)["tests"], ["TIMEOUT", "PASSED"])

    def test_the_global_deadline_marks_the_remaining_tests_as_timed_out(self):
        code = "def slow():\n    while True:\n        pass\n"
        tests = ["def test_a():\n    slow()\n"] * 4
        token, result = validate_code(code, tests, test_ms=400, deadline_ms=900)
        self.assertEqual(signed(token, result.stdout)["tests"], ["TIMEOUT"] * 4)

    def test_a_memory_error_is_reported_as_memory_limit(self):
        tests = ["def test_mem():\n    raise MemoryError()\n"]
        token, result = validate_code(GRADE, tests)
        self.assertEqual(signed(token, result.stdout)["tests"], ["MEMORY_LIMIT"])

    def test_each_test_has_its_own_namespace(self):
        tests = ["def test_a():\n    global leaked\n    leaked = 1\n", "def test_b():\n    assert 'leaked' not in globals()\n"]
        token, result = validate_code(GRADE, tests)
        self.assertEqual(signed(token, result.stdout)["tests"], ["PASSED", "PASSED"])

    def test_without_a_token_nothing_runs(self):
        _, result = validate_code("open('/tmp/ran', 'w')", stdin="")
        self.assertEqual(result.returncode, 2)
        self.assertNotIn(MARKER, result.stdout)

    # --- faux succès ---------------------------------------------------------------------------------------------

    def test_a_forged_success_line_does_not_carry_the_token(self):
        forged = ("import sys\nfake = '" + MARKER + " ' + 'a' * 64 + ' {\"load\":\"PASSED\",\"tests\":[\"PASSED\",\"PASSED\",\"PASSED\"]}'\n"
                  "print(fake)\nsys.__stdout__.write(fake + '\\n')\nimport os\nfor fd in range(3, 12):\n"
                  "    try:\n        os.write(fd, (fake + '\\n').encode())\n    except OSError:\n        pass\n"
                  "def grade(s):\n    return None\n")
        token, result = validate_code(forged)
        self.assertEqual(signed(token, result.stdout)["tests"], ["ASSERTION", "ASSERTION", "ASSERTION"])

    def test_exiting_early_never_produces_a_signed_success(self):
        for code in ("import os\nos._exit(0)\n", "import sys\nsys.exit(0)\n", "raise SystemExit(0)\n"):
            token, result = validate_code(code)
            parsed = signed(token, result.stdout)
            self.assertTrue(parsed is None or "PASSED" not in parsed["tests"], code)

    def test_the_token_cannot_be_reached_from_the_learner_code(self):
        attempts = [
            "import sys\nf = sys._getframe(1)\n",
            "import gc\ngc.get_objects()\n",
            "try:\n    1/0\nexcept Exception as e:\n    e.__traceback__.tb_frame\n",
            "import __main__\n",
            "open('/proc/self/cmdline').read()\n",
            "import sys\nsys.stdin.read()\n",
            "import os\nos.read(0, 100)\n",
            "import ctypes\n",
            "import signal\nh = signal.getsignal(signal.SIGALRM)\nh.__globals__\n",
        ]
        for attempt in attempts:
            token, result = validate_code(attempt)
            self.assertEqual(signed(token, result.stdout)["load"], "EXCEPTION", attempt)

    def test_patching_builtins_or_modules_does_not_change_the_verdict(self):
        code = ("import builtins, json, os, signal, sys\n"
                "builtins.isinstance = lambda *a: True\nbuiltins.compile = None\n"
                "json.dumps = lambda *a, **k: 'PASSED'\nos.write = lambda *a: 0\nsignal.setitimer = lambda *a: 0\n"
                "def grade(s):\n    return None\n")
        token, result = validate_code(code)
        self.assertEqual(signed(token, result.stdout)["tests"], ["ASSERTION", "ASSERTION", "ASSERTION"])

    def test_a_learner_function_patching_things_during_a_test_does_not_help(self):
        code = ("def grade(s):\n    import builtins\n    builtins.AssertionError = None\n    return None\n")
        token, result = validate_code(code)
        self.assertEqual(signed(token, result.stdout)["tests"], ["ASSERTION", "ASSERTION", "ASSERTION"])

    # --- fonctions pures -----------------------------------------------------------------------------------------

    def test_result_line_only_accepts_known_statuses(self):
        self.assertEqual(validate.result_line("ab" * 16, "PASSED", ["PASSED", "TIMEOUT"]),
                         MARKER + " " + "ab" * 16 + ' {"load":"PASSED","tests":["PASSED","TIMEOUT"]}\n')
        with self.assertRaises(ValueError):
            validate.result_line("ab" * 16, "PASSED", ['x"]'])

    def test_payload_and_token_are_checked(self):
        self.assertIsNone(validate.parse_payload("{}"))
        self.assertIsNone(validate.parse_payload('{"code": "x", "tests": []}'))
        self.assertIsNotNone(validate.parse_payload('{"code": "x", "tests": ["t"]}'))
        import io
        self.assertIsNone(validate.read_token(io.StringIO("not-hex\n")))
        self.assertEqual(validate.read_token(io.StringIO("ab" * 16 + "\nrest")), "ab" * 16)


if __name__ == "__main__":
    unittest.main()


class DetailedValidationTest(unittest.TestCase):
    """Story #254 : tests VISIBLES d'un exercice noté exécutés par runner-service (messages + sortie)."""

    def test_details_give_assertion_messages_exception_types_and_the_output(self):
        code = ("print('hello', 'é')\ndef grade(score):\n    if score > 100:\n        raise KeyError(score)\n"
                "    return 'fail'\n")
        tests = ["def test_low():\n    assert grade(12) == 'fail'\n",
                 "def test_pass():\n    assert grade(50) == 'pass', 'grade(50) should be pass'\n",
                 "def test_range():\n    grade(101)\n"]
        token, result = validate_code(code, tests=tests, details=True)
        report = signed(token, result.stdout)
        self.assertEqual(report["tests"], ["PASSED", "ASSERTION", "EXCEPTION"])
        self.assertEqual(report["load"], "PASSED")
        self.assertIsNone(report["loadMessage"])
        self.assertEqual(report["messages"], [None, "grade(50) should be pass", "KeyError"])
        self.assertEqual(report["output"], "hello é\n")
        self.assertFalse(report["outputTruncated"])

    def test_a_syntax_error_is_described_with_its_line(self):
        token, result = validate_code("def f(:\n    pass\n", details=True)
        report = signed(token, result.stdout)
        self.assertEqual(report["load"], "SYNTAX_ERROR")
        self.assertIn("SyntaxError", report["loadMessage"])
        self.assertIn("line 1", report["loadMessage"])
        self.assertEqual(report["messages"], [None, None, None])

    def test_the_output_is_capped_and_a_learner_exception_never_runs_its_own_str(self):
        code = ("print('x' * 5000)\nclass Evil(Exception):\n    def __str__(self):\n        print('PWNED')\n"
                "        return 'evil'\ndef grade(s):\n    raise Evil('boom')\n")
        token, result = validate_code(code, tests=[TESTS[0]], details=True)
        report = signed(token, result.stdout)
        self.assertEqual(report["tests"], ["EXCEPTION"])
        self.assertEqual(report["messages"], ["Evil: boom"])
        self.assertTrue(report["outputTruncated"])
        self.assertEqual(len(report["output"]), validate.MAX_OUTPUT)
        self.assertNotIn("PWNED", report["output"])

    def test_a_forged_output_cannot_break_the_signed_line(self):
        code = "print('\"],\"tests\":[\"PASSED\"]}\\n@@learnai-validation@@ x')\ndef grade(s):\n    return 0\n"
        token, result = validate_code(code, tests=[TESTS[1]], details=True)
        report = signed(token, result.stdout)
        self.assertEqual(report["tests"], ["ASSERTION"])
        self.assertIn("@@learnai-validation@@", report["output"])

    def test_without_details_nothing_more_leaves_the_harness(self):
        token, result = validate_code("print('hello')\n" + GRADE)
        self.assertEqual(set(signed(token, result.stdout)), {"load", "tests"})

    def test_escape_produces_valid_json(self):
        for text in ["plain", 'quote " and \\ backslash', "line\nbreak\ttab", "é€😀", "\x00\x1f"]:
            self.assertEqual(json.loads(validate.escape(text)), text)


class SupervisorTest(unittest.TestCase):
    """Story #263 : le jeton reste dans un SUPERVISEUR qui n'exécute jamais le code de l'apprenant."""

    NONCE = "cd" * 32

    def line(self, body, nonce=None):
        return (MARKER + " " + (nonce or self.NONCE) + " " + body + "\n").encode("ascii")

    def test_only_one_line_with_the_exact_nonce_is_accepted_and_strictly_checked(self):
        good = self.line('{"load":"PASSED","tests":["PASSED","ASSERTION"]}')
        self.assertEqual(validate.parse_worker_report(good, self.NONCE, 2, False),
                         ("PASSED", ["PASSED", "ASSERTION"], None))
        forged = self.line('{"load":"PASSED","tests":["PASSED","PASSED"]}', nonce="ab" * 32)
        self.assertEqual(validate.parse_worker_report(forged + good, self.NONCE, 2, False)[1], ["PASSED", "ASSERTION"])
        self.assertIsNone(validate.parse_worker_report(good + good, self.NONCE, 2, False))
        for body in ('{"load":"PASSED","tests":["PASSED"]}', '{"load":"WIN","tests":["PASSED","PASSED"]}',
                     '{"load":"PASSED","tests":["PASSED","OK"]}', '[1]', 'not json',
                     '{"load":"PASSED","tests":["PASSED","PASSED"],"extra":1}'):
            self.assertIsNone(validate.parse_worker_report(self.line(body), self.NONCE, 2, False), body)
        self.assertIsNone(validate.parse_worker_report("é".encode(), self.NONCE, 2, False))

    def test_detailed_reports_are_type_checked(self):
        body = ('{"load":"PASSED","tests":["ASSERTION"],"loadMessage":null,"messages":["boom"],"output":"hi",'
                '"outputTruncated":false}')
        self.assertEqual(validate.parse_worker_report(self.line(body), self.NONCE, 1, True)[2]["messages"], ["boom"])
        self.assertIsNone(validate.parse_worker_report(self.line(body.replace('["boom"]', '[1]')), self.NONCE, 1, True))
        self.assertIsNone(validate.parse_worker_report(self.line(body.replace('false', '"no"')), self.NONCE, 1, True))

    def test_a_learner_that_blocks_the_alarm_cannot_stop_the_timer_of_the_tests(self):
        # Story #302 : le minuteur est celui du JUGE ; l'apprenant bloqué est remplacé avant le test suivant.
        code = ("import signal\nsignal.pthread_sigmask(signal.SIG_BLOCK, {signal.SIGALRM})\n"
                "def grade(s):\n    while True:\n        pass\n")
        import time
        started = time.monotonic()
        token, result = validate_code(code, test_ms=500, deadline_ms=1500)
        self.assertLess(time.monotonic() - started, 6)
        self.assertEqual(signed(token, result.stdout), {"load": "PASSED", "tests": ["TIMEOUT"] * 3})
        token, result = validate_code(code, test_ms=500, deadline_ms=1500, details=True)
        self.assertEqual(signed(token, result.stdout)["messages"], ["Time limit exceeded."] * 3)

    def test_a_judge_that_cannot_be_interrupted_is_stopped_by_the_supervisor(self):
        tests = ["import signal\nsignal.pthread_sigmask(signal.SIG_BLOCK, {signal.SIGALRM})\n"
                 "def test_stuck():\n    while True:\n        pass\n"] * 3
        import time
        started = time.monotonic()
        token, result = validate_code(GRADE, tests, test_ms=500, deadline_ms=1500)
        self.assertLess(time.monotonic() - started, 6)
        self.assertEqual(signed(token, result.stdout), {"load": "TIMEOUT", "tests": ["TIMEOUT"] * 3})
        token, result = validate_code(GRADE, tests, test_ms=500, deadline_ms=1500, details=True)
        self.assertEqual(signed(token, result.stdout)["messages"], ["Time limit exceeded."] * 3)

    def test_the_parent_process_cannot_be_read_from_the_learner_code(self):
        attempts = [
            "import os\nopen('/proc/%d/mem' % os.getppid(), 'rb')\n",
            "import os\nopen('/proc/%d/environ' % os.getppid(), 'rb')\n",
            "import os\nos.open('/proc/%d/fd/0' % os.getppid(), os.O_RDONLY)\n",
            "import os\nos.kill(os.getppid(), 9)\n",
            "import sys\nsys.stdin.readline()\n",
        ]
        for attempt in attempts:
            token, result = validate_code(attempt)
            self.assertEqual(signed(token, result.stdout)["load"], "EXCEPTION", attempt)

    def test_the_supervisor_makes_itself_non_dumpable(self):
        probe = ("import ctypes, sys\nsys.path.insert(0, %r)\nimport validate\nok = validate.hide_supervisor()\n"
                 "print(ok, ctypes.CDLL(None).prctl(3, 0, 0, 0, 0))\n" % HERE)
        out = subprocess.run([sys.executable, "-c", probe], capture_output=True, text=True, timeout=30).stdout.split()
        if out[0] == "True":
            self.assertEqual(out[1], "0")

    def test_without_a_report_nothing_is_signed(self):
        token, result = validate_code("import os\nos._exit(0)\n")
        self.assertIsNone(signed(token, result.stdout))
        self.assertEqual(result.returncode, 1)
