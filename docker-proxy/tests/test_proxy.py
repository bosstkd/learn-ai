"""Tests du proxy restreint du socket Docker (story #248), sans Docker : faux moteur Docker sur un socket Unix.

Le même contrôle contre le VRAI moteur Docker est fait par scripts/python-runner-isolation-tests.sh
(DOCKER_PROXY_REAL_URL : exec, création de volume et privileged refusés par un vrai proxy relié au vrai socket).
"""
import http.client
import json
import os
import socket
import sys
import tempfile
import threading
import unittest
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from socketserver import UnixStreamServer, ThreadingMixIn

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import proxy  # noqa: E402

IMAGE = proxy.DEFAULT_IMAGE


def name():
    return "learnai-run-" + str(uuid.uuid4())


def valid_create(**host_overrides):
    host = {"NetworkMode": "none", "ReadonlyRootfs": True, "Memory": 268435456, "MemorySwap": 268435456,
            "PidsLimit": 64, "NanoCpus": 500000000, "Tmpfs": {"/tmp": "rw,size=64m"}, "CapDrop": ["ALL"],
            "SecurityOpt": ["no-new-privileges"]}
    host.update(host_overrides)
    return {"Image": IMAGE, "User": "65534:65534", "NetworkDisabled": True, "Cmd": ["print(1)"], "HostConfig": host}


def body(payload):
    return json.dumps(payload).encode()


class DecisionTest(unittest.TestCase):
    def test_only_create_start_wait_logs_and_delete_are_relayed(self):
        n = name()
        self.assertTrue(proxy.decide("POST", f"/v1.41/containers/create?name={n}", body(valid_create())).allowed)
        self.assertTrue(proxy.decide("POST", f"/containers/create?name={n}", body(valid_create())).allowed)
        for method, path in [("POST", f"/v1.41/containers/{n}/start"), ("POST", f"/v1.41/containers/{n}/wait?condition=not-running"),
                             ("GET", f"/v1.41/containers/{n}/logs?stdout=1&stderr=1"), ("DELETE", f"/v1.41/containers/{n}?force=1")]:
            self.assertTrue(proxy.decide(method, path).allowed, path)
        self.assertEqual(proxy.OPERATIONS, ("create", "start", "wait", "logs", "delete", "attach"))

    def test_story_251_attach_is_for_stdin_only(self):
        n = name()
        self.assertTrue(proxy.decide("POST", f"/v1.41/containers/{n}/attach?stream=1&stdin=1").allowed)
        for query in ("stream=1&stdin=1&stdout=1", "stream=1&stdin=1&stderr=1", "logs=1&stdin=1", "stdin=1", ""):
            self.assertFalse(proxy.decide("POST", f"/v1.41/containers/{n}/attach?{query}").allowed, query)
        self.assertFalse(proxy.decide("POST", "/v1.41/containers/backend/attach?stream=1&stdin=1").allowed)
        self.assertFalse(proxy.decide("POST", f"/v1.41/containers/{n}/attach?stream=1&stdin=1", b"x").allowed)

    def test_story_251_only_the_validation_harness_may_replace_the_entrypoint(self):
        def allowed(**fields):
            return proxy.decide("POST", f"/containers/create?name={name()}", body(dict(valid_create(), **fields))).allowed
        self.assertTrue(allowed(Entrypoint=proxy.VALIDATION_ENTRYPOINT, OpenStdin=True, StdinOnce=True))
        self.assertFalse(allowed(Entrypoint=["sh", "-c", "id"]))
        self.assertFalse(allowed(Entrypoint=["python3", "/tmp/x.py"]))
        self.assertFalse(allowed(OpenStdin=True))  # sans StdinOnce
        self.assertFalse(allowed(Tty=True))

    def test_exec_is_refused(self):
        n = name()
        self.assertFalse(proxy.decide("POST", f"/v1.41/containers/{n}/exec", body({"Cmd": ["sh"]})).allowed)
        self.assertFalse(proxy.decide("POST", "/v1.41/exec/abc/start", body({})).allowed)

    def test_creating_a_volume_is_refused(self):
        self.assertFalse(proxy.decide("POST", "/v1.41/volumes/create", body({"Name": "x"})).allowed)
        self.assertFalse(proxy.decide("POST", f"/containers/create?name={name()}",
                                      body(dict(valid_create(), Volumes={"/data": {}}))).allowed)
        for key, value in [("Binds", ["/:/host"]), ("Mounts", [{"Type": "volume", "Target": "/x"}]),
                           ("VolumesFrom", ["backend"])]:
            decision = proxy.decide("POST", f"/containers/create?name={name()}", body(valid_create(**{key: value})))
            self.assertFalse(decision.allowed, key)
            self.assertIn(key, decision.reason)

    def test_privileged_mode_and_added_capabilities_are_refused(self):
        decision = proxy.decide("POST", f"/containers/create?name={name()}", body(valid_create(Privileged=True)))
        self.assertFalse(decision.allowed)
        self.assertIn("privileged", decision.reason)
        self.assertFalse(proxy.decide("POST", f"/containers/create?name={name()}", body(valid_create(CapAdd=["SYS_ADMIN"]))).allowed)
        self.assertFalse(proxy.decide("POST", f"/containers/create?name={name()}", body(valid_create(PidMode="host"))).allowed)
        self.assertFalse(proxy.decide("POST", f"/containers/create?name={name()}",
                                      body(valid_create(SecurityOpt=["seccomp=unconfined"]))).allowed)

    def test_the_create_body_must_keep_every_isolation_limit(self):
        def refused(payload):
            return not proxy.decide("POST", f"/containers/create?name={name()}", body(payload)).allowed
        self.assertTrue(refused(dict(valid_create(), Image="alpine:latest")))
        self.assertTrue(refused(dict(valid_create(), User="0")))
        self.assertTrue(refused(dict(valid_create(), User="")))
        self.assertTrue(refused(dict(valid_create(), NetworkDisabled=False)))
        self.assertTrue(refused(valid_create(NetworkMode="bridge")))
        self.assertTrue(refused(valid_create(ReadonlyRootfs=False)))
        self.assertTrue(refused(valid_create(MemorySwap=-1)))
        self.assertTrue(refused(valid_create(PidsLimit=0)))
        self.assertTrue(refused(valid_create(NanoCpus=None)))
        self.assertFalse(refused(valid_create()))

    def test_other_containers_and_endpoints_are_out_of_reach(self):
        for method, path in [("DELETE", "/v1.41/containers/learn-ai-backend-1"), ("POST", "/v1.41/containers/mongo/start"),
                             ("GET", "/v1.41/containers/json"), ("GET", f"/v1.41/containers/{name()}/json"),
                             ("POST", f"/v1.41/containers/{name()}/kill"), ("POST", "/v1.41/images/create?fromImage=x"),
                             ("GET", "/v1.41/info"), ("POST", "/v1.41/networks/create"), ("GET", "/_ping"),
                             ("POST", f"/v1.41/containers/{name()}/archive"), ("PUT", f"/v1.41/containers/{name()}/archive")]:
            self.assertFalse(proxy.decide(method, path).allowed, f"{method} {path}")
        self.assertFalse(proxy.decide("POST", "/containers/create?name=backend", body(valid_create())).allowed)
        self.assertFalse(proxy.decide("POST", "/containers/create", body(valid_create())).allowed)
        self.assertFalse(proxy.decide("POST", f"/containers/create?name={name()}", b"not json").allowed)


class FakeDocker(ThreadingMixIn, UnixStreamServer):
    daemon_threads = True


class FakeDockerHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    calls = []

    def log_message(self, *args):
        pass

    def answer(self, status, payload=None, raw=None):
        data = raw if raw is not None else (json.dumps(payload).encode() if payload is not None else b"")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    stdin = []

    def handle_any(self):
        if "/attach" in self.path:
            FakeDockerHandler.calls.append((self.command, self.path, b""))
            self.wfile.write(b"HTTP/1.1 101 UPGRADED\r\nContent-Type: application/vnd.docker.raw-stream\r\n"
                             b"Connection: Upgrade\r\nUpgrade: tcp\r\n\r\n")
            self.wfile.flush()
            received = b""
            while True:
                chunk = self.rfile.read1(65536)
                if not chunk:
                    break
                received += chunk
            FakeDockerHandler.stdin.append(received)
            self.close_connection = True
            return
        length = int(self.headers.get("Content-Length") or 0)
        data = self.rfile.read(length) if length else b""
        FakeDockerHandler.calls.append((self.command, self.path, data))
        if self.path == "/_ping":
            self.answer(200, raw=b"OK")
        elif self.path.endswith("/logs?stdout=1&stderr=1"):
            frame = b"\x01\x00\x00\x00\x00\x00\x00\x03ok\n"
            self.answer(200, raw=frame)
        elif "/create" in self.path:
            self.answer(201, {"Id": "abc", "Warnings": []})
        elif self.path.endswith("/wait"):
            self.answer(200, {"StatusCode": 0})
        else:
            self.answer(204)

    do_GET = do_POST = do_DELETE = handle_any

    # BaseHTTPRequestHandler attend une adresse client (couple) : un socket Unix n'en a pas.
    def address_string(self):
        return "unix"


class ProxyServerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.socket_path = os.path.join(cls.tmp.name, "docker.sock")
        cls.fake = FakeDocker(cls.socket_path, FakeDockerHandler)
        threading.Thread(target=cls.fake.serve_forever, daemon=True).start()
        ready = threading.Event()
        holder = {}

        def on_ready(server):
            holder["server"] = server
            ready.set()

        threading.Thread(target=proxy.serve, args=("127.0.0.1:0", cls.socket_path, IMAGE, 10.0, on_ready),
                         daemon=True).start()
        ready.wait(5)
        cls.server = holder["server"]
        cls.port = cls.server.server_address[1]

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.fake.shutdown()
        cls.fake.server_close()
        cls.tmp.cleanup()

    def request(self, method, path, payload=None):
        connection = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        data = json.dumps(payload).encode() if payload is not None else None
        connection.request(method, path, body=data, headers={"Content-Type": "application/json"} if data else {})
        response = connection.getresponse()
        try:
            return response.status, response.read()
        finally:
            connection.close()

    def test_health_is_served_locally_and_reports_the_engine(self):
        status, data = self.request("GET", "/healthz")
        self.assertEqual(status, 200)
        payload = json.loads(data)
        self.assertEqual(payload["status"], "UP")
        self.assertTrue(payload["upstream"])
        self.assertEqual(proxy.healthcheck(f"127.0.0.1:{self.port}"), 0)

    def test_allowed_operations_reach_the_engine_and_stream_back(self):
        n = name()
        FakeDockerHandler.calls.clear()
        self.assertEqual(self.request("POST", f"/v1.41/containers/create?name={n}", valid_create())[0], 201)
        self.assertEqual(self.request("POST", f"/v1.41/containers/{n}/start")[0], 204)
        self.assertEqual(json.loads(self.request("POST", f"/v1.41/containers/{n}/wait")[1]), {"StatusCode": 0})
        status, data = self.request("GET", f"/v1.41/containers/{n}/logs?stdout=1&stderr=1")
        self.assertEqual((status, data[8:]), (200, b"ok\n"))
        self.assertEqual(self.request("DELETE", f"/v1.41/containers/{n}?force=1")[0], 204)
        self.assertEqual([c[0] for c in FakeDockerHandler.calls], ["POST", "POST", "POST", "GET", "DELETE"])

    def test_story_251_stdin_is_relayed_through_an_attached_connection(self):
        n = name()
        FakeDockerHandler.stdin.clear()
        sock = socket.create_connection(("127.0.0.1", self.port), timeout=5)
        try:
            sock.sendall(f"POST /v1.41/containers/{n}/attach?stream=1&stdin=1 HTTP/1.1\r\nHost: proxy\r\n"
                         "Connection: Upgrade\r\nUpgrade: tcp\r\n\r\n".encode())
            head = b""
            while b"\r\n\r\n" not in head:
                head += sock.recv(1024)
            self.assertTrue(head.startswith(b"HTTP/1.1 101"), head)
            sock.sendall(b"abc123\n")
            sock.shutdown(socket.SHUT_WR)
            while sock.recv(1024):
                pass
        finally:
            sock.close()
        for _ in range(50):
            if FakeDockerHandler.stdin:
                break
            threading.Event().wait(0.05)
        self.assertEqual(FakeDockerHandler.stdin, [b"abc123\n"])

    def test_exec_volumes_and_privileged_are_refused_before_reaching_the_engine(self):
        FakeDockerHandler.calls.clear()
        n = name()
        for method, path, payload in [("POST", f"/v1.41/containers/{n}/exec", {"Cmd": ["sh"]}),
                                      ("POST", "/v1.41/volumes/create", {"Name": "stolen"}),
                                      ("POST", f"/v1.41/containers/create?name={n}", valid_create(Privileged=True))]:
            status, data = self.request(method, path, payload)
            self.assertEqual(status, 403, path)
            self.assertIn("Blocked by the docker proxy", json.loads(data)["message"])
        self.assertEqual(FakeDockerHandler.calls, [])

    def test_a_missing_engine_gives_502_and_an_unhealthy_upstream(self):
        handler = proxy.make_handler(os.path.join(self.tmp.name, "absent.sock"), IMAGE, 2.0)
        server = ThreadingHTTPServer(("127.0.0.1", 0), handler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            port = server.server_address[1]
            connection = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
            connection.request("POST", f"/v1.41/containers/{name()}/start")
            self.assertEqual(connection.getresponse().status, 502)
            connection.close()
            connection = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
            connection.request("GET", "/healthz")
            self.assertFalse(json.loads(connection.getresponse().read())["upstream"])
            connection.close()
        finally:
            server.shutdown()
            server.server_close()


@unittest.skipUnless(os.environ.get("DOCKER_PROXY_REAL_URL"), "DOCKER_PROXY_REAL_URL absent (vrai proxy relié au vrai Docker)")
class RealDockerProxyTest(unittest.TestCase):
    """Même contrôle contre un VRAI proxy relié au VRAI moteur Docker (scripts/python-runner-isolation-tests.sh)."""

    def request(self, method, path, payload=None):
        url = os.environ["DOCKER_PROXY_REAL_URL"].rstrip("/").split("://", 1)[1]
        host, port = url.rsplit(":", 1)
        connection = http.client.HTTPConnection(host, int(port), timeout=10)
        data = json.dumps(payload).encode() if payload is not None else None
        connection.request(method, path, body=data, headers={"Content-Type": "application/json"} if data else {})
        response = connection.getresponse()
        return response.status, response.read()

    def test_exec_volume_creation_and_privileged_are_refused_by_the_real_proxy(self):
        n = name()
        self.assertEqual(self.request("POST", f"/v1.41/containers/{n}/exec", {"Cmd": ["sh"]})[0], 403)
        self.assertEqual(self.request("POST", "/v1.41/volumes/create", {"Name": "learnai-stolen"})[0], 403)
        self.assertEqual(self.request("POST", f"/v1.41/containers/create?name={n}", valid_create(Privileged=True))[0], 403)
        self.assertEqual(self.request("GET", "/v1.41/containers/json?all=1")[0], 403)
        status, data = self.request("GET", "/healthz")
        self.assertEqual(status, 200)
        self.assertTrue(json.loads(data)["upstream"])


if __name__ == "__main__":
    unittest.main()
