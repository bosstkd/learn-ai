#!/usr/bin/env python3
"""Story #265 : preuve que « docker compose up --wait » a VRAIMENT laissé chaque service démarré et sain.

`up --wait` rend la main quand les services sont « running » (et « healthy » s'ils ont un contrôle de santé) ; un
service qui s'arrête (comme l'ancien contrôle de l'image du moteur d'exécution Python) le fait échouer, ou passe
inaperçu selon la version de Compose. Ce script relit l'état réel des conteneurs juste après, et le CONSIGNE :

  compose-wait-check.py assess --project P --file F --label L [--report R] [--require S ...]
      lit `docker compose -p P -f F config --services` et `docker compose -p P -f F ps -a --format json`, exige chaque
      service en cours d'exécution, sain s'il a un contrôle de santé, et les services --require (défaut :
      python-runner-image) SAINS ; ajoute une ligne JSON au rapport (défaut compose-wait-report.jsonl) ;
      code 0 si tout va bien, 1 sinon, 2 si docker échoue.
  compose-wait-check.py check R [--expect L1,L2] [--summary]
      relit le rapport : chaque libellé attendu présent, sa DERNIÈRE ligne correcte, l'image du moteur saine ;
      code 0/1 (rapport absent ou illisible : 1). --summary : tableau Markdown (résumé de la CI).

Options de test : --services-file, --ps-file (sorties enregistrées au lieu d'appeler docker), --docker (commande).
Rien n'est modifié dans la pile.
"""

import argparse
import datetime
import json
import os
import re
import subprocess
import sys

FORMAT = "learnai-compose-wait/1"
DEFAULT_REQUIRED = ("python-runner-image",)
HEALTH_IN_STATUS = re.compile(r"\((healthy|unhealthy|health: starting)\)")


def parse_services(text):
    """Noms des services (une ligne chacun, ordre gardé, sans doublon). Pur."""
    seen = []
    for line in (text or "").splitlines():
        name = line.strip()
        if name and name not in seen:
            seen.append(name)
    return seen


def parse_ps(text):
    """Lignes de `docker compose ps --format json` : tableau JSON (Compose < 2.21) ou une ligne JSON par conteneur.
    Lève ValueError si illisible. Pur."""
    text = (text or "").strip()
    if not text:
        return []
    if text.startswith("["):
        rows = json.loads(text)
    else:
        rows = [json.loads(line) for line in text.splitlines() if line.strip()]
    if not isinstance(rows, list) or not all(isinstance(row, dict) for row in rows):
        raise ValueError("unexpected docker compose ps output")
    return rows


def health_of(row):
    """Santé d'un conteneur : champ Health, sinon lue dans Status (« Up 3 s (healthy) »), "" sans contrôle. Pur."""
    health = row.get("Health")
    if isinstance(health, str) and health:
        return health
    match = HEALTH_IN_STATUS.search(str(row.get("Status") or ""))
    if not match:
        return ""
    return "starting" if match.group(1) == "health: starting" else match.group(1)


def assess(services, rows, required=DEFAULT_REQUIRED):
    """État de chaque service après `up --wait` et problèmes ([] = tout va bien). Pur."""
    states, problems = {}, []
    by_service = {}
    for row in rows:
        by_service.setdefault(str(row.get("Service") or ""), []).append(row)
    for name in services:
        containers = by_service.get(name, [])
        if not containers:
            states[name] = {"state": "missing", "health": "", "exitCode": None}
            problems.append(f"{name}: no container")
            continue
        row = containers[0]
        state = str(row.get("State") or "").lower()
        health = health_of(row)
        exit_code = row.get("ExitCode") if isinstance(row.get("ExitCode"), int) else None
        states[name] = {"state": state, "health": health, "exitCode": exit_code}
        if state != "running":
            problems.append(f"{name}: {state or 'unknown'}" + (f" (exit code {exit_code})" if exit_code is not None
                                                                 and state == "exited" else ""))
        elif health and health != "healthy":
            problems.append(f"{name}: {health}")
        elif name in required and health != "healthy":
            problems.append(f"{name}: no healthcheck result (healthy required)")
    for name in required:
        if name not in services:
            problems.append(f"{name}: not a service of this stack")
    return states, problems


def entry(label, project, file, states, problems, at=None):
    """Ligne du rapport. Pur (sauf l'heure par défaut)."""
    return {"format": FORMAT, "label": label, "project": project, "file": file,
            "at": at or datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
            "ok": not problems, "services": states, "problems": problems}


def check_report(lines, expected, required=DEFAULT_REQUIRED):
    """Problèmes d'un rapport ([] = preuve complète) : libellés attendus présents, dernière ligne correcte. Pur."""
    latest, problems = {}, []
    for number, line in enumerate(lines, 1):
        if not line.strip():
            continue
        try:
            item = json.loads(line)
        except ValueError:
            problems.append(f"line {number}: not JSON")
            continue
        if not isinstance(item, dict) or item.get("format") != FORMAT or not isinstance(item.get("label"), str):
            problems.append(f"line {number}: not a {FORMAT} entry")
            continue
        latest[item["label"]] = item
    if not latest and not problems:
        problems.append("empty report: docker compose up --wait was never checked")
    for label in expected:
        item = latest.get(label)
        if item is None:
            problems.append(f"{label}: missing (docker compose up --wait not checked for this stack)")
            continue
        if item.get("ok") is not True or item.get("problems"):
            problems.append(f"{label}: " + "; ".join(map(str, item.get("problems") or ["not ok"])))
            continue
        services = item.get("services") if isinstance(item.get("services"), dict) else {}
        for name in required:
            state = services.get(name) or {}
            if state.get("state") != "running" or state.get("health") != "healthy":
                problems.append(f"{label}: {name} not running and healthy")
    return problems


def summary(lines):
    """Tableau Markdown des passages (dernier par libellé). Pur."""
    latest = {}
    for line in lines:
        try:
            item = json.loads(line)
        except ValueError:
            continue
        if isinstance(item, dict) and isinstance(item.get("label"), str):
            latest[item["label"]] = item
    out = ["| Pile | Services | Résultat |", "| --- | --- | --- |"]
    for label, item in latest.items():
        services = item.get("services") or {}
        names = ", ".join(f"{n} ({s.get('state')}{'/' + s['health'] if s.get('health') else ''})"
                          for n, s in services.items())
        out.append(f"| {label} | {names} | {'OK' if item.get('ok') else '; '.join(item.get('problems') or [])} |")
    return "\n".join(out) + "\n"


def docker_output(docker, project, file, args):
    done = subprocess.run(docker.split() + ["compose", "-p", project, "-f", file, *args], capture_output=True,
                          text=True)
    if done.returncode != 0:
        raise RuntimeError(f"docker compose {' '.join(args)}: {done.stderr.strip() or done.returncode}")
    return done.stdout


def read(path):
    with open(path, encoding="utf-8") as source:
        return source.read()


def main(argv=None):
    parser = argparse.ArgumentParser(description="État réel des services après docker compose up --wait")
    sub = parser.add_subparsers(dest="command", required=True)
    a = sub.add_parser("assess")
    a.add_argument("--project", required=True)
    a.add_argument("--file", required=True)
    a.add_argument("--label", required=True)
    a.add_argument("--report", default="compose-wait-report.jsonl")
    a.add_argument("--require", action="append")
    a.add_argument("--services-file")
    a.add_argument("--ps-file")
    a.add_argument("--docker", default=os.environ.get("DOCKER", "docker"))
    c = sub.add_parser("check")
    c.add_argument("report")
    c.add_argument("--expect", default="")
    c.add_argument("--summary", action="store_true")
    args = parser.parse_args(argv)

    if args.command == "check":
        try:
            lines = read(args.report).splitlines()
        except OSError as error:
            print(f"compose-wait: report unreadable: {error}", file=sys.stderr)
            return 1
        if args.summary:
            sys.stdout.write(summary(lines))
        problems = check_report(lines, [x for x in args.expect.split(",") if x])
        for problem in problems:
            print(f"compose-wait: {problem}", file=sys.stderr)
        if not problems:
            print("compose-wait: every expected stack was running and healthy after up --wait")
        return 1 if problems else 0

    required = tuple(args.require) if args.require else DEFAULT_REQUIRED
    try:
        services_text = read(args.services_file) if args.services_file else docker_output(
            args.docker, args.project, args.file, ["config", "--services"])
        ps_text = read(args.ps_file) if args.ps_file else docker_output(
            args.docker, args.project, args.file, ["ps", "-a", "--format", "json"])
        rows = parse_ps(ps_text)
    except (RuntimeError, OSError, ValueError) as error:
        print(f"compose-wait: {error}", file=sys.stderr)
        return 2
    states, problems = assess(parse_services(services_text), rows, required)
    line = entry(args.label, args.project, os.path.basename(args.file), states, problems)
    with open(args.report, "a", encoding="utf-8") as report:
        report.write(json.dumps(line, ensure_ascii=False) + "\n")
    for problem in problems:
        print(f"compose-wait: {args.label}: {problem}", file=sys.stderr)
    if not problems:
        print(f"compose-wait: {args.label}: {len(states)} services running"
              f" ({', '.join(n for n, s in states.items() if s['health'] == 'healthy')} healthy)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
