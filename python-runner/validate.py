"""Harnais de VALIDATION de l'image learnai-python-runner (story #251).

Fait passer le code de l'apprenant aux tests CACHÉS d'un exercice et écrit UNE ligne de résultat signée par un jeton :

  1. lit le JETON aléatoire sur l'entrée standard (une ligne, hexadécimal) dans le SUPERVISEUR seulement (voir
     story #263 plus bas), puis ferme l'entrée standard ;
  2. lit la charge en PREMIER argument : JSON {"code": str, "tests": [str], "testTimeoutMs": int, "deadlineMs": int} ;
  3. détourne les sorties de l'apprenant (stdout/stderr vers /dev/null) et garde un descripteur privé pour le résultat ;
  4. arme un crochet d'audit (PEP 578) qui refuse ce qui permettrait au code de l'apprenant d'atteindre le jeton ou le
     harnais (cadres d'appel, ramasse-miettes, traçage, threads, processus, ctypes, /proc, import de __main__) ;
  5. charge le code de l'apprenant (compile + exec, délai testTimeoutMs), puis exécute CHAQUE test dans un espace de
     noms qui lui est propre (copie de celui de l'apprenant) : chaque fonction test_… définie par le test est appelée,
     avec son propre délai ; les builtins sont rétablis après chaque passage du code de l'apprenant ;
  6. écrit sur le descripteur privé : "@@learnai-validation@@ <jeton> <json>" où json =
     {"load": STATUT, "tests": [STATUT, …]} (même ordre que les tests), STATUT parmi PASSED, ASSERTION, EXCEPTION,
     TIMEOUT, MEMORY_LIMIT, SYNTAX_ERROR.

Story #254 : "details": true dans la charge (tests VISIBLES d'un exercice noté, jamais les tests cachés) ajoute au
json "loadMessage", "messages" (un par test, null si réussi : message de l'assertion ou type de l'exception) et
"output"/"outputTruncated" (print() de l'apprenant, au plus MAX_OUTPUT caractères). Messages lus par les DESCRIPTEURS
natifs (aucune méthode de l'apprenant appelée), JSON échappé par le harnais lui-même (module json non utilisé).

Story #263 : DEUX PROCESSUS. Le SUPERVISEUR (ce script) crée d'abord l'EXÉCUTANT (fork) puis seulement lit le jeton :
le jeton n'existe JAMAIS dans le processus qui exécute le code de l'apprenant (étapes 3 à 6 ci-dessus = exécutant,
qui signe son rapport d'un NONCE et l'envoie par un tube). Le superviseur, non « dumpable », relit ce rapport avec son
propre module json, tue l'exécutant à l'échéance (+ GRACE_SECONDS) et écrit seul la ligne signée par le jeton.

Le backend IGNORE toute ligne qui ne porte pas le jeton : un programme qui affiche un faux « réussi » ne valide rien.
Aucune ligne signée (programme qui quitte, tue son processus, dépasse la mémoire ou le délai du conteneur) = échec.
Aucun nom ni code de test, aucune valeur attendue ne sort du harnais : seulement des statuts génériques.
Code de sortie : 0 si la ligne de résultat a été écrite, 2 si la charge ou le jeton sont invalides.
"""
import builtins
import json
import os
import re
import signal
import sys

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
GRACE_SECONDS = 0.4  # au-delà de l'échéance globale, l'exécutant est tué (le conteneur garde 0,7 s de marge)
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
    return code, tests, per_test / 1000.0, deadline / 1000.0, payload.get("details") is True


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


def result_line(token, load, tests, details=None, marker=MARKER, statuses=STATUSES, quote=escape):
    """Ligne signée, sans json ni constante globale lue à l'appel (valeurs liées à la définition). Pur.

    details (story #254) : {"loadMessage": str|None, "messages": [str|None], "output": str, "outputTruncated": bool}.
    """
    for status in (load, *tests):
        if status not in statuses:
            raise ValueError(status)
    body = '{"load":"' + load + '","tests":[' + ",".join('"' + s + '"' for s in tests) + "]"
    if details is not None:
        def text(value):
            return "null" if value is None else quote(value)
        body += (',"loadMessage":' + text(details["loadMessage"])
                 + ',"messages":[' + ",".join(text(m) for m in details["messages"]) + "]"
                 + ',"output":' + quote(details["output"])
                 + ',"outputTruncated":' + ("true" if details["outputTruncated"] else "false"))
    return marker + " " + token + " " + body + "}\n"


class CapturedOutput:
    """sys.stdout/sys.stderr de l'apprenant en mode détaillé : ne garde que de VRAIS str, dans une liste privée."""

    def __init__(self, parts):
        def write(text, append=parts.append, type_=type, str_=str, len_=len):
            if type_(text) is str_:
                append(text)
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


def run_validation(code, tests, per_test, deadline, monotonic, messages=None):
    """Exécute le code puis chaque test ; renvoie (statut du chargement, [statut par test]). Sans écriture de résultat.

    TOUT ce que le harnais utilise après le début du code de l'apprenant est pris ici en variable LOCALE (fonctions,
    constantes, builtins) : modifier un module (os, signal, json…), les builtins ou même le module du harnais depuis
    le code de l'apprenant ne change pas le harnais. Les builtins sont rétablis après chaque passage.
    messages (story #254) : liste remplie par [message du chargement, message de chaque test] (None = réussi).
    """
    setitimer, itimer_real, sigalrm = signal.setitimer, signal.ITIMER_REAL, signal.SIGALRM
    set_handler, on_alarm = signal.signal, signal.default_int_handler
    snapshot = dict(builtins.__dict__)
    restore_target = builtins.__dict__
    classify = status_of
    passed, exception, timeout, syntax_error = PASSED, EXCEPTION, TIMEOUT, SYNTAX_ERROR
    learner_file, test_file = LEARNER_FILE, TEST_FILE
    compile_, exec_, dict_, set_, sorted_, min_, callable_, len_ = (
        compile, exec, dict, set, sorted, min, callable, len)
    starts = str.startswith
    started = monotonic()
    describe_, failures = describe, [None]

    def guarded(action, *args):
        """Exécute action(*args) sous minuteur ; None si elle s'est terminée normalement, sinon le statut."""
        remaining = deadline - (monotonic() - started)
        if remaining <= 0:
            return timeout
        set_handler(sigalrm, on_alarm)
        setitimer(itimer_real, min_(per_test, remaining))
        try:
            action(*args)
            return None
        except BaseException as error:  # noqa: BLE001 : toute issue de l'apprenant devient un statut générique
            failures[0] = error
            return classify(error)
        finally:
            setitimer(itimer_real, 0)
            restore_target.clear()
            restore_target.update(snapshot)

    def message_of(status):
        """Message (mode détaillé) de la dernière exception, décrite APRÈS l'arrêt du minuteur."""
        error, failures[0] = failures[0], None
        if status == passed or messages is None:
            return None
        if error is None:
            return "This test defines no test_ function." if status == exception else status
        if status == timeout:
            return "Time limit exceeded."
        return describe_(error, status)

    def run_one(test_code, learner_namespace):
        """Statut d'UN test : son code dans une copie de l'espace de noms, puis chaque fonction test_… appelée."""
        try:
            compiled = compile_(test_code, test_file, "exec")
        except (SyntaxError, ValueError):
            failures[0] = None
            return exception  # test mal écrit (refusé à la saisie) : jamais un succès
        own = dict_(learner_namespace)
        before = set_(own)
        failure = guarded(exec_, compiled, own)
        if failure is not None:
            return failure
        functions = [own[name] for name in sorted_(set_(own) - before)
                     if starts(name, "test_") and callable_(own[name])]
        if not functions:
            return exception
        for function in functions:
            failure = guarded(function)
            if failure is not None:
                return failure
        return passed

    def record(status):
        if messages is not None:
            messages.append(message_of(status))
        else:
            failures[0] = None
        return status

    try:
        compiled = compile_(code, learner_file, "exec")
    except (SyntaxError, ValueError) as error:
        if messages is not None:
            messages.append(describe_(error, syntax_error))
            messages.extend([None] * len_(tests))
        return syntax_error, [syntax_error] * len_(tests)
    namespace = {"__name__": "learner", "__builtins__": builtins}
    load = guarded(exec_, compiled, namespace)
    if load is not None:
        record(load)
        if messages is not None:
            messages.extend([None] * len_(tests))
        return load, [load] * len_(tests)
    record(passed)
    return passed, [record(run_one(test_code, namespace)) for test_code in tests]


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


def worker(parsed, nonce, report_fd, stdout_fd, stderr_fd):
    """EXÉCUTANT (processus fils) : n'a JAMAIS le jeton. Charge le code de l'apprenant et les tests sous le crochet
    d'audit, écrit son rapport signé par le NONCE sur le tube vers le superviseur. Code de sortie 0."""
    code, tests, per_test, deadline, details = parsed
    import time
    monotonic = time.monotonic
    write = os.write
    # Sorties de l'apprenant vers /dev/null ; le rapport part sur le tube (descripteur privé).
    sink = os.open(os.devnull, os.O_WRONLY)
    os.dup2(sink, stdout_fd)
    os.dup2(sink, stderr_fd)
    os.close(sink)
    state = {"armed": False}
    line_of, validate, output_of = result_line, run_validation, captured_text  # liés AVANT le code de l'apprenant
    parts, messages = [], ([] if details else None)
    if details:
        sys.stdout = sys.stderr = CapturedOutput(parts)
    sys.addaudithook(make_audit_hook(state))
    sys.argv = [sys.argv[0]] if sys.argv else []
    sys.modules.pop("__main__", None)
    state["armed"] = True
    try:
        load, statuses = validate(code, tests, per_test, deadline, monotonic, messages)
    finally:
        state["armed"] = False
    extra = None
    if details:
        output, truncated = output_of(parts)
        extra = {"loadMessage": messages[0], "messages": messages[1:1 + len(statuses)], "output": output,
                 "outputTruncated": truncated}
    write(report_fd, line_of(nonce, load, statuses, extra).encode("ascii"))
    return 0


def main(argv, stdin, stdout_fd=1, stderr_fd=2):
    """SUPERVISEUR (story #263) : ne charge JAMAIS le code de l'apprenant et seul il détient le jeton.

    1. charge contrôlée ; 2. tube + nonce aléatoire, puis création de l'EXÉCUTANT (fork) AVANT de lire le jeton :
    l'exécutant ferme aussitôt l'entrée standard et n'en a donc jamais de copie ; 3. le superviseur se rend non
    « dumpable », lit le jeton, ferme l'entrée standard ; 4. il attend le rapport jusqu'à l'échéance + GRACE_SECONDS,
    puis TUE l'exécutant s'il le faut (le code qui bloque SIGALRM ou arrête le minuteur n'y échappe pas) ; 5. il relit
    le rapport avec son propre module json et le réécrit, signé par le JETON, sur la sortie standard. Rapport absent
    ou mal formé (exécutant qui quitte ou se tue) = aucune ligne signée (le backend conclut à une interruption)."""
    parsed = parse_payload(argv[1] if len(argv) > 1 else "")
    if parsed is None:
        os.write(stderr_fd, b"invalid validation request\n")
        return INVALID
    _, tests, _, deadline, details = parsed
    import select as select_module
    import time
    nonce = os.urandom(32).hex()
    read_fd, write_fd = os.pipe()
    sys.stdout.flush()
    sys.stderr.flush()
    pid = os.fork()
    if pid == 0:  # exécutant
        status = 1
        try:
            os.close(read_fd)
            try:
                stdin.close()
            except (OSError, ValueError):
                pass
            os.close(0)
            status = worker(parsed, nonce, write_fd, stdout_fd, stderr_fd)
        finally:
            os._exit(status)  # jamais de retour dans le code du superviseur
    os.close(write_fd)
    hide_supervisor()
    token = read_token(stdin)
    try:
        stdin.close()
        os.close(0)
    except OSError:
        pass
    if token is None:
        try:
            os.kill(pid, signal.SIGKILL)
            os.waitpid(pid, 0)
        except OSError:
            pass
        os.write(stderr_fd, b"invalid validation request\n")
        return INVALID
    limit = time.monotonic() + deadline + GRACE_SECONDS
    data, timed_out = collect(read_fd, pid, limit, time.monotonic, select_module.select, os.read, os.waitpid, os.kill)
    os.close(read_fd)
    report = timed_out_report(len(tests), details) if timed_out else parse_worker_report(data, nonce, len(tests),
                                                                                          details)
    if report is None:
        return 1
    load, statuses, extra = report
    os.write(stdout_fd, result_line(token, load, statuses, extra).encode("ascii"))
    return 0


if __name__ == "__main__":
    status = main(sys.argv, sys.stdin)
    os._exit(status)
