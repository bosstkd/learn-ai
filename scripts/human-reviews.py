#!/usr/bin/env python3
"""Suivi des RELECTURES HUMAINES qui bloquent la diffusion publique (story #164).

Trois actions ne peuvent être faites que par des personnes (expert, passage réel de la CI) ; elles sont outillées
par `translation-review.py` et `ci-screenshots.py`. Ce script les réunit en un seul tableau, avec pour chacune son
état et la PROCHAINE commande à lancer :

  translations    les unités de traduction françaises (cours, roadmap, positionnement) pas encore relues par un humain
  glossary        `glossary:definitions` (définitions + décisions de sens)
  ci-screenshots  jeu de captures de référence de la CI `e2e/tests/__screenshots__/ci/charter/`

États : not-started (rien de commencé), in-progress (fiches en cours, ou périmées), ready (tout est coché : il reste
à inscrire la relecture), done (relecture humaine inscrite et à jour).

  python3 scripts/human-reviews.py [--json] [--strict] [--sheets DIR] [--ci-sheet FICHE]

Code 0 ; avec --strict, 1 si une action n'est pas `done` ; 2 si un des scripts d'outillage échoue. Ne modifie rien.
"""
import argparse
import json
import os
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GLOSSARY_UNIT = 'glossary:definitions'
DONE, READY, IN_PROGRESS, NOT_STARTED = 'done', 'ready', 'in-progress', 'not-started'
TR = 'python3 scripts/translation-review.py'
CI = 'python3 scripts/ci-screenshots.py'
HUMAN = '--reviewer "NOM" --notes "..."'


class ToolFailed(Exception):
    pass


def _translations(units, sheets):
    """Unités cours/roadmap/positionnement (glossaire exclu) à relire -> action (pur)."""
    pending = {u: v for u, v in units.items() if u != GLOSSARY_UNIT}
    ticked = sum(v['ticked'] for v in pending.values())
    total = sum(v['total'] for v in pending.values())
    states = [v['state'] for v in pending.values()]
    ready = sum(1 for s in states if s == 'ready')
    action = {'id': 'translations', 'pendingUnits': len(pending), 'readyUnits': ready, 'ticked': ticked,
              'total': total}
    if not pending:
        return {**action, 'state': DONE, 'next': None}
    if ready:
        state = READY if ready == len(pending) else IN_PROGRESS
        return {**action, 'state': state,
                'next': f'{TR} record --ready --kind human --sheet {sheets} {HUMAN}'}
    if all(s == 'no-sheet' for s in states):
        return {**action, 'state': NOT_STARTED, 'next': f'{TR} sheet --pending --out {sheets}'}
    if 'stale' in states or 'no-sheet' in states:
        return {**action, 'state': IN_PROGRESS,
                'next': f'{TR} sheet --pending --out {sheets}  (fiches absentes ou périmées), puis cocher'}
    return {**action, 'state': IN_PROGRESS, 'next': f'cocher les fiches de {sheets}, puis {TR} progress'}


def _glossary(units, sheets):
    """`glossary:definitions` -> action (pur)."""
    unit = units.get(GLOSSARY_UNIT)
    if unit is None:
        return {'id': 'glossary', 'state': DONE, 'ticked': None, 'total': None, 'next': None}
    sheet = os.path.join(sheets, GLOSSARY_UNIT.replace(':', '_') + '.md')
    action = {'id': 'glossary', 'ticked': unit['ticked'], 'total': unit['total']}
    state = unit['state']
    if state == 'ready':
        return {**action, 'state': READY,
                'next': f'{TR} record {GLOSSARY_UNIT} --kind human --sheet {sheet} {HUMAN}'}
    if state == 'no-sheet':
        return {**action, 'state': NOT_STARTED, 'next': f'{TR} sheet {GLOSSARY_UNIT} --out {sheets}'}
    if state == 'stale':
        return {**action, 'state': IN_PROGRESS,
                'next': f'{TR} sheet {GLOSSARY_UNIT} --out {sheets}  (fiche périmée), puis cocher'}
    return {**action, 'state': IN_PROGRESS, 'next': f'cocher {sheet}, puis {TR} progress'}


def _ci_screenshots(progress, sheet):
    """Résultat de `ci-screenshots.py progress --json` -> action (pur)."""
    state = progress['state']
    action = {'id': 'ci-screenshots', 'ticked': progress['ticked'], 'total': progress['total']}
    if state == 'reviewed':
        return {**action, 'state': DONE, 'next': None}
    if state == 'no-set':
        return {**action, 'state': NOT_STARTED,
                'next': 'lancer le job e2e de la CI avec « update_screenshots », puis '
                        f'{CI} fetch (ou import --zip FICHIER)'}
    if state == 'ready':
        return {**action, 'state': READY,
                'next': f'{CI} review --sheet {sheet} {HUMAN}, puis committer e2e/tests/__screenshots__/ci/'}
    if state in ('no-sheet', 'stale'):
        return {**action, 'state': IN_PROGRESS, 'next': f'{CI} sheet --out {sheet}, puis cocher'}
    return {**action, 'state': IN_PROGRESS, 'next': f'cocher {sheet}, puis {CI} progress'}


def summarize(translation_units, ci_progress, sheets, ci_sheet):
    """Les trois actions humaines (pur) : [{id, state, ticked, total, next, …}]."""
    return [_translations(translation_units, sheets), _glossary(translation_units, sheets),
            _ci_screenshots(ci_progress, ci_sheet)]


def _tool_json(args):
    result = subprocess.run([sys.executable, '-I', *args], capture_output=True, text=True)
    if result.returncode != 0:
        raise ToolFailed(f"{os.path.basename(args[0])} {' '.join(args[1:])} : code {result.returncode}\n"
                         f'{result.stderr.strip()}')
    try:
        return json.loads(result.stdout)
    except ValueError:
        raise ToolFailed(f'{os.path.basename(args[0])} : sortie JSON illisible')


def _relative(path, root):
    try:
        rel = os.path.relpath(path, root)
    except ValueError:
        return path
    return path if rel.startswith('..') else rel


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--root', default=ROOT, help=argparse.SUPPRESS)
    parser.add_argument('--screenshots', help=argparse.SUPPRESS)
    parser.add_argument('--scripts', default=os.path.join(ROOT, 'scripts'), help=argparse.SUPPRESS)
    parser.add_argument('--sheets', help='dossier des fiches de traduction (défaut review-sheets/translations)')
    parser.add_argument('--ci-sheet', help='fiche du jeu CI (défaut review-sheets/ci-screenshots.md)')
    parser.add_argument('--json', action='store_true')
    parser.add_argument('--strict', action='store_true')
    args = parser.parse_args(argv)
    root = os.path.abspath(args.root)
    sheets = args.sheets or os.path.join(root, 'review-sheets', 'translations')
    translation = [os.path.join(args.scripts, 'translation-review.py'), '--root', root, 'progress', '--sheets', sheets,
                   '--json']
    ci = [os.path.join(args.scripts, 'ci-screenshots.py')]
    if args.screenshots:
        ci += ['--screenshots', args.screenshots]
    ci += ['progress', '--json'] + (['--sheet', args.ci_sheet] if args.ci_sheet else [])
    try:
        units = _tool_json(translation)['units']
        ci_progress = _tool_json(ci)
    except ToolFailed as e:
        print(f'human-reviews: échec de l\'outillage : {e}', file=sys.stderr)
        return 2
    ci_sheet = args.ci_sheet or os.path.join(root, 'review-sheets', 'ci-screenshots.md')
    actions = summarize(units, ci_progress, _relative(sheets, root), _relative(ci_sheet, root))
    pending = [a for a in actions if a['state'] != DONE]
    if args.json:
        print(json.dumps({'actions': actions, 'pending': len(pending)}, ensure_ascii=False, indent=2))
    else:
        for a in actions:
            count = f"{a['ticked']}/{a['total']} case(s)" if a.get('total') is not None else ''
            if a['id'] == 'translations' and a['state'] != DONE:
                count += f", {a['pendingUnits']} unité(s) à relire dont {a['readyUnits']} prête(s)"
            print(f"{a['id']:15} {a['state']:12} {count}")
            if a['next']:
                print(f"                -> {a['next']}")
        print(f'human-reviews: {len(pending)} relecture(s) humaine(s) restante(s) sur {len(actions)} '
              + ('(diffusion publique refusée d\'ici là)' if pending else '(toutes inscrites)'))
    return 1 if args.strict and pending else 0


if __name__ == '__main__':
    sys.exit(main())
