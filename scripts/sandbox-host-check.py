#!/usr/bin/env python3
"""Story #161 : l'hôte de déploiement peut-il isoler le bac à sable des exercices de code ?

La recette (docker-compose.yml) démarre le bac à sable avec CODE_SANDBOX_ISOLATION=required : sans Landlock
(noyau >= 5.13, module actif, profil seccomp Docker qui autorise landlock_create_ruleset/add_rule/restrict_self),
le serveur refuse de démarrer et les exercices répondent 503. Ce script le dit AVANT le déploiement :

1. diagnostic STATIQUE de l'hôte (pur, `assess`) : version du noyau, liste des modules de sécurité
   (/sys/kernel/security/lsm), version de Docker et profil seccomp (`docker info`), runtimes disponibles (gVisor
   `runsc`) ; conseils (runtime runsc + CODE_SANDBOX_ISOLATION=kernel, profil seccomp, ou auto assumé) ;
2. ESSAI RÉEL (`--probe`, fait foi) : `docker compose -f <compose> run --rm --no-deps -T sandbox --probe-isolation`
   = le vrai serveur, dans le vrai conteneur (même runtime, même profil seccomp, même utilisateur 1001, même mode
   d'isolation) mesure l'isolation et dit s'il démarrerait.

Sortie : rapport lisible (ou `--json`), code 0 = le bac à sable démarrera isolé comme demandé, 1 = il refuserait
(déploiement à corriger : rien ne doit être démarré), 2 = usage.
Variables : DOCKER (commande docker), CODE_SANDBOX_ISOLATION (mode, défaut required), SANDBOX_RUNTIME (runc).
Options de test : --kernel-release, --lsm-file, --docker-info-file (JSON de `docker info --format '{{json .}}'`).
"""

import argparse
import json
import os
import platform
import re
import shlex
import subprocess
import sys

LANDLOCK_MIN_KERNEL = (5, 13)
# Moby ajoute landlock_* au profil seccomp par défaut à partir de Docker 23.0 (hypothèse VÉRIFIÉE par l'essai réel
# --probe, qui fait foi).
SECCOMP_LANDLOCK_DOCKER = (23, 0)
MODES = ("auto", "required", "kernel", "off")


def version_tuple(text):
    """'6.8.0-45-generic' -> (6, 8) ; None si illisible (pur)."""
    match = re.match(r"\s*v?(\d+)\.(\d+)", text or "")
    return (int(match.group(1)), int(match.group(2))) if match else None


def seccomp_profile(info):
    """'builtin' | 'unconfined' | 'custom' | None (pur) d'après SecurityOptions de `docker info`."""
    for option in (info or {}).get("SecurityOptions") or []:
        if "name=seccomp" in option:
            profile = dict(part.split("=", 1) for part in option.split(",") if "=" in part).get("profile", "")
            if profile in ("default", "builtin"):
                return "builtin"
            return "unconfined" if profile == "unconfined" else "custom"
    return None


def assess(kernel_release, lsm, info, mode="required", runtime="runc"):
    """Diagnostic statique (pur). `lsm` = contenu de /sys/kernel/security/lsm (None = illisible), `info` = JSON de
    `docker info` (None = Docker absent). Renvoie {landlock: possible|impossible|unknown, gvisor: bool, verdict:
    ok|refused|warning, findings: [...], advice: [...]}."""
    findings, advice = [], []
    landlock = "possible"
    kernel = version_tuple(kernel_release)
    if kernel is None:
        landlock = "unknown"
        findings.append(f"kernel version unreadable ({kernel_release!r})")
    elif kernel < LANDLOCK_MIN_KERNEL:
        landlock = "impossible"
        findings.append(f"kernel {kernel_release} < 5.13: no Landlock")
    else:
        findings.append(f"kernel {kernel_release} >= 5.13")
    if lsm is None:
        findings.append("security modules unknown (/sys/kernel/security/lsm unreadable)")
        landlock = "unknown" if landlock == "possible" else landlock
    elif "landlock" not in [m.strip() for m in lsm.split(",")]:
        landlock = "impossible"
        findings.append(f"Landlock not enabled at boot (lsm={lsm.strip()})")
        advice.append("enable Landlock at boot: add 'landlock' to the kernel parameter lsm=... then reboot")
    else:
        findings.append("Landlock enabled at boot")
    runtimes = sorted(((info or {}).get("Runtimes") or {}).keys())
    gvisor = "runsc" in runtimes
    if info is None:
        findings.append("docker info unavailable")
    else:
        docker = version_tuple(str(info.get("ServerVersion", "")))
        profile = seccomp_profile(info)
        findings.append(f"Docker {info.get('ServerVersion', '?')}, seccomp profile {profile or 'none'}, "
                        f"runtimes {', '.join(runtimes) or 'none'}")
        if profile == "builtin" and docker is not None and docker < SECCOMP_LANDLOCK_DOCKER:
            if landlock == "possible":
                landlock = "unknown"
            findings.append("the default seccomp profile of Docker < 23.0 may refuse the Landlock system calls")
            advice.append("upgrade Docker (>= 23.0) or give the sandbox a seccomp profile allowing "
                          "landlock_create_ruleset, landlock_add_rule and landlock_restrict_self")
    if runtime == "runsc" and not gvisor and info is not None:
        findings.append("SANDBOX_RUNTIME=runsc but Docker has no runsc runtime")
    if runtime == "runsc" and mode == "required":
        advice.append("gVisor has no Landlock: with SANDBOX_RUNTIME=runsc use CODE_SANDBOX_ISOLATION=kernel")
    if landlock == "impossible" and gvisor and runtime != "runsc":
        advice.append("gVisor is installed: SANDBOX_RUNTIME=runsc CODE_SANDBOX_ISOLATION=kernel")
    gvisor_runtime = runtime == "runsc" and gvisor
    if mode in ("auto", "off"):
        verdict = "ok" if landlock == "possible" or mode == "off" else "warning"
    elif mode == "required" and runtime == "runsc":
        verdict = "refused"
    elif mode == "kernel" and gvisor_runtime:
        verdict = "ok"
    else:
        verdict = {"possible": "ok", "impossible": "refused"}.get(landlock, "warning")
    if verdict == "refused":
        advice.append("or accept a sandbox without kernel isolation: CODE_SANDBOX_ISOLATION=auto (learner code "
                      "then relies on the audit hook only)")
    return {"mode": mode, "runtime": runtime, "landlock": landlock, "gvisor": gvisor, "verdict": verdict,
            "findings": findings, "advice": advice}


def final_verdict(static, probe):
    """Verdict final (pur) : l'essai réel fait foi ; sans essai, le diagnostic statique (`warning` = accepté)."""
    if probe is not None:
        return "ok" if probe.get("start") else "refused"
    return "refused" if static["verdict"] == "refused" else "ok"


def read_text(path):
    try:
        with open(path, encoding="utf-8") as source:
            return source.read()
    except OSError:
        return None


def docker_info(docker, path=None):
    if path:
        text = read_text(path)
        return json.loads(text) if text else None
    try:
        done = subprocess.run(docker + ["info", "--format", "{{json .}}"], capture_output=True, text=True,
                              timeout=60, check=False)
    except (OSError, subprocess.TimeoutExpired):
        return None
    try:
        return json.loads(done.stdout) if done.returncode == 0 else None
    except ValueError:
        return None


def probe(docker, compose, mode, runtime):
    """Essai réel dans le conteneur sandbox (image construite au besoin). None si Docker ne répond pas."""
    env = dict(os.environ, CODE_SANDBOX_ISOLATION=mode, SANDBOX_RUNTIME=runtime)
    base = docker + ["compose", "-f", compose]
    built = subprocess.run(base + ["build", "sandbox"], env=env, capture_output=True, text=True, check=False)
    if built.returncode != 0:
        return {"start": False, "measured": "image build failed", "message": built.stderr.strip()[-500:]}
    done = subprocess.run(base + ["run", "--rm", "--no-deps", "-T", "sandbox", "--probe-isolation"], env=env,
                          capture_output=True, text=True, check=False)
    for line in reversed(done.stdout.strip().splitlines()):
        try:
            report = json.loads(line)
        except ValueError:
            continue
        if isinstance(report, dict) and "start" in report:
            return report
    return {"start": False, "measured": f"probe failed (code {done.returncode})",
            "message": (done.stderr or done.stdout).strip()[-500:]}


def main(argv=None):
    parser = argparse.ArgumentParser(description="Can this host isolate the code exercise sandbox?")
    parser.add_argument("--mode", default=os.environ.get("CODE_SANDBOX_ISOLATION", "required"))
    parser.add_argument("--runtime", default=os.environ.get("SANDBOX_RUNTIME", "runc"))
    parser.add_argument("--compose", default="docker-compose.yml")
    parser.add_argument("--probe", action="store_true", help="real isolation test in the sandbox container")
    parser.add_argument("--json", action="store_true")
    parser.add_argument("--kernel-release", default=None)
    parser.add_argument("--lsm-file", default="/sys/kernel/security/lsm")
    parser.add_argument("--docker-info-file", default=None)
    args = parser.parse_args(argv)
    if args.mode not in MODES:
        parser.error("--mode (CODE_SANDBOX_ISOLATION) must be auto, required, kernel or off")
    docker = shlex.split(os.environ.get("DOCKER", "docker"))
    static = assess(args.kernel_release or platform.release(), read_text(args.lsm_file),
                    docker_info(docker, args.docker_info_file), args.mode, args.runtime)
    measured = probe(docker, args.compose, args.mode, args.runtime) if args.probe else None
    verdict = final_verdict(static, measured)
    report = dict(static, probe=measured, verdict=verdict)
    if args.json:
        print(json.dumps(report))
    else:
        print(f"sandbox-host-check: mode {args.mode}, runtime {args.runtime}")
        for finding in static["findings"]:
            print(f"sandbox-host-check:   {finding}")
        if measured is not None:
            print(f"sandbox-host-check:   real probe in the sandbox container: {measured.get('measured')} "
                  f"(uid {measured.get('uid', '?')}) -> {'starts' if measured.get('start') else 'REFUSES to start'}")
        for line in static["advice"] if verdict != "ok" or static["verdict"] != "ok" else []:
            print(f"sandbox-host-check:   advice: {line}")
        print(f"sandbox-host-check: {verdict.upper()}")
    return 0 if verdict == "ok" else 1


if __name__ == "__main__":
    sys.exit(main())
