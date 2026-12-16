"""Point d'entrée de l'image learnai-python-runner (story #248).

Exécute le code de l'apprenant reçu en PREMIER argument, dans ce processus (PID 1 du conteneur jetable), et traduit
l'issue en code de sortie stable, lu par le service d'exécution (runner-service, RunStatus) :
  0 = OK, 1 = RUNTIME_ERROR (exception non rattrapée), 3 = SYNTAX_ERROR (code non compilable),
  4 = MEMORY_LIMIT (MemoryError). Le noyau ajoute 137 (SIGKILL : dépassement de la limite mémoire du conteneur).
Les limites (réseau, mémoire, processus, CPU, fichiers) sont posées par Docker, pas par ce script.
"""
import sys
import traceback

OK = 0
RUNTIME_ERROR = 1
SYNTAX_ERROR = 3
MEMORY_LIMIT = 4
FILENAME = "<learner>"


def compile_learner_code(code):
    """Code compilé, ou None après avoir écrit l'erreur de syntaxe (sans trace interne) sur stderr."""
    try:
        return compile(code, FILENAME, "exec")
    except (SyntaxError, ValueError) as error:  # ValueError : octet nul dans le source
        sys.stderr.write("".join(traceback.format_exception_only(type(error), error)))
        return None


def learner_frames(tb):
    """Trace sans les cadres de ce script : l'apprenant ne voit que son code."""
    while tb is not None and tb.tb_frame.f_code.co_filename != FILENAME:
        tb = tb.tb_next
    return tb


def run(code):
    compiled = compile_learner_code(code)
    if compiled is None:
        return SYNTAX_ERROR
    namespace = {"__name__": "__main__", "__builtins__": __builtins__}
    try:
        exec(compiled, namespace)
    except MemoryError:
        sys.stderr.write("MemoryError: the program used more memory than allowed\n")
        return MEMORY_LIMIT
    except SystemExit as stop:
        code_value = stop.code
        if code_value is None:
            return OK
        if isinstance(code_value, int):
            return code_value & 0xFF
        sys.stderr.write(str(code_value) + "\n")
        return RUNTIME_ERROR
    except BaseException as error:  # noqa: BLE001 : toute exception de l'apprenant est une erreur d'exécution
        sys.stderr.write("".join(traceback.format_exception(type(error), error, learner_frames(error.__traceback__))))
        return RUNTIME_ERROR
    return OK


def main(argv):
    code = argv[1] if len(argv) > 1 else ""
    status = run(code)
    try:
        sys.stdout.flush()
        sys.stderr.flush()
    except Exception:  # noqa: BLE001 : sortie fermée, le code de sortie reste la seule information
        pass
    return status


if __name__ == "__main__":
    sys.exit(main(sys.argv))
