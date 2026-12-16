"""Harnais de VALIDATION de l'image learnai-python-runner (story #251).

Fait passer le code de l'apprenant aux tests CACHÉS d'un exercice et écrit UNE ligne de résultat signée par un jeton :

  1. lit le JETON aléatoire sur l'entrée standard (une ligne, hexadécimal) AVANT de charger le code de l'apprenant,
     puis ferme l'entrée standard ;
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
    return code, tests, per_test / 1000.0, deadline / 1000.0


def result_line(token, load, tests, marker=MARKER, statuses=STATUSES):
    """Ligne signée, sans json ni constante globale lue à l'appel (valeurs liées à la définition). Pur."""
    for status in (load, *tests):
        if status not in statuses:
            raise ValueError(status)
    body = '{"load":"' + load + '","tests":[' + ",".join('"' + s + '"' for s in tests) + "]}"
    return marker + " " + token + " " + body + "\n"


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


def run_validation(code, tests, per_test, deadline, monotonic):
    """Exécute le code puis chaque test ; renvoie (statut du chargement, [statut par test]). Sans écriture de résultat.

    TOUT ce que le harnais utilise après le début du code de l'apprenant est pris ici en variable LOCALE (fonctions,
    constantes, builtins) : modifier un module (os, signal, json…), les builtins ou même le module du harnais depuis
    le code de l'apprenant ne change pas le harnais. Les builtins sont rétablis après chaque passage.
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
            return classify(error)
        finally:
            setitimer(itimer_real, 0)
            restore_target.clear()
            restore_target.update(snapshot)

    def run_one(test_code, learner_namespace):
        """Statut d'UN test : son code dans une copie de l'espace de noms, puis chaque fonction test_… appelée."""
        try:
            compiled = compile_(test_code, test_file, "exec")
        except (SyntaxError, ValueError):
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

    try:
        compiled = compile_(code, learner_file, "exec")
    except (SyntaxError, ValueError):
        return syntax_error, [syntax_error] * len_(tests)
    namespace = {"__name__": "learner", "__builtins__": builtins}
    load = guarded(exec_, compiled, namespace)
    if load is not None:
        return load, [load] * len_(tests)
    return passed, [run_one(test_code, namespace) for test_code in tests]


def main(argv, stdin, stdout_fd=1, stderr_fd=2):
    token = read_token(stdin)
    try:
        stdin.close()
        os.close(0)
    except OSError:
        pass
    parsed = parse_payload(argv[1] if len(argv) > 1 else "")
    if token is None or parsed is None:
        os.write(stderr_fd, b"invalid validation request\n")
        return INVALID
    code, tests, per_test, deadline = parsed
    import time
    monotonic = time.monotonic
    write = os.write
    # Descripteur PRIVÉ du résultat ; les sorties de l'apprenant partent vers /dev/null.
    result_fd = os.dup(stdout_fd)
    sink = os.open(os.devnull, os.O_WRONLY)
    os.dup2(sink, stdout_fd)
    os.dup2(sink, stderr_fd)
    os.close(sink)
    state = {"armed": False}
    line_of, validate = result_line, run_validation  # liés AVANT le code de l'apprenant
    sys.addaudithook(make_audit_hook(state))
    sys.argv = [sys.argv[0]] if sys.argv else []
    sys.modules.pop("__main__", None)
    state["armed"] = True
    try:
        load, statuses = validate(code, tests, per_test, deadline, monotonic)
    finally:
        state["armed"] = False
    line = line_of(token, load, statuses).encode("ascii")
    del token
    write(result_fd, line)
    return 0


if __name__ == "__main__":
    status = main(sys.argv, sys.stdin)
    os._exit(status)  # pas de finaliseur ni d'atexit de l'apprenant après le résultat
