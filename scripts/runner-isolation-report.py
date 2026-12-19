#!/usr/bin/env python3
"""Story #254 : RAPPORT des tests d'isolation du moteur d'exécution Python sur le VRAI Docker.

scripts/python-runner-isolation-tests.sh l'écrit à chaque passage (réussi ou non) ; la CI (job python-runner) le
joint en artefact et l'affiche dans le résumé du job. Il prouve que les tests ont VRAIMENT tourné : un passage où
RealDockerIsolationTest est sauté, où les tests du proxy réel sont sautés, ou qui laisse un conteneur, est un échec.

  build --surefire XML --proxy-log FICHIER --status ok|failed [--docker-version V] [--image I] [--leftovers N]
        [--out FICHIER]           écrit le rapport (format learnai-runner-isolation/1), code 0
  check FICHIER [--summary]       code 0 si le rapport prouve un passage complet, 1 sinon (raisons sur stderr) ;
                                  --summary : tableau Markdown sur stdout (résumé de la CI)
"""
import argparse
import json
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
                   "storyThreeHundredTwoTheTestsRunOutsideTheLearnerInterpreter")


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
    lines += [f"| Problème | {reason} |" for reason in found]
    return "\n".join(lines) + "\n"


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
    args = parser.parse_args(argv)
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


if __name__ == "__main__":
    sys.exit(main())
