#!/usr/bin/env python3
"""Story #326 : inscrit les preuves CI dans le dépôt en UNE commande, à partir des artefacts des vrais passages.

Deux preuves ne peuvent être produites que par la CI (DevPilot n'a ni Docker ni socket) :
  runner-isolation  job « python-runner » : vrais conteneurs jetables du runner-service, vrai proxy du socket Docker ;
                    artefact `runner-isolation-report` (runner-isolation-report.json + runner-isolation-evidence.json)
                    => acceptance/runner-isolation-evidence.json
  compose-wait      job « images » : `docker compose up --wait` réel des trois piles ; artefacts `smoke-report-<n>`
                    (compose-wait-report.jsonl + compose-wait-evidence.json) => acceptance/compose-wait-evidence.json

  ci-evidence.py fetch [--run-id N] [--proof runner-isolation|compose-wait|all] [--root DIR]
      télécharge par l'API GitHub (GITHUB_TOKEN « actions: read », jamais écrit ni journalisé ; dépôt GITHUB_REPOSITORY
      sinon remote origin ; GITHUB_API_URL, GITHUB_SERVER_URL) l'artefact du passage demandé (défaut : le plus
      récent qui l'a produit), puis l'ADOPTE (voir import).
  ci-evidence.py import --proof P --zip F --run-url URL [--root DIR]
      même adoption à partir d'une archive téléchargée à la main depuis la page du passage.

ADOPTION (rien n'est écrit si un contrôle échoue) : seuls le rapport et le registre, à la racine de l'archive, sont
lus (taille bornée ; journaux et autres fichiers de l'artefact ignorés) ;
le rapport est rejoué par l'outil de la preuve (`record`, mêmes règles qu'en CI : passage complet sur un VRAI moteur) ;
le registre produit PAR LA CI doit être celui de CE passage (même URL, même empreinte du rapport) et de la MÊME version
des sources surveillées que le dépôt local (sinon : relancer le job sur la version actuelle) ; il est alors recopié tel
quel dans acceptance/, puis `evidence --strict` doit le dire valide. Ensuite : relire et committer acceptance/.

Codes : 0 tout adopté, 1 preuve refusée ou absente, 2 usage/configuration (jeton, dépôt, URL, archive illisible).
"""
import argparse
import importlib.util
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPTS = os.path.dirname(os.path.abspath(__file__))
MAX_ENTRY_BYTES = 10 * 1024 * 1024
RUN_URL = re.compile(r"^https://[^\s/]+/[^\s]+/actions/runs/(\d+)(/attempts/\d+)?$")

# id -> (outil, artefact exact ou préfixe (finit par « - »), rapport, registre produit par la CI, registre du dépôt,
#        clé des empreintes de sources dans le registre)
PROOFS = {
    "runner-isolation": {"tool": "runner-isolation-report.py", "artifact": "runner-isolation-report",
                         "report": "runner-isolation-report.json", "evidence": "runner-isolation-evidence.json",
                         "target": os.path.join("acceptance", "runner-isolation-evidence.json"),
                         "sources": "sourcesSha256", "job": "python-runner"},
    "compose-wait": {"tool": "compose-wait-check.py", "artifact": "smoke-report-",
                     "report": "compose-wait-report.jsonl", "evidence": "compose-wait-evidence.json",
                     "target": os.path.join("acceptance", "compose-wait-evidence.json"),
                     "sources": "composeSha256", "job": "images"},
}


class Refused(Exception):
    """Preuve refusée (code 1)."""


class Usage(Exception):
    """Usage ou configuration invalide (code 2)."""


def artifact_matches(proof_id, name):
    """L'artefact `name` porte-t-il la preuve `proof_id` ? Pur."""
    wanted = PROOFS[proof_id]["artifact"]
    return name.startswith(wanted) and len(name) > len(wanted) if wanted.endswith("-") else name == wanted


def choose_run(proof_id, artifacts, run_id=None):
    """(id du passage, artefacts de la preuve de ce passage triés par nom) : passage demandé, sinon le plus récent
    qui a produit un artefact non expiré. Pur."""
    usable = [a for a in artifacts if isinstance(a, dict) and artifact_matches(proof_id, str(a.get("name", "")))
              and not a.get("expired") and isinstance(a.get("workflow_run"), dict)]
    if run_id is not None:
        usable = [a for a in usable if a["workflow_run"].get("id") == run_id]
    if not usable:
        return None, []
    latest = max(usable, key=lambda a: str(a.get("created_at", "")))
    chosen = latest["workflow_run"].get("id")
    return chosen, sorted((a for a in usable if a["workflow_run"].get("id") == chosen), key=lambda a: a["name"])


def read_archive(proof_id, data):
    """{nom: texte} des deux fichiers de la preuve, À LA RACINE de l'archive (les autres fichiers de l'artefact,
    journaux et rapports surefire, sont ignorés et jamais extraits). Pur."""
    spec = PROOFS[proof_id]
    wanted = (spec["report"], spec["evidence"])
    try:
        archive = zipfile.ZipFile(io.BytesIO(data))
        entries = {i.filename: i for i in archive.infolist() if not i.is_dir()}
    except (zipfile.BadZipFile, ValueError) as error:
        raise Usage(f"archive illisible : {error}")
    missing = [name for name in wanted if name not in entries]
    if missing:
        raise Refused(f"{', '.join(missing)} absent(s) de l'artefact")
    files = {}
    for name in wanted:
        info = entries[name]
        if info.file_size > MAX_ENTRY_BYTES:
            raise Refused(f"{name} trop volumineux ({info.file_size} octets)")
        try:
            files[name] = archive.read(info).decode("utf-8")
        except UnicodeDecodeError:
            raise Refused(f"{name} n'est pas du texte UTF-8")
    return files


def run_id_of(url):
    match = RUN_URL.match(url or "")
    return int(match.group(1)) if match else None


def compare(proof_id, ci_evidence, local_evidence, run_url):
    """Problèmes qui empêchent d'adopter le registre produit par la CI (pur) : autre passage, autre rapport, autres
    sources que le dépôt local."""
    spec = PROOFS[proof_id]
    if not isinstance(ci_evidence, dict):
        return ["registre de la CI illisible"]
    found = []
    if ci_evidence.get("format") != local_evidence.get("format"):
        found.append(f"format inattendu {ci_evidence.get('format')!r}")
    if run_id_of(str(ci_evidence.get("runUrl") or "")) != run_id_of(run_url):
        found.append(f"registre d'un autre passage ({ci_evidence.get('runUrl')!r}, attendu {run_url})")
    if ci_evidence.get("reportSha256") != local_evidence.get("reportSha256"):
        found.append("le registre de la CI ne correspond pas au rapport de l'artefact")
    ci_sources = ci_evidence.get(spec["sources"]) if isinstance(ci_evidence.get(spec["sources"]), dict) else {}
    local_sources = local_evidence.get(spec["sources"]) or {}
    changed = sorted(n for n in set(ci_sources) | set(local_sources) if ci_sources.get(n) != local_sources.get(n))
    if changed:
        shown = ", ".join(changed[:5]) + (f" (+{len(changed) - 5})" if len(changed) > 5 else "")
        found.append(f"passage CI sur une autre version des sources ({shown}) : relancer le job « {spec['job']} » "
                     "sur la version actuelle")
    return found


def tool(name, *args):
    return subprocess.run([sys.executable, "-I", os.path.join(SCRIPTS, name), *args], capture_output=True, text=True)


def adopt(proof_id, files, run_url, root):
    """Contrôle puis recopie le registre de la CI dans acceptance/ ; renvoie son chemin. Lève Refused."""
    spec = PROOFS[proof_id]
    with tempfile.TemporaryDirectory(prefix="learnai-ci-evidence-") as work:
        report = os.path.join(work, spec["report"])
        with open(report, "w", encoding="utf-8") as out:
            out.write(files[spec["report"]])
        replay = os.path.join(work, "replayed.json")
        done = tool(spec["tool"], "record", report, "--run-url", run_url, "--root", root, "--evidence", replay)
        if done.returncode != 0:
            raise Refused(f"le rapport ne prouve rien ({spec['tool']} record, code {done.returncode}) :\n"
                          + done.stderr.strip())
        with open(replay, encoding="utf-8") as source:
            local = json.load(source)
        try:
            ci = json.loads(files[spec["evidence"]])
        except ValueError:
            ci = None
        problems = compare(proof_id, ci, local, run_url)
        if problems:
            raise Refused("; ".join(problems))
        candidate = os.path.join(work, "candidate.json")
        with open(candidate, "w", encoding="utf-8") as out:
            out.write(files[spec["evidence"]])
        state = tool(spec["tool"], "evidence", "--root", root, "--evidence", candidate, "--strict", "--json")
        if state.returncode != 0:
            raise Refused(f"registre de la CI non valide pour ce dépôt : {state.stdout.strip() or state.stderr.strip()}")
    target = os.path.join(root, spec["target"])
    os.makedirs(os.path.dirname(target), exist_ok=True)
    with open(target, "w", encoding="utf-8") as out:
        out.write(files[spec["evidence"]] if files[spec["evidence"]].endswith("\n") else files[spec["evidence"]] + "\n")
    return target


def _github():
    spec = importlib.util.spec_from_file_location("learnai_ci_screenshots", os.path.join(SCRIPTS, "ci-screenshots.py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def fetch(proof_id, run_id, root):
    github = _github()
    token = os.environ.get("GITHUB_TOKEN", "").strip()
    if not token:
        raise Usage("GITHUB_TOKEN absent (jeton avec le droit « actions: read »)")
    api = os.environ.get("GITHUB_API_URL", "https://api.github.com").rstrip("/")
    server = os.environ.get("GITHUB_SERVER_URL", "https://github.com").rstrip("/")
    try:
        repo = github.repository()
    except github.Refused as error:
        raise Usage(str(error))
    exact = PROOFS[proof_id]["artifact"]
    query = "" if exact.endswith("-") else f"name={exact}&"
    listing = (f"{api}/repos/{repo}/actions/runs/{run_id}/artifacts?{query}per_page=100" if run_id
               else f"{api}/repos/{repo}/actions/artifacts?{query}per_page=100")
    artifacts = json.loads(github.api_get(listing, token)).get("artifacts", [])
    chosen, candidates = choose_run(proof_id, artifacts, run_id)
    if not candidates:
        raise Refused(f"aucun artefact {exact}{'*' if exact.endswith('-') else ''} disponible"
                      + (f" pour le passage {run_id}" if run_id else "")
                      + f" : lancer le job CI « {PROOFS[proof_id]['job']} »")
    run_url = f"{server}/{repo}/actions/runs/{chosen}"
    failures = []
    for artifact in candidates:
        sha = (artifact["workflow_run"].get("head_sha") or "")[:12]
        print(f"ci-evidence: {proof_id} : artefact {artifact['name']} du passage {chosen} (commit {sha or '?'})")
        data = github.api_get(artifact["archive_download_url"], token, accept="application/octet-stream")
        try:
            return adopt(proof_id, read_archive(proof_id, data), run_url, root), run_url
        except Refused as error:
            failures.append(f"{artifact['name']} : {error}")
    raise Refused(" | ".join(failures))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    fet = sub.add_parser("fetch")
    fet.add_argument("--run-id", type=int)
    fet.add_argument("--proof", choices=(*PROOFS, "all"), default="all")
    imp = sub.add_parser("import")
    imp.add_argument("--proof", choices=tuple(PROOFS), required=True)
    imp.add_argument("--zip", required=True)
    imp.add_argument("--run-url", required=True)
    for p in (fet, imp):
        p.add_argument("--root", default=ROOT)
    args = parser.parse_args(argv)
    root = os.path.abspath(args.root)
    proofs = list(PROOFS) if getattr(args, "proof", "all") == "all" else [args.proof]
    code = 0
    for proof_id in proofs:
        try:
            if args.command == "import":
                if run_id_of(args.run_url) is None:
                    raise Usage("--run-url doit être l'URL https du passage CI (…/actions/runs/<id>)")
                with open(args.zip, "rb") as source:
                    data = source.read()
                target, run_url = adopt(proof_id, read_archive(proof_id, data), args.run_url, root), args.run_url
            else:
                target, run_url = fetch(proof_id, args.run_id, root)
            print(f"ci-evidence: {proof_id} : preuve du passage {run_url} inscrite dans "
                  f"{os.path.relpath(target, root)} ; relire puis committer")
        except Usage as error:
            print(f"ci-evidence: {proof_id} : usage : {error}", file=sys.stderr)
            return 2
        except Refused as error:
            print(f"ci-evidence: {proof_id} : refusé : {error}", file=sys.stderr)
            code = 1
        except (OSError, ValueError) as error:
            print(f"ci-evidence: {proof_id} : échec : {error}", file=sys.stderr)
            code = max(code, 1)
    return code


if __name__ == "__main__":
    sys.exit(main())
