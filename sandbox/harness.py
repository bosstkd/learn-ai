"""Exécute le code Python d'un apprenant puis les tests d'un exercice (story #61), dans un processus jetable.

Lancé par sandbox_server.py (`python3 -I -S -B harness.py`), répertoire de travail = dossier temporaire vide, demande
JSON sur l'entrée standard : {"code": str, "tests": [{"name": str, "code": str}], "timeoutSeconds": int}.
Écrit sur la sortie standard une ligne JSON par événement : {"event": "start"}, {"event": "test", ...} par test,
puis {"event": "done", ...}. Le serveur tue le processus au-delà du délai et garde les tests déjà terminés.

Défense en profondeur (la frontière principale reste le conteneur sans réseau, en lecture seule, sans privilèges) :
- story #156 : ISOLATION DU NOYAU Landlock (sans privilège ni capacité : utilisable par l'uid 1001 du serveur) posée
  avant le code de l'apprenant : fichiers limités au dossier de travail (+ bibliothèque standard en lecture), donc
  file partagée (/var/lib/learnai-sandbox) et autres exécutions INACCESSIBLES même si le crochet d'audit était
  contourné ; TCP interdit (ABI >= 4) ; signaux et sockets abstraites hors du domaine interdits (ABI >= 6 : le
  serveur et les autres exécutions, de même uid, ne peuvent pas être tués). Mode `isolation` de la demande :
  "required" => rien n'est exécuté sans Landlock, "auto" => exécuté quand même (signalé), "off" => non posée ;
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


# --- Story #156 : Landlock (landlock(7)) ---
# Numéros d'appels système COMMUNS à toutes les architectures (table générique) : create_ruleset, add_rule,
# restrict_self.
LANDLOCK_CREATE_RULESET, LANDLOCK_ADD_RULE, LANDLOCK_RESTRICT_SELF = 444, 445, 446
LANDLOCK_CREATE_RULESET_VERSION = 1
LANDLOCK_RULE_PATH_BENEATH = 1
PR_SET_NO_NEW_PRIVS = 38
FS_EXECUTE, FS_WRITE_FILE, FS_READ_FILE, FS_READ_DIR = 1, 2, 4, 8
FS_ALL_V1 = (1 << 13) - 1  # execute .. make_sym
FS_REFER, FS_TRUNCATE, FS_IOCTL_DEV = 1 << 13, 1 << 14, 1 << 15
FS_READ_ONLY = FS_EXECUTE | FS_READ_FILE | FS_READ_DIR
NET_TCP = 1 | 2  # bind, connect
SCOPE_ALL = 1 | 2  # sockets UNIX abstraites, signaux
ISOLATION_MODES = ("auto", "required", "kernel", "off")
# Story #161 : gVisor (runtime runsc) remplace le noyau de l'hôte par le sien ; il n'offre pas Landlock mais annonce
# toujours cette version fixe dans /proc/version (pkg/sentry : Sysname/Release/Version du noyau simulé).
GVISOR_KERNEL_VERSION = "#1 SMP Sun Jan 10 15:06:54 PST 2016"


def gvisor_detected(proc_version):
    """Story #161 (pur) : le processus tourne-t-il dans le noyau simulé de gVisor ?"""
    return isinstance(proc_version, str) and GVISOR_KERNEL_VERSION in proc_version


def read_proc_version(path="/proc/version"):
    try:
        with open(path, encoding="utf-8") as source:
            return source.read(512)
    except OSError:
        return ""


def accepted_isolation(mode, isolation):
    """Story #161 (pur) : l'isolation obtenue satisfait-elle le mode ? `required` = Landlock ; `kernel` = Landlock
    ou noyau gVisor ; `auto`/`off` = toujours."""
    if mode == "required":
        return isolation.startswith("landlock")
    if mode == "kernel":
        return isolation.startswith(("landlock", "gvisor"))
    return True


def landlock_plan(abi):
    """Droits gérés selon la version (ABI) de Landlock (pur) : (fichiers, réseau, portées, taille de l'attribut).
    Tout droit géré sans règle qui l'accorde est INTERDIT."""
    if abi < 1:
        return None
    fs = FS_ALL_V1
    if abi >= 2:
        fs |= FS_REFER
    if abi >= 3:
        fs |= FS_TRUNCATE
    if abi >= 5:
        fs |= FS_IOCTL_DEV
    net = NET_TCP if abi >= 4 else 0
    scoped = SCOPE_ALL if abi >= 6 else 0
    size = 24 if abi >= 6 else (16 if abi >= 4 else 8)
    return fs, net, scoped, size


def _forget_ctypes():
    # le code de l'apprenant ne doit pas retrouver ctypes déjà chargé (un import refusé par le crochet suffit)
    for name in [m for m in sys.modules if m == "ctypes" or m.startswith(("ctypes.", "_ctypes"))]:
        del sys.modules[name]


def restrict_with_landlock(workdir, readable=()):
    """Pose Landlock sur ce processus (et ses descendants) : tout dans `workdir`, lecture seule dans `readable`,
    rien ailleurs. Renvoie "landlock-v<abi>" ou "none: <raison>" (jamais d'exception)."""
    try:
        import ctypes
    except ImportError:
        return "none: ctypes unavailable"
    try:
        c_long = ctypes.c_long
        libc = ctypes.CDLL(None, use_errno=True)
        syscall = libc.syscall
        syscall.restype = c_long
        abi = syscall(c_long(LANDLOCK_CREATE_RULESET), None, c_long(0), c_long(LANDLOCK_CREATE_RULESET_VERSION))
        if abi < 1:
            return f"none: Landlock unavailable (errno {ctypes.get_errno()})"
        fs, net, scoped, size = landlock_plan(abi)

        class RulesetAttr(ctypes.Structure):
            _fields_ = [("fs", ctypes.c_uint64), ("net", ctypes.c_uint64), ("scoped", ctypes.c_uint64)]

        class PathBeneath(ctypes.Structure):
            _pack_ = 1
            _fields_ = [("allowed", ctypes.c_uint64), ("parent_fd", ctypes.c_int32)]

        attr = RulesetAttr(fs, net, scoped)
        ruleset = syscall(c_long(LANDLOCK_CREATE_RULESET), ctypes.byref(attr), c_long(size), c_long(0))
        if ruleset < 0:
            return f"none: landlock_create_ruleset failed (errno {ctypes.get_errno()})"
        try:
            for path, rights in [(workdir, fs)] + [(p, FS_READ_ONLY) for p in readable]:
                if not os.path.isdir(path):
                    continue
                parent = os.open(path, os.O_PATH | os.O_CLOEXEC)
                try:
                    rule = PathBeneath(rights & fs, parent)
                    if syscall(c_long(LANDLOCK_ADD_RULE), c_long(ruleset), c_long(LANDLOCK_RULE_PATH_BENEATH),
                               ctypes.byref(rule), c_long(0)) != 0:
                        return f"none: landlock_add_rule failed (errno {ctypes.get_errno()})"
                finally:
                    os.close(parent)
            if libc.prctl(PR_SET_NO_NEW_PRIVS, c_long(1), c_long(0), c_long(0), c_long(0)) != 0:
                return f"none: no_new_privs refused (errno {ctypes.get_errno()})"
            if syscall(c_long(LANDLOCK_RESTRICT_SELF), c_long(ruleset), c_long(0)) != 0:
                return f"none: landlock_restrict_self failed (errno {ctypes.get_errno()})"
        finally:
            os.close(ruleset)
        return f"landlock-v{abi}"
    except (OSError, AttributeError, ValueError) as error:
        return f"none: {type(error).__name__}"
    finally:
        _forget_ctypes()


def standard_library_dirs():
    """Dossiers de la bibliothèque standard (lecture seule sous Landlock)."""
    return [os.path.dirname(os.__file__)]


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
    mode = request.get("isolation", "auto")
    mode = mode if mode in ISOLATION_MODES else "required"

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
    proc_version = read_proc_version()
    isolation = "off" if mode == "off" else restrict_with_landlock(workdir, standard_library_dirs())
    if isolation.startswith("none") and gvisor_detected(proc_version):
        # story #161 : pas de Landlock dans gVisor, mais le code de l'apprenant ne touche que le noyau simulé
        isolation = "gvisor (" + isolation + ")"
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
    emit({"event": "start", "total": total, "isolation": isolation})
    if not accepted_isolation(mode, isolation):
        # story #156 : isolation exigée mais impossible => le code de l'apprenant n'est PAS exécuté
        emit({"event": "done", "passed": 0, "total": total, "error": "Sandbox isolation unavailable: " + isolation,
              "output": "", "outputTruncated": False})
        return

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
