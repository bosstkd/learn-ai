#!/usr/bin/env python3
"""Story #157 : diagnostic d'un échec des tests Java (devpilot-verify.sh, CI).

Un journal d'exécution tronqué (sortie Maven -q, limite de taille du journal DevPilot) ne dit pas POURQUOI la
construction a échoué. Ce script, appelé APRÈS l'échec, imprime un résumé COURT (fin de journal, donc jamais
tronquée) :

  * la MÉMOIRE de la machine : MemTotal / MemAvailable (/proc/meminfo), limite et pic du cgroup
    (memory.max, memory.peak, memory.events : oom / oom_kill), processeurs ;
  * les rapports surefire de chaque module (target/surefire-reports/*.txt) : totaux, classes en échec avec leur
    premier message ; les traces d'un JVM de test arrêté brutalement (*.dumpstream, hs_err_pid*.log,
    « The forked VM terminated », « Killed », code 137) ;
  * un VERDICT : MEMORY_SUSPECTED (JVM tué, OOM du cgroup, mémoire disponible sous le seuil, rapports
    partiels sans échec), TEST_FAILURES (assertions en échec), NO_TEST_RUN (aucun rapport : compilation en échec
    ou JVM tué au démarrage) ou UNKNOWN.

Usage : test-failure-report.py [--root DIR] [--modules a,b] [--meminfo F] [--cgroup DIR] [--log F] [--out F]
                               [--since EPOCH]
Le code de sortie est toujours 0 (diagnostic seulement) ; --out écrit aussi le résumé dans un fichier.
"""
import argparse
import glob
import os
import re
import sys

# En dessous, un JVM de test (Spring + MongoDB en mémoire, ~1 Go) risque d'être tué par le noyau.
LOW_MEMORY_MB = 1536

# Moins de 90 % des classes rapportées, sans échec : le JVM s'est arrêté avant la fin.
PARTIAL_RATIO = 0.9

TESTS_RUN = re.compile(r"Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)")
JVM_CRASH = re.compile(r"The forked VM terminated|ExecutionException|Killed|exit code 137|"
                       r"OutOfMemoryError|Crashed tests|TestSet has not finished|stream error", re.IGNORECASE)


def read(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            return f.read()
    except OSError:
        return None


def meminfo(path):
    """{clé: Mo} des lignes de /proc/meminfo utiles (pur sur le texte lu)."""
    text = read(path)
    values = {}
    if not text:
        return values
    for line in text.splitlines():
        m = re.match(r"(MemTotal|MemAvailable|SwapTotal|SwapFree):\s+(\d+) kB", line)
        if m:
            values[m.group(1)] = int(m.group(2)) // 1024
    return values


def cgroup(directory):
    """Limite, pic et événements OOM du cgroup v2 (valeurs absentes ignorées)."""
    info = {}
    limit = read(os.path.join(directory, "memory.max"))
    if limit:
        limit = limit.strip()
        info["limitMb"] = None if limit == "max" else int(limit) // (1024 * 1024)
    for name, key in (("memory.peak", "peakMb"), ("memory.current", "currentMb")):
        value = read(os.path.join(directory, name))
        if value and value.strip().isdigit():
            info[key] = int(value.strip()) // (1024 * 1024)
    events = read(os.path.join(directory, "memory.events"))
    if events:
        for line in events.splitlines():
            parts = line.split()
            if len(parts) == 2 and parts[0] in ("oom", "oom_kill") and parts[1].isdigit():
                info[parts[0]] = int(parts[1])
    return info


def recent(paths, since):
    """Fichiers modifiés depuis {@code since} (epoch s ; None = tous) : un rapport d'une exécution antérieure
    (target/ n'est pas nettoyé par « mvn verify ») ne doit pas fausser le diagnostic."""
    return [p for p in paths if since is None or os.path.getmtime(p) >= since]


def surefire(module_dir, since=None):
    """Résumé des rapports surefire d'un module."""
    reports = os.path.join(module_dir, "target", "surefire-reports")
    summary = {"module": os.path.basename(os.path.normpath(module_dir)), "classes": 0, "tests": 0,
               "failures": 0, "errors": 0, "skipped": 0, "failed": [], "crashes": [],
               "testSources": len(glob.glob(os.path.join(module_dir, "src", "test", "java", "**", "*Test.java"),
                                       recursive=True))}
    for path in recent(sorted(glob.glob(os.path.join(reports, "*.txt"))), since):
        text = read(path) or ""
        m = TESTS_RUN.search(text)
        if not m:
            continue
        run, failures, errors, skipped = (int(g) for g in m.groups())
        summary["classes"] += 1
        summary["tests"] += run
        summary["failures"] += failures
        summary["errors"] += errors
        summary["skipped"] += skipped
        if failures or errors:
            name = os.path.basename(path)[:-4]
            first = next((line.strip() for line in text.splitlines()
                          if line.strip() and not line.startswith(("---", "Test set", "Tests run"))), "")
            summary["failed"].append((name, first[:200]))
    for path in recent(sorted(glob.glob(os.path.join(reports, "*.dumpstream"))
                              + glob.glob(os.path.join(module_dir, "hs_err_pid*.log"))
                              + glob.glob(os.path.join(module_dir, "target", "hs_err_pid*.log"))), since):
        text = read(path) or ""
        line = next((l.strip() for l in text.splitlines() if JVM_CRASH.search(l)), None)
        if line is not None or "hs_err_pid" in path:
            summary["crashes"].append((os.path.basename(path), (line or "")[:200]))
    return summary


def verdict(modules, memory, group, log_text):
    """MEMORY_SUSPECTED | TEST_FAILURES | UNKNOWN, et ses raisons (pur)."""
    reasons = []
    if group.get("oom_kill", 0) > 0 or group.get("oom", 0) > 0:
        reasons.append(f"cgroup: oom={group.get('oom', 0)} oom_kill={group.get('oom_kill', 0)}")
    for m in modules:
        if m["crashes"]:
            reasons.append(f"{m['module']}: JVM de test arrêté ({len(m['crashes'])} trace(s))")
        if m["testSources"] and 0 < m["classes"] < PARTIAL_RATIO * m["testSources"] \
                and not (m["failures"] or m["errors"]):
            reasons.append(f"{m['module']}: rapports partiels ({m['classes']}/{m['testSources']}) sans échec : "
                           "JVM de test arrêté en cours de route")
    available = memory.get("MemAvailable")
    if available is not None and available < LOW_MEMORY_MB:
        reasons.append(f"mémoire disponible {available} Mo < {LOW_MEMORY_MB} Mo")
    if log_text and JVM_CRASH.search(log_text):
        reasons.append("journal : " + JVM_CRASH.search(log_text).group(0))
    if reasons:
        return "MEMORY_SUSPECTED", reasons
    silent = [m for m in modules if m["testSources"] and m["classes"] == 0]
    if silent and not any(m["failures"] or m["errors"] for m in modules):
        return "NO_TEST_RUN", [f"{m['module']}: aucun rapport surefire pour {m['testSources']} classe(s) de test "
                               "(compilation en échec, ou JVM tué au démarrage : lire le début du journal)"
                               for m in silent]
    if any(m["failures"] or m["errors"] for m in modules):
        return "TEST_FAILURES", [f"{m['module']}: {m['failures']} échec(s), {m['errors']} erreur(s)"
                                 for m in modules if m["failures"] or m["errors"]]
    return "UNKNOWN", ["aucune trace de test en échec ni de manque de mémoire : lire le journal complet"]


def report(root, module_names, meminfo_path, cgroup_dir, log_path, since=None):
    memory = meminfo(meminfo_path)
    group = cgroup(cgroup_dir)
    modules = [surefire(os.path.join(root, name), since) for name in module_names]
    log_text = read(log_path) if log_path else None
    kind, reasons = verdict(modules, memory, group, log_text)
    lines = ["== Diagnostic de l'échec des tests Java (story #157) =="]
    lines.append("Mémoire : " + (", ".join(f"{k} {v} Mo" for k, v in memory.items()) or "inconnue")
                 + f" ; processeurs : {os.cpu_count()}")
    if group:
        lines.append("cgroup : " + ", ".join(f"{k}={v}" for k, v in group.items()))
    for m in modules:
        lines.append(f"{m['module']} : {m['classes']} classe(s) rapportée(s) / {m['testSources']} source(s), "
                     f"{m['tests']} test(s), {m['failures']} échec(s), {m['errors']} erreur(s), "
                     f"{m['skipped']} sauté(s)")
        for name, first in m["failed"][:20]:
            lines.append(f"  ÉCHEC {name} : {first}")
        for name, first in m["crashes"][:10]:
            lines.append(f"  JVM {name} : {first}")
    lines.append(f"VERDICT : {kind}")
    lines.extend(f"  - {r}" for r in reasons)
    if kind == "MEMORY_SUSPECTED":
        lines.append("  => piste mémoire : relancer avec plus de mémoire, ou réduire "
                     "spring.test.context.cache.maxSize (backend/src/test/resources/spring.properties).")
    return "\n".join(lines) + "\n", kind


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--root", default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    parser.add_argument("--modules", default="prose-markdown,backend")
    parser.add_argument("--meminfo", default="/proc/meminfo")
    parser.add_argument("--cgroup", default="/sys/fs/cgroup")
    parser.add_argument("--log")
    parser.add_argument("--out")
    parser.add_argument("--since", type=float, help="ignorer les rapports antérieurs (epoch s)")
    args = parser.parse_args(argv)
    text, _ = report(args.root, [m for m in args.modules.split(",") if m], args.meminfo, args.cgroup, args.log,
                     args.since)
    sys.stdout.write(text)
    if args.out:
        os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
        with open(args.out, "w", encoding="utf-8") as f:
            f.write(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
