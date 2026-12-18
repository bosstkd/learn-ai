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




# --- Story #281 : le code de l'apprenant et les tests dans DEUX interpréteurs ---
# Le processus APPRENANT exécute le code de l'apprenant et ne reçoit jamais les tests ; le processus JUGE exécute les
# tests et ne charge jamais le code de l'apprenant. Entre les deux, un protocole de valeurs : les données SIMPLES
# (None, booléens, nombres, chaînes, octets, listes, tuples, ensembles, dictionnaires de ces valeurs, de types EXACTS)
# passent PAR VALEUR et deviennent de vrais objets du juge ; tout le reste (fonctions, classes, instances, modules,
# générateurs) reste chez l'apprenant et le juge n'en tient qu'une RÉFÉRENCE (`Remote`) dont chaque opération est un
# appel au processus apprenant. Une valeur attendue par un test ne quitte jamais le juge ; une référence n'est jamais
# égale (ni ordonnée) par rapport à une valeur simple : `assert f() == 42` exige un VRAI 42.

MAX_WIRE_DEPTH = 32
MAX_WIRE_ITEMS = 100000
MAX_INT_DIGITS = 4300
MAX_REFERENCES = 100000
MAX_RPC_LINE = 8 * 1024 * 1024
WIRE_COLLECTIONS = {"l": list, "t": tuple, "S": set, "F": frozenset}


class WireError(ValueError):
    """Valeur du protocole mal formée (jamais produite par le harnais lui-même)."""


class LearnerGone(BaseException):
    """Le processus apprenant s'est arrêté ou a rompu le protocole : la correction s'arrête là (BaseException : un
    `except Exception` d'un test ne l'avale pas)."""


def to_wire(value, reference, budget=None, depth=0, type_=type, list_=list, tuple_=tuple, set_=set,
            frozenset_=frozenset, dict_=dict, int_repr=int.__repr__, float_repr=float.__repr__, hex_=bytes.hex,
            items_=dict.items, iterate=iter):
    """Valeur -> forme du protocole (listes de chaînes, booléens, entiers de références). Types EXACTS seulement ;
    tout autre objet => `reference(value)` (qui renvoie ["r", n] ou lève). Pur (hors `reference`)."""
    budget = budget if budget is not None else [MAX_WIRE_ITEMS]
    budget[0] -= 1
    if budget[0] < 0:
        raise OverflowError("This value is too large to be passed between the code and the tests.")
    kind = type_(value)
    if value is None:
        return ["n"]
    if kind is bool:
        return ["b", value is True]
    if kind is int:
        try:
            return ["i", int_repr(value)]
        except ValueError:  # trop de chiffres pour une conversion en texte
            return reference(value)
    if kind is float:
        return ["f", float_repr(value)]
    if kind is str:
        return ["s", value]
    if kind is bytes:
        return ["y", hex_(value)]
    if depth < MAX_WIRE_DEPTH:
        for tag, collection in (("l", list_), ("t", tuple_), ("S", set_), ("F", frozenset_)):
            if kind is collection:
                return [tag, [to_wire(item, reference, budget, depth + 1) for item in iterate(value)]]
        if kind is dict_:
            return ["d", [[to_wire(key, reference, budget, depth + 1), to_wire(item, reference, budget, depth + 1)]
                          for key, item in items_(value)]]
    return reference(value)


def _digits(text):
    body = text[1:] if text[:1] == "-" else text
    return 0 < len(body) <= MAX_INT_DIGITS and body.isascii() and body.isdigit()


def from_wire(value, resolve, depth=0):
    """Forme du protocole -> VRAIS objets de ce processus ; ["r", n] => `resolve(n)`. Toute forme inattendue =>
    WireError. Pur (hors `resolve`)."""
    if type(value) is not list or not value or type(value[0]) is not str or depth > MAX_WIRE_DEPTH + 1:
        raise WireError("malformed value")
    tag, size = value[0], len(value)
    if tag == "n" and size == 1:
        return None
    if size != 2:
        raise WireError("malformed value")
    body = value[1]
    if tag == "b" and type(body) is bool:
        return body
    if tag == "i" and type(body) is str and _digits(body):
        return int(body)
    if tag == "f" and type(body) is str and len(body) <= 64:
        try:
            return float(body)
        except ValueError:
            raise WireError("malformed float") from None
    if tag == "s" and type(body) is str:
        return body
    if tag == "y" and type(body) is str:
        try:
            return bytes.fromhex(body)
        except ValueError:
            raise WireError("malformed bytes") from None
    if tag in WIRE_COLLECTIONS and type(body) is list:
        return WIRE_COLLECTIONS[tag](from_wire(item, resolve, depth + 1) for item in body)
    if tag == "d" and type(body) is list:
        result = {}
        for pair in body:
            if type(pair) is not list or len(pair) != 2:
                raise WireError("malformed dict")
            result[from_wire(pair[0], resolve, depth + 1)] = from_wire(pair[1], resolve, depth + 1)
        return result
    if tag == "r" and type(body) is int and 0 <= body < MAX_REFERENCES:
        return resolve(body)
    raise WireError("malformed value")


class LineReader:
    """Lignes d'un descripteur (tube) ; None à la fin du tube ou au-delà de `limit` octets sans fin de ligne."""

    def __init__(self, fd, limit=MAX_RPC_LINE, read=os.read):
        self.fd, self.limit, self.read, self.buffer = fd, limit, read, b""

    def line(self):
        while b"\n" not in self.buffer:
            if len(self.buffer) > self.limit:
                return None
            block = self.read(self.fd, 65536)
            if not block:
                return None
            self.buffer += block
        line, _, self.buffer = self.buffer.partition(b"\n")
        return line.decode("utf-8", errors="replace")


def write_all(fd, data, write=os.write):
    view = memoryview(data)
    while view:
        view = view[write(fd, view):]


def exception_message(error, args_of=error_args, type_=type, str_=str):
    """Message d'une exception lu par le descripteur NATIF de ses arguments (aucun code de l'apprenant). Pur."""
    args = args_of(error)
    if len(args) == 1:
        if type_(args[0]) is str_:
            return exact(args[0], limit=MAX_MESSAGE)
        if type_(args[0]) in (int, float, bool):
            return repr(args[0])
    return ""


def builtin_exception_name(error, builtins_dict, mro_of=type.__dict__["__mro__"].__get__, type_=type):
    """Nom de la plus proche classe d'exception NATIVE de `error` (une classe de l'apprenant dérivée de ValueError
    devient ValueError). Pur."""
    for cls in mro_of(type_(error)):
        name = error_name_of_class(cls)
        if builtins_dict.get(name) is cls:
            return name
    return "Exception"


def error_name_of_class(cls, type_name=type.__dict__["__name__"].__get__):
    name = type_name(cls)
    return name if type(name) is str else ""


def exception_from(name, message, builtins_dict):
    """Exception du JUGE reconstruite d'après le nom envoyé par l'apprenant : classe NATIVE seulement (sinon
    Exception), construite avec le message (ou sans, ou une classe parente si son constructeur l'exige). Pur."""
    cls = builtins_dict.get(name) if type(name) is str else None
    if not (isinstance(cls, type) and issubclass(cls, BaseException)) or issubclass(cls, LearnerGone):
        cls = Exception
    message = message if type(message) is str else ""
    for candidate in cls.__mro__:
        if not (isinstance(candidate, type) and issubclass(candidate, BaseException)):
            continue
        try:
            return candidate(message) if message else candidate()
        except Exception:  # noqa: BLE001 : constructeur à plusieurs arguments (UnicodeDecodeError...)
            continue
    return Exception(message)


UNARY_OPERATIONS = ("len", "bool", "str", "repr", "hash", "iter", "next", "neg", "pos", "abs", "int", "float",
                    "index", "invert")
BINARY_OPERATIONS = ("getitem", "delitem", "contains", "eq", "ne", "lt", "le", "gt", "ge", "add", "sub", "mul",
                     "truediv", "floordiv", "mod", "pow", "matmul", "and", "or", "xor", "lshift", "rshift")


def learner_operations():
    """Fonctions NATIVES des opérations demandées par le juge (capturées avant le code de l'apprenant)."""
    import operator
    unary = {"len": len, "bool": bool, "str": str, "repr": repr, "hash": hash, "iter": iter, "next": next,
             "neg": operator.neg, "pos": operator.pos, "abs": abs, "int": int, "float": float,
             "index": operator.index, "invert": operator.invert}
    binary = {"getitem": operator.getitem, "delitem": operator.delitem, "contains": operator.contains}
    for name in BINARY_OPERATIONS:
        if name not in binary:
            binary[name] = getattr(operator, name + "_" if name in ("and", "or") else name)
    return unary, binary


class Channel:
    """Côté JUGE : une requête (json du juge) puis une réponse (relue par le json du juge, contrôlée). Toute rupture
    (tube fermé, ligne trop longue ou illisible) => LearnerGone."""

    def __init__(self, read_fd, write_fd):
        self.reader = LineReader(read_fd)
        self.write_fd = write_fd

    def send(self, message):
        try:
            write_all(self.write_fd, (json.dumps(message) + "\n").encode("utf-8"))
        except (OSError, ValueError):
            raise LearnerGone("the program stopped") from None

    def receive(self):
        try:
            line = self.reader.line()
        except OSError:
            line = None
        if line is None:
            raise LearnerGone("the program stopped")
        try:
            message = json.loads(line)
        except (ValueError, RecursionError):
            raise LearnerGone("the program sent an invalid answer") from None
        if type(message) is not list or not message or type(message[0]) is not str:
            raise LearnerGone("the program sent an invalid answer")
        return message


_remote_call = None  # fonction d'appel du juge (posée par worker)


def _ref(remote):
    return object.__getattribute__(remote, "_learnai_ref")


def _checked(value, kind, what):
    if type(value) is not kind:
        raise TypeError(f"{what} should return {kind.__name__}, not an object of your code")
    return value


def _compare(name):
    def method(self, other):
        if type(other) is not Remote:
            return NotImplemented  # un objet de l'apprenant n'est jamais égal à une valeur simple du test
        return _remote_call("binary", name, [self, other])
    method.__name__ = f"__{name}__"
    return method


def _forward(name, reflected=False):
    def method(self, other):
        return _remote_call("binary", name, [other, self] if reflected else [self, other])
    method.__name__ = f"__{'r' if reflected else ''}{name}__"
    return method


class Remote:
    """Côté JUGE : référence vers un objet du processus apprenant (fonction, classe, instance, générateur...)."""

    __slots__ = ("_learnai_ref",)

    def __init__(self, ref):
        object.__setattr__(self, "_learnai_ref", ref)

    def __getattr__(self, name):
        return _remote_call("getattr", name, [self])

    def __setattr__(self, name, value):
        _remote_call("setattr", name, [self, value])

    def __delattr__(self, name):
        _remote_call("delattr", name, [self])

    def __call__(self, *args, **kwargs):
        return _remote_call("call", None, [self, *args], kwargs)

    def __repr__(self):
        return _checked(_remote_call("unary", "repr", [self]), str, "repr()")

    def __str__(self):
        return _checked(_remote_call("unary", "str", [self]), str, "str()")

    def __len__(self):
        return _checked(_remote_call("unary", "len", [self]), int, "len()")

    def __bool__(self):
        return _checked(_remote_call("unary", "bool", [self]), bool, "bool()")

    def __hash__(self):
        return _checked(_remote_call("unary", "hash", [self]), int, "hash()")

    def __int__(self):
        return _checked(_remote_call("unary", "int", [self]), int, "int()")

    def __float__(self):
        return _checked(_remote_call("unary", "float", [self]), float, "float()")

    def __index__(self):
        return _checked(_remote_call("unary", "index", [self]), int, "index()")

    def __neg__(self):
        return _remote_call("unary", "neg", [self])

    def __pos__(self):
        return _remote_call("unary", "pos", [self])

    def __abs__(self):
        return _remote_call("unary", "abs", [self])

    def __invert__(self):
        return _remote_call("unary", "invert", [self])

    def __iter__(self):
        iterator = _remote_call("unary", "iter", [self])
        if type(iterator) is not Remote:
            yield from iterator
            return
        while True:
            try:
                item = _remote_call("unary", "next", [iterator])
            except StopIteration:
                return
            yield item

    def __next__(self):
        return _remote_call("unary", "next", [self])

    def __getitem__(self, key):
        return _remote_call("binary", "getitem", [self, key])

    def __setitem__(self, key, value):
        _remote_call("setitem", None, [self, key, value])

    def __delitem__(self, key):
        _remote_call("binary", "delitem", [self, key])

    def __contains__(self, item):
        return _checked(_remote_call("binary", "contains", [self, item]), bool, "'in'")

    def __instancecheck__(self, instance):
        return _checked(_remote_call("isinstance", None, [instance, self]), bool, "isinstance()")

    def __subclasscheck__(self, subclass):
        return _checked(_remote_call("issubclass", None, [subclass, self]), bool, "issubclass()")

    __eq__, __ne__ = _compare("eq"), _compare("ne")
    __lt__, __le__, __gt__, __ge__ = _compare("lt"), _compare("le"), _compare("gt"), _compare("ge")


for _name in ("add", "sub", "mul", "truediv", "floordiv", "mod", "pow", "matmul", "and", "or", "xor", "lshift",
              "rshift"):
    setattr(Remote, f"__{_name}__", _forward(_name))
    setattr(Remote, f"__r{_name}__", _forward(_name, reflected=True))
del _name


def judge_call(channel, builtins_dict):
    """Fonction d'appel du JUGE : arguments simples par valeur, références `Remote` par numéro, tout autre objet du
    test refusé (TypeError) ; réponse relue en VRAIS objets du juge, ou exception native reconstruite."""

    def reference(value):
        if type(value) is Remote:
            return ["r", _ref(value)]
        raise TypeError("Only plain values (numbers, strings, lists, dictionaries...) can be passed to your code.")

    def call(op, name, values, kwargs=None):
        message = [op, name, [to_wire(value, reference) for value in values]]
        if kwargs:
            message.append([[key, to_wire(value, reference)] for key, value in kwargs.items()])
        channel.send(message)
        answer = channel.receive()
        if answer[0] == "ok" and len(answer) == 2:
            try:
                return from_wire(answer[1], Remote)
            except (WireError, RecursionError, TypeError):
                raise LearnerGone("the program sent an invalid answer") from None
        if answer[0] == "raise" and len(answer) == 3:
            raise exception_from(answer[1], answer[2], builtins_dict)
        raise LearnerGone("the program sent an invalid answer")

    return call


def bind_names(scope, names, allowed_modules=ALLOWED_MODULES):
    """Noms globaux du code de l'apprenant dans la portée d'un test (copie neuve des valeurs simples à chaque test) ;
    un module de la bibliothèque standard autorisée est celui DU JUGE (jamais celui, modifiable, de l'apprenant)."""
    for pair in names:
        if type(pair) is not list or len(pair) != 2 or type(pair[0]) is not str:
            continue
        key, value = pair
        if type(value) is list and len(value) == 2 and value[0] == "m":
            if value[1] in allowed_modules and value[1] in sys.modules:
                scope[key] = sys.modules[value[1]]
            continue
        scope[key] = from_wire(value, Remote)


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
    puis répond aux opérations demandées par le juge jusqu'à la fin du tube."""
    code = request.get("code", "")
    timeout, mode, kind = request_settings(request)
    encode_, to_wire_, from_wire_, write_all_ = encode, to_wire, from_wire, write_all
    loads = json.loads
    refs = []
    append_ref, len_, type_, str_ = refs.append, len, type, str
    getattr_, setattr_, delattr_ = getattr, setattr, delattr
    isinstance_, issubclass_, vars_ = isinstance, issubclass, vars
    unary, binary = learner_operations()
    module_type = type(sys)

    def reference(value):
        if len_(refs) >= MAX_REFERENCES:
            raise OverflowError("Too many objects were passed to the tests.")
        append_ref(value)
        return ["r", len_(refs) - 1]

    def resolve(number):
        if number >= len_(refs):
            raise WireError("unknown reference")
        return refs[number]

    def send(message):
        write_all_(rpc_out, (encode_(message) + "\n").encode("utf-8"))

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
    message_of, name_of = exception_message, builtin_exception_name
    starts, items_ = str.startswith, dict.items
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
        send(["loaded", load_status, None, to_wire_(run_payload, reference), []])
        return

    names = []
    if learner_error is None:
        for key, value in list(items_(namespace)):
            if type_(key) is not str_ or starts(key, "__"):
                continue
            try:
                if type_(value) is module_type:
                    module_name = vars_(value).get("__name__")
                    if type_(module_name) is str_:
                        names.append([key, ["m", module_name]])
                    continue
                names.append([key, to_wire_(value, reference)])
            except Exception:  # noqa: BLE001 : valeur trop grande => nom absent pour les tests
                restore_builtins()
    restore_builtins()
    send(["loaded", load_status, learner_error, None, names])

    reader = LineReader(rpc_in)
    while True:
        line = reader.line()
        if line is None:
            return
        try:
            message = loads(line)
            op, name = message[0], message[1]
            values = [from_wire_(value, resolve) for value in message[2]]
            if op == "getattr":
                result = getattr_(values[0], name)
            elif op == "setattr":
                result = setattr_(values[0], name, values[1])
            elif op == "delattr":
                result = delattr_(values[0], name)
            elif op == "call":
                kwargs = {pair[0]: from_wire_(pair[1], resolve) for pair in message[3]} if len_(message) > 3 else {}
                result = values[0](*values[1:], **kwargs)
            elif op == "unary":
                result = unary[name](values[0])
            elif op == "binary":
                result = binary[name](values[0], values[1])
            elif op == "setitem":
                values[0][values[1]] = values[2]
                result = None
            elif op == "isinstance":
                result = isinstance_(values[0], values[1])
            elif op == "issubclass":
                result = issubclass_(values[0], values[1])
            elif op == "finish":
                result = {"output": exact_(output_value(captured), limit=MAX_CAPTURED_OUTPUT),
                          "outputTruncated": captured.__dict__.get("truncated") is True}
            else:
                raise TypeError("unknown operation")
            answer = ["ok", to_wire_(result, reference)]
        except BaseException as error:  # noqa: BLE001 - l'erreur est rendue au juge (classe native + message)
            restore_builtins()
            answer = ["raise", name_of(error, pristine_builtins), message_of(error)]
        restore_builtins()
        try:
            send(answer)
        except (OSError, ValueError):
            return


def worker(request, nonce, report_fd, channel=None):
    """JUGE (story #281 ; « exécutant » de la story #265) : processus fils du superviseur, SANS le jeton du travail,
    SANS l'entrée standard et SANS le code de l'apprenant. Exécute les tests (`channel` = tubes vers le processus
    apprenant) et écrit ses événements, signés par le NONCE, sur le tube privé vers le superviseur."""
    global _remote_call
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
    _remote_call = judge_call(channel, pristine_builtins)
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
                run = from_wire(loaded[3], lambda _: None)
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
            scope = {"__name__": "__test__", "__builtins__": dict(pristine_builtins)}
            status = PASSED
            try:
                bind_names(scope, names)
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
            finish = _remote_call("finish", None, [])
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
