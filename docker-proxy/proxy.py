"""Proxy RESTREINT du socket Docker (story #248).

Seul service qui monte /var/run/docker.sock. Il écoute en HTTP sur le réseau interne runner-docker (seul membre
avec runner-service) et ne relaie QUE 5 opérations de l'API Docker Engine, sur des conteneurs dont le nom suit
« learnai-run-<uuid> » :
  POST   /containers/create?name=learnai-run-…   (corps contrôlé : image autorisée, aucun réseau, lecture seule,
                                                  non root, aucun volume/montage/périphérique, ni privileged, ni
                                                  capacité ajoutée, limites mémoire/processus/CPU présentes)
  POST   /containers/<nom>/start
  POST   /containers/<nom>/wait
  GET    /containers/<nom>/logs
  DELETE /containers/<nom>
  POST   /containers/<nom>/attach?stream=1&stdin=1   (story #251 : ENTRÉE STANDARD seulement, connexion détournée
                                                  relayée telle quelle : le jeton de validation est écrit sur stdin)
Le corps de création n'admet comme Entrypoint que celui de l'image (absent) ou le harnais de validation
(VALIDATION_ENTRYPOINT) ; une entrée standard ouverte doit être à usage unique (StdinOnce), sans terminal.
Tout le reste (exec, volumes, images, réseaux, liste, inspect, kill…) => 403 JSON « Blocked by the docker proxy ».
GET /healthz est servi localement (jamais relayé) : {status, upstream}.

Bibliothèque standard seulement. Décision pure : `decide(method, path, body)` (testée sans Docker).
"""
import argparse
import http.client
import json
import os
import re
import socket
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

VERSION_PREFIX = r"(?:/v[0-9]+\.[0-9]+)?"
NAME = r"learnai-run-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
NAME_RE = re.compile(r"^" + NAME + r"$")
ALLOWED = [
    ("POST", re.compile(r"^" + VERSION_PREFIX + r"/containers/create$"), "create"),
    ("POST", re.compile(r"^" + VERSION_PREFIX + r"/containers/(" + NAME + r")/start$"), "start"),
    ("POST", re.compile(r"^" + VERSION_PREFIX + r"/containers/(" + NAME + r")/wait$"), "wait"),
    ("GET", re.compile(r"^" + VERSION_PREFIX + r"/containers/(" + NAME + r")/logs$"), "logs"),
    ("DELETE", re.compile(r"^" + VERSION_PREFIX + r"/containers/(" + NAME + r")$"), "delete"),
    ("POST", re.compile(r"^" + VERSION_PREFIX + r"/containers/(" + NAME + r")/attach$"), "attach"),
]
# Story #251 : seule requête d'attachement admise (entrée standard, sans sortie ni journal).
ATTACH_QUERY = {"stream": ["1"], "stdin": ["1"]}
VALIDATION_ENTRYPOINT = ["python3", "-I", "-B", "/opt/learnai/validate.py"]
MAX_ATTACH_HEAD_BYTES = 16 * 1024
OPERATIONS = tuple(op for _, _, op in ALLOWED)
MAX_BODY_BYTES = 1024 * 1024
DEFAULT_IMAGE = "learnai-python-runner:1.7.0"
NON_ROOT_USER = re.compile(r"^[1-9][0-9]*(:[1-9][0-9]*)?$")
FORBIDDEN_HOST_KEYS = ("Binds", "Mounts", "VolumesFrom", "Devices", "DeviceRequests", "DeviceCgroupRules", "CapAdd",
                       "Links", "PortBindings", "Sysctls", "CgroupParent", "VolumeDriver", "ExtraHosts", "Runtime")
HOST_NAMESPACES = ("PidMode", "IpcMode", "UTSMode", "UsernsMode", "CgroupnsMode")


class Decision:
    def __init__(self, allowed, operation=None, reason=None):
        self.allowed = allowed
        self.operation = operation
        self.reason = reason

    def __repr__(self):
        return f"Decision({self.allowed}, {self.operation}, {self.reason})"


def refuse(reason):
    return Decision(False, reason=reason)


def operation_of(method, path):
    for allowed_method, pattern, operation in ALLOWED:
        if method == allowed_method and pattern.match(path):
            return operation
    return None


def create_problems(body, image):
    """Raisons de refuser un corps de création de conteneur (liste vide = acceptable)."""
    if not isinstance(body, dict):
        return ["body must be a JSON object"]
    problems = []
    if body.get("Image") != image:
        problems.append(f"image must be {image}")
    if body.get("Volumes"):
        problems.append("volumes are forbidden")
    if body.get("ExposedPorts"):
        problems.append("exposed ports are forbidden")
    entrypoint = body.get("Entrypoint")
    if entrypoint is not None and entrypoint != VALIDATION_ENTRYPOINT:
        problems.append("Entrypoint must be the image's or the validation harness")
    if body.get("Tty"):
        problems.append("a terminal (Tty) is forbidden")
    if body.get("OpenStdin") and body.get("StdinOnce") is not True:
        problems.append("an open stdin must be StdinOnce")
    if body.get("NetworkDisabled") is not True:
        problems.append("NetworkDisabled must be true")
    user = str(body.get("User") or "")
    if not NON_ROOT_USER.match(user):
        problems.append("a non-root numeric User is required")
    host = body.get("HostConfig")
    if not isinstance(host, dict):
        return problems + ["HostConfig is required"]
    if host.get("Privileged"):
        problems.append("privileged mode is forbidden")
    for key in FORBIDDEN_HOST_KEYS:
        if host.get(key):
            problems.append(f"HostConfig.{key} is forbidden")
    for key in HOST_NAMESPACES:
        value = str(host.get(key) or "")
        if value == "host" or value.startswith("container:"):
            problems.append(f"HostConfig.{key} must stay private")
    if host.get("NetworkMode") != "none":
        problems.append("HostConfig.NetworkMode must be none")
    if host.get("ReadonlyRootfs") is not True:
        problems.append("HostConfig.ReadonlyRootfs must be true")
    for option in host.get("SecurityOpt") or []:
        if "unconfined" in str(option):
            problems.append("unconfined security options are forbidden")
    memory = host.get("Memory") or 0
    if not memory or memory <= 0:
        problems.append("HostConfig.Memory is required")
    elif host.get("MemorySwap") != memory:
        problems.append("HostConfig.MemorySwap must equal Memory (no swap)")
    if not host.get("PidsLimit") or host.get("PidsLimit") <= 0:
        problems.append("HostConfig.PidsLimit is required")
    if not host.get("NanoCpus") or host.get("NanoCpus") <= 0:
        problems.append("HostConfig.NanoCpus is required")
    return problems


def decide(method, target, body=b"", image=DEFAULT_IMAGE):
    """Décision PURE pour une requête (méthode, chemin+requête, corps brut)."""
    parts = urlsplit(target)
    path = parts.path
    operation = operation_of(method, path)
    if operation is None:
        return refuse(f"{method} {path} is not one of {', '.join(OPERATIONS)} on a learnai-run container")
    if operation == "create":
        names = parse_qs(parts.query).get("name", [])
        if len(names) != 1 or not NAME_RE.match(names[0]):
            return refuse("create needs a name learnai-run-<uuid>")
        if len(body) > MAX_BODY_BYTES:
            return refuse("create body too large")
        try:
            parsed = json.loads(body.decode("utf-8") or "null")
        except (UnicodeDecodeError, ValueError):
            return refuse("create body must be JSON")
        problems = create_problems(parsed, image)
        if problems:
            return refuse("; ".join(problems))
    elif operation == "attach":
        if parse_qs(parts.query) != ATTACH_QUERY:
            return refuse("attach is allowed for stdin only (stream=1&stdin=1)")
        if body:
            return refuse("attach takes no body")
    elif body and operation != "create":
        if len(body) > MAX_BODY_BYTES:
            return refuse("body too large")
    return Decision(True, operation)


class UnixHTTPConnection(http.client.HTTPConnection):
    def __init__(self, socket_path, timeout):
        super().__init__("localhost", timeout=timeout)
        self.socket_path = socket_path

    def connect(self):
        sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        sock.settimeout(self.timeout)
        sock.connect(self.socket_path)
        self.sock = sock


def upstream_available(socket_path, timeout=2.0):
    try:
        connection = UnixHTTPConnection(socket_path, timeout)
        connection.request("GET", "/_ping")
        ok = connection.getresponse().status == 200
        connection.close()
        return ok
    except OSError:
        return False


def make_handler(socket_path, image, upstream_timeout):
    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.0"
        server_version = "learnai-docker-proxy"

        def log_message(self, fmt, *args):  # journal sobre : méthode, chemin, décision
            sys.stderr.write("docker-proxy: " + (fmt % args) + "\n")

        def send_json(self, status, payload):
            data = json.dumps(payload).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(data)

        def read_body(self):
            length = int(self.headers.get("Content-Length") or 0)
            if length > MAX_BODY_BYTES:
                return None
            return self.rfile.read(length) if length > 0 else b""

        def handle_any(self):
            if self.command == "GET" and urlsplit(self.path).path == "/healthz":
                self.send_json(200, {"status": "UP", "upstream": upstream_available(socket_path),
                                     "operations": list(OPERATIONS), "image": image})
                return
            body = self.read_body()
            if body is None:
                self.send_json(403, {"message": "Blocked by the docker proxy: body too large"})
                return
            decision = decide(self.command, self.path, body, image)
            if not decision.allowed:
                self.log_message("refused %s %s: %s", self.command, self.path, decision.reason)
                self.send_json(403, {"message": "Blocked by the docker proxy: " + decision.reason})
                return
            if decision.operation == "attach":
                self.forward_attach()
            else:
                self.forward(body)

        def forward_attach(self):
            """Story #251 : relaie une connexion détournée (101 UPGRADED) dans les deux sens jusqu'à sa fermeture."""
            self.close_connection = True
            try:
                upstream = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
                upstream.settimeout(upstream_timeout)
                upstream.connect(socket_path)
                upstream.sendall(("POST " + self.path + " HTTP/1.1\r\nHost: docker\r\nConnection: Upgrade\r\n"
                                  "Upgrade: tcp\r\nContent-Length: 0\r\n\r\n").encode("ascii"))
                head = b""
                while b"\r\n\r\n" not in head:
                    chunk = upstream.recv(4096)
                    if not chunk or len(head) > MAX_ATTACH_HEAD_BYTES:
                        raise OSError("incomplete attach answer")
                    head += chunk
            except OSError as error:
                self.send_json(502, {"message": f"Docker engine unavailable: {error.__class__.__name__}"})
                return
            try:
                self.wfile.write(head)
                self.wfile.flush()
                if not head.split(b"\r\n", 1)[0].split(b" ")[1:2] in ([b"101"], [b"200"]):
                    return

                def downstream():
                    try:
                        while True:
                            data = upstream.recv(65536)
                            if not data:
                                break
                            self.wfile.write(data)
                            self.wfile.flush()
                    except OSError:
                        pass

                pump = threading.Thread(target=downstream, daemon=True)
                pump.start()
                while True:
                    data = self.rfile.read1(65536)
                    if not data:
                        break
                    upstream.sendall(data)
                upstream.shutdown(socket.SHUT_WR)  # fin de l'entrée standard du conteneur
                pump.join(upstream_timeout)
            except OSError:
                pass
            finally:
                upstream.close()

        def forward(self, body):
            try:
                connection = UnixHTTPConnection(socket_path, upstream_timeout)
                headers = {"Host": "docker"}
                if body or self.command in ("POST", "PUT"):
                    headers["Content-Type"] = "application/json"
                    headers["Content-Length"] = str(len(body))
                connection.request(self.command, self.path, body=body or None, headers=headers)
                response = connection.getresponse()
            except OSError as error:
                self.send_json(502, {"message": f"Docker engine unavailable: {error.__class__.__name__}"})
                return
            try:
                self.send_response(response.status)
                for name in ("Content-Type", "Content-Length"):
                    value = response.getheader(name)
                    if value is not None:
                        self.send_header(name, value)
                self.send_header("Connection", "close")
                self.end_headers()
                while True:
                    chunk = response.read1(65536)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    self.wfile.flush()
            except OSError:
                pass  # client parti (délai du service d'exécution) : la connexion amont est fermée ci-dessous
            finally:
                connection.close()

        do_GET = do_POST = do_PUT = do_DELETE = do_HEAD = do_PATCH = handle_any

    return Handler


def serve(listen, socket_path, image, upstream_timeout=60.0, ready=None):
    host, port = listen.rsplit(":", 1)
    server = ThreadingHTTPServer((host, int(port)), make_handler(socket_path, image, upstream_timeout))
    server.daemon_threads = True
    if ready is not None:
        ready(server)
    server.serve_forever()


def healthcheck(listen):
    host, port = listen.rsplit(":", 1)
    try:
        connection = http.client.HTTPConnection("127.0.0.1" if host in ("0.0.0.0", "") else host, int(port), timeout=3)
        try:
            connection.request("GET", "/healthz")
            return 0 if connection.getresponse().status == 200 else 1
        finally:
            connection.close()
    except OSError:
        return 1


def main(argv=None):
    parser = argparse.ArgumentParser(description="Restricted Docker socket proxy (learn AI python runner)")
    parser.add_argument("--listen", default=os.environ.get("DOCKER_PROXY_LISTEN", "0.0.0.0:2375"))
    parser.add_argument("--upstream", default=os.environ.get("DOCKER_PROXY_UPSTREAM", "/var/run/docker.sock"))
    parser.add_argument("--image", default=os.environ.get("DOCKER_PROXY_IMAGE", DEFAULT_IMAGE))
    parser.add_argument("--healthcheck", action="store_true")
    args = parser.parse_args(argv)
    if args.healthcheck:
        return healthcheck(args.listen)
    print(f"docker-proxy: listening on {args.listen}, upstream {args.upstream}, image {args.image}, "
          f"operations {', '.join(OPERATIONS)}", file=sys.stderr, flush=True)
    serve(args.listen, args.upstream, args.image)
    return 0


if __name__ == "__main__":
    sys.exit(main())
