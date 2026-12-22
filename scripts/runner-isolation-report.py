#!/usr/bin/env python3
"""Story #254 : RAPPORT des tests d'isolation du moteur d'exécution Python sur le VRAI Docker.

scripts/python-runner-isolation-tests.sh l'écrit à chaque passage (réussi ou non) ; la CI (job python-runner) le
joint en artefact et l'affiche dans le résumé du job. Il prouve que les tests ont VRAIMENT tourné : un passage où
RealDockerIsolationTest est sauté, où les tests du proxy réel sont sautés, ou qui laisse un conteneur, est un échec.

  build --surefire XML --proxy-log FICHIER --status ok|failed [--docker-version V] [--image I] [--leftovers N]
        [--out FICHIER]           écrit le rapport (format learnai-runner-isolation/1), code 0
  check FICHIER [--summary]       code 0 si le rapport prouve un passage complet, 1 sinon (raisons sur stderr) ;
                                  --summary : tableau Markdown sur stdout (résumé de la CI)

Story #324 : la preuve RÉELLE (job CI python-runner : vrais conteneurs jetables, vrai proxy) est CONSERVÉE dans le dépôt :
  record FICHIER --run-url URL [--evidence F]
                                  exige un rapport prouvé (`check`), puis écrit le registre VERSIONNÉ F (défaut
                                  acceptance/runner-isolation-evidence.json, format learnai-runner-isolation-evidence/1) :
                                  exécution CI (URL https), empreinte du rapport, contrôles prouvés, empreinte de chaque
                                  source surveillée (image python-runner, proxy, runner-service, test d'isolation) ;
                                  code 0, 1 si le rapport ne prouve rien (registre inchangé), 2 si l'URL est invalide.
  evidence [--evidence F] [--strict] [--json]
                                  état du registre : missing, stale (source surveillée modifiée, contrôle exigé non
                                  prouvé, URL absente), valid ; commande suivante ; code 1 seulement avec --strict.

Story #339 : MESURES du passage réel (lignes « @@learnai-measure@@ clé=entier … » écrites par RealDockerIsolationTest,
ex. libraryLoadMs = chargement de pandas + scikit-learn sous 0,5 CPU) relevées dans le XML surefire (`measures`),
gardées dans le rapport (`measurements`), le résumé de la CI, le registre versionné et `evidence --json`.
"""
import argparse
import datetime
import hashlib
import json
import os
import re
import sys
import time
import xml.etree.ElementTree as ElementTree

FORMAT = "learnai-runner-isolation/1"
JAVA_CLASS = "com.learnai.runner.RealDockerIsolationTest"
# Contrôles dont le rapport doit montrer l'exécution réelle (noms des méthodes de RealDockerIsolationTest).
REQUIRED_CHECKS = ("fiftyRunsIncludingFailuresLeaveNoOrphanInDockerPsA", "theRunningContainerHasEveryLimit",
                   "aNetworkCallFails", "aForkBombIsStopped", "anInfiniteLoopIsKilledAfterTenSecondsWithTimeout",
                   "allocatingOneGigabyteGivesMemoryLimit",
                   "storyTwoFiftyOneAValidationSignsItsResultWithTheTokenReadOnStdin",
                   "storyTwoFiftyFourADetailedValidationCarriesMessagesAndOutput",
                   "storyTwoSixtyThreeTheSupervisorStopsALearnerThatBlocksTheAlarm",
                   "storyThreeHundredTwoTheTestsRunOutsideTheLearnerInterpreter",
                   "storyThreeHundredTwentyFiveTestObjectsAndNumpyCrossTheProtocol",
                   "storyThreeHundredTwentySevenPandasAndSklearnLoadOnceAndFramesCrossByValue",
                   "storyThreeHundredFiftyOneZonedDatesAndNullableColumnsCrossByValue")
# Story #338 : contrôles qui prouvent les CONTENEURS JETABLES du runner-service (un conteneur neuf, limité, supprimé
# par exécution) : DevPilot n'a pas de socket Docker, ils ne sont vus que par ce passage réel (ou en recette).
CONTAINER_CHECKS = ("fiftyRunsIncludingFailuresLeaveNoOrphanInDockerPsA", "theRunningContainerHasEveryLimit")


def parse_surefire(text):
    """{tests, failures, errors, skipped, passed: [méthodes réussies]} d'un rapport XML surefire. Pur."""
    if not text:
        return {"tests": 0, "failures": 0, "errors": 0, "skipped": 0, "passed": []}
    root = ElementTree.fromstring(text)
    passed = []
    for case in root.iter("testcase"):
        if not any(child.tag in ("failure", "error", "skipped") for child in case):
            passed.append(case.get("name", ""))
    return {key: int(root.get(key, "0") or 0) for key in ("tests", "failures", "errors", "skipped")} | {
        "passed": sorted(passed)}


MEASURE = re.compile(r"@@learnai-measure@@((?: +[A-Za-z][A-Za-z0-9]{0,63}=\d{1,12})+) *$", re.M)


def measures(text):
    """Story #339 (pur) : {clé: entier} des lignes « @@learnai-measure@@ clé=entier … » d'un texte (XML surefire :
    sortie des tests) ; la dernière valeur d'une clé l'emporte ; ligne mal formée ignorée."""
    found = {}
    for match in MEASURE.finditer(text or ""):
        for pair in match.group(1).split():
            key, value = pair.split("=")
            found[key] = int(value)
    return dict(sorted(found.items()))


def parse_unittest(text):
    """{ran, skipped, ok} d'une sortie « python3 -m unittest -v ». Pur."""
    ran = re.search(r"^Ran (\d+) tests?", text or "", re.M)
    skipped = re.search(r"skipped=(\d+)", text or "")
    return {"ran": int(ran.group(1)) if ran else 0, "skipped": int(skipped.group(1)) if skipped else 0,
            "ok": bool(re.search(r"^OK\b", text or "", re.M))}


def build(surefire_text, proxy_text, status, docker_version="", image="", leftovers=0, now=None):
    """Rapport d'un passage. Pur."""
    return {
        "format": FORMAT,
        "status": status,
        "at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(now if now is not None else time.time())),
        "dockerVersion": docker_version,
        "image": image,
        "javaTests": parse_surefire(surefire_text),
        "proxyTests": parse_unittest(proxy_text),
        "leftovers": leftovers,
        "measurements": measures(surefire_text),
    }


def problems(report):
    """Raisons pour lesquelles le rapport ne prouve PAS un passage complet (liste vide = prouvé). Pur."""
    if not isinstance(report, dict) or report.get("format") != FORMAT:
        return ["format de rapport inconnu"]
    found = []
    if report.get("status") != "ok":
        found.append(f"passage en échec (status {report.get('status')})")
    java = report.get("javaTests") or {}
    if not java.get("tests"):
        found.append("RealDockerIsolationTest n'a pas tourné")
    if java.get("skipped"):
        found.append(f"{java['skipped']} test(s) Docker sautés")
    if java.get("failures") or java.get("errors"):
        found.append("tests Docker en échec")
    missing = [name for name in REQUIRED_CHECKS if name not in (java.get("passed") or [])]
    if missing:
        found.append("contrôles non prouvés : " + ", ".join(missing))
    proxy = report.get("proxyTests") or {}
    if not proxy.get("ran") or not proxy.get("ok"):
        found.append("tests du proxy réel non réussis")
    if proxy.get("skipped"):
        found.append(f"{proxy['skipped']} test(s) du proxy réel sautés")
    if report.get("leftovers"):
        found.append(f"{report['leftovers']} conteneur(s) learnai-run restants")
    return found


def summary(report, found):
    java = report.get("javaTests") or {}
    proxy = report.get("proxyTests") or {}
    lines = ["### Isolation du moteur d'exécution Python (vrai Docker)", "",
             "| Élément | Valeur |", "| --- | --- |",
             f"| Verdict | {'prouvé' if not found else 'NON prouvé'} |",
             f"| Docker | {report.get('dockerVersion') or '?'} |",
             f"| Image | {report.get('image') or '?'} |",
             f"| Tests Java (RealDockerIsolationTest) | {java.get('tests', 0)} lancés, {java.get('skipped', 0)} sautés, "
             f"{java.get('failures', 0) + java.get('errors', 0)} en échec |",
             f"| Tests du proxy réel | {proxy.get('ran', 0)} lancés, {proxy.get('skipped', 0)} sautés |",
             f"| Conteneurs restants | {report.get('leftovers', 0)} |"]
    lines += [f"| Mesure {key} | {value} |" for key, value in sorted((report.get("measurements") or {}).items())
              if isinstance(value, int)]
    lines += [f"| Problème | {reason} |" for reason in found]
    return "\n".join(lines) + "\n"


EVIDENCE_FORMAT = "learnai-runner-isolation-evidence/1"
DEFAULT_EVIDENCE = os.path.join("acceptance", "runner-isolation-evidence.json")
RUN_URL = re.compile(r"^https://[^\s/]+/[^\s]+/actions/runs/\d+(/attempts/\d+)?$")
# Sources dont dépend la preuve : toute modification exige un nouveau passage réel (dossiers parcourus récursivement,
# hors tests, caches et résultats de compilation ; le test d'isolation lui-même est surveillé).
WATCHED = ("python-runner", "docker-proxy", "runner-service/Dockerfile", "runner-service/pom.xml",
           "runner-service/src/main", "runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java",
           "scripts/python-runner-isolation-tests.sh")
SKIPPED_DIRS = {"tests", "__pycache__", "target", "node_modules"}
NEXT_ACTION = ("run the CI job \"python-runner\" (scripts/python-runner-isolation-tests.sh), download its artefact "
               "runner-isolation-report, then python3 scripts/runner-isolation-report.py record "
               "runner-isolation-report.json --run-url <URL of the run> and commit "
               "acceptance/runner-isolation-evidence.json (story #326, in one step: GITHUB_TOKEN=… python3 scripts/ci-evidence.py fetch --proof runner-isolation)")


def watched_files(root):
    """Chemins relatifs (triés, séparateur /) des sources surveillées présentes."""
    found = []
    for entry in WATCHED:
        path = os.path.join(root, entry)
        if os.path.isfile(path):
            found.append(entry)
            continue
        for current, dirs, files in os.walk(path):
            dirs[:] = sorted(d for d in dirs if d not in SKIPPED_DIRS)
            for name in files:
                if not name.endswith((".pyc", ".class")):
                    found.append(os.path.relpath(os.path.join(current, name), root).replace(os.sep, "/"))
    return sorted(found)


def source_fingerprints(root):
    """{chemin: SHA-256} des sources surveillées."""
    found = {}
    for rel in watched_files(root):
        with open(os.path.join(root, rel), "rb") as source:
            found[rel] = hashlib.sha256(source.read()).hexdigest()
    return found


def evidence_of(report, report_text, run_url, sources, at=None):
    """Registre de preuve d'après un rapport, ou (None, problèmes). Pur."""
    found = problems(report)
    if not RUN_URL.match(run_url or ""):
        found = found + ["run url: expected https://<host>/<owner>/<repo>/actions/runs/<id>"]
    if not sources:
        found = found + ["no watched source found (wrong --root?)"]
    if found:
        return None, found
    java = report.get("javaTests") or {}
    proxy = report.get("proxyTests") or {}
    return {"format": EVIDENCE_FORMAT,
            "recordedAt": at or datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
            "runUrl": run_url, "ranAt": report.get("at"),
            "reportSha256": hashlib.sha256(report_text.encode("utf-8")).hexdigest(),
            "dockerVersion": report.get("dockerVersion"), "image": report.get("image"),
            "provenChecks": sorted(name for name in REQUIRED_CHECKS if name in (java.get("passed") or [])),
            "javaTests": java.get("tests", 0), "proxyTests": proxy.get("ran", 0),
            "measurements": _measurements(report),
            "sourcesSha256": dict(sorted(sources.items()))}, []


def _measurements(report):
    found = report.get("measurements") if isinstance(report, dict) else None
    if not isinstance(found, dict):
        return {}
    return {key: value for key, value in sorted(found.items()) if isinstance(key, str) and type(value) is int}


def evidence_state(evidence, sources, required=REQUIRED_CHECKS):
    """(état missing|stale|valid, raisons) du registre face aux sources actuelles. Pur."""
    if evidence is None:
        return "missing", ["no real Docker isolation run recorded yet"]
    if not isinstance(evidence, dict) or evidence.get("format") != EVIDENCE_FORMAT:
        return "stale", ["unreadable evidence register"]
    reasons = []
    recorded = evidence.get("sourcesSha256") if isinstance(evidence.get("sourcesSha256"), dict) else {}
    changed = sorted(name for name in set(recorded) | set(sources) if recorded.get(name) != sources.get(name))
    if changed:
        shown = ", ".join(changed[:5]) + (f" (+{len(changed) - 5})" if len(changed) > 5 else "")
        reasons.append(f"{len(changed)} watched source(s) changed since the recorded CI run: {shown}")
    proven = evidence.get("provenChecks") if isinstance(evidence.get("provenChecks"), list) else []
    missing = [name for name in required if name not in proven]
    if missing:
        reasons.append("checks not proven by the recorded run: " + ", ".join(missing))
    if not RUN_URL.match(str(evidence.get("runUrl") or "")):
        reasons.append("no CI run url")
    return ("stale" if reasons else "valid"), reasons


def read(path):
    try:
        with open(path, encoding="utf-8") as source:
            return source.read()
    except OSError:
        return ""


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)
    b = sub.add_parser("build")
    b.add_argument("--surefire", required=True)
    b.add_argument("--proxy-log", required=True)
    b.add_argument("--status", choices=("ok", "failed"), required=True)
    b.add_argument("--docker-version", default="")
    b.add_argument("--image", default="")
    b.add_argument("--leftovers", type=int, default=0)
    b.add_argument("--out")
    c = sub.add_parser("check")
    c.add_argument("report")
    c.add_argument("--summary", action="store_true")
    r = sub.add_parser("record")
    r.add_argument("report")
    r.add_argument("--run-url", required=True)
    r.add_argument("--evidence")
    r.add_argument("--root")
    e = sub.add_parser("evidence")
    e.add_argument("--evidence")
    e.add_argument("--root")
    e.add_argument("--strict", action="store_true")
    e.add_argument("--json", action="store_true")
    args = parser.parse_args(argv)
    if args.command in ("record", "evidence"):
        return evidence_command(args)
    if args.command == "build":
        try:
            report = build(read(args.surefire), read(args.proxy_log), args.status, args.docker_version, args.image,
                           args.leftovers)
        except ElementTree.ParseError:
            report = build("", read(args.proxy_log), "failed", args.docker_version, args.image, args.leftovers)
        text = json.dumps(report, indent=2) + "\n"
        if args.out:
            with open(args.out, "w", encoding="utf-8") as out:
                out.write(text)
        else:
            sys.stdout.write(text)
        return 0
    try:
        report = json.loads(read(args.report) or "null")
    except ValueError:
        report = None
    found = problems(report)
    if args.summary:
        sys.stdout.write(summary(report or {}, found))
    for reason in found:
        print(f"[runner-isolation] {reason}", file=sys.stderr)
    return 0 if not found else 1


def evidence_command(args):
    root = os.path.abspath(args.root or os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    path = args.evidence or os.path.join(root, DEFAULT_EVIDENCE)
    sources = source_fingerprints(root)
    if args.command == "record":
        if not RUN_URL.match(args.run_url):
            print("[runner-isolation] --run-url must be the https URL of the CI run (…/actions/runs/<id>)",
                  file=sys.stderr)
            return 2
        text = read(args.report)
        try:
            report = json.loads(text or "null")
        except ValueError:
            report = None
        evidence, found = evidence_of(report, text, args.run_url, sources)
        for reason in found:
            print(f"[runner-isolation] {reason}", file=sys.stderr)
        if evidence is None:
            print("[runner-isolation] nothing recorded (the report does not prove a real isolation run)",
                  file=sys.stderr)
            return 1
        os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
        with open(path, "w", encoding="utf-8") as target:
            target.write(json.dumps(evidence, indent=2, ensure_ascii=False, sort_keys=True) + "\n")
        print(f"[runner-isolation] real Docker isolation proof recorded in {path} ({args.run_url})")
        return 0
    text = read(path)
    try:
        evidence = json.loads(text) if text else None
    except ValueError:
        evidence = {}
    state, reasons = evidence_state(evidence, sources)
    if args.json:
        proven = evidence.get("provenChecks") if isinstance(evidence, dict) else None
        print(json.dumps({"state": state, "reasons": reasons, "evidence": path,
                          "next": None if state == "valid" else NEXT_ACTION,
                          "provenChecks": sorted(p for p in proven if isinstance(p, str))
                          if isinstance(proven, list) else [],
                          "containerChecks": list(CONTAINER_CHECKS),
                          "measurements": _measurements(evidence)}))
    elif state == "valid":
        print(f"[runner-isolation] real Docker isolation proof valid ({evidence.get('runUrl')})")
        for key, value in _measurements(evidence).items():
            print(f"[runner-isolation] measured by that run: {key} = {value}")
    else:
        print(f"[runner-isolation] ATTENTION real Docker isolation proof {state}: " + "; ".join(reasons),
              file=sys.stderr)
        print(f"[runner-isolation] next: {NEXT_ACTION}", file=sys.stderr)
    return 1 if args.strict and state != "valid" else 0


if __name__ == "__main__":
    sys.exit(main())
