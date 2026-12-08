#!/usr/bin/env python3
"""Jeu de captures de référence de la CI (story #126).

Le job e2e de la CI compare ses captures au jeu `e2e/tests/__screenshots__/ci/` ; tant qu'il manque, le job échoue
et publie l'artefact `e2e-screenshot-references-ci` (captures enregistrées sur la machine de la CI). Ce script
IMPORTE cet artefact de façon contrôlée, pour qu'un humain le relise puis le committe :

  check [--strict]            état du jeu CI comparé au jeu local (mêmes écrans/langues/tailles) ; incomplet =
                              avertissement (devpilot-verify), code 1 avec --strict
  import --zip FICHIER        importe l'artefact téléchargé à la main (page du passage GitHub Actions)
  fetch [--run-id N]          télécharge le dernier artefact (ou celui du passage N) par l'API GitHub : jeton dans
                              la variable GITHUB_TOKEN (jamais écrit), dépôt GITHUB_REPOSITORY (défaut : remote
                              origin), API GITHUB_API_URL (défaut https://api.github.com)

Contrôles à l'import (rien n'est écrit si l'un échoue) : entrées sous `charter/` seulement, noms simples (aucun
chemin), images PNG véritables, `rendering.json` présent et valide, MÊMES captures que le jeu local. Le jeu
importé remplace `e2e/tests/__screenshots__/ci/` ; la liste des images à relire est affichée. Rien n'est committé.
"""
import argparse
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.parse
import urllib.request
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCREENSHOTS = os.path.join(ROOT, 'e2e', 'tests', '__screenshots__')
ARTIFACT = 'e2e-screenshot-references-ci'
GROUP = 'charter'
PNG_SIGNATURE = b'\x89PNG\r\n\x1a\n'
NAME = re.compile(r'^[a-z0-9][a-z0-9-]*\.png$')
MAX_ARCHIVE_BYTES = 200 * 1024 * 1024


class Refused(Exception):
    pass


def local_dir(root):
    return os.path.join(root, GROUP)


def ci_dir(root):
    return os.path.join(root, 'ci', GROUP)


def pngs(directory):
    if not os.path.isdir(directory):
        return set()
    return {f for f in os.listdir(directory) if f.endswith('.png')}


def status(root):
    """(attendues, présentes, manquantes, en trop, empreinte présente) du jeu CI (pur, sur disque)."""
    expected = pngs(local_dir(root))
    present = pngs(ci_dir(root))
    rendering = os.path.isfile(os.path.join(ci_dir(root), 'rendering.json'))
    return expected, present, sorted(expected - present), sorted(present - expected), rendering


def validate_archive(data, expected):
    """Contenu de l'artefact {nom: octets} après contrôles ; Refused sinon (pur)."""
    if len(data) > MAX_ARCHIVE_BYTES:
        raise Refused('archive trop volumineuse')
    try:
        archive = zipfile.ZipFile(io.BytesIO(data))
    except zipfile.BadZipFile:
        raise Refused("ce n'est pas une archive zip")
    files = {}
    for info in archive.infolist():
        if info.is_dir():
            continue
        parts = info.filename.split('/')
        if len(parts) != 2 or parts[0] != GROUP or info.filename.startswith('/') or '..' in parts:
            raise Refused(f'entrée inattendue : {info.filename!r} (seulement {GROUP}/<nom>)')
        name = parts[1]
        content = archive.read(info)
        if name == 'rendering.json':
            try:
                rendering = json.loads(content.decode('utf-8'))
            except (UnicodeDecodeError, json.JSONDecodeError):
                raise Refused('rendering.json illisible')
            if not isinstance(rendering, dict) or not rendering:
                raise Refused('rendering.json vide')
        elif NAME.match(name):
            if not content.startswith(PNG_SIGNATURE):
                raise Refused(f"{name} n'est pas une image PNG")
        else:
            raise Refused(f'fichier inattendu : {name!r}')
        files[name] = content
    if 'rendering.json' not in files:
        raise Refused('rendering.json absent (empreinte de rendu de la CI)')
    got = {n for n in files if n.endswith('.png')}
    missing, extra = sorted(expected - got), sorted(got - expected)
    if missing or extra:
        raise Refused(f'captures différentes du jeu local : manquantes {missing}, en trop {extra}')
    return files


def install(root, files):
    """Remplace le jeu CI par `files` (écrit dans un dossier temporaire puis renommé)."""
    target = ci_dir(root)
    os.makedirs(os.path.dirname(target), exist_ok=True)
    staging = tempfile.mkdtemp(prefix='.ci-screenshots-', dir=os.path.dirname(target))
    try:
        for name, content in files.items():
            with open(os.path.join(staging, name), 'wb') as out:
                out.write(content)
        if os.path.isdir(target):
            shutil.rmtree(target)
        os.rename(staging, target)
    except BaseException:
        shutil.rmtree(staging, ignore_errors=True)
        raise


def import_archive(root, data):
    expected = pngs(local_dir(root))
    if not expected:
        raise Refused(f'jeu local introuvable ({local_dir(root)})')
    files = validate_archive(data, expected)
    install(root, files)
    print(f'ci-screenshots: {len(files) - 1} capture(s) importée(s) dans {ci_dir(root)} :')
    for name in sorted(n for n in files if n.endswith('.png')):
        print(f'  - {name}')
    print('À RELIRE une à une (comparer au jeu local charter/) avant : '
          'git add e2e/tests/__screenshots__/ci && git commit')


def repository():
    repo = os.environ.get('GITHUB_REPOSITORY', '').strip()
    if repo:
        return repo
    try:
        url = subprocess.run(['git', '-C', ROOT, 'remote', 'get-url', 'origin'], capture_output=True, text=True,
                             check=True).stdout.strip()
    except (OSError, subprocess.CalledProcessError):
        raise Refused('GITHUB_REPOSITORY absent et remote origin illisible')
    match = re.search(r'github\.com[:/]([^/]+/[^/]+?)(?:\.git)?$', url)
    if not match:
        raise Refused(f'remote origin non GitHub : {url}')
    return match.group(1)


class _NoTokenElsewhere(urllib.request.HTTPRedirectHandler):
    """Redirection vers un autre hôte (stockage des artefacts) : le jeton GitHub n'y est jamais envoyé."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        new = super().redirect_request(req, fp, code, msg, headers, newurl)
        if new is not None and urllib.parse.urlsplit(newurl).netloc != urllib.parse.urlsplit(req.full_url).netloc:
            new.remove_header('Authorization')
        return new


def api_get(url, token, accept='application/vnd.github+json'):
    request = urllib.request.Request(url, headers={
        'Authorization': f'Bearer {token}', 'Accept': accept, 'User-Agent': 'learnai-ci-screenshots',
        'X-GitHub-Api-Version': '2022-11-28'})
    with urllib.request.build_opener(_NoTokenElsewhere).open(request, timeout=60) as response:
        return response.read()


def fetch(run_id):
    token = os.environ.get('GITHUB_TOKEN', '').strip()
    if not token:
        raise Refused('GITHUB_TOKEN absent (jeton avec le droit « actions: read »)')
    api = os.environ.get('GITHUB_API_URL', 'https://api.github.com').rstrip('/')
    repo = repository()
    listing = (f'{api}/repos/{repo}/actions/runs/{run_id}/artifacts?name={ARTIFACT}' if run_id
               else f'{api}/repos/{repo}/actions/artifacts?name={ARTIFACT}&per_page=20')
    artifacts = [a for a in json.loads(api_get(listing, token)).get('artifacts', [])
                 if a.get('name') == ARTIFACT and not a.get('expired')]
    if not artifacts:
        raise Refused(f'aucun artefact {ARTIFACT} disponible (lancer le workflow avec « update_screenshots »)')
    latest = max(artifacts, key=lambda a: a.get('created_at', ''))
    print(f"ci-screenshots: artefact {latest.get('id')} du passage {latest.get('workflow_run', {}).get('id')} "
          f"({latest.get('created_at')})")
    return api_get(latest['archive_download_url'], token, accept='application/octet-stream')


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--screenshots', default=SCREENSHOTS, help=argparse.SUPPRESS)
    sub = parser.add_subparsers(dest='command', required=True)
    check = sub.add_parser('check')
    check.add_argument('--strict', action='store_true')
    imp = sub.add_parser('import')
    imp.add_argument('--zip', required=True)
    fet = sub.add_parser('fetch')
    fet.add_argument('--run-id', type=int)
    args = parser.parse_args(argv)
    root = args.screenshots
    try:
        if args.command == 'check':
            expected, present, missing, extra, rendering = status(root)
            if not missing and not extra and rendering:
                print(f'ci-screenshots: jeu CI complet ({len(present)} captures + rendering.json)')
                return 0
            label = 'ERREUR' if args.strict else 'ATTENTION'
            print(f'ci-screenshots: {label} jeu de captures de la CI incomplet ({len(present)}/{len(expected)}'
                  f"{', rendering.json absent' if not rendering else ''}"
                  f"{', en trop : ' + ', '.join(extra) if extra else ''}) : le job e2e de la CI échouera. "
                  f'Récupérer l\'artefact {ARTIFACT} (scripts/ci-screenshots.py fetch, ou import --zip), le relire '
                  'puis le committer.')
            return 1 if args.strict else 0
        data = open(args.zip, 'rb').read() if args.command == 'import' else fetch(args.run_id)
        import_archive(root, data)
        return 0
    except Refused as e:
        print(f'ci-screenshots: refusé : {e}', file=sys.stderr)
        return 2
    except OSError as e:
        print(f'ci-screenshots: échec : {e}', file=sys.stderr)
        return 2


if __name__ == '__main__':
    sys.exit(main())
