"""Harnais de VALIDATION de l'image learnai-python-runner (story #251).

Fait passer le code de l'apprenant aux tests CACHÉS d'un exercice et écrit UNE ligne de résultat signée par un jeton :

  1. lit le JETON aléatoire sur l'entrée standard (une ligne, hexadécimal) dans le SUPERVISEUR seulement, puis ferme
     l'entrée standard ;
  2. lit la charge en PREMIER argument : JSON {"code": str, "tests": [str], "testTimeoutMs": int, "deadlineMs": int,
     "preloadMs": int facultatif (story #339 : budget PROPRE au chargement des bibliothèques tierces, 0..MAX_PRELOAD_MS,
     absent = 0)} ;
  3. fait exécuter le code de l'apprenant et les tests dans DEUX interpréteurs (story #302, voir plus bas) ;
  4. écrit sur la sortie standard : "@@learnai-validation@@ <jeton> <json>" où json =
     {"load": STATUT, "tests": [STATUT, …]} (même ordre que les tests), STATUT parmi PASSED, ASSERTION, EXCEPTION,
     TIMEOUT, MEMORY_LIMIT, SYNTAX_ERROR ; story #351 : + "libraryLoadMs" (entier) quand le code nomme une
     bibliothèque tierce = temps passé par le juge à attendre leur chargement (mesure relevée par le runner-service).

Story #254 : "details": true dans la charge (tests VISIBLES d'un exercice noté, jamais les tests cachés) ajoute au
json "loadMessage", "messages" (un par test, null si réussi : message de l'assertion ou type de l'exception) et
"output"/"outputTruncated" (print() de l'apprenant, au plus MAX_OUTPUT caractères).

Story #263 puis #302 : QUATRE rôles, chacun dans son processus, tous créés (fork) AVANT la lecture de la charge et du
jeton (ils n'en ont jamais de copie : arguments effacés, entrée standard fermée) :
  - le SUPERVISEUR (ce script) détient le jeton, ne charge ni le code ni les tests ; non « dumpable » ; il envoie le
    CODE seul à l'hôte et les TESTS seuls au juge, relit le rapport du juge (signé d'un NONCE) avec son propre json,
    tue tout à l'échéance (+ GRACE_SECONDS) et écrit seul la ligne signée par le jeton ;
  - l'HÔTE DES APPRENANTS reçoit le code seul et crée, à la demande du juge, un processus APPRENANT neuf (premier
    chargement, puis après un test qui a dépassé son délai pendant que le code de l'apprenant tournait) ; il signale
    au juge un apprenant mort de lui-même (["gone"]) ;
  - l'APPRENANT exécute le code (sorties détournées, crochet d'audit, builtins rétablis après chaque passage) puis
    répond aux opérations du juge (protocole judge_protocol.py, COPIE IDENTIQUE de sandbox/judge_protocol.py) ;
    il meurt avec l'hôte (PR_SET_DEATHSIG) ;
  - le JUGE (non « dumpable ») exécute CHAQUE test dans SON interpréteur, dans une portée neuve dont les noms globaux
    du code de l'apprenant sont relus en direct ; chaque fonction test_… définie par le test est appelée, avec son
    propre délai ; les valeurs simples rendues par le code arrivent PAR VALEUR, le reste reste chez l'apprenant
    (référence jamais égale à une valeur simple) : modifier un module, une fonction native ou renvoyer un objet
    « égal à tout » ne fait plus réussir un test.

Le backend IGNORE toute ligne qui ne porte pas le jeton : un programme qui affiche un faux « réussi » ne valide rien.
Aucune ligne signée (apprenant qui quitte ou se tue, protocole rompu, mémoire ou délai du conteneur dépassés) = échec.
Aucun nom ni code de test, aucune valeur attendue ne sort du harnais : seulement des statuts génériques.
Code de sortie : 0 si la ligne de résultat a été écrite, 2 si la charge ou le jeton sont invalides.
"""
import builtins
import json
import os
import re
import signal
import sys
import types

MARKER = "@@learnai-validation@@"
TOKEN_PATTERN = re.compile(r"^[0-9a-f]{32,128}$")
MAX_TOKEN_LINE = 256
LEARNER_FILE = "<learner>"
TEST_FILE = "<hidden-test>"
PASSED, ASSERTION, EXCEPTION, TIMEOUT, MEMORY_LIMIT, SYNTAX_ERROR = (
    "PASSED", "ASSERTION", "EXCEPTION", "TIMEOUT", "MEMORY_LIMIT", "SYNTAX_ERROR")
STATUSES = (PASSED, ASSERTION, EXCEPTION, TIMEOUT, MEMORY_LIMIT, SYNTAX_ERROR)
INVALID = 2
MAX_OUTPUT = 4000
# Story #263 : superviseur / exécutant.
GRACE_SECONDS = 0.4  # au-delà de l'échéance globale, le juge est tué (le conteneur garde 0,7 s de marge)
PR_SET_PDEATHSIG = 1
HOST_POLL_SECONDS = 0.02
HOST_EXIT_GRACE_SECONDS = 1.0
# Modules que le JUGE importe lui-même quand le code de l'apprenant les nomme (jamais la copie de l'apprenant).
JUDGE_MODULES = frozenset((
    "abc", "array", "bisect", "cmath", "collections", "contextlib", "copy", "dataclasses", "datetime", "decimal",
    "enum", "fractions", "functools", "heapq", "itertools", "json", "math", "numbers", "operator", "random", "re",
    "statistics", "string", "textwrap", "time", "typing", "unicodedata",
))
# Story #325 : bibliothèques tierces de l'image. Nommées par le code de l'apprenant (ou par les tests), elles sont
# chargées AVANT le crochet d'audit (leur import en a besoin : sys._getframe...) par le processus qui les nomme ; le
# JUGE charge SA propre copie (jamais celle, modifiable, de l'apprenant) ; un tableau numpy passe par valeur.
THIRD_PARTY_MODULES = ("numpy", "pandas", "scipy", "sklearn")
PRELOAD_TIMEOUT_MESSAGE = "Time limit exceeded while loading the libraries."
# Story #339 : budget du chargement des bibliothèques tierces, EN PLUS de l'échéance des tests (plafond).
MAX_PRELOAD_MS = 5000
# Story #351 : durée mesurée du chargement des bibliothèques tierces portée par la ligne signée ("libraryLoadMs").
MAX_LIBRARY_LOAD_MS = 10 ** 7
MAX_REPORT_BYTES = 256 * 1024
PR_SET_DUMPABLE = 4
MAX_MESSAGE = 300

# Événements d'audit refusés pendant l'exécution du code de l'apprenant (et des tests qui l'appellent).
BLOCKED_EVENTS = frozenset({
    "sys._getframe", "sys._current_frames", "sys._current_exceptions", "sys.settrace", "sys.setprofile",
    "sys._getframemodulename", "gc.get_objects", "gc.get_referrers", "gc.get_referents",
    "_thread.start_new_thread", "os.fork", "os.forkpty", "os.exec", "os.posix_spawn", "os.spawn", "os.system",
    "subprocess.Popen", "os.kill", "os.killpg", "signal.pthread_kill", "ctypes.dlopen", "ctypes.dlsym",
    "ctypes.addressof", "ctypes.cdata", "ctypes.string_at", "ctypes.wstring_at", "ctypes.call_function",
    "ctypes.create_string_buffer", "ctypes.create_unicode_buffer", "os.dup", "os.dup2", "socket.socket",
    "code.__new__", "function.__new__", "sys.unraisablehook", "sys.excepthook", "cpython.PyInterpreterState_New",
})
# Attributs qui mènent aux cadres d'appel (événement « object.__getattr__ »).
FRAME_ATTRIBUTES = frozenset({"tb_frame", "gi_frame", "cr_frame", "ag_frame", "f_back", "f_globals", "f_locals",
                              "gi_code", "f_code", "__globals__"})


class Blocked(PermissionError):
    pass


def read_token(stream):
    """Jeton lu sur l'entrée standard (une ligne), None s'il est absent ou mal formé. Pur hors lecture."""
    line = stream.readline(MAX_TOKEN_LINE)
    token = line.strip() if isinstance(line, str) else ""
    return token if TOKEN_PATTERN.match(token) else None


def parse_payload(text):
    """Charge (code, tests, délai par test en s, échéance globale en s), None si invalide. Pur."""
    try:
        payload = json.loads(text)
    except (TypeError, ValueError):
        return None
    if not isinstance(payload, dict):
        return None
    code, tests = payload.get("code"), payload.get("tests")
    if not isinstance(code, str) or not isinstance(tests, list) or not tests:
        return None
    if not all(isinstance(test, str) for test in tests):
        return None
    per_test = payload.get("testTimeoutMs", 2000)
    deadline = payload.get("deadlineMs", 9000)
    if not isinstance(per_test, int) or not isinstance(deadline, int) or per_test <= 0 or deadline <= 0:
        return None
    if preload_ms(payload) is None:
        return None
    return code, tests, per_test / 1000.0, deadline / 1000.0, payload.get("details") is True


def preload_ms(payload):
    """Story #339 (pur) : budget de chargement des bibliothèques d'une charge (dict) en ms : 0 si absent, None si
    invalide (pas un entier, négatif ou au-delà de MAX_PRELOAD_MS)."""
    if not isinstance(payload, dict):
        return None
    value = payload.get("preloadMs", 0)
    if type(value) is not int or not 0 <= value <= MAX_PRELOAD_MS:
        return None
    return value


def preload_seconds(text):
    """Story #339 (pur) : budget de chargement en s d'une charge JSON (texte ou octets) ; 0.0 si absent ou illisible
    (la charge a déjà été contrôlée par parse_payload / parse_judge_request)."""
    try:
        payload = json.loads(text)
    except (TypeError, ValueError, UnicodeDecodeError):
        return 0.0
    value = preload_ms(payload)
    return (value or 0) / 1000.0


def escape(text, ord_=ord, len_=len, hexdigits="0123456789abcdef",
           short={'"': '\\"', "\\": "\\\\", "\n": "\\n", "\r": "\\r", "\t": "\\t"}):
    """Chaîne JSON (guillemets compris) d'un VRAI str, sans le module json (que l'apprenant a pu modifier). Pur."""
    out = ['"']
    for char in text:
        code = ord_(char)
        if char in short:
            out.append(short[char])
        elif char == '"' or char == "\\" or code < 0x20 or code > 0x7e:
            units = [code] if code <= 0xFFFF else [0xD800 + ((code - 0x10000) >> 10), 0xDC00 + ((code - 0x10000) & 0x3FF)]
            for unit in units:
                out.append("\\u" + hexdigits[(unit >> 12) & 15] + hexdigits[(unit >> 8) & 15]
                           + hexdigits[(unit >> 4) & 15] + hexdigits[unit & 15])
        else:
            out.append(char)
    out.append('"')
    return "".join(out)


def describe(error, status, type_=type, str_=str, len_=len, assertion=ASSERTION, syntax=SYNTAX_ERROR,
             type_name=type.__dict__["__name__"].__get__, args_of=BaseException.__dict__["args"].__get__,
             limit=MAX_MESSAGE):
    """Message court d'une exception SANS appeler de code de l'apprenant (descripteurs natifs liés à la
    définition, str exacts seulement). Pur."""
    name = type_name(type_(error))
    name = name if type_(name) is str_ else "Error"
    if status == syntax:
        message = name
        try:
            args = args_of(error)
            if len_(args) >= 1 and type_(args[0]) is str_:
                message = name + ": " + args[0]
            if len_(args) >= 2 and type_(args[1]) is tuple and len_(args[1]) >= 2 and type_(args[1][1]) is int:
                message = message + " (line " + str_(args[1][1]) + ")"
        except Exception:  # noqa: BLE001
            pass
        return message[:limit]
    args = args_of(error)
    first = args[0] if type_(args) is tuple and len_(args) == 1 else None
    if type_(first) is str_ and first:
        return (first if status == assertion else name + ": " + first)[:limit]
    return ("The result is not the expected one." if status == assertion else name)[:limit]


def result_line(token, load, tests, details=None, marker=MARKER, statuses=STATUSES, quote=escape, load_ms=None,
                max_load_ms=MAX_LIBRARY_LOAD_MS):
    """Ligne signée, sans json ni constante globale lue à l'appel (valeurs liées à la définition). Pur.

    details (story #254) : {"loadMessage": str|None, "messages": [str|None], "output": str, "outputTruncated": bool}.
    load_ms (story #351) : durée du chargement des bibliothèques tierces (entier 0..MAX_LIBRARY_LOAD_MS) ou None.
    """
    for status in (load, *tests):
        if status not in statuses:
            raise ValueError(status)
    if load_ms is not None and (type(load_ms) is not int or not 0 <= load_ms <= max_load_ms):
        raise ValueError(load_ms)
    body = '{"load":"' + load + '","tests":[' + ",".join('"' + s + '"' for s in tests) + "]"
    if details is not None:
        def text(value):
            return "null" if value is None else quote(value)
        body += (',"loadMessage":' + text(details["loadMessage"])
                 + ',"messages":[' + ",".join(text(m) for m in details["messages"]) + "]"
                 + ',"output":' + quote(details["output"])
                 + ',"outputTruncated":' + ("true" if details["outputTruncated"] else "false"))
    if load_ms is not None:
        body += ',"libraryLoadMs":' + str(load_ms)
    return marker + " " + token + " " + body + "}\n"


class CapturedOutput:
    """sys.stdout/sys.stderr de l'apprenant en mode détaillé : ne garde que de VRAIS str, dans une liste privée, et
    (story #325) les transmet aussitôt au juge par `forward` (sortie gardée même si ce processus est tué)."""

    def __init__(self, parts, forward=None):
        def write(text, append=parts.append, type_=type, str_=str, len_=len, send=forward):
            if type_(text) is str_:
                append(text)
                if send is not None:
                    send(text)
            return len_(text) if type_(text) is str_ else 0

        self.write = write

    def flush(self):
        return None


def captured_text(parts, limit=MAX_OUTPUT, type_=type, str_=str):
    """(texte, tronqué) d'après la liste privée : seuls les VRAIS str comptent. Pur."""
    text = "".join([part for part in list.__iter__(parts) if type_(part) is str_])
    return text[:limit], len(text) > limit


def status_of(error, isinstance_=isinstance, interrupt=KeyboardInterrupt, memory=MemoryError, syntax=SyntaxError,
              assertion=AssertionError):
    """Statut générique d'une exception levée par le code de l'apprenant ou un test. Pur.

    Le minuteur lève KeyboardInterrupt (gestionnaire NATIF signal.default_int_handler : aucune fonction Python du
    harnais n'est exposée par signal.getsignal) : il donne TIMEOUT. Classes et isinstance liées à la DÉFINITION :
    l'appel a lieu avant que les builtins modifiés par l'apprenant soient rétablis.
    """
    if isinstance_(error, interrupt):
        return TIMEOUT
    if isinstance_(error, memory):
        return MEMORY_LIMIT
    if isinstance_(error, syntax):
        return SYNTAX_ERROR
    if isinstance_(error, assertion):
        return ASSERTION
    return EXCEPTION


def make_audit_hook(state):
    """Crochet d'audit : actif seulement quand state["armed"] (pendant le code de l'apprenant et les tests)."""
    blocked, frame_attributes = BLOCKED_EVENTS, FRAME_ATTRIBUTES
    starts = str.startswith

    def hook(event, args):
        if not state["armed"]:
            return
        if event in blocked or starts(event, "ctypes.") or starts(event, "os.exec") or starts(event, "os.spawn"):
            raise Blocked("Blocked during validation: " + event)
        if event == "object.__getattr__" and len(args) > 1 and args[1] in frame_attributes:
            raise Blocked("Blocked during validation: frame access")
        if event == "import" and args and args[0] in ("__main__", "ctypes", "_ctypes", "gc", "inspect"):
            raise Blocked("Blocked during validation: import " + str(args[0]))
        if event == "open" and args and isinstance(args[0], (str, bytes)):
            path = args[0] if isinstance(args[0], str) else args[0].decode("utf-8", "replace")
            if path.startswith("/proc") or path.startswith("/dev/fd"):
                raise Blocked("Blocked during validation: " + path)

    return hook


def hide_supervisor():
    """Rend le SUPERVISEUR non « dumpable » (prctl PR_SET_DUMPABLE 0) : un processus du même utilisateur (l'exécutant
    du code de l'apprenant compris) ne peut ni le tracer ni lire /proc/<pid>/mem, quel que soit ptrace_scope.
    Appelé par le superviseur SEUL, APRÈS la création de l'exécutant (ctypes n'est jamais chargé chez lui). Renvoie
    True si c'est fait (False : ctypes ou prctl indisponible, le crochet d'audit de l'exécutant reste la protection)."""
    try:
        import ctypes
        libc = ctypes.CDLL(None, use_errno=True)
        return libc.prctl(PR_SET_DUMPABLE, 0, 0, 0, 0) == 0
    except Exception:  # noqa: BLE001
        return False


def parse_worker_report(data, nonce, count, details):
    """Rapport de l'exécutant (lignes reçues sur le tube) -> (load, tests, extra) ou None. Pur.

    Seules les lignes portant EXACTEMENT ce nonce comptent (une ligne forgée par l'apprenant sans le nonce est
    ignorée, comme le backend ignore une ligne sans le jeton) ; il en faut UNE seule ; le corps est relu par le module
    json du SUPERVISEUR (jamais touché par le code de l'apprenant) et contrôlé strictement : statuts connus, autant de
    tests que demandés, détails bien typés."""
    try:
        text = data.decode("ascii")
    except (UnicodeDecodeError, AttributeError):
        return None
    prefix = MARKER + " " + nonce + " "
    lines = [line for line in text.split("\n") if line.startswith(prefix)]
    if len(lines) != 1:
        return None
    try:
        body = json.loads(lines[0][len(prefix):])
    except ValueError:
        return None
    if not isinstance(body, dict):
        return None
    if "libraryLoadMs" in body:  # story #351 : mesure facultative, strictement typée
        if _load_ms(body.pop("libraryLoadMs")) is None:
            return None
    load, tests = body.get("load"), body.get("tests")
    if load not in STATUSES or not isinstance(tests, list) or len(tests) != count:
        return None
    if not all(isinstance(status, str) and status in STATUSES for status in tests):
        return None
    if not details:
        return (load, tests, None) if set(body) == {"load", "tests"} else None
    messages, output = body.get("messages"), body.get("output")
    load_message, truncated = body.get("loadMessage"), body.get("outputTruncated")
    if not isinstance(messages, list) or len(messages) != count or not isinstance(output, str):
        return None
    if not all(m is None or isinstance(m, str) for m in [load_message, *messages]) or not isinstance(truncated, bool):
        return None
    extra = {"loadMessage": load_message, "messages": messages, "output": output[:MAX_OUTPUT],
             "outputTruncated": truncated}
    return load, tests, extra


def _load_ms(value):
    """Story #351 (pur) : durée de chargement valide (entier 0..MAX_LIBRARY_LOAD_MS, jamais un booléen) ou None."""
    return value if type(value) is int and 0 <= value <= MAX_LIBRARY_LOAD_MS else None


def parse_worker_load_ms(data, nonce):
    """Story #351 (pur) : "libraryLoadMs" de l'UNIQUE ligne du rapport de l'exécutant portant ce nonce (None si
    absente, invalide ou ligne introuvable). À n'utiliser qu'après parse_worker_report (contrôle complet)."""
    try:
        text = data.decode("ascii")
    except (UnicodeDecodeError, AttributeError):
        return None
    prefix = MARKER + " " + nonce + " "
    lines = [line for line in text.split("\n") if line.startswith(prefix)]
    if len(lines) != 1:
        return None
    try:
        body = json.loads(lines[0][len(prefix):])
    except ValueError:
        return None
    return _load_ms(body.get("libraryLoadMs")) if isinstance(body, dict) else None


def timed_out_report(count, details):
    """Rapport du superviseur quand l'exécutant dépasse l'échéance (minuteur interne contourné) : tout en TIMEOUT. Pur."""
    extra = None
    if details:
        extra = {"loadMessage": "Time limit exceeded.", "messages": ["Time limit exceeded."] * count, "output": "",
                 "outputTruncated": False}
    return TIMEOUT, [TIMEOUT] * count, extra


def collect(read_fd, pid, limit, monotonic, select, read, waitpid, kill):
    """Lit le rapport de l'exécutant jusqu'à la fin du tube ou l'échéance (secondes, monotonic) ; tue l'exécutant à
    l'échéance. Renvoie (octets lus, échéance dépassée)."""
    chunks, size, timed_out = [], 0, False
    while True:
        remaining = limit - monotonic()
        if remaining <= 0:
            timed_out = True
            break
        ready, _, _ = select([read_fd], [], [], remaining)
        if not ready:
            continue
        chunk = read(read_fd, 65536)
        if not chunk:
            break
        if size < MAX_REPORT_BYTES:
            chunks.append(chunk)
            size += len(chunk)
    if timed_out:
        try:
            kill(pid, signal.SIGKILL)
        except OSError:
            pass
    try:
        waitpid(pid, 0)
    except ChildProcessError:
        pass
    return b"".join(chunks)[:MAX_REPORT_BYTES], timed_out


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


def read_all(fd, limit=MAX_REPORT_BYTES * 64):
    """Contenu d'un tube jusqu'à sa fin (au plus `limit` octets), puis fermé."""
    chunks, size = [], 0
    while size <= limit:
        block = os.read(fd, 65536)
        if not block:
            break
        chunks.append(block)
        size += len(block)
    os.close(fd)
    return b"".join(chunks)


def forget_argv(argv):
    """Processus fils : la charge (code ET tests) passée en argument n'y reste pas accessible depuis Python."""
    try:
        argv[:] = argv[:1]
    except TypeError:
        pass
    sys.argv = sys.argv[:1] if sys.argv else []
    if hasattr(sys, "orig_argv"):
        sys.orig_argv = []


def forget_ctypes():
    for name in [m for m in sys.modules if m == "ctypes" or m.startswith(("ctypes.", "_ctypes"))]:
        del sys.modules[name]


def silence(stdout_fd, stderr_fd):
    """Sorties standard du processus vers /dev/null (le rapport passe par un tube privé)."""
    sink = os.open(os.devnull, os.O_WRONLY)
    os.dup2(sink, stdout_fd)
    os.dup2(sink, stderr_fd)
    os.close(sink)


def named_modules(source, candidates=THIRD_PARTY_MODULES):
    """Story #325 (pur) : bibliothèques tierces nommées (mot entier) dans un code source, dans l'ordre de la liste."""
    if not isinstance(source, str):
        return []
    return [name for name in candidates if re.search(r"(?<![\w.])" + name + r"\b", source)]


def preload(names):
    """Charge les bibliothèques nommées, AVANT le crochet d'audit ; une bibliothèque absente est ignorée (l'import
    échouera alors normalement). Renvoie les noms chargés."""
    loaded = []
    for name in names:
        try:
            __import__(name)
            loaded.append(name)
        except Exception:  # noqa: BLE001 : absente ou cassée : le code de l'apprenant verra l'erreur à son import
            pass
    return loaded


def split_payload(parsed, preload=0.0):
    """Story #302 (pur) : part de l'HÔTE des apprenants (le code, jamais les tests) et part du JUGE (les tests, jamais
    le code) ; story #339 : `preload` (s) > 0 => "preloadMs" dans la part du juge."""
    code, tests, per_test, deadline, details = parsed
    judge_part = {"tests": tests, "testTimeoutMs": int(per_test * 1000), "deadlineMs": int(deadline * 1000),
                  "details": details}
    if preload > 0:
        judge_part["preloadMs"] = int(round(preload * 1000))
    return {"code": code, "details": details}, judge_part


# --- APPRENANT -----------------------------------------------------------------------------------------------------

def learner_process(code, details, generation, rpc_in, rpc_out):
    """APPRENANT n° `generation` : exécute le code de l'apprenant (jamais les tests ni le jeton) puis sert les
    opérations du juge jusqu'à la fin du tube. Écrit d'abord une fin de ligne (une ligne coupée d'un apprenant
    précédent ne se mêle pas à la sienne), puis ["hello", n], puis ["loaded", statut, message, noms]."""
    state = {"armed": False}
    restore_target = builtins.__dict__
    snapshot = dict(restore_target)
    clear, update = restore_target.clear, restore_target.update
    classify, describe_ = status_of, describe
    output_of, parts = captured_text, []

    def restore():
        clear()
        update(snapshot)

    def finish():
        output, truncated = output_of(parts)
        return {"output": output, "outputTruncated": truncated}

    preload(named_modules(code))
    link = protocol.LearnerLink(rpc_in, rpc_out, snapshot, restore, {"finish": finish})
    if details:
        sys.stdout = sys.stderr = CapturedOutput(parts, link.output)
    protocol.write_all(rpc_out, b"\n")
    link.send(["hello", generation])
    sys.addaudithook(make_audit_hook(state))
    sys.modules.pop("__main__", None)
    sys.modules.pop("learnai_judge_protocol", None)
    namespace = {"__name__": "learner", "__builtins__": builtins}
    status, message = PASSED, None
    state["armed"] = True
    try:
        exec(compile(code, LEARNER_FILE, "exec"), namespace)
    except BaseException as error:  # noqa: BLE001 : toute issue du chargement devient un statut générique
        restore()
        status = classify(error)
        message = describe_(error, status) if details else None
    restore()
    names = link.names(namespace) if status == PASSED else []
    link.send(["loaded", status, message, names])
    link.run()


def announce_and_preload(code, rpc_out, load=None):
    """Story #327 : l'HÔTE annonce au juge les bibliothèques tierces nommées par le code (["modules", noms] : le juge
    charge SA copie en même temps), les charge UNE fois (chaque apprenant, créé par fork, les reçoit déjà chargées :
    leur coût n'est plus payé dans le délai d'un test, ni de nouveau à chaque relance), puis signale ["ready", noms
    chargés, durée en ms]. Ne charge JAMAIS le code de l'apprenant. Renvoie les noms chargés."""
    import time
    load = load if load is not None else preload
    names = named_modules(code)
    send = protocol.write_all
    try:
        send(rpc_out, ("\n" + json.dumps(["modules", names]) + "\n").encode())
    except OSError:
        pass
    started = time.monotonic()
    loaded = load(names)
    elapsed = int((time.monotonic() - started) * 1000)
    try:
        send(rpc_out, ("\n" + json.dumps(["ready", loaded, elapsed]) + "\n").encode())
    except OSError:
        pass
    return loaded


def learner_host(code_fd, control_fd, rpc_in, rpc_out, stdout_fd, stderr_fd):
    """HÔTE DES APPRENANTS : reçoit le code seul ; à chaque ligne "spawn <n>" du juge, tue l'apprenant courant, vide
    le tube des requêtes et crée l'apprenant n° n (fork) ; signale au juge un apprenant mort de lui-même. Ne charge
    JAMAIS le code de l'apprenant lui-même. Fin du tube de contrôle (juge terminé) => apprenant tué, fin."""
    import select
    try:
        os.setpgid(0, 0)  # le superviseur tue tout le groupe (hôte + apprenants) à la fin
    except OSError:
        pass
    silence(stdout_fd, stderr_fd)
    try:
        payload = json.loads(read_all(code_fd).decode("utf-8") or "{}")
    except ValueError:
        payload = {}
    payload = payload if isinstance(payload, dict) else {}
    code = payload.get("code") if isinstance(payload.get("code"), str) else ""
    details = payload.get("details") is True
    try:
        import ctypes
        prctl = ctypes.CDLL(None, use_errno=True).prctl
    except Exception:  # noqa: BLE001
        prctl = None
    forget_ctypes()
    announce_and_preload(code, rpc_out)
    reader = protocol.LineReader(control_fd, limit=1024)
    child, generation = None, None
    host = os.getpid()

    def stop(pid):
        try:
            os.kill(pid, signal.SIGKILL)
        except OSError:
            pass
        try:
            os.waitpid(pid, 0)
        except ChildProcessError:
            pass

    def drain():
        os.set_blocking(rpc_in, False)
        try:
            while os.read(rpc_in, 65536):
                pass
        except (BlockingIOError, OSError):
            pass
        os.set_blocking(rpc_in, True)

    try:
        while True:
            if child is not None:
                done, _ = os.waitpid(child, os.WNOHANG)
                if done:
                    child = None
                    try:
                        protocol.write_all(rpc_out, ("\n" + json.dumps(["gone", generation]) + "\n").encode())
                    except OSError:
                        pass
            ready, _, _ = select.select([control_fd], [], [], HOST_POLL_SECONDS)
            if not ready:
                continue
            line = reader.line()
            if line is None:
                return
            parts = line.split(" ")
            if len(parts) != 2 or parts[0] != "spawn" or not parts[1].isdigit():
                continue
            if child is not None:
                stop(child)
                child = None
            drain()
            generation = int(parts[1])
            pid = os.fork()
            if pid == 0:  # APPRENANT
                status = 1
                try:
                    os.close(control_fd)
                    if prctl is not None:
                        prctl(PR_SET_PDEATHSIG, signal.SIGKILL, 0, 0, 0)
                    if os.getppid() != host:
                        os._exit(1)
                    learner_process(code, details, generation, rpc_in, rpc_out)
                    status = 0
                finally:
                    os._exit(status)
            child = pid
    finally:
        if child is not None:
            stop(child)


# --- JUGE ------------------------------------------------------------------------------------------------------

def parse_judge_request(data):
    """Part du JUGE -> (tests, délai par test en s, échéance en s, détails), None si invalide. Pur."""
    try:
        request = json.loads(data.decode("utf-8"))
    except (ValueError, UnicodeDecodeError, AttributeError):
        return None
    if not isinstance(request, dict):
        return None
    tests, per_test, deadline = request.get("tests"), request.get("testTimeoutMs"), request.get("deadlineMs")
    if not isinstance(tests, list) or not tests or not all(isinstance(t, str) for t in tests):
        return None
    if type(per_test) is not int or type(deadline) is not int or per_test <= 0 or deadline <= 0:
        return None
    if preload_ms(request) is None:
        return None
    return tests, per_test / 1000.0, deadline / 1000.0, request.get("details") is True


def remaining_deadline(deadline, spent, allowance):
    """Story #339 (pur) : échéance des tests (s) après un chargement de `spent` s : le chargement est d'abord pris sur
    son budget propre `allowance`, seul l'excédent est retiré de l'échéance."""
    return deadline - max(0.0, spent - allowance)


def judge_module(name, state=None):
    """Module nommé par le code de l'apprenant, vu par les tests : celui DU JUGE (importé ici si c'est un module
    simple de la bibliothèque standard ou, story #325, une bibliothèque tierce de l'image, chargée crochet d'audit
    suspendu : c'est le code installé de l'image, jamais celui de l'apprenant) ; sinon None => référence."""
    if name in THIRD_PARTY_MODULES and name not in sys.modules:
        armed = state["armed"] if state is not None else False
        if state is not None:
            state["armed"] = False
        try:
            preload([name])
        finally:
            if state is not None:
                state["armed"] = armed
    if name in JUDGE_MODULES:
        try:
            __import__(name)
        except ImportError:
            return None
    if name in JUDGE_MODULES or name in THIRD_PARTY_MODULES:
        return sys.modules.get(name)
    return None


def judge_frame(kind, index, columns, state=None):
    """Story #327 : table pandas DU JUGE d'après une table transmise par valeur (None sans pandas => référence)."""
    if judge_module("pandas", state) is None or judge_module("numpy", state) is None:
        return None
    # story #351 : construite par le pandas DU JUGE à partir de valeurs simples déjà contrôlées (aucun code de
    # l'apprenant) ; crochet suspendu le temps de lire les données de fuseau (tzdata) au besoin
    armed = state["armed"] if state is not None else False
    if state is not None:
        state["armed"] = False
    try:
        return protocol.pandas_object(kind, index, columns)
    finally:
        if state is not None:
            state["armed"] = armed


def host_modules(message):
    """Story #327 (pur) : noms d'un message ["modules", noms] de l'hôte, limités aux bibliothèques tierces connues
    (None si ce n'en est pas un)."""
    if type(message) is not list or len(message) != 2 or message[0] != "modules" or type(message[1]) is not list:
        return None
    return [name for name in THIRD_PARTY_MODULES if name in message[1]]


def wait_for_host(channel, budget, load=None, announced=None):
    """Story #327 : JUGE, avant le crochet et hors du délai d'un test : attend l'annonce de l'hôte, charge SA copie
    des bibliothèques nommées par le code (l'hôte charge les siennes en même temps), puis attend que l'hôte ait fini.
    Au plus `budget` secondes (échéance globale + budget de chargement, story #339) : True si prêt, False si le délai
    est dépassé ; `LearnerGone` si l'hôte a disparu. Story #351 : `announced` (liste) reçoit les noms annoncés."""
    load = load if load is not None else preload
    set_handler, sigalrm = signal.signal, signal.SIGALRM
    previous = set_handler(sigalrm, signal.default_int_handler)
    signal.setitimer(signal.ITIMER_REAL, max(budget, 0.001))
    try:
        while True:
            message = protocol.parse_message(channel.raw_line())
            if message is None or channel.absorb(message):
                continue
            names = host_modules(message)
            if names is not None:
                if announced is not None:
                    announced.extend(names)
                load(names)
            elif message[0] == "ready":
                return True
    except KeyboardInterrupt:
        return False
    finally:
        signal.setitimer(signal.ITIMER_REAL, 0)
        set_handler(sigalrm, previous)


def judge_array(dtype, shape, values, state=None):
    """Story #325 : tableau numpy DU JUGE d'après un tableau transmis par valeur (None sans numpy => référence)."""
    if judge_module("numpy", state) is None:
        return None
    return protocol.numpy_array(dtype, shape, values)


def run_tests(link, start_learner, tests, per_test, deadline, monotonic, messages=None):
    """Charge le code (apprenant n° 1) puis exécute chaque test dans le JUGE ; renvoie (statut du chargement,
    [statut par test]). Un apprenant laissé occupé par un test (délai dépassé pendant un appel) est remplacé par un
    apprenant neuf avant le test suivant. `LearnerGone` (apprenant mort de lui-même, protocole rompu) se propage :
    aucun rapport n'est alors écrit.

    messages (story #254) : liste remplie par [message du chargement, message de chaque test] (None = réussi)."""
    setitimer, itimer_real, sigalrm = signal.setitimer, signal.ITIMER_REAL, signal.SIGALRM
    set_handler, on_alarm = signal.signal, signal.default_int_handler
    restore_target = builtins.__dict__
    snapshot = dict(restore_target)
    classify, describe_ = status_of, describe
    passed, exception, timeout = PASSED, EXCEPTION, TIMEOUT
    test_file = TEST_FILE
    started = monotonic()
    failures = [None]
    gone = protocol.LearnerGone

    def guarded(action, *args):
        """action(*args) sous minuteur ; None si elle s'est terminée normalement, sinon le statut."""
        remaining = deadline - (monotonic() - started)
        if remaining <= 0:
            return timeout
        set_handler(sigalrm, on_alarm)
        setitimer(itimer_real, min(per_test, remaining))
        try:
            action(*args)
            return None
        except gone:
            raise
        except BaseException as error:  # noqa: BLE001 : toute issue d'un test devient un statut générique
            failures[0] = error
            return classify(error)
        finally:
            setitimer(itimer_real, 0)
            restore_target.clear()
            restore_target.update(snapshot)

    def message_of(status):
        error, failures[0] = failures[0], None
        if status == passed or messages is None:
            return None
        if error is None:
            return "This test defines no test_ function." if status == exception else status
        if status == timeout:
            return "Time limit exceeded."
        return describe_(error, status)

    loaded = {}

    def load():
        status, message, names = start_learner()
        loaded.update(status=status, message=message, names=names)

    def bound():
        return [(name, link.load(wire)) for name, wire in loaded["names"]]

    def run_one(test_code):
        try:
            compiled = compile(test_code, test_file, "exec")
        except (SyntaxError, ValueError):
            failures[0] = None
            return exception  # test mal écrit (refusé à la saisie) : jamais un succès
        scope = {}

        def prepare():
            scope["own"] = protocol.LiveScope(link, {"__name__": protocol.TEST_MODULE,
                                                     "__builtins__": dict(snapshot)}, bound())
        failure = guarded(prepare)
        if failure is not None:
            return failure
        own = scope["own"]
        before = set(own)
        link.take_callback_failure()
        failure = guarded(exec, compiled, own)
        if failure is not None:
            return failure
        functions = [own[name] for name in sorted(set(own) - before)
                     if type(name) is str and name.startswith("test_") and callable(dict.__getitem__(own, name))]
        if not functions:
            return exception
        for function in functions:
            failure = guarded(function)
            if failure is not None:
                return failure
            callback_failure = link.take_callback_failure()
            if callback_failure is not None:  # assertion d'un rappel « avalée » par le code de l'apprenant
                failures[0] = callback_failure
                return classify(callback_failure)
        return passed

    def record(status, message=None):
        if messages is not None:
            messages.append(message if message is not None else message_of(status))
        else:
            failures[0] = None
        return status

    failure = guarded(load)
    if failure is not None:
        record(failure)
        if messages is not None:
            messages.extend([None] * len(tests))
        return failure, [failure] * len(tests)
    load_status = loaded["status"]
    if load_status != passed:
        if messages is not None:
            messages.append(loaded["message"])
            messages.extend([None] * len(tests))
        return load_status, [load_status] * len(tests)
    record(passed)
    statuses = []
    for test_code in tests:
        if link.broken:
            failure = guarded(load)  # apprenant occupé par le test précédent : un apprenant neuf
            if failure is None and loaded["status"] != passed:
                failure = loaded["status"]
            if failure is not None:
                statuses.append(record(failure))
                continue
        statuses.append(record(run_one(test_code)))
    return passed, statuses


def drain_output(channel, fd, limit=1000):
    """Story #325 : lit, sans attendre, la sortie encore en attente dans le tube (apprenant laissé occupé par le
    dernier test) ; les autres messages sont ignorés."""
    try:
        os.set_blocking(fd, False)
    except OSError:
        return
    try:
        for _ in range(limit):
            try:
                line = channel.reader.line()
            except (BlockingIOError, OSError):
                return
            if line is None:
                return
            message = protocol.parse_message(line)
            if message is not None:
                channel.absorb(message)
    finally:
        try:
            os.set_blocking(fd, True)
        except OSError:
            pass


def judge(request_fd, nonce, report_fd, control_fd, channel_in, channel_out, stdout_fd, stderr_fd):
    """JUGE : n'a ni le jeton ni le code de l'apprenant. Demande à l'hôte les apprenants, exécute les tests sous le
    crochet d'audit et écrit son rapport signé par le NONCE sur le tube vers le superviseur. Code de sortie 0 si le
    rapport est écrit, 1 sinon (apprenant mort de lui-même, protocole rompu, requête invalide)."""
    import time
    silence(stdout_fd, stderr_fd)
    hide_supervisor()  # non « dumpable » : l'apprenant, de même uid, ne peut pas lire ses tests en mémoire
    forget_ctypes()
    raw = read_all(request_fd)
    parsed = parse_judge_request(raw)
    if parsed is None:
        return 1
    tests, per_test, deadline, details = parsed
    allowance = preload_seconds(raw)
    snapshot = dict(builtins.__dict__)
    state = {"armed": False}
    begun = time.monotonic()
    preload(named_modules("\n".join(tests)))  # bibliothèques tierces des tests : avant le crochet
    channel = protocol.Channel(channel_in, channel_out, MAX_OUTPUT)
    announced = []
    try:
        ready = wait_for_host(channel, deadline + allowance - (time.monotonic() - begun), announced=announced)
    except protocol.LearnerGone:
        return 1
    # story #351 : temps RÉELLEMENT passé à charger les bibliothèques (mesuré à chaque validation, pas seulement en CI)
    load_ms = min(int((time.monotonic() - begun) * 1000), MAX_LIBRARY_LOAD_MS) if announced else None
    # story #327 : le chargement ne compte jamais dans le délai d'un test ; story #339 : il est pris d'abord sur son
    # budget propre (preloadMs), seul l'excédent réduit l'échéance des tests
    deadline = remaining_deadline(deadline, time.monotonic() - begun, allowance)
    if not ready or deadline <= 0:
        extra = None
        if details:
            extra = {"loadMessage": PRELOAD_TIMEOUT_MESSAGE, "messages": [None] * len(tests), "output": "",
                     "outputTruncated": False}
        protocol.write_all(report_fd, result_line(nonce, TIMEOUT, [TIMEOUT] * len(tests), extra,
                                                  load_ms=load_ms).encode("ascii"))
        return 0
    link = protocol.JudgeLink(channel, snapshot, lambda name: judge_module(name, state),
                              lambda dtype, shape, values: judge_array(dtype, shape, values, state),
                              lambda kind, index, columns: judge_frame(kind, index, columns, state)).install()
    generation = [0]

    def start_learner():
        generation[0] += 1
        link.reset()
        protocol.write_all(control_fd, ("spawn %d\n" % generation[0]).encode("ascii"))
        while True:
            message = protocol.parse_message(channel.raw_line())
            if message is None or channel.absorb(message):
                continue  # story #325 : sortie de l'apprenant précédent (tué) gardée
            if message == ["hello", generation[0]]:
                break
            if message[0] == "gone" and message[1:] == [generation[0]]:
                raise protocol.LearnerGone("the program stopped")
        loaded = channel.receive()
        if loaded[0] != "loaded" or len(loaded) != 4 or loaded[1] not in STATUSES or type(loaded[3]) is not list:
            raise protocol.LearnerGone("the program sent an invalid answer")
        message = loaded[2] if type(loaded[2]) is str else None
        names = [(pair[0], pair[1]) for pair in loaded[3]
                 if type(pair) is list and len(pair) == 2 and type(pair[0]) is str]
        return loaded[1], (message[:MAX_MESSAGE] if message is not None else None), names

    line_of = result_line
    messages = [] if details else None
    sys.addaudithook(make_audit_hook(state))
    sys.modules.pop("__main__", None)
    state["armed"] = True
    try:
        load, statuses = run_tests(link, start_learner, tests, per_test, deadline, time.monotonic, messages)
    except protocol.LearnerGone:
        return 1
    finally:
        state["armed"] = False
    extra = None
    if details:
        # story #325 : sortie transmise au fil de l'eau par CHAQUE apprenant (relancés après un délai compris)
        drain_output(channel, channel_in)
        output, truncated = channel.output_text()
        extra = {"loadMessage": messages[0], "messages": messages[1:1 + len(statuses)],
                 "output": output[:MAX_OUTPUT], "outputTruncated": truncated or len(output) > MAX_OUTPUT}
    protocol.write_all(report_fd, line_of(nonce, load, statuses, extra, load_ms=load_ms).encode("ascii"))
    return 0


# --- SUPERVISEUR ---------------------------------------------------------------------------------------------------

def _child(run):
    """Processus fils : run() puis sortie immédiate (jamais de retour dans le code du superviseur)."""
    status = 1
    try:
        status = run() or 0
    finally:
        os._exit(status)


def main(argv, stdin, stdout_fd=1, stderr_fd=2):
    """SUPERVISEUR (stories #263, #302) : ne charge JAMAIS le code de l'apprenant ni les tests ; seul il détient le
    jeton.

    1. tubes puis création de l'HÔTE DES APPRENANTS et du JUGE (fork) AVANT de lire la charge et le jeton : ils
    ferment aussitôt l'entrée standard et effacent leurs arguments ; 2. charge contrôlée (invalide : tout est tué,
    code 2) ; CODE seul à l'hôte, TESTS seuls au juge ; 3. le superviseur se rend non « dumpable », lit le jeton,
    ferme l'entrée standard ; 4. il attend le rapport du juge jusqu'à l'échéance + GRACE_SECONDS, puis TUE le juge et
    le groupe de l'hôte (apprenants compris) ; 5. il relit le rapport avec son propre module json et le réécrit,
    signé par le JETON, sur la sortie standard. Rapport absent ou mal formé = aucune ligne signée (le backend conclut
    à une interruption), code 1."""
    import select as select_module
    import time
    code_r, code_w = os.pipe()
    control_r, control_w = os.pipe()
    to_learner_r, to_learner_w = os.pipe()
    from_learner_r, from_learner_w = os.pipe()
    sys.stdout.flush()
    sys.stderr.flush()

    def leave_stdin():
        try:
            stdin.close()
        except (OSError, ValueError):
            pass
        os.close(0)

    host_pid = os.fork()
    if host_pid == 0:  # HÔTE DES APPRENANTS
        def run_host():
            forget_argv(argv)
            leave_stdin()
            for fd in (code_w, control_w, to_learner_w, from_learner_r):
                os.close(fd)
            learner_host(code_r, control_r, to_learner_r, from_learner_w, stdout_fd, stderr_fd)
        _child(run_host)
    nonce = os.urandom(32).hex()
    request_r, request_w = os.pipe()
    report_r, report_w = os.pipe()
    judge_pid = os.fork()
    if judge_pid == 0:  # JUGE
        def run_judge():
            forget_argv(argv)
            leave_stdin()
            for fd in (code_r, code_w, control_r, to_learner_r, from_learner_w, request_w, report_r):
                os.close(fd)
            return judge(request_r, nonce, report_w, control_w, from_learner_r, to_learner_w, stdout_fd, stderr_fd)
        _child(run_judge)
    for fd in (code_r, control_r, control_w, to_learner_r, to_learner_w, from_learner_r, from_learner_w, request_r,
               report_w):
        os.close(fd)

    def stop_everything(grace=0.0):
        # fin normale : l'hôte voit la fin du tube de contrôle, tue et récolte son apprenant puis sort de lui-même
        until = time.monotonic() + grace
        while time.monotonic() < until:
            try:
                if os.waitpid(host_pid, os.WNOHANG)[0]:
                    break
            except ChildProcessError:
                break
            time.sleep(0.01)
        for kill, target in ((os.kill, judge_pid), (os.killpg, host_pid), (os.kill, host_pid)):
            try:
                kill(target, signal.SIGKILL)
            except OSError:
                pass
        for pid in (judge_pid, host_pid):
            try:
                os.waitpid(pid, 0)
            except ChildProcessError:
                pass

    hide_supervisor()
    parsed = parse_payload(argv[1] if len(argv) > 1 else "")
    token = read_token(stdin) if parsed is not None else None
    try:
        stdin.close()
        os.close(0)
    except OSError:
        pass
    if parsed is None or token is None:
        for fd in (code_w, request_w, report_r):
            os.close(fd)
        stop_everything()
        os.write(stderr_fd, b"invalid validation request\n")
        return INVALID
    preload = preload_seconds(argv[1])
    host_part, judge_part = split_payload(parsed, preload)
    for fd, part in ((code_w, host_part), (request_w, judge_part)):
        try:
            protocol.write_all(fd, json.dumps(part).encode("utf-8"))
        except OSError:
            pass
        finally:
            os.close(fd)
    _, tests, _, deadline, details = parsed
    limit = time.monotonic() + deadline + preload + GRACE_SECONDS
    data, timed_out = collect(report_r, judge_pid, limit, time.monotonic, select_module.select, os.read, os.waitpid,
                              os.kill)
    os.close(report_r)
    stop_everything(0.0 if timed_out else HOST_EXIT_GRACE_SECONDS)
    report = timed_out_report(len(tests), details) if timed_out else parse_worker_report(data, nonce, len(tests),
                                                                                          details)
    if report is None:
        return 1
    load, statuses, extra = report
    load_ms = None if timed_out else parse_worker_load_ms(data, nonce)
    os.write(stdout_fd, result_line(token, load, statuses, extra, load_ms=load_ms).encode("ascii"))
    return 0


if __name__ == "__main__":
    status = main(sys.argv, sys.stdin)
    os._exit(status)
