"""Service d'exécution Python de la pile e2e LOCALE (story #250), sans Docker.

Même contrat HTTP que runner-service (POST /api/runs {code} -> {status, exitCode, stdout, stderr, stdoutTruncated,
stderrTruncated, durationMs, message} ; 400 INVALID_CODE ; GET /api/health) et même point d'entrée que l'image
learnai-python-runner (python-runner/run.py : mêmes traces, mêmes codes de sortie), mais exécuté par un processus
python3 -I local (AUCUNE isolation : pile de test seulement, jamais déployé). Délai --timeout (défaut 3 s), sortie
bornée à 64 Ko par flux (comme le service). Port de CONTRÔLE (--control-port) pour les scénarios « service coupé » :
POST /down arrête VRAIMENT l'écoute du port d'exécution (connexion refusée), POST /up la rouvre.
Story #251 : POST /api/validations {code, tests, token, testTimeoutMs} = même harnais que l'image
(python-runner/validate.py, jeton sur l'entrée standard, charge en argument) et même réponse que /api/runs.
Usage : python3 e2e/fake-runner.py --port 18092 --control-port 18093 [--timeout 3]
"""
import argparse
import json
import re
import os
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RUN_PY = os.path.join(ROOT, "python-runner", "run.py")
VALIDATE_PY = os.path.join(ROOT, "python-runner", "validate.py")
TOKEN = re.compile(r"^[0-9a-f]{32,128}$")
MAX_TESTS = 30
MAX_OUTPUT_BYTES = 64 * 1024
MAX_CODE_LENGTH = 20000
EXIT_OK, EXIT_SYNTAX_ERROR, EXIT_MEMORY_ERROR, EXIT_KILLED = 0, 3, 4, 137


def classify(timed_out, exit_code, truncated):
    """Même règle que runner-service RunStatus.classify."""
    if timed_out:
        return "TIMEOUT"
    if exit_code in (EXIT_KILLED, EXIT_MEMORY_ERROR):
        return "MEMORY_LIMIT"
    if truncated:
        return "OUTPUT_TRUNCATED"
    if exit_code == EXIT_OK:
        return "OK"
    return "SYNTAX_ERROR" if exit_code == EXIT_SYNTAX_ERROR else "RUNTIME_ERROR"


def utf8_prefix(data):
    return data.decode("utf-8", errors="ignore")


def execute(code, timeout, argv=None, stdin=None):
    started = time.monotonic()
    env = {"PATH": os.environ.get("PATH", "/usr/bin:/bin"), "LANG": "C.UTF-8", "PYTHONIOENCODING": "utf-8"}
    proc = subprocess.Popen(argv or [sys.executable, "-I", RUN_PY, code], stdout=subprocess.PIPE,
                            stderr=subprocess.PIPE, stdin=subprocess.PIPE if stdin is not None else subprocess.DEVNULL,
                            env=env, start_new_session=True)
    timed_out = False
    try:
        out, err = proc.communicate(input=stdin, timeout=timeout)
    except subprocess.TimeoutExpired:
        timed_out = True
        proc.kill()
        out, err = proc.communicate()
    out_cut, err_cut = len(out) > MAX_OUTPUT_BYTES, len(err) > MAX_OUTPUT_BYTES
    status = classify(timed_out, proc.returncode, out_cut or err_cut)
    return {
        "status": status,
        "exitCode": None if timed_out else proc.returncode,
        "stdout": utf8_prefix(out[:MAX_OUTPUT_BYTES]),
        "stderr": utf8_prefix(err[:MAX_OUTPUT_BYTES]),
        "stdoutTruncated": out_cut,
        "stderrTruncated": err_cut,
        "durationMs": int((time.monotonic() - started) * 1000),
    }


def validation_problem(body):
    """Même contrôle que runner-service RunController.validationProblem (None = acceptable)."""
    code, tests, token = body.get("code"), body.get("tests"), body.get("token")
    if not isinstance(code, str) or len(code) > MAX_CODE_LENGTH or "\0" in code:
        return "code"
    if not isinstance(tests, list) or not 1 <= len(tests) <= MAX_TESTS:
        return "tests"
    if any(not isinstance(t, str) or not t.strip() or len(t) > MAX_CODE_LENGTH or "\0" in t for t in tests):
        return "tests"
    if not isinstance(token, str) or not TOKEN.match(token):
        return "token"
    return None


def validate(body, timeout):
    deadline = max(500, int(timeout * 1000) - 700)
    per_test = body.get("testTimeoutMs") or 2000
    per_test = int(max(100, min(per_test, deadline)))
    request = {"code": body["code"], "tests": body["tests"], "testTimeoutMs": per_test, "deadlineMs": deadline}
    if body.get("details") is True:
        request["details"] = True  # story #254 : tests visibles d'un exercice noté
    payload = json.dumps(request)
    argv = [sys.executable, "-I", "-B", VALIDATE_PY, payload]
    return execute(None, timeout, argv=argv, stdin=(body["token"] + "\n").encode("ascii"))


def handler(timeout):
    class Runs(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def reply(self, status, body):
            data = json.dumps(body, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            # Réponse HTTP/1.0 : la connexion est fermée après la réponse. Le dire EXPLICITEMENT, sinon le client
            # HTTP du JDK (backend) la remet dans son pool et la requête POST suivante échoue au hasard
            # (« header parser received no bytes » => service jugé indisponible).
            self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):
            self.reply(200 if self.path == "/api/health" else 404, {"status": "UP", "docker": "FAKE"})

        def do_POST(self):
            if self.path not in ("/api/runs", "/api/validations"):
                return self.reply(404, {"status": "NOT_FOUND"})
            length = int(self.headers.get("Content-Length") or 0)
            try:
                body = json.loads(self.rfile.read(length).decode("utf-8"))
                code = body.get("code")
            except (ValueError, AttributeError):
                body, code = {}, None
            if self.path == "/api/validations":
                if validation_problem(body):
                    return self.reply(400, {"status": "INVALID_CODE"})
                return self.reply(200, validate(body, timeout))
            if not isinstance(code, str) or len(code) > MAX_CODE_LENGTH or "\0" in code:
                return self.reply(400, {"status": "INVALID_CODE"})
            self.reply(200, execute(code, timeout))

    return Runs


class Runner:
    def __init__(self, port, timeout):
        self.port, self.timeout, self.server, self.lock = port, timeout, None, threading.Lock()

    def up(self):
        with self.lock:
            if self.server is None:
                self.server = ThreadingHTTPServer(("127.0.0.1", self.port), handler(self.timeout))
                self.server.daemon_threads = True
                threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def down(self):
        with self.lock:
            if self.server is not None:
                self.server.shutdown()
                self.server.server_close()
                self.server = None


def control_handler(runner):
    class Control(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def do_POST(self):
            if self.path.rstrip("/") == "/down":
                runner.down()
            elif self.path.rstrip("/") == "/up":
                runner.up()
            else:
                self.send_response(404)
                self.end_headers()
                return
            self.send_response(204)
            self.end_headers()

    return Control


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--port", type=int, default=18092)
    parser.add_argument("--control-port", type=int, default=18093)
    parser.add_argument("--timeout", type=float, default=3)
    args = parser.parse_args(argv)
    runner = Runner(args.port, args.timeout)
    runner.up()
    control = ThreadingHTTPServer(("127.0.0.1", args.control_port), control_handler(runner))
    print(f"fake runner on 127.0.0.1:{args.port} (control {args.control_port}, timeout {args.timeout} s)", flush=True)
    control.serve_forever()


if __name__ == "__main__":
    main()
