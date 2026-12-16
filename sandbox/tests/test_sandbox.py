"""Tests du bac à sable (story #61) : notation par tests, délai, et SÉCURITÉ (réseau, fichiers système, processus,
échappement par introspection). Lancés par devpilot-verify.sh (`python3 -m unittest discover -s sandbox/tests`) et
dans l'image (RUN_TESTS=true). Délai réduit (2 s) pour les boucles infinies, sauf le test du délai par défaut."""

import json
import os
import sys
import tempfile
import threading
import time
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))

import sandbox_server  # noqa: E402

SQUARE = "def square(x):\n    return x * x\n"
SQUARE_TESTS = [
    {"name": "square of 2", "code": "assert square(2) == 4"},
    {"name": "square of 3", "code": "assert square(3) == 9, 'square(3) should return 9'"},
    {"name": "square of -1", "code": "assert square(-1) == 1"},
]


def run(code, tests=None, timeout=2):
    request, error = sandbox_server.validate({"code": code, "tests": tests or [{"name": "probe", "code": "pass"}],
                                              "timeoutSeconds": timeout})
    assert error is None, error
    return sandbox_server.run(request)


def probe(code):
    """Exécute `code` comme TEST (après un code d'apprenant vide) : (réussi, message)."""
    result = run("", [{"name": "probe", "code": code}])
    return result["tests"][0]["passed"], result["tests"][0]["message"]


class GradingTest(unittest.TestCase):

    def test_counts_the_passed_tests_over_the_total(self):
        result = run(SQUARE, SQUARE_TESTS)
        self.assertEqual(result["status"], "ok")
        self.assertEqual((result["passed"], result["total"]), (3, 3))
        self.assertIsNone(result["error"])

    def test_a_wrong_answer_fails_with_the_assertion_message(self):
        result = run("def square(x):\n    return x + x\n", SQUARE_TESTS)
        self.assertEqual((result["passed"], result["total"]), (1, 3))
        self.assertEqual([t["passed"] for t in result["tests"]], [True, False, False])
        self.assertEqual(result["tests"][1]["message"], "square(3) should return 9")
        self.assertEqual(result["tests"][2]["message"], "The result is not the expected one.")

    def test_a_syntax_error_fails_every_test_and_is_reported(self):
        result = run("def square(x)\n    return x\n", SQUARE_TESTS)
        self.assertEqual(result["passed"], 0)
        self.assertIn("SyntaxError", result["error"])
        self.assertIn("line 1", result["error"])
        self.assertTrue(all(t["message"].startswith("Your code did not run") for t in result["tests"]))

    def test_an_exception_in_the_code_under_test_is_named(self):
        result = run("def square(x):\n    return x / 0\n", SQUARE_TESTS[:1])
        self.assertEqual(result["tests"][0]["message"], "ZeroDivisionError: division by zero")

    def test_print_output_is_captured_and_truncated(self):
        result = run(SQUARE + "print('hello')\n", SQUARE_TESTS[:1])
        self.assertEqual(result["output"], "hello\n")
        result = run("print('x' * 100000)\n", SQUARE_TESTS[:1])
        self.assertTrue(result["outputTruncated"])
        self.assertLessEqual(len(result["output"]), 4000)

    def test_ordinary_learner_code_keeps_working(self):
        code = ("import collections, math, json, re, itertools, functools, dataclasses, enum, random, statistics\n"
                "from typing import NamedTuple\n"
                "P = collections.namedtuple('P', 'x y')\n"
                "class Q(NamedTuple):\n    a: int\n"
                "@dataclasses.dataclass\nclass D:\n    x: int\n"
                "Color = enum.Enum('Color', 'RED GREEN')\n"
                "class Counter:\n    total = 0\n    def add(self):\n        Counter.total += 1\n"
                "def gen():\n    yield 1\n"
                "with open('notes.txt', 'w') as f:\n    f.write('kept')\n")
        tests = [{"name": "all", "code": "assert P(1, 2).y == 2 and Q(3).a == 3 and D(4).x == 4\n"
                                         "assert Color.RED.value == 1\nc = Counter(); c.add(); assert Counter.total == 1\n"
                                         "assert list(gen()) == [1]\nassert open('notes.txt').read() == 'kept'\n"
                                         "assert 'é'.encode('utf-16')\nassert math.isclose(statistics.mean([1, 2]), 1.5)\n"
                                         "assert json.loads('[1]') == [1] and re.match('a', 'a')"}]
        result = run(code, tests)
        self.assertEqual(result["tests"][0], {"name": "all", "passed": True, "message": "", "status": "PASSED"})


class TimeLimitTest(unittest.TestCase):

    def test_an_infinite_loop_is_stopped_at_the_time_limit_and_earlier_tests_are_kept(self):
        tests = [SQUARE_TESTS[0], {"name": "loops", "code": "while True:\n    pass"}, SQUARE_TESTS[1]]
        started = time.monotonic()
        result = run(SQUARE, tests, timeout=2)
        elapsed = time.monotonic() - started
        self.assertLess(elapsed, 5)
        self.assertEqual(result["status"], "timeout")
        self.assertEqual([t["passed"] for t in result["tests"]], [True, False, False])
        self.assertIn("Time limit exceeded (2 s)", result["tests"][1]["message"])
        self.assertEqual((result["passed"], result["total"]), (1, 3))

    def test_the_time_limit_is_ten_seconds_at_most(self):
        request, _ = sandbox_server.validate({"code": "", "tests": SQUARE_TESTS, "timeoutSeconds": 60})
        self.assertEqual(request["timeoutSeconds"], 10)
        request, _ = sandbox_server.validate({"code": "", "tests": SQUARE_TESTS})
        self.assertEqual(request["timeoutSeconds"], 10)

    def test_sleeping_counts_against_the_wall_clock_limit(self):
        started = time.monotonic()
        result = run("import time\ntime.sleep(30)\n", SQUARE_TESTS[:1], timeout=1)
        self.assertLess(time.monotonic() - started, 4)
        self.assertEqual(result["status"], "timeout")


class SecurityTest(unittest.TestCase):
    """Une exécution malveillante est bloquée : réseau, fichiers système, processus, échappement."""

    def assertBlocked(self, code):
        passed, message = probe(code)
        self.assertFalse(passed, code)
        self.assertTrue(message.startswith(("SandboxViolation", "FrameAccessBlocked", "PermissionError",
                                            "BlockingIOError", "OSError", "MemoryError")), message)
        return message

    def test_network_access_is_blocked(self):
        self.assertIn("socket", self.assertBlocked("import socket"))
        self.assertBlocked("import _socket")
        self.assertBlocked("import urllib.request\nurllib.request.urlopen('http://example.com')")
        self.assertBlocked("import http.client")
        self.assertBlocked("import ssl")
        self.assertBlocked("__import__('socket').create_connection(('1.1.1.1', 53))")

    def test_system_files_cannot_be_read_or_listed(self):
        self.assertIn("outside the exercise folder", self.assertBlocked("open('/etc/passwd').read()"))
        self.assertBlocked("open('../../etc/passwd').read()")
        self.assertBlocked("open(b'/etc/hostname').read()")
        self.assertBlocked("import os\nos.listdir('/')")
        self.assertBlocked("import os\nos.scandir('/etc')")
        self.assertBlocked("import os\nos.open('/etc/passwd', os.O_RDONLY)")
        self.assertBlocked("import io\nio.open('/proc/self/environ').read()")
        self.assertBlocked("open(__import__('sys').executable, 'rb').read()")

    def test_system_files_cannot_be_written_or_removed(self):
        target = tempfile.NamedTemporaryFile(delete=False)
        target.close()
        try:
            self.assertBlocked(f"open({target.name!r}, 'w').write('x')")
            self.assertBlocked(f"import os\nos.remove({target.name!r})")
            self.assertBlocked(f"import os\nos.rename('a', {target.name!r})")
            self.assertBlocked("import os\nos.symlink('/etc/passwd', 'link')")
            self.assertBlocked("import os\nos.chdir('/')")
            self.assertTrue(os.path.exists(target.name))
        finally:
            os.remove(target.name)

    def test_processes_cannot_be_started(self):
        self.assertIn("os.system", self.assertBlocked("import os\nos.system('id')"))
        self.assertBlocked("import subprocess")
        self.assertBlocked("import os\nos.execv('/bin/sh', ['sh'])")
        self.assertBlocked("import os\nos.fork()")
        self.assertBlocked("import os\nos.posix_spawn('/bin/sh', ['sh'], {})")
        self.assertBlocked("import os\nos.kill(1, 9)")
        self.assertBlocked("import os\nos.popen('id').read()")
        self.assertBlocked("import _posixsubprocess")
        self.assertBlocked("import multiprocessing")

    def test_native_code_and_unlisted_modules_are_blocked(self):
        self.assertBlocked("import ctypes")
        self.assertBlocked("import _ctypes")
        self.assertBlocked("import importlib\nimportlib.import_module('socket')")
        self.assertBlocked("import shutil")
        # chargement direct d'une extension C (contourne import) : refusé aussi
        import glob
        import sysconfig
        extensions = glob.glob(os.path.join(sysconfig.get_path("platstdlib"), "lib-dynload", "_*.so"))
        if extensions:
            self.assertBlocked("import sys\nspec = type(sys.modules['os'].__spec__)('_x', None, origin="
                               f"{extensions[0]!r})\nsys.modules['_imp'].create_dynamic(spec)")

    def test_the_audit_hook_cannot_be_reached_or_disabled(self):
        self.assertBlocked("import sys\nsys._getframe(1)")
        self.assertBlocked("import gc\ngc.get_objects()")
        self.assertBlocked("try:\n    1 / 0\nexcept ZeroDivisionError as e:\n    e.__traceback__.tb_frame")
        self.assertBlocked("def g():\n    yield 1\ng().gi_frame")
        self.assertBlocked("def f():\n    pass\nf.__code__ = (lambda: 0).__code__")
        self.assertBlocked("import resource\nresource.setrlimit(resource.RLIMIT_NPROC, (100, 100))")
        # modifier les modules utilisés par le harnais ne rouvre rien : le crochet n'en dépend pas
        self.assertBlocked("import os, sys\nos.fspath = lambda p: 'x'\nsys.modules['__main__'].PATH_EVENTS = set()\n"
                           "open('/etc/passwd').read()")
        self.assertBlocked("import builtins\nbuiltins.isinstance = lambda *a: True\nopen('/etc/passwd').read()")

    def test_memory_is_limited(self):
        passed, message = probe("x = bytearray(2 * 1024 * 1024 * 1024)")
        self.assertFalse(passed)
        self.assertIn("MemoryError", message)

    def test_the_learner_code_never_sees_the_server_environment(self):
        os.environ["LEARNAI_SANDBOX_SECRET_PROBE"] = "leak"
        try:
            passed, _ = probe("import os\nassert 'LEARNAI_SANDBOX_SECRET_PROBE' not in os.environ")
            self.assertTrue(passed)
        finally:
            del os.environ["LEARNAI_SANDBOX_SECRET_PROBE"]


class QueueTest(unittest.TestCase):
    """File de fichiers partagée avec le backend (volume nommé)."""

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="sandbox-queue-")
        sandbox_server.prepare(self.root)

    def tearDown(self):
        import shutil
        shutil.rmtree(self.root, ignore_errors=True)

    def submit(self, job_id, payload):
        path = os.path.join(self.root, "jobs", job_id + ".json")
        with open(path + ".tmp", "w", encoding="utf-8") as out:
            json.dump(payload, out)
        os.replace(path + ".tmp", path)

    def wait_result(self, job_id, seconds=10):
        path = os.path.join(self.root, "results", job_id + ".json")
        deadline = time.monotonic() + seconds
        while time.monotonic() < deadline:
            if os.path.exists(path):
                with open(path, encoding="utf-8") as source:
                    return json.load(source)
            time.sleep(0.05)
        self.fail("no result for " + job_id)

    def test_serves_jobs_from_the_shared_folder_and_beats(self):
        stop = threading.Event()
        server = threading.Thread(target=sandbox_server.serve, args=(self.root, 2, stop), daemon=True)
        server.start()
        try:
            now = int(time.time() * 1000)
            self.submit("job-00000001", {"code": SQUARE, "tests": SQUARE_TESTS, "timeoutSeconds": 2,
                                         "submittedAt": now})
            self.submit("job-00000002", {"code": 42, "tests": SQUARE_TESTS, "submittedAt": now})
            first = self.wait_result("job-00000001")
            self.assertEqual((first["id"], first["status"], first["passed"], first["total"]),
                             ("job-00000001", "ok", 3, 3))
            invalid = self.wait_result("job-00000002")
            self.assertEqual(invalid["status"], "invalid")
            self.assertTrue(sandbox_server.healthy(self.root))
            self.assertEqual(os.listdir(os.path.join(self.root, "jobs")), [])
        finally:
            stop.set()
            server.join(timeout=5)

    def test_an_abandoned_job_is_dropped_and_a_bad_id_is_removed(self):
        self.submit("job-00000003", {"code": SQUARE, "tests": SQUARE_TESTS, "submittedAt": 0})
        self.assertEqual(sandbox_server.claim(self.root, "job-00000003.json"), "job-00000003")
        self.assertIsNone(sandbox_server.process_job(self.root, "job-00000003"))
        self.assertFalse(os.path.exists(os.path.join(self.root, "results", "job-00000003.json")))
        with open(os.path.join(self.root, "jobs", "bad id!.json"), "w") as out:
            out.write("{}")
        self.assertIsNone(sandbox_server.claim(self.root, "bad id!.json"))
        self.assertEqual(os.listdir(os.path.join(self.root, "jobs")), [])

    def test_healthcheck_needs_a_recent_heartbeat(self):
        self.assertFalse(sandbox_server.healthy(self.root))
        sandbox_server.beat(self.root)
        self.assertTrue(sandbox_server.healthy(self.root))
        self.assertFalse(sandbox_server.healthy(self.root, now=time.time() * 1000 + 60_000))
        self.assertEqual(sandbox_server.main(["--dir", self.root, "--healthcheck"]), 0)


LANDLOCK_PROBE = r"""
import importlib.util, json, os, socket, sys
spec = importlib.util.spec_from_file_location("harness", sys.argv[1])
harness = importlib.util.module_from_spec(spec)
spec.loader.exec_module(harness)
work, queue = sys.argv[2], sys.argv[3]
state = harness.restrict_with_landlock(work, harness.standard_library_dirs())
out = {"isolation": state, "ctypesForgotten": "ctypes" not in sys.modules}

def attempt(name, action):
    try:
        action()
        out[name] = "allowed"
    except PermissionError:
        out[name] = "denied"
    except OSError as error:
        out[name] = "error " + str(error.errno)

def write_work():
    with open(os.path.join(work, "mine.txt"), "w") as f:
        f.write("ok")

attempt("writeWork", write_work)
attempt("readQueue", lambda: open(os.path.join(queue, "heartbeat")).read())
attempt("listQueue", lambda: os.listdir(queue))
attempt("writeQueue", lambda: open(os.path.join(queue, "jobs", "x.json"), "w"))
attempt("signalServer", lambda: os.kill(int(sys.argv[4]), 0))
attempt("connect", lambda: socket.create_connection(("127.0.0.1", 9), timeout=1))
print(json.dumps(out))
"""


class IsolationTest(unittest.TestCase):
    """Story #156 : isolation du noyau (Landlock) de chaque exécution, sans privilège ni changement d'uid."""

    def test_the_landlock_rights_follow_the_kernel_version(self):
        self.assertIsNone(harness_module().landlock_plan(0))
        fs, net, scoped, size = harness_module().landlock_plan(1)
        self.assertEqual((net, scoped, size), (0, 0, 8))
        self.assertEqual(fs, (1 << 13) - 1)
        fs, net, scoped, size = harness_module().landlock_plan(4)
        self.assertEqual((net, scoped, size), (3, 0, 16))
        self.assertTrue(fs & (1 << 14))
        fs, net, scoped, size = harness_module().landlock_plan(7)
        self.assertEqual((net, scoped, size), (3, 3, 24))
        self.assertTrue(fs & (1 << 15))

    def test_the_server_refuses_to_start_when_isolation_is_required_but_missing(self):
        self.assertEqual(sandbox_server.isolation_decision("required", "landlock-v6")[0], True)
        self.assertEqual(sandbox_server.isolation_decision("required", "none: ENOSYS")[0], False)
        start, message = sandbox_server.isolation_decision("auto", "none: ENOSYS")
        self.assertTrue(start)
        self.assertIn("WARNING", message)
        self.assertTrue(sandbox_server.isolation_decision("off", None)[0])
        original = sandbox_server.probe_isolation
        sandbox_server.probe_isolation = lambda **_: "none: simulated"
        root = tempfile.mkdtemp(prefix="sandbox-required-")
        try:
            self.assertEqual(sandbox_server.main(["--dir", root, "--isolation", "required"]), 2)
            with self.assertRaises(SystemExit):
                sandbox_server.main(["--dir", root, "--isolation", "maybe"])
        finally:
            sandbox_server.probe_isolation = original
            import shutil
            shutil.rmtree(root, ignore_errors=True)

    def test_story_161_the_kernel_mode_accepts_landlock_or_the_gvisor_kernel(self):
        harness = harness_module()
        gvisor = "Linux version 4.4.0 #1 SMP Sun Jan 10 15:06:54 PST 2016\n"
        self.assertTrue(harness.gvisor_detected(gvisor))
        self.assertFalse(harness.gvisor_detected("Linux version 6.8.0-45-generic (buildd@lcy02) #45-Ubuntu SMP"))
        self.assertFalse(harness.gvisor_detected(None))
        for mode, isolation, accepted in [
                ("required", "landlock-v4", True), ("required", "gvisor (none: ENOSYS)", False),
                ("kernel", "landlock-v6", True), ("kernel", "gvisor (none: ENOSYS)", True),
                ("kernel", "none: ENOSYS", False), ("auto", "none: ENOSYS", True), ("off", "off", True)]:
            self.assertEqual(harness.accepted_isolation(mode, isolation), accepted, (mode, isolation))
        self.assertTrue(sandbox_server.isolation_decision("kernel", "gvisor (none: errno 38)")[0])
        self.assertTrue(sandbox_server.isolation_decision("kernel", "landlock-v3")[0])
        start, message = sandbox_server.isolation_decision("kernel", "none: errno 1")
        self.assertFalse(start)
        self.assertIn("Landlock or gVisor", message)
        self.assertFalse(sandbox_server.isolation_decision("required", "gvisor (none: errno 38)")[0])

    def test_story_161_the_isolation_probe_reports_whether_the_server_would_start(self):
        import contextlib
        import io
        original = sandbox_server.probe_isolation
        try:
            for measured, mode, code in [("none: errno 1", "required", 2), ("landlock-v6", "required", 0),
                                         ("gvisor (none: errno 38)", "kernel", 0), ("none: errno 1", "auto", 0)]:
                sandbox_server.probe_isolation = lambda m=measured, **_: m
                out = io.StringIO()
                with contextlib.redirect_stdout(out):
                    self.assertEqual(sandbox_server.main(["--probe-isolation", "--isolation", mode]), code)
                report = json.loads(out.getvalue())
                self.assertEqual((report["mode"], report["measured"], report["start"], report["uid"]),
                                 (mode, measured, code == 0, os.geteuid()))
        finally:
            sandbox_server.probe_isolation = original
        # mesure réelle sur cette machine (Landlock ou non) : une ligne JSON cohérente avec la décision
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = sandbox_server.main(["--probe-isolation", "--isolation", "required"])
        report = json.loads(out.getvalue())
        self.assertEqual(code == 0, report["measured"].startswith("landlock"))

    def test_landlock_alone_keeps_the_shared_queue_and_the_server_out_of_reach(self):
        import subprocess
        work = tempfile.mkdtemp(prefix="learnai-run-")
        queue = tempfile.mkdtemp(prefix="sandbox-queue-")
        try:
            sandbox_server.prepare(queue)
            sandbox_server.beat(queue)
            done = subprocess.run([sys.executable, "-I", "-c", LANDLOCK_PROBE, sandbox_server.HARNESS, work, queue,
                                   str(os.getpid())], capture_output=True, text=True, timeout=30, check=True)
            out = json.loads(done.stdout)
            if not out["isolation"].startswith("landlock"):
                self.skipTest("Landlock unavailable on this kernel: " + out["isolation"])
            abi = int(out["isolation"].split("-v")[1])
            self.assertTrue(out["ctypesForgotten"])
            self.assertEqual(out["writeWork"], "allowed")
            # même uid que le serveur, crochet d'audit ABSENT : le noyau refuse quand même
            self.assertEqual((out["readQueue"], out["listQueue"], out["writeQueue"]), ("denied",) * 3)
            if abi >= 6:
                self.assertEqual(out["signalServer"], "denied")
            if abi >= 4:
                self.assertEqual(out["connect"], "denied")
        finally:
            import shutil
            shutil.rmtree(work, ignore_errors=True)
            shutil.rmtree(queue, ignore_errors=True)

    def test_every_result_says_how_the_run_was_isolated(self):
        result = run(SQUARE, SQUARE_TESTS)
        self.assertEqual(result["passed"], 3)
        self.assertTrue(result["isolation"].startswith(("landlock-v", "none: ")), result["isolation"])
        measured = sandbox_server.probe_isolation()
        self.assertEqual(measured.startswith("landlock"), result["isolation"].startswith("landlock"))
        root = tempfile.mkdtemp(prefix="sandbox-beat-")
        try:
            sandbox_server.beat(root, measured)
            with open(os.path.join(root, "heartbeat"), encoding="utf-8") as source:
                beat = json.load(source)
            self.assertEqual((beat["isolation"], beat["uid"]), (measured, os.geteuid()))
        finally:
            import shutil
            shutil.rmtree(root, ignore_errors=True)


def harness_module():
    import importlib.util
    spec = importlib.util.spec_from_file_location("harness_under_test", sandbox_server.HARNESS)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


if __name__ == "__main__":
    unittest.main()
