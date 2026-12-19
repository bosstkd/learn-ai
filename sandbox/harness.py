"""Exécute le code Python d'un apprenant puis les tests d'un exercice (story #61), dans un processus jetable.

Lancé par sandbox_server.py (`python3 -I -S -B harness.py`), répertoire de travail = dossier temporaire vide, demande
JSON sur l'entrée standard : {"code": str, "tests": [{"name": str, "code": str}], "timeoutSeconds": int}.
Écrit sur la sortie standard une ligne JSON par événement : {"event": "start"}, {"event": "test", ...} par test,
puis {"event": "done", ...}. Le serveur tue le processus au-delà du délai et garde les tests déjà terminés.

Story #265 puis #281 : TROIS processus. Le SUPERVISEUR (ce script) détient le jeton du travail et ne charge ni le
code de l'apprenant ni les tests ; il crée l'APPRENANT puis le JUGE (fork) AVANT de lire la demande (ils ferment
l'entrée standard) ; l'APPRENANT reçoit le CODE seul (jamais les tests ni le jeton), pose limites, Landlock et crochet
et l'exécute ; le JUGE reçoit les TESTS seuls (jamais le code), pose les mêmes protections et les exécute dans SON
interpréteur : les valeurs simples rendues par le code de l'apprenant y arrivent PAR VALEUR (vrais objets du juge),
tout autre objet reste chez l'apprenant (référence `Remote`, jamais égale à une valeur simple). Le juge rend ses
événements signés d'un nonce ; le superviseur (non « dumpable », comme le juge) les contrôle, les relit avec son
propre json, les signe du jeton et tue les deux processus à l'échéance (délai + GRACE_SECONDS).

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
Story #281 : modifier un module, une fonction native ou renvoyer un objet « égal à tout » ne fait plus réussir un
test (le juge ne partage rien avec le code de l'apprenant). Reste du ressort de l'apprenant ce qui relève du sens de
SES objets (un test qui compare deux objets de l'apprenant entre eux appelle son __eq__).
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


def make_hook(workdir, trusted=None):
    """Crochet d'audit : n'utilise QUE des valeurs immuables capturées ici (rien que l'apprenant puisse modifier).

    trusted (story #265) : liste privée du harnais ; `trusted[0]` vrai = fenêtre où LE HARNAIS lit les cadres d'une
    trace (nom de fichier et ligne de chaque cadre, ramasse-miettes arrêté : aucun code de l'apprenant n'y tourne)."""
    trusted = trusted if trusted is not None else [False]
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
            if len(args) > 1 and args[1] in blocked_attrs and trusted[0] is not True:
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


KINDS = ("exercise", "run", "validation")
TOKEN_CHARACTERS = frozenset("0123456789abcdef")
# Story #254 : statut par test et issue d'une exécution libre (mêmes valeurs que python-runner).
PASSED, ASSERTION, EXCEPTION, MEMORY_LIMIT, SYNTAX_ERROR = "PASSED", "ASSERTION", "EXCEPTION", "MEMORY_LIMIT", "SYNTAX_ERROR"
RUN_OK, RUNTIME_ERROR = "OK", "RUNTIME_ERROR"


def exact(value, type_=type, str_=str, cut=str.__getitem__, limit=None):
    """VRAI str (jamais une sous-classe de l'apprenant), tronqué ; "" sinon. Pur."""
    if not isinstance(value, str_):
        return ""
    text = cut(value, slice(0, limit if limit is not None else 1 << 30))
    return text if type_(text) is str_ else ""


def encode(value, type_=type, str_=str, int_=int, float_=float, bool_=bool, list_=list, tuple_=tuple, dict_=dict,
           int_repr=int.__repr__, float_repr=float.__repr__, ord_=ord, hexdigits="0123456789abcdef",
           short={'"': '\\"', "\\": "\\\\", "\n": "\\n", "\r": "\\r", "\t": "\\t"}):
    """JSON SANS le module json (que le code de l'apprenant a pu modifier) : None, bool, int, float, str, listes et
    dictionnaires du harnais. Pur."""
    kind = type_(value)
    if value is None:
        return "null"
    if kind is bool_:
        return "true" if value else "false"
    if kind is int_:
        return int_repr(value)
    if kind is float_:
        return float_repr(value) if value == value and value not in (float("inf"), float("-inf")) else "null"
    if kind is str_:
        out = ['"']
        for char in value:
            code = ord_(char)
            if char in short:
                out.append(short[char])
            elif char == '"' or char == "\\" or code < 0x20 or code > 0x7e:
                units = [code] if code <= 0xFFFF else [0xD800 + ((code - 0x10000) >> 10),
                                                        0xDC00 + ((code - 0x10000) & 0x3FF)]
                for unit in units:
                    out.append("\\u" + hexdigits[(unit >> 12) & 15] + hexdigits[(unit >> 8) & 15]
                               + hexdigits[(unit >> 4) & 15] + hexdigits[unit & 15])
            else:
                out.append(char)
        out.append('"')
        return "".join(out)
    if kind is list_ or kind is tuple_:
        return "[" + ",".join(encode(item) for item in value) + "]"
    if kind is dict_:
        return "{" + ",".join(encode(exact(key)) + ":" + encode(item) for key, item in dict_.items(value)) + "}"
    return "null"


def token_of(request):
    """Jeton du travail (hexadécimal 32..128), "" si absent ou invalide. Pur."""
    token = request.get("token") if isinstance(request, dict) else None
    if isinstance(token, str) and 32 <= len(token) <= 128 and set(token) <= TOKEN_CHARACTERS:
        return token
    return ""


def error_name(error, type_name=type.__dict__["__name__"].__get__, type_=type, str_=str):
    """Nom de la classe de l'exception par le descripteur NATIF (aucun code de l'apprenant). Pur."""
    name = type_name(type_(error))
    return name if type_(name) is str_ else "Error"


def error_args(error, args_of=BaseException.__dict__["args"].__get__):
    return args_of(error)


def status_of(error, memory=MemoryError, syntax=SyntaxError, assertion=AssertionError):
    """Statut générique d'une exception (story #254). Pur."""
    if isinstance(error, memory):
        return MEMORY_LIMIT
    if isinstance(error, syntax):
        return SYNTAX_ERROR
    if isinstance(error, assertion):
        return ASSERTION
    return EXCEPTION


LEARNER_FILE = "<learner>"


def native_frame_name(tb, type_=type, str_=str):
    """(fichier, fonction) du cadre d'une entrée de trace, lus par les descripteurs NATIFS ; None si refusé."""
    try:
        frame = tb.tb_frame
        code = frame.f_code
        filename, name = code.co_filename, code.co_name
    except Exception:  # noqa: BLE001 : cadre refusé par le crochet => ligne du programme principal
        return None
    return (filename, name) if type_(filename) is str_ and type_(name) is str_ else None


def learner_frames(error, frame_name=native_frame_name, tb_of=BaseException.__dict__["__traceback__"].__get__,
                   int_=int, type_=type, learner=LEARNER_FILE):
    """Cadres du code de l'apprenant traversés par l'exception, du programme principal à la fonction où elle est levée :
    [(ligne, fonction)]. La 1re entrée de la trace (le harnais) est ignorée ; une entrée hors du fichier <learner>
    (bibliothèque standard) est omise. Si les cadres ne sont pas lisibles, seule la ligne du programme principal est
    connue (comportement d'avant la story #265). Pur."""
    tb = tb_of(error)
    if tb is None or tb.tb_next is None:
        return []
    frames = []
    entry = tb.tb_next
    while entry is not None:
        line = entry.tb_lineno
        named = frame_name(entry)
        if named is None:
            if not frames and type_(line) is int_:
                frames.append((line, "<module>"))
        elif named[0] == learner and type_(line) is int_:
            frames.append((line, named[1]))
        entry = entry.tb_next
    return frames


def learner_line(error, frame_name=native_frame_name):
    """Story #265 : ligne du code de l'apprenant où l'exception est LEVÉE (cadre <learner> le plus profond : dans la
    fonction, pas l'appel du programme principal), comme python-runner/run.py + PythonError. None si inconnue. Pur."""
    frames = learner_frames(error, frame_name)
    return frames[-1][0] if frames else None


def run_error(error, limit=MAX_MESSAGE, frames=None):
    """(type, cadres, message) d'une erreur du code de l'apprenant, sans exécuter son code ; cadres = [(ligne, nom)]
    (une seule ligne, sans nom, pour une erreur de syntaxe). Pur."""
    name = error_name(error)
    args = error_args(error)
    if isinstance(error, SyntaxError):
        message = exact(args[0], limit=limit) if len(args) >= 1 else ""
        line = args[1][1] if len(args) >= 2 and type(args[1]) is tuple and len(args[1]) >= 2 \
            and type(args[1][1]) is int else None
        return name, ([(line, None)] if line is not None else []), message
    message = exact(args[0], limit=limit) if len(args) == 1 else ""
    return name, (frames if frames is not None else learner_frames(error)), message


def trace(name, frames, message):
    """Trace au format de python-runner/run.py (fichier <learner>, un cadre par appel, le plus profond en dernier),
    lue par le backend (PythonError : dernière ligne <learner> = ligne où l'exception est levée). frames : liste de
    (ligne, fonction|None) ou une ligne seule (int|None). Pur."""
    if frames is None or isinstance(frames, int):
        frames = [] if frames is None else [(frames, "<module>")]
    head = "Traceback (most recent call last):\n"
    where = "".join(f'  File "<learner>", line {line}' + (f", in {fn}" if fn else "") + "\n" for line, fn in frames)
    return head + where + name + (": " + message if message else "") + "\n"


class PrivateOutput(io.TextIOBase):
    """Sortie de l'apprenant (mode run) : seuls de VRAIS str sont gardés, dans une liste lue par le harnais."""

    def __init__(self, parts):
        super().__init__()

        def write(text, append=parts.append, type_=type, str_=str, len_=len):
            if type_(text) is str_:
                append(text)
                return len_(text)
            return 0

        self.write = write

    def writable(self):
        return True


def joined(parts, limit, type_=type, str_=str, iterate=list.__iter__):
    """(texte, tronqué) de la liste privée. Pur."""
    text = "".join([part for part in iterate(parts) if type_(part) is str_])
    return text[:limit], len(text) > limit




# --- Stories #281 et #302 : le code de l'apprenant et les tests dans DEUX interpréteurs ---
# Le protocole (valeurs simples par valeur, références, globales en direct, fonctions du test, exceptions miroirs)
# est dans judge_protocol.py, COPIE IDENTIQUE de python-runner/judge_protocol.py (moteur Docker, validate.py).


def _load_protocol():
    """judge_protocol.py, à côté de ce fichier (python3 -I ne met pas le dossier du script dans sys.path)."""
    import importlib.util
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "judge_protocol.py")
    spec = importlib.util.spec_from_file_location("learnai_judge_protocol", path)
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


protocol = _load_protocol()
MAX_WIRE_DEPTH, MAX_WIRE_ITEMS, MAX_REFERENCES = protocol.MAX_WIRE_DEPTH, protocol.MAX_WIRE_ITEMS, protocol.MAX_REFERENCES
WireError, LearnerGone, Remote = protocol.WireError, protocol.LearnerGone, protocol.Remote
to_wire, from_wire, LineReader, write_all = protocol.to_wire, protocol.from_wire, protocol.LineReader, protocol.write_all
exception_message, builtin_exception_name = protocol.exception_message, protocol.builtin_exception_name
exception_from, Channel, JudgeLink, LiveScope = (protocol.exception_from, protocol.Channel, protocol.JudgeLink,
                                                  protocol.LiveScope)
LearnerLink, JudgeProxy = protocol.LearnerLink, protocol.JudgeProxy


def judge_modules(name, allowed_modules=ALLOWED_MODULES):
    """Module nommé par le code de l'apprenant, vu par les tests : celui DU JUGE s'il fait partie des modules
    autorisés (jamais celui, modifiable, de l'apprenant) ; sinon None (référence vers celui de l'apprenant)."""
    return sys.modules.get(name) if name in allowed_modules else None


def sandbox_process(timeout, mode):
    """Mise en place commune aux processus APPRENANT et JUGE : modules autorisés préchargés, limites du noyau,
    sorties standard fermées, Landlock (sauf mode off). Renvoie (dossier de travail, isolation obtenue)."""
    for name in ALLOWED_MODULES:
        __import__(name)
    workdir = os.getcwd()
    set_limits(timeout)
    devnull = os.open(os.devnull, os.O_WRONLY)
    os.dup2(devnull, 1)
    os.dup2(devnull, 2)
    os.close(devnull)
    proc_version = read_proc_version()
    isolation = "off" if mode == "off" else restrict_with_landlock(workdir, standard_library_dirs())
    if isolation.startswith("none") and gvisor_detected(proc_version):
        # story #161 : pas de Landlock dans gVisor, mais le code ne touche que le noyau simulé
        isolation = "gvisor (" + isolation + ")"
    return workdir, isolation


def request_settings(request):
    timeout = request.get("timeoutSeconds", 10)
    mode = request.get("isolation", "auto")
    mode = mode if mode in ISOLATION_MODES else "required"
    kind = request.get("kind", "exercise")
    kind = kind if kind in KINDS else "exercise"
    return timeout, mode, kind


def learner(request, rpc_in, rpc_out):
    """APPRENANT (story #281) : exécute le code de l'apprenant, SANS le jeton, SANS les tests ni le tube du
    superviseur. Dit au juge l'isolation obtenue (avant le code), puis l'issue du chargement et les noms globaux,
    puis répond aux opérations demandées par le juge (et lui demande les rappels vers les fonctions des tests,
    story #302 : `LearnerLink`) jusqu'à la fin du tube."""
    code = request.get("code", "")
    timeout, mode, kind = request_settings(request)

    # Story #265 : ramasse-miettes arrêté pendant la lecture des cadres d'une trace (aucun __del__ de l'apprenant ne
    # tourne dans cette fenêtre) ; le module gc est retiré de sys.modules (l'apprenant ne peut pas l'importer).
    import gc
    gc_disable, gc_enable, gc_isenabled = gc.disable, gc.enable, gc.isenabled
    del sys.modules["gc"]
    del gc
    trusted = [False]
    frames_of = learner_frames

    def frames_window(error):
        enabled = gc_isenabled()
        gc_disable()
        trusted[0] = True
        try:
            return frames_of(error)
        finally:
            trusted[0] = False
            if enabled:
                gc_enable()

    workdir, isolation = sandbox_process(timeout, mode)
    captured = CappedOutput(MAX_CAPTURED_OUTPUT)
    out_parts, err_parts = [], []
    if kind == "run":
        sys.stdout = PrivateOutput(out_parts)
        sys.stderr = PrivateOutput(err_parts)
    else:
        sys.stdout = captured
        sys.stderr = captured
    output_value = CappedOutput.value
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
    classify, describe_run, trace_of, joined_, exact_ = status_of, run_error, trace, joined, exact
    link = LearnerLink(rpc_in, rpc_out, pristine_builtins, restore_builtins, {
        "finish": lambda: {"output": exact_(output_value(captured), limit=MAX_CAPTURED_OUTPUT),
                           "outputTruncated": captured.__dict__.get("truncated") is True}})
    send = link.send
    sys.modules.pop("learnai_judge_protocol", None)  # le code de l'apprenant ne retrouve pas le protocole
    send(["hello", isolation])
    if not accepted_isolation(mode, isolation):
        return  # story #156 : isolation exigée mais impossible => le code de l'apprenant n'est PAS exécuté

    sys.addaudithook(make_hook(workdir, trusted))

    namespace = {"__name__": "__exercise__" if kind != "run" else "__main__",
                 "__builtins__": dict(pristine_builtins)}
    learner_error = None
    load_status = PASSED
    failure = None
    try:
        execute(compile_code(code, "<exercise>" if kind != "run" else "<learner>", "exec"), namespace)
    except BaseException as error:  # noqa: BLE001 - toute erreur du code de l'apprenant est rapportée
        restore_builtins()
        failure = error
        load_status = classify(error)
        learner_error = exact_(describe_error(error), limit=MAX_MESSAGE) if kind != "run" else ""
    restore_builtins()

    if kind == "run":
        # Story #254 : exécution LIBRE (bouton « Run » quand runner-service n'a pas de moteur Docker).
        status, stderr_tail = RUN_OK, ""
        if failure is not None:
            if isinstance(failure, SystemExit):
                status = RUN_OK
            else:
                # story #265 : cadres lus d'abord (fenêtre du harnais), le reste ensuite (sans cadre)
                frames = frames_window(failure)
                name, frames, message = describe_run(failure, frames=frames)
                status = {SYNTAX_ERROR: SYNTAX_ERROR, MEMORY_LIMIT: MEMORY_LIMIT}.get(load_status, RUNTIME_ERROR)
                stderr_tail = trace_of(name, frames, message)
        stdout_text, stdout_cut = joined_(out_parts, MAX_CAPTURED_OUTPUT)
        stderr_text, stderr_cut = joined_(err_parts, MAX_CAPTURED_OUTPUT)
        run_payload = {"status": status, "stdout": stdout_text, "stderr": stderr_text + stderr_tail,
                       "stdoutTruncated": stdout_cut, "stderrTruncated": stderr_cut}
        send(["loaded", load_status, None, link.dump(run_payload), []])
        return

    names = link.names(namespace) if learner_error is None else []
    send(["loaded", load_status, learner_error, None, names])
    link.run()


def worker(request, nonce, report_fd, channel=None):
    """JUGE (story #281 ; « exécutant » de la story #265) : processus fils du superviseur, SANS le jeton du travail,
    SANS l'entrée standard et SANS le code de l'apprenant. Exécute les tests (`channel` = tubes vers le processus
    apprenant) et écrit ses événements, signés par le NONCE, sur le tube privé vers le superviseur."""
    out = report_fd
    tests = request.get("tests", [])
    tests = tests if isinstance(tests, list) else []
    timeout, mode, kind = request_settings(request)
    # Story #265 : chaque ligne est préfixée par le NONCE (le superviseur la relit puis la signe du JETON du travail,
    # que ce processus n'a jamais reçu).
    prefix = nonce + " "
    encode_ = encode

    def emit(payload):
        write_all(out, (prefix + encode_(payload) + "\n").encode("utf-8"))

    hide_supervisor()  # non « dumpable » : le processus apprenant, de même uid, ne peut pas le tracer
    workdir, _ = sandbox_process(timeout, mode)
    import builtins
    builtins_dict = builtins.__dict__
    pristine_builtins = dict(builtins_dict)
    restore_clear, restore_update = builtins_dict.clear, builtins_dict.update

    def restore_builtins():
        # un test (ou une sonde de sécurité exécutée comme test) a pu remplacer des fonctions natives
        restore_clear()
        restore_update(pristine_builtins)
    link = JudgeLink(channel, pristine_builtins, judge_modules).install()
    total = len(tests)
    try:
        hello = channel.receive()
        if hello[0] != "hello" or len(hello) != 2 or type(hello[1]) is not str:
            raise LearnerGone("the program sent an invalid answer")
        isolation = exact(hello[1], limit=MAX_MESSAGE)
        emit({"event": "start", "total": total, "isolation": isolation})
        if not accepted_isolation(mode, isolation):
            # story #156 : isolation exigée mais impossible => le code de l'apprenant n'a PAS été exécuté
            emit({"event": "done", "passed": 0, "total": total,
                  "error": "Sandbox isolation unavailable: " + isolation, "output": "", "outputTruncated": False})
            return
        sys.addaudithook(make_hook(workdir))
        loaded = channel.receive()
        if loaded[0] != "loaded" or len(loaded) != 5 or type(loaded[4]) is not list:
            raise LearnerGone("the program sent an invalid answer")
        load_status = loaded[1] if loaded[1] in (PASSED, ASSERTION, EXCEPTION, MEMORY_LIMIT, SYNTAX_ERROR) \
            else EXCEPTION
        learner_error = exact(loaded[2], limit=MAX_MESSAGE) if loaded[2] is not None else None
        if kind == "run":
            try:
                run = from_wire(loaded[3], lambda _: None, special=lambda tag, body: None)
            except (WireError, RecursionError, TypeError):
                raise LearnerGone("the program sent an invalid answer") from None
            run = run if type(run) is dict else {}
            emit({"event": "done", "passed": 0, "total": 0, "error": None, "output": "", "outputTruncated": False,
                  "run": {"status": run.get("status") if run.get("status") in (RUN_OK, RUNTIME_ERROR, SYNTAX_ERROR,
                                                                                MEMORY_LIMIT) else RUNTIME_ERROR,
                          "stdout": exact(run.get("stdout"), limit=MAX_CAPTURED_OUTPUT),
                          "stderr": exact(run.get("stderr"), limit=2 * MAX_CAPTURED_OUTPUT),
                          "stdoutTruncated": run.get("stdoutTruncated") is True,
                          "stderrTruncated": run.get("stderrTruncated") is True}})
            return
        names = loaded[4]
        passed = 0
        for index, test in enumerate(tests):
            test = test if isinstance(test, dict) else {}
            name = exact(test.get("name", f"test {index + 1}"), limit=MAX_MESSAGE)
            if learner_error is not None:
                emit({"event": "test", "index": index, "name": name, "passed": False, "status": load_status,
                      "message": "Your code did not run: " + learner_error})
                continue
            status = PASSED
            link.take_callback_failure()
            try:
                # story #302 : globales de l'apprenant relues en direct (LiveScope), jamais une copie figée
                scope = LiveScope(link, {"__name__": "__test__", "__builtins__": dict(pristine_builtins)},
                                  bound_names(link, names))
                before = set(scope)
                exec(compile(str(test.get("code", "")), "<test>", "exec"), scope)
                if kind == "validation":
                    # Story #254 : tests cachés (format python-runner) : chaque fonction test_… définie est appelée.
                    functions = [scope[key] for key in sorted(set(scope) - before)
                                 if type(key) is str and key.startswith("test_") and callable(scope[key])]
                    if not functions:
                        raise RuntimeError("This test defines no test_ function.")
                    for function in functions:
                        function()
                failed_callback = link.take_callback_failure()
                if failed_callback is not None:
                    raise failed_callback  # assertion d'un rappel « avalée » par le code de l'apprenant
                ok, message = True, ""
            except LearnerGone:
                raise
            except WireError:
                raise LearnerGone("the program sent an invalid answer") from None
            except AssertionError as error:
                restore_builtins()
                status = ASSERTION
                ok, message = False, (describe(error).partition(": ")[2] or "The result is not the expected one.")
            except BaseException as error:  # noqa: BLE001
                restore_builtins()
                status = status_of(error)
                ok, message = False, describe(error)
            restore_builtins()
            passed += 1 if ok else 0
            emit({"event": "test", "index": index, "name": name, "passed": ok, "status": status,
                  "message": exact(message, limit=MAX_MESSAGE)})
        try:
            finish = link.call("finish", None, [])
        except (LearnerGone, Exception):  # noqa: BLE001 : la sortie de l'apprenant est facultative
            finish = {}
        finish = finish if type(finish) is dict else {}
        emit({"event": "done", "passed": passed, "total": total, "error": learner_error, "loadStatus": load_status,
              "output": exact(finish.get("output"), limit=MAX_CAPTURED_OUTPUT),
              "outputTruncated": finish.get("outputTruncated") is True})
    except LearnerGone:
        # Processus apprenant arrêté (mémoire, CPU) ou protocole rompu : pas de « done », le superviseur rend le code
        # de sortie de l'apprenant et les tests non rapportés sont échoués.
        return



def bound_names(link, names):
    """Noms globaux envoyés par l'apprenant au chargement -> [(nom, valeur du juge)] ; forme invalide => protocole
    rompu (LearnerGone)."""
    bound = []
    for pair in names:
        if type(pair) is not list or len(pair) != 2 or type(pair[0]) is not str:
            continue
        bound.append((pair[0], link.load(pair[1])))
    return bound


EVENTS = ("start", "test", "done")
GRACE_SECONDS = 1.0
MAX_WORKER_REPORT = 1 << 20
PR_SET_DUMPABLE = 4


def hide_supervisor():
    """Superviseur non « dumpable » (prctl PR_SET_DUMPABLE 0) : l'exécutant, de même uid, ne peut ni le tracer ni lire
    sa mémoire. Appelé APRÈS la création de l'exécutant (ctypes n'y est jamais chargé). True si c'est fait."""
    try:
        import ctypes
        libc = ctypes.CDLL(None, use_errno=True)
        return libc.prctl(PR_SET_DUMPABLE, 0, 0, 0, 0) == 0
    except Exception:  # noqa: BLE001
        return False
    finally:
        _forget_ctypes()


def worker_event(line, nonce, total):
    """Story #265 (pur) : événement d'une ligne de l'exécutant, ou None. Seules les lignes portant EXACTEMENT le nonce
    comptent ; le corps est relu par le module json du SUPERVISEUR (jamais touché par le code de l'apprenant) et
    contrôlé : objet, événement connu, index de test dans les bornes."""
    prefix = nonce + " "
    if not isinstance(line, str) or not line.startswith(prefix):
        return None
    try:
        event = json.loads(line[len(prefix):])
    except ValueError:
        return None
    if not isinstance(event, dict) or event.get("event") not in EVENTS:
        return None
    if event["event"] == "test":
        index = event.get("index")
        if type(index) is not int or not 0 <= index < total:
            return None
    return event


class Relay:
    """Story #265 (pur) : relit les lignes de l'exécutant et rend celles à signer : un seul « start », un « test » par
    index au plus, un seul « done », rien après « done »."""

    def __init__(self, nonce, total):
        self.nonce, self.total = nonce, total
        self.started, self.done, self.seen = False, False, set()
        self.pending = b""

    def feed(self, data):
        self.pending += data
        *lines, self.pending = self.pending.split(b"\n")
        accepted = []
        for raw in lines:
            if self.done:
                break
            try:
                line = raw.decode("utf-8")
            except UnicodeDecodeError:
                continue
            event = worker_event(line, self.nonce, self.total)
            if event is None:
                continue
            kind = event["event"]
            if kind == "start":
                if self.started:
                    continue
                self.started = True
            elif kind == "test":
                if event["index"] in self.seen:
                    continue
                self.seen.add(event["index"])
            else:
                self.done = True
            accepted.append(event)
        return accepted


def exit_like(status):
    """Code de sortie du superviseur = celui de l'exécutant (signal reproduit : -9 reste -9 pour le serveur)."""
    if os.WIFSIGNALED(status):
        signum = os.WTERMSIG(status)
        import signal
        try:
            signal.signal(signum, signal.SIG_DFL)  # SIGKILL/SIGSTOP : refusé, déjà par défaut
        except (OSError, ValueError):
            pass
        try:
            os.kill(os.getpid(), signum)
        except OSError:
            pass
        return 128 + signum
    return os.WEXITSTATUS(status) if os.WIFEXITED(status) else 1




def read_request(fd):
    """Demande JSON lue sur un tube privé jusqu'à sa fin ({} si illisible)."""
    chunks = []
    while True:
        block = os.read(fd, 65536)
        if not block:
            break
        chunks.append(block)
    os.close(fd)
    try:
        request = json.loads(b"".join(chunks).decode("utf-8") or "{}")
    except ValueError:
        request = {}
    return request if isinstance(request, dict) else {}


LEARNER_KEYS = ("code", "kind", "timeoutSeconds", "isolation")
JUDGE_KEYS = ("tests", "kind", "timeoutSeconds", "isolation")


def split_request(request):
    """Story #281 (pur) : demande du processus APPRENANT (code, jamais les tests) et du JUGE (tests, jamais le code) ;
    aucune des deux ne porte le jeton."""
    return ({key: request[key] for key in LEARNER_KEYS if key in request},
            {key: request[key] for key in JUDGE_KEYS if key in request})


def outcome_status(learner_status, judge_status, finished):
    """Story #281 (pur) : statut de sortie à reproduire. Tout rapporté => celui du juge ; sinon apprenant tué
    (mémoire, CPU, échéance) => le sien ; sinon celui du juge s'il a échoué ; sinon celui de l'apprenant."""
    def failed(status):
        return status is not None and (os.WIFSIGNALED(status) or os.WEXITSTATUS(status) != 0)
    if finished:
        return judge_status if judge_status is not None else 0
    if learner_status is not None and os.WIFSIGNALED(learner_status):
        return learner_status
    if failed(judge_status):
        return judge_status
    return learner_status if learner_status is not None else (judge_status or 0)


def _child(run):
    """Processus fils : `run()` puis sortie immédiate (jamais de retour dans le code du superviseur)."""
    status = 1
    try:
        run()
        status = 0
    finally:
        os._exit(status)


def main(stdin=None, stdout_fd=1):
    """SUPERVISEUR (story #265, trois processus depuis la story #281) : ne charge JAMAIS le code de l'apprenant ni
    les tests, et seul il détient le jeton du travail.

    1. tubes puis création de l'APPRENANT (fork) et du JUGE (fork) AVANT de lire la demande : ils ferment aussitôt
       l'entrée standard et n'en ont jamais de copie ; l'apprenant est créé le premier, il n'a ni le tube de rapport
       ni le nonce du juge ; 2. le superviseur se rend non « dumpable », lit la demande (avec le jeton), envoie le
       CODE (sans les tests) à l'apprenant et les TESTS (sans le code) au juge ; 3. il relaie les événements du JUGE
       signés par le nonce (contrôlés, relus par son propre json), signés cette fois par le JETON, jusqu'à la fin du
       tube ou l'échéance (délai + GRACE_SECONDS : les deux processus sont alors tués) ; 4. il sort avec le code de
       sortie choisi par `outcome_status` (mémoire épuisée = apprenant tué par le noyau : le serveur le voit)."""
    import select
    import time
    stdin = stdin if stdin is not None else sys.stdin
    learner_request_r, learner_request_w = os.pipe()
    to_learner_r, to_learner_w = os.pipe()
    from_learner_r, from_learner_w = os.pipe()
    sys.stdout.flush()
    sys.stderr.flush()
    learner_pid = os.fork()
    if learner_pid == 0:  # processus APPRENANT
        def run_learner():
            for fd in (learner_request_w, to_learner_w, from_learner_r):
                os.close(fd)
            try:
                stdin.close()
            except (OSError, ValueError):
                pass
            os.close(0)
            learner(read_request(learner_request_r), to_learner_r, from_learner_w)
        _child(run_learner)
    nonce = os.urandom(32).hex()
    judge_request_r, judge_request_w = os.pipe()
    report_r, report_w = os.pipe()
    judge_pid = os.fork()
    if judge_pid == 0:  # processus JUGE
        def run_judge():
            for fd in (learner_request_r, learner_request_w, to_learner_r, from_learner_w, judge_request_w, report_r):
                os.close(fd)
            try:
                stdin.close()
            except (OSError, ValueError):
                pass
            os.close(0)
            worker(read_request(judge_request_r), nonce, report_w, Channel(from_learner_r, to_learner_w))
        _child(run_judge)
    for fd in (learner_request_r, to_learner_r, to_learner_w, from_learner_r, from_learner_w, judge_request_r,
               report_w):
        os.close(fd)
    hide_supervisor()
    raw = stdin.read()
    try:
        stdin.close()
    except (OSError, ValueError):
        pass
    try:
        request = json.loads(raw or "{}")
    except ValueError:
        request = {}
    request = request if isinstance(request, dict) else {}
    token = token_of(request)
    prefix = token + " " if token else ""
    learner_request, judge_request = split_request(request)
    for fd, part in ((learner_request_w, learner_request), (judge_request_w, judge_request)):
        try:
            write_all(fd, json.dumps(part).encode("utf-8"))
        except OSError:
            pass
        finally:
            os.close(fd)
    tests = request.get("tests")
    timeout = request.get("timeoutSeconds", 10)
    timeout = timeout if isinstance(timeout, (int, float)) and not isinstance(timeout, bool) and timeout > 0 else 10
    relay = Relay(nonce, len(tests) if isinstance(tests, list) else 0)
    limit = time.monotonic() + timeout + GRACE_SECONDS
    size = 0
    while not relay.done:
        remaining = limit - time.monotonic()
        if remaining <= 0:
            break
        ready, _, _ = select.select([report_r], [], [], remaining)
        if not ready:
            continue
        block = os.read(report_r, 65536)
        if not block:
            break
        size += len(block)
        if size > MAX_WORKER_REPORT:
            break
        for event in relay.feed(block):
            os.write(stdout_fd, (prefix + json.dumps(event) + "\n").encode("utf-8"))
    os.close(report_r)
    if size > MAX_WORKER_REPORT:
        limit = time.monotonic()
    statuses = {learner_pid: None, judge_pid: None}
    # les deux processus finissent seuls (fin du juge => fin du tube => fin de l'apprenant) ; à l'échéance, tués
    while any(status is None for status in statuses.values()):
        for pid in [p for p, status in statuses.items() if status is None]:
            try:
                done, status = os.waitpid(pid, os.WNOHANG)
            except ChildProcessError:
                done, status = pid, 1 << 8
            if done:
                statuses[pid] = status
        if any(status is None for status in statuses.values()):
            if time.monotonic() >= limit:
                for pid in [p for p, status in statuses.items() if status is None]:
                    try:
                        os.kill(pid, 9)
                    except OSError:
                        pass
                    try:
                        statuses[pid] = os.waitpid(pid, 0)[1]
                    except ChildProcessError:
                        statuses[pid] = 1 << 8
            else:
                time.sleep(0.005)
    return exit_like(outcome_status(statuses[learner_pid], statuses[judge_pid], relay.done))


if __name__ == "__main__":
    os._exit(main())
