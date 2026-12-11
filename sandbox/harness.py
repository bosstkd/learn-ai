"""Exécute le code Python d'un apprenant puis les tests d'un exercice (story #61), dans un processus jetable.

Lancé par sandbox_server.py (`python3 -I -S -B harness.py`), répertoire de travail = dossier temporaire vide, demande
JSON sur l'entrée standard : {"code": str, "tests": [{"name": str, "code": str}], "timeoutSeconds": int}.
Écrit sur la sortie standard une ligne JSON par événement : {"event": "start"}, {"event": "test", ...} par test,
puis {"event": "done", ...}. Le serveur tue le processus au-delà du délai et garde les tests déjà terminés.

Défense en profondeur (la frontière principale reste le conteneur sans réseau, en lecture seule, sans privilèges) :
- limites du noyau (setrlimit) : CPU, mémoire, taille de fichier, descripteurs, AUCUN nouveau processus ni fil ;
- crochet d'audit (PEP 578) installé AVANT le code de l'apprenant et inaccessible ensuite : refuse réseau (sockets),
  processus (system, exec, spawn, fork, kill), ctypes, tout import d'un module non préchargé, tout fichier hors du
  dossier de travail (lecture comprise : /etc/passwd...), l'introspection des cadres et du ramasse-miettes qui
  permettrait d'atteindre l'interpréteur hôte.
Le score n'est PAS une preuve infalsifiable (l'apprenant peut tricher contre lui-même, par ex. un objet dont __eq__
renvoie toujours vrai) : il ne valide jamais un cours.
"""

import io
import json
import os
import resource
import sys

# Modules de la bibliothèque standard utilisables par l'apprenant : chargés AVANT le crochet (après lui, tout import
# d'un module absent de sys.modules est refusé : pas de socket, subprocess, ctypes, urllib...).
ALLOWED_MODULES = (
    "abc", "array", "bisect", "cmath", "collections", "collections.abc", "contextlib", "copy", "dataclasses",
    "datetime", "decimal", "enum", "fractions", "functools", "heapq", "itertools", "json", "math", "numbers",
    "operator", "random", "re", "statistics", "string", "textwrap", "time", "typing", "unicodedata", "_strptime",
    "encodings.utf_16", "encodings.utf_32", "encodings.latin_1", "encodings.ascii",
)

MAX_CAPTURED_OUTPUT = 4000
MAX_MESSAGE = 500
MEMORY_LIMIT_BYTES = 512 * 1024 * 1024
FILE_SIZE_LIMIT_BYTES = 1024 * 1024
OPEN_FILES_LIMIT = 32

# Événements d'audit toujours refusés (préfixes) après l'installation du crochet.
BLOCKED_PREFIXES = (
    "socket.", "subprocess.", "ctypes.", "os.system", "os.exec", "os.posix_spawn", "os.spawn", "os.fork",
    "os.forkpty", "os.kill", "os.killpg", "os.chdir", "os.fchdir", "os.chroot", "os.symlink", "os.link",
    "os.setuid", "os.setgid", "os.setgroups", "os.chown", "os.chflags", "os.setxattr", "os.removexattr",
    "os.startfile", "os.add_dll_directory", "pty.", "webbrowser.", "urllib.", "http.", "ftplib.", "smtplib.",
    "poplib.", "imaplib.", "nntplib.", "telnetlib.", "gc.get_objects", "gc.get_referrers", "gc.get_referents",
    "sys._current_frames", "sys.monitoring", "sys.setprofile", "sys.settrace", "cpython.", "resource.setrlimit",
    "import", "mmap.", "fcntl.", "syslog.", "winreg.", "msvcrt.", "sqlite3.", "shutil.",
)
# Événements portant un chemin : autorisés seulement dans le dossier de travail.
PATH_EVENTS = frozenset((
    "open", "os.listdir", "os.scandir", "os.remove", "os.rename", "os.rmdir", "os.mkdir", "os.chmod",
    "os.truncate", "os.utime", "glob.glob", "glob.glob/2", "os.walk", "os.fwalk", "pathlib.Path.glob",
    "pathlib.Path.rglob", "tempfile.mkstemp", "tempfile.mkdtemp",
))
# Attributs donnant accès aux cadres d'exécution (donc à l'hôte : variables du harnais, crochet).
BLOCKED_ATTRIBUTES = frozenset(("tb_frame", "gi_frame", "cr_frame", "ag_frame", "f_back", "f_globals",
                                "f_locals", "f_builtins"))
BLOCKED_SET_ATTRIBUTES = frozenset(("__code__", "__globals__", "__closure__", "__builtins__"))


class SandboxViolation(PermissionError):
    """Opération interdite par le bac à sable (réseau, fichier système, processus...)."""


class FrameAccessBlocked(SandboxViolation, ValueError):
    """sys._getframe refusé : ValueError aussi, comme une pile trop courte (namedtuple, Enum, typing s'en accommodent)."""


def set_limits(timeout_seconds):
    """Limites du noyau du processus courant (et de tout ce qu'il tenterait de lancer)."""
    cpu = max(1, int(timeout_seconds) + 1)
    for limit, value in ((resource.RLIMIT_CPU, cpu), (resource.RLIMIT_AS, MEMORY_LIMIT_BYTES),
                         (resource.RLIMIT_FSIZE, FILE_SIZE_LIMIT_BYTES), (resource.RLIMIT_NOFILE, OPEN_FILES_LIMIT),
                         (resource.RLIMIT_CORE, 0), (resource.RLIMIT_NPROC, 0)):
        try:
            resource.setrlimit(limit, (value, value))
        except (ValueError, OSError):
            # limite dure déjà plus basse (ou non abaissable ici) : on garde la plus stricte possible
            soft, hard = resource.getrlimit(limit)
            if hard != resource.RLIM_INFINITY and value > hard:
                continue
            raise


def make_hook(workdir):
    """Crochet d'audit : n'utilise QUE des valeurs immuables capturées ici (rien que l'apprenant puisse modifier)."""
    prefix = workdir.rstrip("/") + "/"
    blocked = BLOCKED_PREFIXES
    path_events = PATH_EVENTS
    blocked_attrs = BLOCKED_ATTRIBUTES
    blocked_set_attrs = BLOCKED_SET_ATTRIBUTES
    violation = SandboxViolation
    frame_blocked = FrameAccessBlocked
    _str, _bytes, _int, _isinstance, _fspath = str, bytes, int, isinstance, os.fspath

    def inside(path):
        if _isinstance(path, _int):
            return True  # descripteur déjà ouvert (sorties standard, fichier du dossier de travail)
        try:
            path = _fspath(path)
        except TypeError:
            return False
        if _isinstance(path, _bytes):
            try:
                path = path.decode("utf-8")
            except UnicodeDecodeError:
                return False
        if not _isinstance(path, _str) or "\x00" in path:
            return False
        if ".." in path.split("/"):
            return False
        # chemin relatif : résolu dans le dossier de travail (changement de dossier interdit, liens interdits)
        return not path.startswith("/") or path.startswith(prefix) or path == prefix[:-1]

    def hook(event, args):
        if event == "sys._getframe":
            raise frame_blocked("Blocked by the sandbox: frame introspection")
        if event == "import":
            raise violation("Blocked by the sandbox: module " + _str(args[0] if args else "") + " is not available")
        if event.startswith(blocked):
            raise violation("Blocked by the sandbox: " + event)
        if event in path_events:
            if not args or not inside(args[0]):
                raise violation("Blocked by the sandbox: file access outside the exercise folder")
            if event in ("os.rename",) and (len(args) < 2 or not inside(args[1])):
                raise violation("Blocked by the sandbox: file access outside the exercise folder")
        elif event == "object.__getattr__":
            if len(args) > 1 and args[1] in blocked_attrs:
                raise violation("Blocked by the sandbox: frame introspection")
        elif event == "object.__setattr__":
            if len(args) > 1 and args[1] in blocked_set_attrs:
                raise violation("Blocked by the sandbox: code replacement")

    return hook


class CappedOutput(io.TextIOBase):
    """Sortie de print() de l'apprenant, tronquée (jamais transmise telle quelle au processus parent)."""

    def __init__(self, limit):
        self._parts = []
        self._size = 0
        self._limit = limit
        self.truncated = False

    def writable(self):
        return True

    def write(self, text):
        text = str(text)
        room = self._limit - self._size
        if room > 0:
            self._parts.append(text[:room])
            self._size += min(len(text), room)
        if len(text) > max(room, 0):
            self.truncated = True
        return len(text)

    def value(self):
        return "".join(self._parts)


def describe(error):
    """Message court d'une exception (sans traceback : les cadres sont inaccessibles après le crochet)."""
    name = type(error).__name__
    if isinstance(error, SyntaxError):
        line = f" (line {error.lineno})" if error.lineno else ""
        return f"{name}: {error.msg}{line}"[:MAX_MESSAGE]
    text = str(error)
    return (f"{name}: {text}" if text else name)[:MAX_MESSAGE]


def main():
    write = os.write
    dumps = json.dumps
    out = os.dup(1)
    request = json.loads(sys.stdin.read() or "{}")
    code = request.get("code", "")
    tests = request.get("tests", [])
    timeout = request.get("timeoutSeconds", 10)

    def emit(payload):
        write(out, (dumps(payload) + "\n").encode("utf-8"))

    for name in ALLOWED_MODULES:
        __import__(name)
    workdir = os.getcwd()
    set_limits(timeout)
    # Sorties standard du processus fermées pour l'apprenant : ses print() vont dans une mémoire tronquée.
    devnull = os.open(os.devnull, os.O_WRONLY)
    os.dup2(devnull, 1)
    os.dup2(devnull, 2)
    os.close(devnull)
    captured = CappedOutput(MAX_CAPTURED_OUTPUT)
    sys.stdout = captured
    sys.stderr = captured
    sys.stdin = io.StringIO("")
    import builtins
    builtins_dict = builtins.__dict__
    pristine_builtins = dict(builtins_dict)
    restore_clear, restore_update = builtins_dict.clear, builtins_dict.update

    def restore_builtins():
        # le code de l'apprenant a pu remplacer des fonctions natives (isinstance...) : le harnais les retrouve
        restore_clear()
        restore_update(pristine_builtins)
    compile_code = compile
    execute = exec
    describe_error = describe
    total = len(tests)
    emit({"event": "start", "total": total})

    sys.addaudithook(make_hook(workdir))

    namespace = {"__name__": "__exercise__", "__builtins__": dict(pristine_builtins)}
    learner_error = None
    try:
        execute(compile_code(code, "<exercise>", "exec"), namespace)
    except BaseException as error:  # noqa: BLE001 - toute erreur du code de l'apprenant est rapportée
        restore_builtins()
        learner_error = describe_error(error)
    restore_builtins()

    passed = 0
    for index, test in enumerate(tests):
        name = str(test.get("name", f"test {index + 1}"))
        if learner_error is not None:
            emit({"event": "test", "index": index, "name": name, "passed": False,
                  "message": "Your code did not run: " + learner_error})
            continue
        scope = dict(namespace)
        scope["__builtins__"] = dict(pristine_builtins)
        try:
            execute(compile_code(str(test.get("code", "")), "<test>", "exec"), scope)
            ok, message = True, ""
        except AssertionError as error:
            restore_builtins()
            ok, message = False, (str(error) or "The result is not the expected one.")[:MAX_MESSAGE]
        except BaseException as error:  # noqa: BLE001
            restore_builtins()
            ok, message = False, describe_error(error)
        restore_builtins()
        passed += 1 if ok else 0
        emit({"event": "test", "index": index, "name": name, "passed": ok, "message": message})

    emit({"event": "done", "passed": passed, "total": total, "error": learner_error,
          "output": captured.value(), "outputTruncated": captured.truncated})


if __name__ == "__main__":
    main()
