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
  compose-wait-check.py check R [--expect L1,L2] [--summary] [--require-real-engine]
      relit le rapport : chaque libellé attendu présent, sa DERNIÈRE ligne correcte, l'image du moteur saine ;
      code 0/1 (rapport absent ou illisible : 1). --summary : tableau Markdown (résumé de la CI).
      Story #281 : --require-real-engine (job CI « images », scripts/docker-smoke-test.sh) exige que chaque ligne
      attendue ait été relevée sur un VRAI moteur Docker : moteur identifié (`docker version` : version du serveur,
      API, système, architecture ; `docker compose version`) et chaque service rattaché à un identifiant de
      conteneur. Un rapport produit à partir de sorties enregistrées (--services-file/--ps-file) est marqué
      « simulated » et ne vaut jamais preuve.

Story #302 : la preuve RÉELLE n'est produite que par le job CI « images » ; elle est désormais CONSERVÉE dans le dépôt :
  compose-wait-check.py record R --run-url URL [--evidence F] [--expect L1,L2]
      exige `check --require-real-engine` réussi sur le rapport R (artefact smoke-report-* du job), puis écrit le
      registre VERSIONNÉ F (défaut acceptance/compose-wait-evidence.json, format learnai-compose-wait-evidence/1) :
      exécution CI (URL https), empreinte du rapport, empreinte des deux fichiers compose, moteur et état de chaque
      service par pile ; code 0, 1 si le rapport ne prouve rien (registre inchangé), 2 si l'URL est invalide.
  compose-wait-check.py evidence [--evidence F] [--expect L1,L2] [--strict] [--json]
      état du registre : missing (jamais enregistré), stale (fichiers compose modifiés depuis, pile manquante ou
      moteur non réel), valid ; affiche la commande suivante ; code 1 seulement avec --strict (diffusion publique).

Options de test : --services-file, --ps-file (sorties enregistrées au lieu d'appeler docker), --engine-file (sortie
enregistrée de `docker version --format '{{json .Server}}'`), --compose-version, --docker (commande).
Rien n'est modifié dans la pile.
"""

import argparse
import datetime
import hashlib
import json
import os
import re
import subprocess
import sys

FORMAT = "learnai-compose-wait/1"
DEFAULT_REQUIRED = ("python-runner-image",)
HEALTH_IN_STATUS = re.compile(r"\((healthy|unhealthy|health: starting)\)")
ENGINE_VERSION = re.compile(r"^\d+\.\d+(\.\d+)?([-+.~][0-9A-Za-z.~+-]*)?$")
CONTAINER_ID = re.compile(r"^[0-9a-f]{12,64}$")
SIMULATED = {"simulated": True}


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
        container = str(row.get("ID") or "").lower()
        if CONTAINER_ID.match(container):
            states[name]["id"] = container[:12]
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


def engine_of(server_json, compose_version):
    """Story #281 : identité du moteur Docker d'après `docker version --format '{{json .Server}}'` et
    `docker compose version --short`, ou None si illisible. Pur."""
    try:
        server = json.loads(server_json or "")
    except ValueError:
        return None
    if not isinstance(server, dict):
        return None
    pick = lambda key: str(server.get(key) or "")  # noqa: E731
    return {"server": pick("Version"), "api": pick("ApiVersion"), "os": pick("Os"), "arch": pick("Arch"),
            "kernel": pick("KernelVersion"), "compose": str(compose_version or "").strip().lstrip("v")}


def engine_problems(engine):
    """Story #281 : raisons pour lesquelles une ligne ne prouve PAS un passage sur un vrai moteur. Pur."""
    if not isinstance(engine, dict):
        return ["no Docker engine recorded"]
    if engine.get("simulated") is True:
        return ["simulated (recorded docker outputs, not a real Docker engine)"]
    problems = []
    if not ENGINE_VERSION.match(str(engine.get("server") or "")):
        problems.append("Docker server version unknown")
    if not str(engine.get("api") or "") or not str(engine.get("os") or ""):
        problems.append("Docker API version or OS unknown")
    if not ENGINE_VERSION.match(str(engine.get("compose") or "")):
        problems.append("Docker Compose version unknown")
    return problems


def entry(label, project, file, states, problems, at=None, engine=None):
    """Ligne du rapport. Pur (sauf l'heure par défaut)."""
    return {"format": FORMAT, "label": label, "project": project, "file": file,
            "at": at or datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
            "ok": not problems, "services": states, "problems": problems,
            "engine": engine if engine is not None else dict(SIMULATED)}


def check_report(lines, expected, required=DEFAULT_REQUIRED, real_engine=False):
    """Problèmes d'un rapport ([] = preuve complète) : libellés attendus présents, dernière ligne correcte ; avec
    `real_engine` (story #281), relevée sur un vrai moteur Docker, chaque service avec son conteneur. Pur."""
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
        if real_engine:
            problems.extend(f"{label}: {problem}" for problem in engine_problems(item.get("engine")))
            if not services:
                problems.append(f"{label}: no service recorded")
            for name, state in services.items():
                if not isinstance(state, dict) or not CONTAINER_ID.match(str(state.get("id") or "")):
                    problems.append(f"{label}: {name} has no container id (not observed on a real Docker engine)")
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
    out = ["| Pile | Moteur | Services | Résultat |", "| --- | --- | --- | --- |"]
    for label, item in latest.items():
        services = item.get("services") or {}
        names = ", ".join(f"{n} ({s.get('state')}{'/' + s['health'] if s.get('health') else ''})"
                          for n, s in services.items())
        engine = item.get("engine") if isinstance(item.get("engine"), dict) else {}
        if engine.get("simulated") is True:
            motor = "simulé"
        elif engine:
            motor = (f"Docker {engine.get('server')} ({engine.get('os')}/{engine.get('arch')}),"
                     f" Compose {engine.get('compose')}")
        else:
            motor = "inconnu"
        out.append(f"| {label} | {motor} | {names} |"
                   f" {'OK' if item.get('ok') else '; '.join(item.get('problems') or [])} |")
    return "\n".join(out) + "\n"


EVIDENCE_FORMAT = "learnai-compose-wait-evidence/1"
DEFAULT_EVIDENCE = os.path.join("acceptance", "compose-wait-evidence.json")
DEFAULT_EXPECTED = ("recette", "recette-restart", "devpilot")
COMPOSE_FILES = ("docker-compose.yml", "docker-compose.devpilot.yml")
RUN_URL = re.compile(r"^https://[^\s/]+/[^\s]+/actions/runs/\d+(/attempts/\d+)?$")


def sha256_text(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def compose_fingerprints(root):
    """{fichier compose: SHA-256} (None si absent)."""
    found = {}
    for name in COMPOSE_FILES:
        path = os.path.join(root, name)
        try:
            with open(path, "rb") as source:
                found[name] = hashlib.sha256(source.read()).hexdigest()
        except OSError:
            found[name] = None
    return found


def evidence_of(lines, expected, run_url, compose, at=None):
    """Story #302 (pur) : registre de preuve d'après un rapport, ou (None, problèmes). Le rapport doit prouver chaque
    pile attendue sur un VRAI moteur (même règle que `check --require-real-engine`)."""
    problems = check_report(lines, expected, real_engine=True)
    if not RUN_URL.match(run_url or ""):
        problems = problems + ["run url: expected https://<host>/<owner>/<repo>/actions/runs/<id>"]
    if problems:
        return None, problems
    latest = {}
    for line in lines:
        try:
            item = json.loads(line)
        except ValueError:
            continue
        if isinstance(item, dict) and item.get("label") in expected:
            latest[item["label"]] = item
    stacks = {}
    for label in expected:
        item = latest[label]
        stacks[label] = {"at": item.get("at"), "engine": item.get("engine"),
                         "services": {name: {"state": state.get("state"), "health": state.get("health"),
                                             "id": state.get("id")}
                                      for name, state in sorted((item.get("services") or {}).items())}}
    return {"format": EVIDENCE_FORMAT,
            "recordedAt": at or datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
            "runUrl": run_url, "reportSha256": sha256_text("\n".join(lines)), "composeSha256": dict(compose),
            "stacks": stacks}, []


def evidence_state(evidence, compose, expected=DEFAULT_EXPECTED):
    """Story #302 (pur) : (état missing|stale|valid, raisons) du registre de preuve face aux fichiers compose actuels."""
    if evidence is None:
        return "missing", ["no real docker compose up --wait proof recorded yet"]
    if not isinstance(evidence, dict) or evidence.get("format") != EVIDENCE_FORMAT:
        return "stale", ["unreadable evidence register"]
    reasons = []
    recorded = evidence.get("composeSha256") if isinstance(evidence.get("composeSha256"), dict) else {}
    for name, sha in compose.items():
        if recorded.get(name) != sha:
            reasons.append(f"{name} changed since the recorded CI run")
    stacks = evidence.get("stacks") if isinstance(evidence.get("stacks"), dict) else {}
    for label in expected:
        stack = stacks.get(label)
        if not isinstance(stack, dict):
            reasons.append(f"{label}: stack missing from the recorded proof")
        elif engine_problems(stack.get("engine")):
            reasons.append(f"{label}: not recorded on a real Docker engine")
    if not RUN_URL.match(str(evidence.get("runUrl") or "")):
        reasons.append("no CI run url")
    return ("stale" if reasons else "valid"), reasons


NEXT_ACTION = ("run the CI job \"images\" (scripts/docker-smoke-test.sh), download its artefact smoke-report-*, then "
               "python3 scripts/compose-wait-check.py record compose-wait-report.jsonl --run-url <URL of the run> "
               "and commit acceptance/compose-wait-evidence.json (story #326, in one step: GITHUB_TOKEN=… python3 scripts/ci-evidence.py fetch --proof compose-wait)")


def docker_output(docker, project, file, args):
    done = subprocess.run(docker.split() + ["compose", "-p", project, "-f", file, *args], capture_output=True,
                          text=True)
    if done.returncode != 0:
        raise RuntimeError(f"docker compose {' '.join(args)}: {done.stderr.strip() or done.returncode}")
    return done.stdout


def recorded_engine(args):
    """Story #281 : moteur Docker de ce relevé. Sorties enregistrées sans --engine-file => simulé ; sinon `docker
    version` et `docker compose version` (illisible => ValueError, rien n'est consigné)."""
    if args.engine_file:
        server_json, compose = read(args.engine_file), args.compose_version or ""
    elif args.services_file or args.ps_file:
        return dict(SIMULATED)
    else:
        server_json = subprocess.run(args.docker.split() + ["version", "--format", "{{json .Server}}"],
                                     capture_output=True, text=True)
        if server_json.returncode != 0:
            raise RuntimeError(f"docker version: {server_json.stderr.strip() or server_json.returncode}")
        server_json = server_json.stdout
        compose = subprocess.run(args.docker.split() + ["compose", "version", "--short"], capture_output=True,
                                 text=True)
        compose = compose.stdout if compose.returncode == 0 else ""
    engine = engine_of(server_json, compose)
    if engine is None:
        raise ValueError("unreadable docker version output")
    return engine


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
    a.add_argument("--engine-file")
    a.add_argument("--compose-version")
    a.add_argument("--docker", default=os.environ.get("DOCKER", "docker"))
    c = sub.add_parser("check")
    c.add_argument("report")
    c.add_argument("--expect", default="")
    c.add_argument("--summary", action="store_true")
    c.add_argument("--require-real-engine", action="store_true")
    r = sub.add_parser("record")
    r.add_argument("report")
    r.add_argument("--run-url", required=True)
    r.add_argument("--evidence", default=None)
    r.add_argument("--expect", default=",".join(DEFAULT_EXPECTED))
    r.add_argument("--root", default=None)
    e = sub.add_parser("evidence")
    e.add_argument("--evidence", default=None)
    e.add_argument("--expect", default=",".join(DEFAULT_EXPECTED))
    e.add_argument("--root", default=None)
    e.add_argument("--strict", action="store_true")
    e.add_argument("--json", action="store_true")
    args = parser.parse_args(argv)

    if args.command in ("record", "evidence"):
        root = args.root or os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        path = args.evidence or os.path.join(root, DEFAULT_EVIDENCE)
        expected = [x for x in args.expect.split(",") if x]
        compose = compose_fingerprints(root)
        if args.command == "record":
            if not RUN_URL.match(args.run_url):
                print("compose-wait: --run-url must be the https URL of the CI run (…/actions/runs/<id>)",
                      file=sys.stderr)
                return 2
            try:
                lines = read(args.report).splitlines()
            except OSError as error:
                print(f"compose-wait: report unreadable: {error}", file=sys.stderr)
                return 1
            evidence, problems = evidence_of(lines, expected, args.run_url, compose)
            for problem in problems:
                print(f"compose-wait: {problem}", file=sys.stderr)
            if evidence is None:
                print("compose-wait: nothing recorded (the report does not prove a real up --wait)", file=sys.stderr)
                return 1
            os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
            with open(path, "w", encoding="utf-8") as target:
                target.write(json.dumps(evidence, indent=2, ensure_ascii=False, sort_keys=True) + "\n")
            print(f"compose-wait: real up --wait proof recorded in {path} ({args.run_url})")
            return 0
        try:
            evidence = json.loads(read(path))
        except OSError:
            evidence = None
        except ValueError:
            evidence = {}
        state, reasons = evidence_state(evidence, compose, expected)
        if args.json:
            print(json.dumps({"state": state, "reasons": reasons, "evidence": path,
                              "next": None if state == "valid" else NEXT_ACTION}))
        elif state == "valid":
            print(f"compose-wait: real up --wait proof valid ({evidence.get('runUrl')})")
        else:
            print(f"compose-wait: ATTENTION real up --wait proof {state}: " + "; ".join(reasons), file=sys.stderr)
            print(f"compose-wait: next: {NEXT_ACTION}", file=sys.stderr)
        return 1 if args.strict and state != "valid" else 0

    if args.command == "check":
        try:
            lines = read(args.report).splitlines()
        except OSError as error:
            print(f"compose-wait: report unreadable: {error}", file=sys.stderr)
            return 1
        if args.summary:
            sys.stdout.write(summary(lines))
        problems = check_report(lines, [x for x in args.expect.split(",") if x],
                                real_engine=args.require_real_engine)
        for problem in problems:
            print(f"compose-wait: {problem}", file=sys.stderr)
        if not problems:
            print("compose-wait: every expected stack was running and healthy after up --wait"
                  + (" on a real Docker engine" if args.require_real_engine else ""))
        return 1 if problems else 0

    required = tuple(args.require) if args.require else DEFAULT_REQUIRED
    try:
        services_text = read(args.services_file) if args.services_file else docker_output(
            args.docker, args.project, args.file, ["config", "--services"])
        ps_text = read(args.ps_file) if args.ps_file else docker_output(
            args.docker, args.project, args.file, ["ps", "-a", "--format", "json"])
        rows = parse_ps(ps_text)
        engine = recorded_engine(args)
    except (RuntimeError, OSError, ValueError) as error:
        print(f"compose-wait: {error}", file=sys.stderr)
        return 2
    states, problems = assess(parse_services(services_text), rows, required)
    line = entry(args.label, args.project, os.path.basename(args.file), states, problems, engine=engine)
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
