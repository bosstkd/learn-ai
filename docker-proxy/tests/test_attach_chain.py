"""Story #263 : chaîne COMPLÈTE de la validation sans Docker : client (rôle de runner-service) -> VRAI proxy.py ->
simulateur de moteur Docker (protocole de l'API : 101 UPGRADED + connexion détournée pour l'entrée standard, données
reçues AVANT le démarrage mises en attente comme le fait dockerd pour OpenStdin/StdinOnce, journaux multiplexés) qui
exécute le VRAI harnais python-runner/validate.py comme processus du « conteneur ».

Éprouve : le jeton ne passe QUE par l'entrée standard attachée (jamais dans le corps de création), la fin de l'entrée
(SHUT_WR relayé par le proxy) la ferme dans le conteneur, la ligne signée revient par les journaux. Ne remplace pas
le passage sur un VRAI Docker (RealDockerIsolationTest, scripts/python-runner-isolation-tests.sh, job CI python-runner).
Sauté si python-runner/validate.py est absent (image du proxy construite avec son seul dossier).
"""
import http.client
import json
import os
import secrets
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import unittest
import uuid
from http.server import BaseHTTPRequestHandler
from socketserver import ThreadingMixIn, UnixStreamServer

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import proxy  # noqa: E402

VALIDATE = os.path.join(os.path.dirname(os.path.dirname(HERE)), "python-runner", "validate.py")
CONTAINER_VALIDATE = "/opt/learnai/validate.py"
MARKER = "@@learnai-validation@@"


class Container:
    def __init__(self, body):
        self.body = body
        self.lock = threading.Lock()
        self.pending = bytearray()
        self.eof = False
        self.process = None
        self.output = None

    def feed(self, chunk):
        with self.lock:
            if self.process is None:
                self.pending += chunk
            else:
                self.process.stdin.write(chunk)
                self.process.stdin.flush()

    def close_stdin(self):
        with self.lock:
            self.eof = True
            if self.process is not None and self.process.stdin is not None:
                self.process.stdin.close()
                self.process.stdin = None

    def start(self):
        command = list(self.body.get("Entrypoint") or []) + list(self.body.get("Cmd") or [])
        command = [sys.executable if part == "python3" else (VALIDATE if part == CONTAINER_VALIDATE else part)
                   for part in command]
        with self.lock:
            self.process = subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                            stderr=subprocess.PIPE)
            if self.pending:
                self.process.stdin.write(bytes(self.pending))
                self.process.stdin.flush()
            if self.eof or not self.body.get("OpenStdin"):
                self.process.stdin.close()
                self.process.stdin = None

    def wait(self):
        for _ in range(300):  # dockerd : le conteneur s'arrête quand le programme a fini (entrée déjà fermée)
            with self.lock:
                if self.process.stdin is None:
                    break
            threading.Event().wait(0.02)
        out, err = self.process.communicate(timeout=30)
        self.output = (out, err)
        return self.process.returncode


class Engine(ThreadingMixIn, UnixStreamServer):
    daemon_threads = True
    containers = {}


class EngineHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass

    def address_string(self):
        return "unix"

    def answer(self, status, payload=None, raw=None):
        data = raw if raw is not None else (json.dumps(payload).encode() if payload is not None else b"")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def container_name(self):
        return self.path.split("/containers/", 1)[1].split("/", 1)[0].split("?", 1)[0]

    def handle_any(self):
        containers = Engine.containers
        if "/containers/create" in self.path:
            body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
            containers[self.path.split("name=", 1)[1]] = Container(body)
            return self.answer(201, {"Id": "x", "Warnings": []})
        container = containers.get(self.container_name())
        if container is None:
            return self.answer(404, {"message": "No such container"})
        if "/attach" in self.path:
            if self.headers.get("Upgrade") != "tcp":
                return self.answer(400, {"message": "attach needs a hijacked connection"})
            self.wfile.write(b"HTTP/1.1 101 UPGRADED\r\nContent-Type: application/vnd.docker.raw-stream\r\n"
                             b"Connection: Upgrade\r\nUpgrade: tcp\r\n\r\n")
            self.wfile.flush()
            while True:
                chunk = self.rfile.read1(65536)
                if not chunk:
                    break
                container.feed(chunk)
            container.close_stdin()
            self.close_connection = True
            return None
        length = int(self.headers.get("Content-Length") or 0)
        if length:
            self.rfile.read(length)
        if self.path.endswith("/start"):
            container.start()
            return self.answer(204)
        if self.path.endswith("/wait"):
            return self.answer(200, {"StatusCode": container.wait()})
        if "/logs" in self.path:
            out, err = container.output
            frames = b"".join(struct.pack(">BxxxI", kind, len(data)) + data
                              for kind, data in ((1, out), (2, err)) if data)
            return self.answer(200, raw=frames)
        if self.command == "DELETE":
            containers.pop(self.container_name(), None)
            return self.answer(204)
        return self.answer(404, {"message": "unknown"})

    do_GET = do_POST = do_DELETE = handle_any


def demultiplex(data):
    streams = {1: b"", 2: b""}
    while len(data) >= 8:
        kind, size = struct.unpack(">BxxxI", data[:8])
        streams[kind] = streams.get(kind, b"") + data[8:8 + size]
        data = data[8 + size:]
    return streams[1].decode(), streams[2].decode()


@unittest.skipUnless(os.path.exists(VALIDATE), "python-runner/validate.py absent (image du proxy seule)")
class AttachChainTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.engine = Engine(os.path.join(cls.tmp.name, "docker.sock"), EngineHandler)
        threading.Thread(target=cls.engine.serve_forever, daemon=True).start()
        ready, holder = threading.Event(), {}

        def on_ready(server):
            holder["server"] = server
            ready.set()

        threading.Thread(target=proxy.serve, args=("127.0.0.1:0", cls.engine.server_address, proxy.DEFAULT_IMAGE,
                                                   30.0, on_ready), daemon=True).start()
        ready.wait(5)
        cls.server = holder["server"]
        cls.port = cls.server.server_address[1]

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.engine.shutdown()
        cls.engine.server_close()
        cls.tmp.cleanup()

    def request(self, method, path, payload=None):
        connection = http.client.HTTPConnection("127.0.0.1", self.port, timeout=30)
        data = json.dumps(payload).encode() if payload is not None else None
        connection.request(method, path, body=data, headers={"Content-Type": "application/json"} if data else {})
        response = connection.getresponse()
        try:
            return response.status, response.read()
        finally:
            connection.close()

    def attach(self, name):
        sock = socket.create_connection(("127.0.0.1", self.port), timeout=10)
        sock.sendall(f"POST /v1.41/containers/{name}/attach?stream=1&stdin=1 HTTP/1.1\r\nHost: proxy\r\n"
                     "Connection: Upgrade\r\nUpgrade: tcp\r\nContent-Length: 0\r\n\r\n".encode())
        head = b""
        while b"\r\n\r\n" not in head:
            chunk = sock.recv(1024)
            if not chunk:
                break
            head += chunk
        self.assertTrue(head.startswith(b"HTTP/1.1 101"), head)
        return sock

    def validation(self, code, tests, token, write_token=True):
        name = "learnai-run-" + str(uuid.uuid4())
        payload = json.dumps({"code": code, "tests": tests, "testTimeoutMs": 2000, "deadlineMs": 8000})
        create = {"Image": proxy.DEFAULT_IMAGE, "User": "65534:65534", "NetworkDisabled": True,
                  "Entrypoint": ["python3", "-I", "-B", CONTAINER_VALIDATE], "Cmd": [payload],
                  "OpenStdin": True, "StdinOnce": True, "AttachStdin": True,
                  "HostConfig": {"NetworkMode": "none", "ReadonlyRootfs": True, "Memory": 268435456,
                                 "MemorySwap": 268435456, "PidsLimit": 64, "NanoCpus": 500000000}}
        status, data = self.request("POST", f"/v1.41/containers/create?name={name}", create)
        self.assertEqual(status, 201, data)
        self.assertNotIn(token.encode(), json.dumps(create).encode())  # le jeton ne passe JAMAIS par la création
        sock = self.attach(name)  # attaché AVANT le démarrage (comme HttpDockerEngine)
        try:
            self.assertEqual(self.request("POST", f"/v1.41/containers/{name}/start")[0], 204)
            if write_token:
                sock.sendall((token + "\n").encode())
            sock.shutdown(socket.SHUT_WR)  # fin de l'entrée standard (StdinOnce)
            while sock.recv(1024):
                pass
        finally:
            sock.close()
        status, data = self.request("POST", f"/v1.41/containers/{name}/wait")
        self.assertEqual(status, 200, data)
        exit_code = json.loads(data)["StatusCode"]
        status, logs = self.request("GET", f"/v1.41/containers/{name}/logs?stdout=1&stderr=1")
        self.assertEqual(status, 200)
        self.assertEqual(self.request("DELETE", f"/v1.41/containers/{name}?force=1")[0], 204)
        return exit_code, demultiplex(logs)

    def test_the_token_written_on_the_attached_stdin_signs_the_result_read_from_the_logs(self):
        token = secrets.token_hex(32)
        code = "def double(x):\n    return 2 * x\n"
        tests = ["def test_a():\n    assert double(2) == 4\n", "def test_b():\n    assert double(3) == 7\n"]
        exit_code, (stdout, _) = self.validation(code, tests, token)
        self.assertEqual(exit_code, 0)
        lines = [line for line in stdout.splitlines() if line.startswith(MARKER + " " + token + " ")]
        self.assertEqual(len(lines), 1, stdout)
        self.assertEqual(json.loads(lines[0].split(" ", 2)[2]), {"load": "PASSED", "tests": ["PASSED", "ASSERTION"]})

    def test_without_the_token_on_stdin_nothing_is_signed(self):
        token = secrets.token_hex(32)
        exit_code, (stdout, _) = self.validation("x = 1\n", ["def test_a():\n    assert x == 1\n"], token,
                                                 write_token=False)
        self.assertEqual(exit_code, 2)
        self.assertNotIn(MARKER, stdout)


if __name__ == "__main__":
    unittest.main()
