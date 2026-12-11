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
    }


def run(request, python=None):
    """Exécute une demande VALIDÉE dans un processus jetable et renvoie le résultat."""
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
                                            "timeoutSeconds": timeout}).encode("utf-8"))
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


def process_job(root, job_id, now_ms=None, python=None):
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
            result = run(request, python) if request else {"status": "invalid", "error": error}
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


def beat(root):
    write_atomically(os.path.join(root, "heartbeat"), {"at": int(time.time() * 1000), "pid": os.getpid()})


def serve(root, workers=2, stop=None, poll_seconds=0.05, python=None):
    """Boucle principale : battement, réservation des travaux (au plus `workers` en parallèle), exécution."""
    stop = stop or threading.Event()
    prepare(root)
    slots = threading.BoundedSemaphore(workers)
    last_beat = 0.0

    def work(job_id):
        try:
            process_job(root, job_id, python=python)
        except Exception as error:  # noqa: BLE001 - jamais tuer la boucle
            print(f"sandbox: job {job_id} failed: {type(error).__name__}", file=sys.stderr, flush=True)
        finally:
            slots.release()

    while not stop.is_set():
        if time.monotonic() - last_beat >= HEARTBEAT_SECONDS:
            beat(root)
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
    parser.add_argument("--healthcheck", action="store_true")
    args = parser.parse_args(argv)
    if args.healthcheck:
        return 0 if healthy(args.dir) else 1
    if args.workers < 1:
        parser.error("--workers must be at least 1")
    if os.geteuid() != 0:
        print("sandbox: WARNING not started as root, exercises run with the server's own user", file=sys.stderr,
              flush=True)
    print(f"sandbox: serving {args.dir} with {args.workers} workers", flush=True)
    stop = threading.Event()
    signal.signal(signal.SIGTERM, lambda *_: stop.set())
    serve(args.dir, args.workers, stop)
    return 0


if __name__ == "__main__":
    sys.exit(main())
