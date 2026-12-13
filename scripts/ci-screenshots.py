#!/usr/bin/env python3
"""Jeu de captures de référence de la CI (story #126).

Le job e2e de la CI compare ses captures au jeu `e2e/tests/__screenshots__/ci/` ; tant qu'il manque, le job échoue
et publie l'artefact `e2e-screenshot-references-ci` (captures enregistrées sur la machine de la CI). Ce script
IMPORTE cet artefact de façon contrôlée, pour qu'un humain le relise puis le committe :

  check [--strict]            état du jeu CI comparé au jeu local (mêmes écrans/langues/tailles) : captures
                              manquantes NOMMÉES par écran (story #144), puis relecture humaine ; incomplet ou
                              non relu = avertissement (devpilot-verify), code 1 avec --strict
  sheet [--out FICHIER] [--force]
                              fiche de relecture Markdown (défaut review-sheets/ci-screenshots.md, ignoré par git) :
                              (story #174 : fiche du jeu actuel déjà en partie cochée GARDÉE, --force la réécrit)
                              une case par capture du jeu CI, avec son empreinte et la capture locale à comparer
  review --sheet FICHE --reviewer NOM [--notes TEXTE] [--date AAAA-MM-JJ]
                              inscrit la relecture HUMAINE du jeu CI actuel dans `ci/review.json` : fiche de CETTE
                              version (empreintes), toutes cases cochées « [x] », aucune retirée, nom sans mention
                              d'IA ; une capture réimportée ensuite redevient « à relire »
  progress [--sheet FICHE] [--json]
                              story #162 : avancement de la relecture d'après la fiche en cours de remplissage :
                              cases cochées / total par écran, fiche périmée ou absente ; « ready » = review possible ;
                              story #164 : « reviewed » = registre de relecture à jour pour tout le jeu (no-set |
                              no-sheet | stale | in-progress | ready | reviewed)
  import --zip FICHIER [--sheet-out FICHE]
                              importe l'artefact téléchargé à la main (page du passage GitHub Actions)
  fetch [--run-id N]          télécharge le dernier artefact (ou celui du passage N) par l'API GitHub : jeton dans
                              la variable GITHUB_TOKEN (jamais écrit), dépôt GITHUB_REPOSITORY (défaut : remote
                              origin), API GITHUB_API_URL (défaut https://api.github.com)
                              story #162 : import et fetch écrivent aussi la fiche de relecture du jeu importé
                              (défaut review-sheets/ci-screenshots.md ; --sheet-out pour la placer ailleurs)

Contrôles à l'import (rien n'est écrit si l'un échoue) : entrées sous `charter/` seulement, noms simples (aucun
chemin), images PNG véritables, `rendering.json` présent et valide, MÊMES captures que le jeu local. Le jeu
importé remplace `e2e/tests/__screenshots__/ci/` ; la liste des images à relire est affichée. Rien n'est committé.
"""
import argparse
import datetime
import hashlib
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
# Story #144 : registre de relecture du jeu CI, HORS de ci/charter/ (remplacé à chaque import) : il survit à un import
# et redevient « à relire » pour chaque capture dont l'empreinte a changé.
REVIEW_FILE = 'review.json'
REVIEW_FORMAT = 'learnai-ci-screenshots-review/1'
CAPTURE_TOKEN = re.compile(r'\{capture:([a-z0-9][a-z0-9-]*\.png):([0-9a-f]{64})\}')
CHECKBOX = re.compile(r'^- \[( |x|X)\] ')
AI_MENTION = re.compile(r'\b(IA|AI|assist[ée]e?|assisted|LLM|GPT|Claude)\b', re.IGNORECASE)
SPEC = os.path.join(ROOT, 'e2e', 'tests', 'charter.spec.mjs')
SPEC_SCREEN = re.compile(r"checkScreen\(page, testInfo, '([a-z0-9-]+)'")
LANGS = ('en', 'fr')
PROJECTS = ('desktop', 'mobile')
CAPTURE_NAME = re.compile(r'^(?P<screen>.+)-(?P<lang>[a-z]{2})-(?P<project>[a-z]+)\.png$')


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


def screen_of(name):
    """Écran d'une capture `<écran>-<langue>-<projet>.png` (pur) ; nom hors format = nom sans extension."""
    match = CAPTURE_NAME.match(name)
    return match.group('screen') if match else name[:-4]


def by_screen(names):
    """{écran: nombre de captures} trié (pur) : « review-quiz (4), glossary (4) » plutôt qu'un simple compte."""
    grouped = {}
    for name in names:
        grouped[screen_of(name)] = grouped.get(screen_of(name), 0) + 1
    return dict(sorted(grouped.items()))


def describe(names):
    return ', '.join(f'{screen} ({count})' for screen, count in by_screen(names).items())


def spec_captures(spec_text):
    """Captures attendues d'après charter.spec.mjs (pur) : chaque écran x langues x projets Playwright."""
    return {f'{screen}-{lang}-{project}.png' for screen in SPEC_SCREEN.findall(spec_text)
            for lang in LANGS for project in PROJECTS}


def local_gaps(root, spec_path):
    """(absentes du jeu local, en trop dans le jeu local) par rapport aux écrans du scénario charter."""
    if not os.path.isfile(spec_path):
        return [], []
    with open(spec_path, encoding='utf-8') as f:
        wanted = spec_captures(f.read())
    if not wanted:
        return [], []
    local = pngs(local_dir(root))
    return sorted(wanted - local), sorted(local - wanted)


def sha256_file(path):
    with open(path, 'rb') as f:
        return hashlib.sha256(f.read()).hexdigest()


def fingerprints(root):
    """{capture: sha256} du jeu CI présent sur disque."""
    return {name: sha256_file(os.path.join(ci_dir(root), name)) for name in sorted(pngs(ci_dir(root)))}


def review_path(root):
    return os.path.join(root, 'ci', REVIEW_FILE)


def read_review(root):
    path = review_path(root)
    if not os.path.isfile(path):
        return None
    try:
        with open(path, encoding='utf-8') as f:
            review = json.load(f)
    except (OSError, ValueError):
        raise Refused(f'{path} illisible')
    if not isinstance(review, dict) or review.get('format') != REVIEW_FORMAT or not isinstance(
            review.get('captures'), dict):
        raise Refused(f'{path} : format inattendu (attendu {REVIEW_FORMAT})')
    return review


def unreviewed(current, review):
    """Captures du jeu CI sans relecture humaine À JOUR (absentes du registre ou empreinte changée) (pur)."""
    reviewed = (review or {}).get('captures', {})
    return sorted(name for name, sha in current.items() if reviewed.get(name) != sha)


def render_sheet(current, rendering_sha):
    lines = ['# Relecture du jeu de captures de référence de la CI', '',
             f'Empreinte de rendu (`ci/charter/rendering.json`) : `{rendering_sha}`', '',
             'Pour chaque capture : ouvrir `e2e/tests/__screenshots__/ci/charter/<nom>` et la comparer à',
             '`e2e/tests/__screenshots__/charter/<nom>` (jeu local) : même écran, même langue, même taille, aucun',
             'texte coupé ou superposé, aucune clé brute, polices lisibles. Cocher « [x] » seulement si elle est juste.',
             '']
    for screen in by_screen(current):
        lines += [f'## {screen}', '']
        lines += [f'- [ ] {{capture:{name}:{sha}}} `ci/charter/{name}`'
                  for name, sha in current.items() if screen_of(name) == screen]
        lines.append('')
    lines += ['Puis : `python3 scripts/ci-screenshots.py review --sheet <cette fiche> --reviewer "Nom" '
              '--notes "..."` et committer `e2e/tests/__screenshots__/ci/`.', '']
    return '\n'.join(lines)


def read_sheet(text, current):
    """Captures confirmées par une fiche cochée de la version ACTUELLE (pur) ; Refused sinon."""
    tokens = {}
    for line in text.splitlines():
        match = CAPTURE_TOKEN.search(line)
        if not match:
            continue
        box = CHECKBOX.match(line)
        if not box:
            raise Refused(f'ligne de capture sans case à cocher : {line.strip()}')
        tokens[match.group(1)] = (match.group(2), box.group(1) != ' ')
    stale = sorted(n for n, (sha, _) in tokens.items() if current.get(n) != sha)
    if stale:
        raise Refused(f"la fiche n'est pas celle du jeu CI actuel (relancer sheet) : {', '.join(stale)}")
    removed = sorted(set(current) - set(tokens))
    if removed:
        raise Refused(f"capture(s) retirée(s) de la fiche : {', '.join(removed)}")
    unchecked = sorted(n for n, (_, checked) in tokens.items() if not checked)
    if unchecked:
        raise Refused(f"capture(s) non cochée(s) : {', '.join(unchecked)}")
    return {n: sha for n, (sha, _) in sorted(tokens.items())}


def sheet_progress(text, current):
    """Avancement d'une fiche partiellement cochée (pur) : {state, ticked, total, screens{écran: [cochées, total]},
    stale[]} ; state = stale (fiche d'un autre jeu) | in-progress | ready."""
    ticked, stale = set(), []
    for line in text.splitlines():
        match = CAPTURE_TOKEN.search(line)
        box = CHECKBOX.match(line)
        if not match or not box:
            continue
        name, sha = match.group(1), match.group(2)
        if current.get(name) != sha:
            stale.append(name)
        elif box.group(1) != ' ':
            ticked.add(name)
    screens = {}
    for name in current:
        counts = screens.setdefault(screen_of(name), [0, 0])
        counts[1] += 1
        if name in ticked:
            counts[0] += 1
    state = 'stale' if stale else ('ready' if ticked == set(current) else 'in-progress')
    return {'state': state, 'ticked': len(ticked), 'total': len(current), 'screens': screens,
            'stale': sorted(stale)}


def default_sheet_path(screenshots):
    """Fiche par défaut : review-sheets/ du dépôt (ignoré par git) ; à côté du dossier pour un dossier de test."""
    if os.path.abspath(screenshots) == os.path.abspath(SCREENSHOTS):
        return os.path.join(ROOT, 'review-sheets', 'ci-screenshots.md')
    return os.path.join(os.path.dirname(os.path.abspath(screenshots)), 'review-sheets', 'ci-screenshots.md')


def keeps_sheet(text, current):
    """Story #174 (pur) : fiche du jeu ACTUEL déjà en partie cochée => jamais réécrite (travail de l'expert)."""
    progress = sheet_progress(text, current)
    return progress['state'] != 'stale' and progress['ticked'] > 0


def write_sheet(root, out, force=False):
    expected, present, missing, extra, rendering = status(root)
    if missing or extra or not rendering or not present:
        raise Refused("jeu CI incomplet : importer d'abord l'artefact (fetch ou import --zip)")
    if not force and os.path.isfile(out):
        with open(out, encoding='utf-8') as f:
            if keeps_sheet(f.read(), fingerprints(root)):
                print(f'ci-screenshots: fiche en cours de remplissage gardée : {out} (--force pour la réécrire)')
                return
    text = render_sheet(fingerprints(root), sha256_file(os.path.join(ci_dir(root), 'rendering.json')))
    os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
    with open(out, 'w', encoding='utf-8') as f:
        f.write(text)
    print(f'ci-screenshots: fiche de {len(present)} capture(s) écrite dans {out}')


def show_progress(root, sheet, as_json):
    expected, present, missing, extra, rendering = status(root)
    if missing or extra or not rendering or not present:
        result = {'state': 'no-set', 'ticked': 0, 'total': len(expected), 'screens': {}, 'stale': []}
    elif not unreviewed(fingerprints(root), read_review(root)):
        # Story #164 : registre de relecture à jour pour CHAQUE capture => plus rien à faire (à committer).
        result = {'state': 'reviewed', 'ticked': len(present), 'total': len(present), 'screens': {}, 'stale': []}
    elif not os.path.isfile(sheet):
        result = {'state': 'no-sheet', 'ticked': 0, 'total': len(present), 'screens': {}, 'stale': []}
    else:
        with open(sheet, encoding='utf-8') as f:
            result = sheet_progress(f.read(), fingerprints(root))
    if as_json:
        print(json.dumps(result, indent=2, ensure_ascii=False))
        return 0
    print(f"ci-screenshots: relecture {result['state']} ({result['ticked']}/{result['total']} capture(s) cochée(s))")
    for screen, (done, total) in sorted(result['screens'].items()):
        print(f'  {screen:24} {done}/{total}')
    if result['stale']:
        print(f"  fiche périmée (relancer sheet) : {', '.join(result['stale'])}")
    if result['state'] == 'ready':
        print(f'  prête : scripts/ci-screenshots.py review --sheet {sheet} --reviewer "Nom" --notes "..."')
    return 0


def record_review(root, sheet_text, reviewer, notes, date):
    expected, present, missing, extra, rendering = status(root)
    if missing or extra or not rendering or not present:
        raise Refused('jeu CI incomplet : importer d\'abord l\'artefact (fetch ou import --zip)')
    if not reviewer.strip() or AI_MENTION.search(reviewer):
        raise Refused('relecture HUMAINE : --reviewer = nom de la personne, sans mention d\'IA')
    current = fingerprints(root)
    captures = read_sheet(sheet_text, current)
    review = {'format': REVIEW_FORMAT, 'reviewer': reviewer.strip(), 'reviewedAt': date, 'notes': notes,
              'renderingSha256': sha256_file(os.path.join(ci_dir(root), 'rendering.json')), 'captures': captures}
    with open(review_path(root), 'w', encoding='utf-8') as f:
        json.dump(review, f, indent=2, ensure_ascii=False)
        f.write('\n')
    print(f'ci-screenshots: relecture de {len(captures)} capture(s) inscrite dans {review_path(root)} '
          '(à committer avec le jeu)')


def check_set(root, strict, spec_path=SPEC):
    """Code de sortie de `check` ; affiche les captures manquantes par écran puis l'état de la relecture."""
    label = 'ERREUR' if strict else 'ATTENTION'
    absent, orphan = local_gaps(root, spec_path)
    if absent or orphan:
        # Le jeu local sert de liste de référence au jeu CI : il doit suivre exactement les écrans du scénario.
        print(f'ci-screenshots: ERREUR jeu local charter/ différent des écrans de charter.spec.mjs'
              f"{' ; absentes : ' + describe(absent) if absent else ''}"
              f"{' ; en trop : ' + describe(orphan) if orphan else ''} : lancer E2E_GREP=charter scripts/e2e.sh "
              'puis committer le jeu local (ou retirer les captures orphelines).')
        return 1
    expected, present, missing, extra, rendering = status(root)
    if missing or extra or not rendering:
        details = []
        if missing:
            details.append(f'manquantes : {describe(missing)}')
        if extra:
            details.append('en trop : ' + ', '.join(extra))
        if not rendering:
            details.append('rendering.json absent')
        print(f'ci-screenshots: {label} jeu de captures de la CI incomplet ({len(present)}/{len(expected)} ; '
              f"{' ; '.join(details)}) : le job e2e de la CI échouera. Récupérer l'artefact {ARTIFACT} "
              '(scripts/ci-screenshots.py fetch, ou import --zip), le relire (sheet puis review) puis le committer.')
        return 1 if strict else 0
    pending = unreviewed(fingerprints(root), read_review(root))
    if pending:
        print(f'ci-screenshots: {label} jeu CI complet ({len(present)} captures) mais {len(pending)} capture(s) '
              f'sans relecture humaine à jour : {describe(pending)}. scripts/ci-screenshots.py sheet, cocher, puis '
              'review --sheet ... --reviewer "Nom".')
        return 1 if strict else 0
    review = read_review(root)
    print(f"ci-screenshots: jeu CI complet ({len(present)} captures + rendering.json), relu par "
          f"{review.get('reviewer')} le {review.get('reviewedAt')}")
    return 0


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
        if info.filename == REVIEW_FILE:
            # L'artefact = dossier ci/ entier : le registre de relecture committé y figure ; celui du dépôt fait foi.
            continue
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
    try:
        pending = unreviewed(fingerprints(root), read_review(root))
    except Refused:
        pending = sorted(pngs(ci_dir(root)))
    print(f'À RELIRE ({len(pending)} capture(s) sans relecture à jour : {describe(pending) or "aucune"}) : '
          'scripts/ci-screenshots.py sheet, comparer au jeu local charter/, cocher, review --sheet ... '
          '--reviewer "Nom", puis git add e2e/tests/__screenshots__/ci && git commit')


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
    parser.add_argument('--spec', default=SPEC, help=argparse.SUPPRESS)
    sub = parser.add_subparsers(dest='command', required=True)
    check = sub.add_parser('check')
    check.add_argument('--strict', action='store_true')
    imp = sub.add_parser('import')
    imp.add_argument('--zip', required=True)
    fet = sub.add_parser('fetch')
    fet.add_argument('--run-id', type=int)
    for p in (imp, fet):
        p.add_argument('--sheet-out')
    sht = sub.add_parser('sheet')
    sht.add_argument('--out')
    sht.add_argument('--force', action='store_true')
    prg = sub.add_parser('progress')
    prg.add_argument('--sheet')
    prg.add_argument('--json', action='store_true')
    rev = sub.add_parser('review')
    rev.add_argument('--sheet', required=True)
    rev.add_argument('--reviewer', required=True)
    rev.add_argument('--notes', default='')
    rev.add_argument('--date', default=datetime.date.today().isoformat())
    args = parser.parse_args(argv)
    root = args.screenshots
    default_sheet = default_sheet_path(root)
    args.out = getattr(args, 'out', None) or default_sheet
    args.sheet_out = getattr(args, 'sheet_out', None) or default_sheet
    if args.command == 'progress':
        args.sheet = args.sheet or default_sheet
    try:
        if args.command == 'check':
            return check_set(root, args.strict, args.spec)
        if args.command == 'sheet':
            write_sheet(root, args.out, args.force)
            return 0
        if args.command == 'progress':
            return show_progress(root, args.sheet, args.json)
        if args.command == 'review':
            with open(args.sheet, encoding='utf-8') as f:
                record_review(root, f.read(), args.reviewer, args.notes, args.date)
            return 0
        data = open(args.zip, 'rb').read() if args.command == 'import' else fetch(args.run_id)
        import_archive(root, data)
        write_sheet(root, args.sheet_out)
        return 0
    except Refused as e:
        print(f'ci-screenshots: refusé : {e}', file=sys.stderr)
        return 2
    except OSError as e:
        print(f'ci-screenshots: échec : {e}', file=sys.stderr)
        return 2


if __name__ == '__main__':
    sys.exit(main())
