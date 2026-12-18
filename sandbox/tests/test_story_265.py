"""Story #265 : (1) le harnais du bac à sable est en DEUX processus : le SUPERVISEUR détient le jeton du travail et
ne charge jamais le code de l'apprenant ; l'EXÉCUTANT (fork créé avant la lecture de la demande, sans entrée standard)
reçoit la demande SANS jeton, exécute le code et les tests, et rend ses événements signés d'un nonce que le superviseur
contrôle puis signe du jeton ; échéance imposée par le superviseur. (2) La ligne signalée pour une exception levée
dans une fonction est celle de la FONCTION (cadre <learner> le plus profond), comme python-runner/run.py."""

import json
import os
import subprocess
import sys
import tempfile
import time
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SANDBOX = os.path.dirname(HERE)
sys.path.insert(0, SANDBOX)

import harness  # noqa: E402
import sandbox_server  # noqa: E402

TOKEN = "ab" * 24


def run_job(job):
    request, error = sandbox_server.validate(job)
    assert error is None, error
    return sandbox_server.run(request)


def run_harness(request, prelude="", timeout=20):
    """Lance le VRAI harnais (superviseur) dans un processus, `prelude` exécuté avant main() (doubles de test)."""
    script = ("import sys, os, json\nsys.path.insert(0, %r)\nimport harness\n" % SANDBOX) + prelude \
        + "\nos._exit(harness.main())\n"
    with tempfile.TemporaryDirectory() as work:
        started = time.monotonic()
        done = subprocess.run([sys.executable, "-I", "-S", "-B", "-c", script], input=json.dumps(request).encode(),
                              capture_output=True, cwd=work, timeout=timeout)
        return done, time.monotonic() - started


class LineOfARuntimeErrorTest(unittest.TestCase):
    def test_an_error_raised_in_a_function_points_to_the_function_line_not_the_call(self):
        code = "def average(values):\n    total = sum(values)\n    return total / len(values)\n\nprint('start')\n" \
               "average([])\n"
        result = run_job({"kind": "run", "code": code, "timeoutSeconds": 5})
        stderr = result["run"]["stderr"]
        self.assertEqual(result["run"]["status"], "RUNTIME_ERROR")
        self.assertIn('File "<learner>", line 6, in <module>', stderr)
        self.assertIn('File "<learner>", line 3, in average', stderr)
        # même lecture que le backend (PythonError : dernière ligne <learner>) => ligne 3
        last = [line for line in stderr.splitlines() if line.strip().startswith('File "<learner>"')][-1]
        self.assertIn("line 3", last)
        self.assertTrue(stderr.rstrip().endswith("ZeroDivisionError: division by zero"))

    def test_nested_calls_and_standard_library_frames(self):
        code = "import json\ndef parse(text):\n    return json.loads(text)\ndef load():\n    return parse('x')\nload()\n"
        stderr = run_job({"kind": "run", "code": code, "timeoutSeconds": 5})["run"]["stderr"]
        files = [line.strip() for line in stderr.splitlines() if line.strip().startswith("File")]
        # cadres de la bibliothèque standard omis : le dernier cadre montré est celui de l'apprenant
        self.assertEqual(files, ['File "<learner>", line 6, in <module>', 'File "<learner>", line 5, in load',
                                 'File "<learner>", line 3, in parse'])

    def test_an_error_in_the_main_program_keeps_its_line(self):
        stderr = run_job({"kind": "run", "code": "x = 1\nraise ValueError('bad')\n", "timeoutSeconds": 5})["run"]["stderr"]
        self.assertIn('File "<learner>", line 2, in <module>', stderr)
        self.assertEqual(stderr.count('File "<learner>"'), 1)

    def test_frames_stay_blocked_for_the_learner(self):
        code = "def f():\n    raise ValueError('v')\ntry:\n    f()\nexcept ValueError as e:\n    print(e.__traceback__.tb_frame)\n"
        result = run_job({"kind": "run", "code": code, "timeoutSeconds": 5})
        self.assertEqual(result["run"]["status"], "RUNTIME_ERROR")
        self.assertIn("Blocked by the sandbox: frame introspection", result["run"]["stderr"])

    def test_without_readable_frames_the_main_program_line_is_kept(self):
        try:
            exec(compile("def f():\n    raise KeyError('k')\nf()\n", "<learner>", "exec"), {})
        except KeyError as error:
            caught = error
        # cadres lisibles : main (ligne 3) puis f (ligne 2) ; la 1re entrée (ce test) est ignorée
        self.assertEqual(harness.learner_frames(caught), [(3, "<module>"), (2, "f")])
        self.assertEqual(harness.learner_line(caught), 2)
        # cadres refusés : seule la ligne du programme principal est connue (comportement d'avant)
        self.assertEqual(harness.learner_line(caught, frame_name=lambda tb: None), 3)

    def test_the_trace_format(self):
        self.assertEqual(harness.trace("E", [(6, "<module>"), (3, "f")], "m"),
                         'Traceback (most recent call last):\n  File "<learner>", line 6, in <module>\n'
                         '  File "<learner>", line 3, in f\nE: m\n')
        self.assertEqual(harness.trace("SyntaxError", [(1, None)], "bad"),
                         'Traceback (most recent call last):\n  File "<learner>", line 1\nSyntaxError: bad\n')
        self.assertEqual(harness.trace("E", None, ""), "Traceback (most recent call last):\nE\n")


class SupervisorTest(unittest.TestCase):
    def test_the_executor_never_receives_the_token(self):
        prelude = ("def spy(request, nonce, fd, *_):\n"
                   "    os.write(fd, (nonce + ' ' + json.dumps({'event': 'done', 'got': sorted(request)}) + '\\n')"
                   ".encode())\n"
                   "harness.worker = spy\n")
        done, _ = run_harness({"code": "x = 1", "tests": [], "timeoutSeconds": 5, "token": TOKEN, "kind": "exercise"},
                              prelude)
        lines = done.stdout.decode().splitlines()
        self.assertEqual(len(lines), 1, lines)
        self.assertTrue(lines[0].startswith(TOKEN + " "))
        event = json.loads(lines[0][len(TOKEN) + 1:])
        # story #281 : le juge (ex-exécutant) n'a ni le jeton ni le code de l'apprenant
        self.assertEqual(event["got"], ["kind", "tests", "timeoutSeconds"])

    def test_only_lines_signed_by_the_executor_nonce_are_relayed_and_signed_by_the_token(self):
        prelude = ("def forger(request, nonce, fd, *_):\n"
                   "    os.write(1, b'" + TOKEN + " {\"event\": \"done\", \"passed\": 9}\\n')\n"
                   "    os.write(fd, b'0000 {\"event\": \"done\", \"passed\": 9}\\n')\n"
                   "    os.write(fd, (nonce + ' {\"event\": \"start\", \"total\": 1}\\n').encode())\n"
                   "    os.write(fd, (nonce + ' {\"event\": \"test\", \"index\": 7}\\n').encode())\n"
                   "    os.write(fd, (nonce + ' {\"event\": \"done\", \"passed\": 0}\\n').encode())\n"
                   "    os.write(fd, (nonce + ' {\"event\": \"done\", \"passed\": 1}\\n').encode())\n"
                   "harness.worker = forger\n")
        done, _ = run_harness({"code": "", "tests": [{"name": "a", "code": ""}], "timeoutSeconds": 5,
                               "token": TOKEN}, prelude)
        # la ligne écrite par l'exécutant sur fd 1 n'est PAS celle du superviseur : la sortie 1 de l'exécutant est
        # celle du superviseur ici (pas de redirection dans ce double), d'où le contrôle des seules lignes relayées
        relayed = [json.loads(line[len(TOKEN) + 1:]) for line in done.stdout.decode().splitlines()
                   if line.startswith(TOKEN + " ") and '"passed": 9' not in line]
        self.assertEqual(relayed, [{"event": "start", "total": 1}, {"event": "done", "passed": 0}])

    def test_the_real_executor_cannot_forge_a_signed_line(self):
        # code de l'apprenant qui écrit une fausse ligne « done » sur toutes les sorties qu'il pourrait atteindre
        code = "print('" + TOKEN + " {\"event\": \"done\", \"passed\": 5}')\nx = 1\n"
        result = run_job({"code": code, "tests": [{"name": "t", "code": "assert x == 2"}], "timeoutSeconds": 5})
        self.assertEqual(result["passed"], 0)
        self.assertEqual(result["status"], "ok")

    def test_the_supervisor_enforces_the_deadline_and_kills_the_executor(self):
        prelude = ("import time\n"
                   "def stuck(request, nonce, fd, *_):\n"
                   "    os.write(fd, (nonce + ' {\"event\": \"start\", \"total\": 0}\\n').encode())\n"
                   "    time.sleep(60)\n"
                   "harness.worker = stuck\n")
        done, elapsed = run_harness({"code": "", "tests": [], "timeoutSeconds": 1, "token": TOKEN}, prelude)
        self.assertLess(elapsed, 10)
        self.assertEqual([line[:len(TOKEN)] for line in done.stdout.decode().splitlines()], [TOKEN])
        self.assertNotEqual(done.returncode, 0)

    def test_the_executor_exit_status_is_passed_on(self):
        prelude = "def crash(request, nonce, fd, *_):\n    os.kill(os.getpid(), 9)\nharness.worker = crash\n"
        done, _ = run_harness({"code": "", "tests": [], "timeoutSeconds": 5, "token": TOKEN}, prelude)
        self.assertEqual(done.returncode, -9)
        self.assertEqual(done.stdout, b"")

    def test_relay_rules(self):
        nonce = "cd" * 32
        relay = harness.Relay(nonce, 2)
        lines = [nonce + ' {"event": "start"}', nonce + ' {"event": "start"}', nonce + ' {"event": "test", "index": 0}',
                 nonce + ' {"event": "test", "index": 0}', nonce + ' {"event": "test", "index": 2}',
                 "x" + nonce + ' {"event": "test", "index": 1}', nonce + ' [1]', nonce + ' {"event": "other"}',
                 nonce + ' not json', nonce + ' {"event": "done"}', nonce + ' {"event": "test", "index": 1}']
        events = relay.feed(("\n".join(lines[:4])).encode())  # dernière ligne incomplète gardée
        self.assertEqual([e["event"] for e in events], ["start", "test"])
        events = relay.feed(("\n" + "\n".join(lines[4:]) + "\n").encode())
        self.assertEqual(events, [{"event": "done"}])
        self.assertTrue(relay.done)
        self.assertIsNone(harness.worker_event(None, nonce, 1))
        self.assertIsNone(harness.worker_event(nonce + ' {"event": "test", "index": true}', nonce, 2))

    def test_the_shipped_flow_still_grades_through_both_processes(self):
        result = run_job({"code": "def square(x):\n    return x * x\n",
                          "tests": [{"name": "ok", "code": "assert square(3) == 9"},
                                    {"name": "ko", "code": "assert square(2) == 5"}], "timeoutSeconds": 5})
        self.assertEqual([t["passed"] for t in result["tests"]], [True, False])
        self.assertIsNotNone(result["isolation"])


if __name__ == "__main__":
    unittest.main()
