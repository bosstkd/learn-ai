"""Bac à sable d'exécution Python des exercices de code (story #61).

Le conteneur `sandbox` n'a AUCUN réseau joignable (seul membre d'un réseau Docker interne) : il échange avec le
backend par une FILE DE FICHIERS sur un volume nommé partagé (`CODE_SANDBOX_DIR`, défaut /var/lib/learnai-sandbox) :
- le backend dépose `jobs/<id>.json` (écrit à côté puis renommé : jamais lu à moitié) :
  {"id", "code", "tests": [{"name", "code"}], "timeoutSeconds", "submittedAt" (epoch ms)} ;
- ce serveur le réserve (renommage en `.running`), l'exécute (harness.py, processus jetable) et écrit
  `results/<id>.json` (même principe) : {"id", "status": ok|timeout|error|invalid, "passed", "total",
  "tests": [{"name", "passed", "message"}], "error", "output", "outputTruncated", "durationMs"} ;
- `heartbeat` est réécrit toutes les HEARTBEAT_SECONDS : le backend s'en sert pour savoir si le bac à sable tourne.

Chaque exécution : dossier de travail temporaire vide, environnement vidé, nouvelle session (tout le groupe de
processus est tué au-delà du délai, 10 s au plus), utilisateur sans droits (nobody, 65534) si le serveur est root,
limites du noyau et crochet d'audit posés par harness.py. Commande `--healthcheck` : code 0 si le battement est récent.

Story #156 : sans `cap_add` (refusé par DevPilot), le serveur ne peut pas changer d'uid : chaque exécution tourne
sous l'uid 1001 du serveur. La séparation d'avec la file partagée et les autres exécutions est donc confiée au
noyau par LANDLOCK (sans privilège) : `CODE_SANDBOX_ISOLATION` = `required` (défaut des compose : le serveur
refuse de démarrer si Landlock est indisponible, plus rien n'est exécuté), `auto` (exécute quand même, signalé),
`off`, et (story #161) `kernel` = Landlock OU noyau gVisor (runtime `runsc` : pas de Landlock, mais le code
n'atteint que le noyau simulé). Au démarrage, une exécution d'essai mesure l'isolation réelle, écrite dans le battement (`isolation`) et
dans chaque résultat. Un runtime de conteneur type gVisor (`SANDBOX_RUNTIME=runsc`) s'y ajoute si l'hôte l'a.
"""

import argparse
import json
import os
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import threading
import time

HARNESS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "harness.py")
MAX_TIMEOUT_SECONDS = 10
MAX_CODE_LENGTH = 20000
MAX_TESTS = 30
MAX_TEST_NAME = 120
MAX_JOB_BYTES = 256 * 1024
MAX_HARNESS_OUTPUT = 256 * 1024
MAX_MESSAGE = 500
MAX_JOB_AGE_SECONDS = 30
HEARTBEAT_SECONDS = 2
HEARTBEAT_MAX_AGE_SECONDS = 10
JOB_ID = re.compile(r"^[A-Za-z0-9-]{8,64}$")
UNPRIVILEGED_ID = 65534
TIMEOUT_MESSAGE = "Time limit exceeded ({seconds} s): the program was stopped."
ISOLATION_MODES = ("auto", "required", "kernel", "off")
PROBE_REQUEST = {"code": "x = 1", "tests": [{"name": "probe", "code": "assert x == 1"}], "timeoutSeconds": 5}


def validate(request):
    """Demande normalisée, ou message d'erreur (anglais) si elle est invalide. Pur."""
    if not isinstance(request, dict):
        return None, "The request must be a JSON object."
    code = request.get("code")
    tests = request.get("tests")
    if not isinstance(code, str) or len(code) > MAX_CODE_LENGTH:
        return None, f"The code must be a text of at most {MAX_CODE_LENGTH} characters."
    if not isinstance(tests, list) or not 1 <= len(tests) <= MAX_TESTS:
        return None, f"An exercise has 1 to {MAX_TESTS} tests."
    clean = []
    for test in tests:
        if not isinstance(test, dict) or not isinstance(test.get("name"), str) \
                or not isinstance(test.get("code"), str) or len(test["code"]) > MAX_CODE_LENGTH:
            return None, "Each test has a name and some code."
        clean.append({"name": test["name"][:MAX_TEST_NAME], "code": test["code"]})
    timeout = request.get("timeoutSeconds", MAX_TIMEOUT_SECONDS)
    if not isinstance(timeout, (int, float)) or isinstance(timeout, bool) or timeout <= 0:
        return None, "timeoutSeconds must be a positive number."
    return {"code": code, "tests": clean, "timeoutSeconds": min(float(timeout), MAX_TIMEOUT_SECONDS)}, None


def summarize(tests, lines, timed_out, return_code, timeout_seconds):
    """Résultat à partir des lignes JSON émises par harness.py (les tests non terminés sont échoués). Pur."""
    reported = {}
    done = None
    isolation = None
    for line in lines:
        try:
            event = json.loads(line)
        except (ValueError, UnicodeDecodeError):
            continue
        if not isinstance(event, dict):
            continue
        if event.get("event") == "test" and isinstance(event.get("index"), int) \
                and 0 <= event["index"] < len(tests) and event["index"] not in reported:
            reported[event["index"]] = (bool(event.get("passed")), str(event.get("message") or "")[:MAX_MESSAGE])
        elif event.get("event") == "done" and done is None:
            done = event
        elif event.get("event") == "start" and isinstance(event.get("isolation"), str):
            isolation = event["isolation"][:MAX_MESSAGE]
    if timed_out:
        missing = TIMEOUT_MESSAGE.format(seconds=f"{timeout_seconds:g}")
    elif done is None:
        missing = f"The program stopped unexpectedly (exit code {return_code})."
    else:
        missing = "This test did not run."
    results = []
    for index, test in enumerate(tests):
        passed, message = reported.get(index, (False, missing))
        results.append({"name": test["name"], "passed": passed, "message": message})
    status = "timeout" if timed_out else ("ok" if done is not None else "error")
    error = None
    if timed_out:
        error = missing
    elif done is None:
        error = missing
    elif done.get("error"):
        error = str(done["error"])[:MAX_MESSAGE]
    output = str(done.get("output") or "") if done else ""
    return {
        "status": status,
        "passed": sum(1 for r in results if r["passed"]),
        "total": len(results),
        "tests": results,
        "error": error,
        "output": output[:4000],
        "outputTruncated": bool(done.get("outputTruncated")) if done else False,
        "isolation": isolation,
    }


def run(request, python=None, isolation="auto"):
    """Exécute une demande VALIDÉE dans un processus jetable et renvoie le résultat (`isolation` : mode exigé du
    harnais, story #156)."""
    timeout = request["timeoutSeconds"]
    workdir = tempfile.mkdtemp(prefix="learnai-run-")
    privileged = hasattr(os, "geteuid") and os.geteuid() == 0
    extra = {}
    if privileged:
        os.chown(workdir, UNPRIVILEGED_ID, UNPRIVILEGED_ID)
        extra = {"user": UNPRIVILEGED_ID, "group": UNPRIVILEGED_ID, "extra_groups": []}
    started = time.monotonic()
    chunks = []
    try:
        process = subprocess.Popen(
            [python or sys.executable, "-I", "-S", "-B", HARNESS],
            cwd=workdir, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
            env={"PATH": "/usr/local/bin:/usr/bin:/bin", "LANG": "C.UTF-8", "HOME": workdir},
            start_new_session=True, close_fds=True, umask=0o077, **extra)

        def read():
            size = 0
            while True:
                block = process.stdout.read(65536)
                if not block:
                    return
                if size < MAX_HARNESS_OUTPUT:
                    chunks.append(block[:MAX_HARNESS_OUTPUT - size])
                size += len(block)

        reader = threading.Thread(target=read, daemon=True)
        reader.start()
        try:
            process.stdin.write(json.dumps({"code": request["code"], "tests": request["tests"],
                                            "timeoutSeconds": timeout, "isolation": isolation}).encode("utf-8"))
            process.stdin.close()
        except BrokenPipeError:
            pass
        timed_out = False
        try:
            process.wait(timeout=timeout)
        except subprocess.TimeoutExpired:
            timed_out = True
        if timed_out:
            # Tout le groupe de processus (pas encore récolté : son identifiant ne peut pas avoir été réutilisé).
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except (ProcessLookupError, PermissionError):
                process.kill()
            process.wait()
        reader.join(timeout=2)
        process.stdout.close()
        lines = b"".join(chunks).decode("utf-8", errors="replace").splitlines()
        result = summarize(request["tests"], lines, timed_out, process.returncode, timeout)
    finally:
        shutil.rmtree(workdir, ignore_errors=True)
    result["durationMs"] = int((time.monotonic() - started) * 1000)
    return result


def write_atomically(path, payload, mode=0o644):
    tmp = path + ".tmp"
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, mode)
    with os.fdopen(fd, "w", encoding="utf-8") as out:
        json.dump(payload, out)
    os.chmod(tmp, mode)
    os.replace(tmp, path)


def process_job(root, job_id, now_ms=None, python=None, isolation="auto"):
    """Traite un travail déjà réservé (`jobs/<id>.running`) et écrit son résultat ; renvoie le résultat."""
    running = os.path.join(root, "jobs", job_id + ".running")
    try:
        if os.path.getsize(running) > MAX_JOB_BYTES:
            result = {"status": "invalid", "error": "The request is too large."}
        else:
            with open(running, encoding="utf-8") as source:
                job = json.load(source)
            submitted = job.get("submittedAt") if isinstance(job, dict) else None
            now = now_ms if now_ms is not None else int(time.time() * 1000)
            if isinstance(submitted, (int, float)) and now - submitted > MAX_JOB_AGE_SECONDS * 1000:
                return None  # le backend a déjà abandonné : rien à répondre
            request, error = validate(job)
            result = run(request, python, isolation) if request else {"status": "invalid", "error": error}
    except (OSError, ValueError) as error:
        result = {"status": "invalid", "error": f"Unreadable request ({type(error).__name__})."}
    finally:
        try:
            os.remove(running)
        except OSError:
            pass
    result["id"] = job_id
    write_atomically(os.path.join(root, "results", job_id + ".json"), result)
    return result


def claim(root, name):
    """Réserve `jobs/<name>` (renommage atomique) ; renvoie l'identifiant ou None."""
    if not name.endswith(".json"):
        return None
    job_id = name[:-5]
    jobs = os.path.join(root, "jobs")
    if not JOB_ID.match(job_id):
        try:
            os.remove(os.path.join(jobs, name))
        except OSError:
            pass
        return None
    try:
        os.rename(os.path.join(jobs, name), os.path.join(jobs, job_id + ".running"))
    except OSError:
        return None
    return job_id


def prepare(root):
    """Crée jobs/ et results/ ; root : ils appartiennent au propriétaire du dossier partagé (le backend, uid 1001),
    sinon le backend ne pourrait pas y déposer ses travaux si le bac à sable démarre le premier."""
    owner = os.stat(root)
    for sub in ("jobs", "results"):
        path = os.path.join(root, sub)
        os.makedirs(path, exist_ok=True)
        if os.geteuid() == 0:
            os.chown(path, owner.st_uid, owner.st_gid)
            os.chmod(path, 0o700)
    for name in os.listdir(os.path.join(root, "jobs")):
        if name.endswith(".running"):
            try:
                os.remove(os.path.join(root, "jobs", name))
            except OSError:
                pass


def beat(root, isolation=None):
    payload = {"at": int(time.time() * 1000), "pid": os.getpid(), "uid": os.geteuid()}
    if isolation is not None:
        payload["isolation"] = isolation
    write_atomically(os.path.join(root, "heartbeat"), payload)


def isolation_decision(mode, measured):
    """Story #156 (pur) : (démarrer ?, message) selon le mode et l'isolation mesurée par l'exécution d'essai."""
    if mode == "off":
        return True, "sandbox: Landlock isolation disabled (CODE_SANDBOX_ISOLATION=off)"
    if measured and measured.startswith("landlock"):
        return True, f"sandbox: runs isolated by {measured}"
    if mode == "kernel" and measured and measured.startswith("gvisor"):
        return True, f"sandbox: runs isolated by the gVisor kernel ({measured})"
    if mode in ("required", "kernel"):
        wanted = "Landlock" if mode == "required" else "Landlock or gVisor"
        return False, (f"sandbox: {wanted} isolation required but unavailable ({measured}): refusing to start "
                       "(scripts/sandbox-host-check.py explains why)")
    return True, (f"sandbox: WARNING Landlock isolation unavailable ({measured}): learner code can reach "
                  "the shared queue (CODE_SANDBOX_ISOLATION=auto)")


def probe_isolation(python=None, mode="auto"):
    """Exécution d'essai : isolation réellement obtenue par le harnais (ou "none: ...")."""
    result = run(dict(PROBE_REQUEST), python, "auto" if mode in ("required", "kernel") else mode)
    return result.get("isolation") or f"none: probe {result.get('status')}"


def probe_report(mode, python=None):
    """Story #161 : essai d'isolation dans le conteneur (même runtime, profil seccomp, utilisateur que le service) ;
    une ligne JSON {mode, measured, uid, start, message} ; code 0 si le serveur démarrerait, 2 sinon. Utilisé par
    scripts/sandbox-host-check.py avant le déploiement : la recette ne démarre jamais un bac à sable qui refuserait."""
    if mode not in ISOLATION_MODES:
        print(json.dumps({"mode": mode, "start": False, "message": "unknown isolation mode"}), flush=True)
        return 2
    measured = probe_isolation(python=python, mode=mode) if mode != "off" else "off"
    start, message = isolation_decision(mode, measured)
    print(json.dumps({"mode": mode, "measured": measured, "uid": os.geteuid(), "start": start,
                      "message": message}), flush=True)
    return 0 if start else 2


def serve(root, workers=2, stop=None, poll_seconds=0.05, python=None, isolation="auto", measured=None):
    """Boucle principale : battement, réservation des travaux (au plus `workers` en parallèle), exécution."""
    stop = stop or threading.Event()
    prepare(root)
    slots = threading.BoundedSemaphore(workers)
    last_beat = 0.0

    def work(job_id):
        try:
            process_job(root, job_id, python=python, isolation=isolation)
        except Exception as error:  # noqa: BLE001 - jamais tuer la boucle
            print(f"sandbox: job {job_id} failed: {type(error).__name__}", file=sys.stderr, flush=True)
        finally:
            slots.release()

    while not stop.is_set():
        if time.monotonic() - last_beat >= HEARTBEAT_SECONDS:
            beat(root, measured)
            last_beat = time.monotonic()
        try:
            names = sorted(os.listdir(os.path.join(root, "jobs")))
        except OSError:
            names = []
        for name in names:
            if not name.endswith(".json"):
                continue
            if not slots.acquire(blocking=False):
                break
            job_id = claim(root, name)
            if job_id is None:
                slots.release()
                continue
            threading.Thread(target=work, args=(job_id,), daemon=True).start()
        stop.wait(poll_seconds)


def healthy(root, now=None):
    try:
        with open(os.path.join(root, "heartbeat"), encoding="utf-8") as source:
            at = json.load(source)["at"]
    except (OSError, ValueError, KeyError, TypeError):
        return False
    return ((now if now is not None else time.time() * 1000) - at) <= HEARTBEAT_MAX_AGE_SECONDS * 1000


def main(argv=None):
    parser = argparse.ArgumentParser(description="learn AI code exercise sandbox")
    parser.add_argument("--dir", default=os.environ.get("CODE_SANDBOX_DIR", "/var/lib/learnai-sandbox"))
    parser.add_argument("--workers", type=int, default=int(os.environ.get("CODE_SANDBOX_WORKERS", "2")))
    parser.add_argument("--isolation", default=os.environ.get("CODE_SANDBOX_ISOLATION", "auto"))
    parser.add_argument("--healthcheck", action="store_true")
    parser.add_argument("--probe-isolation", action="store_true",
                        help="story #161: measure the isolation in THIS container, print JSON, exit 0 if it would start")
    args = parser.parse_args(argv)
    if args.healthcheck:
        return 0 if healthy(args.dir) else 1
    if args.probe_isolation:
        return probe_report(args.isolation)
    if args.workers < 1:
        parser.error("--workers must be at least 1")
    if args.isolation not in ISOLATION_MODES:
        parser.error("--isolation (CODE_SANDBOX_ISOLATION) must be auto, required, kernel or off")
    if os.geteuid() != 0:
        print(f"sandbox: running without privileges (uid {os.geteuid()}), exercises run with the server's own "
              "user", flush=True)
    measured = probe_isolation(mode=args.isolation) if args.isolation != "off" else "off"
    start, message = isolation_decision(args.isolation, measured)
    print(message, flush=True)
    if not start:
        return 2
    print(f"sandbox: serving {args.dir} with {args.workers} workers", flush=True)
    stop = threading.Event()
    signal.signal(signal.SIGTERM, lambda *_: stop.set())
    serve(args.dir, args.workers, stop, isolation=args.isolation, measured=measured)
    return 0


if __name__ == "__main__":
    sys.exit(main())
