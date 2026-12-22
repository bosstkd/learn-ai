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

  python3 scripts/human-reviews.py [--json] [--strict] [--sheets DIR] [--ci-sheet FICHE] [--prepare [--handoff F]]

--prepare (story #174) écrit d'abord tout ce qui peut l'être sans humain : fiches des traductions et du glossaire
(`translation-review.py sheet --pending`), fiche du jeu CI s'il est importé (`ci-screenshots.py sheet`) — une fiche
déjà en partie cochée n'est JAMAIS réécrite — puis le DOSSIER DE RELECTURE (défaut review-sheets/human-reviews.md,
ignoré par git) : état de chaque action, fiches à cocher, commande suivante et procédure complète, à remettre à
l'expert. Rien n'est inscrit dans un registre.

--record --reviewer NOM --notes TEXTE [--date AAAA-MM-JJ] (story #252) INSCRIT en une fois tout ce que l'expert a
ENTIÈREMENT coché : fiches de traduction prêtes, glossaire compris (`translation-review.py record --ready --kind
human`), puis jeu CI prêt (`ci-screenshots.py review`). Rien n'est coché par ce script ; nom avec mention d'IA refusé
AVANT toute inscription ; rien de prêt => code 1. Le commit de `e2e/tests/__screenshots__/ci/` reste humain.

Story #324 : le tableau rappelle aussi les PREUVES CI conservées dans le dépôt (registres `acceptance/`, produits par
un passage réel de la CI, jamais par DevPilot qui n'a ni Docker ni socket) : `compose-wait` (job « images »,
`compose-wait-check.py evidence`) et `runner-isolation` (job « python-runner » : vrais conteneurs jetables du
runner-service, vrai proxy ; `runner-isolation-report.py evidence`) : état missing|stale|valid et commande suivante.
Story #338 : + `runner-containers`, DÉRIVÉE de `runner-isolation` (DevPilot n'a pas de socket Docker) : valide
seulement si les contrôles de conteneur (`CONTAINER_CHECKS` de runner-isolation-report.py) sont prouvés.
Elles sont informatives ici (--strict ne porte que sur les relectures humaines ; devpilot-verify les exige séparément
pour une diffusion publique).

--fetch-ci (story #350) RÉCUPÈRE en une fois ce que seuls de vrais passages de la CI produisent, par l'API GitHub
(GITHUB_TOKEN « actions: read », jamais affiché ; absent => code 2 avant tout appel) : jeu de captures CI
(`ci-screenshots.py fetch`, SEULEMENT s'il n'y en a pas encore : un jeu importé, en relecture ou relu n'est jamais
remplacé) puis chaque preuve non valide (`ci-evidence.py fetch --proof compose-wait|runner-isolation`, qui contrôle
passage, rapport et sources) ; une étape refusée n'empêche pas les suivantes (code 1). Rien n'est committé ni coché :
relire, cocher la fiche du jeu CI, `--record`, puis committer `e2e/tests/__screenshots__/ci/` et `acceptance/`.
Compatible avec --prepare (récupération d'abord : la fiche du jeu importé est écrite), exclusif de --record.

Code 0 ; avec --strict, 1 si une action n'est pas `done` ; 2 si un des scripts d'outillage échoue. Sans --prepare ni
--record, ne modifie rien.
"""
import argparse
import json
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GLOSSARY_UNIT = 'glossary:definitions'
DONE, READY, IN_PROGRESS, NOT_STARTED = 'done', 'ready', 'in-progress', 'not-started'
TR = 'python3 scripts/translation-review.py'
CI = 'python3 scripts/ci-screenshots.py'
HUMAN = '--reviewer "NOM" --notes "..."'
# Union des refus de translation-review.py (AI_WORDS) et ci-screenshots.py (AI_MENTION) : vérifiée AVANT d'inscrire
# quoi que ce soit, pour ne jamais laisser une inscription à moitié faite.
AI_REVIEWER = re.compile(r'\b(ia|ai|gpt|llm|claude|assist)', re.IGNORECASE)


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
                        f'{CI} fetch (ou import --zip FICHIER ; avec les preuves CI : GITHUB_TOKEN=… '
                        'python3 scripts/human-reviews.py --fetch-ci)'}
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


PROCEDURES = {
    'translations': [
        'Préparer les fiches : `' + TR + ' sheet --pending --out {sheets}` (fait par --prepare).',
        'L\'expert relit chaque fiche de `{sheets}/` (sauf le glossaire) et coche chaque case vérifiée `- [x]`.',
        'Suivre l\'avancement : `' + TR + ' progress`.',
        'Inscrire les fiches entièrement cochées : `' + TR + ' record --ready --kind human --sheet {sheets} '
        + HUMAN + '` (nom de l\'expert, sans mention d\'IA).',
    ],
    'glossary': [
        'Préparer la fiche : `' + TR + ' sheet ' + GLOSSARY_UNIT + ' --out {sheets}` (fait par --prepare).',
        'L\'expert coche chaque définition, chaque point de la liste et chaque décision de sens de '
        '`{sheets}/glossary_definitions.md`.',
        'Inscrire : `' + TR + ' record ' + GLOSSARY_UNIT + ' --kind human --sheet {sheets}/glossary_definitions.md '
        + HUMAN + '`.',
    ],
    'ci-screenshots': [
        'Lancer le job e2e de la CI (workflow_dispatch) avec « update_screenshots ».',
        'Importer l\'artefact : `' + CI + ' fetch` (ou `import --zip FICHIER`) ; la fiche `{ci_sheet}` est écrite.',
        'Comparer chaque capture à la capture locale `charter/` et cocher sa case.',
        'Inscrire : `' + CI + ' review --sheet {ci_sheet} ' + HUMAN + '`, puis committer '
        '`e2e/tests/__screenshots__/ci/` (commit humain).',
    ],
}
TITLES = {'translations': 'Traductions françaises (cours, roadmap, positionnement)',
          'glossary': 'Glossaire (`' + GLOSSARY_UNIT + '`)',
          'ci-screenshots': 'Jeu de captures de référence de la CI'}


CI_PROOFS = (('compose-wait', 'compose-wait-check.py', ['evidence', '--json']),
             ('runner-isolation', 'runner-isolation-report.py', ['evidence', '--json']))
PROOF_TITLES = {'compose-wait': 'Preuve réelle de `docker compose up --wait` (job CI « images »)',
                'runner-isolation': 'Isolation réelle du moteur d\'exécution Python (job CI « python-runner »)',
                'runner-containers': 'Conteneurs jetables du runner-service (déduits de la preuve d\'isolation)'}
# Story #338 : DevPilot n'a pas de socket Docker ; les conteneurs jetables ne sont prouvés que par la preuve
# d'isolation (contrôles « aucun orphelin après 50 exécutions » et « limites du conteneur en cours ») ou en recette.
RUNNER_CONTAINERS_NEXT = ('no Docker socket in DevPilot: prove the disposable runner-service containers with the '
                          'runner-isolation proof (CI job "python-runner", then GITHUB_TOKEN=… python3 '
                          'scripts/ci-evidence.py fetch --proof runner-isolation) or by the delivery acceptance '
                          '(scripts/python-runner-smoke.sh)')


def proof(proof_id, result):
    """Résultat `evidence --json` d'un outil -> preuve CI (pur)."""
    state = result.get('state') if isinstance(result, dict) else None
    if state not in ('missing', 'stale', 'valid'):
        raise ToolFailed(f'{proof_id} : état de preuve inconnu {state!r}')
    return {'id': proof_id, 'state': state, 'reasons': list(result.get('reasons') or []),
            'next': None if state == 'valid' else result.get('next')}


def runner_containers(isolation):
    """Preuve DÉRIVÉE des conteneurs jetables (pur) d'après `runner-isolation-report.py evidence --json`.

    Valide seulement si la preuve d'isolation est valide ET que ses contrôles prouvés comprennent chaque contrôle de
    conteneur (`containerChecks`) ; sinon même état que la preuve d'isolation (missing reste missing)."""
    base = proof('runner-containers', isolation)
    required = list(isolation.get('containerChecks') or [])
    proven = set(isolation.get('provenChecks') or [])
    if not required:
        raise ToolFailed('runner-containers : liste des contrôles de conteneur absente')
    missing = [name for name in required if name not in proven]
    reasons = list(base['reasons'])
    if missing and base['state'] != 'missing':
        reasons.append('container checks not proven: ' + ', '.join(missing))
    state = base['state'] if base['state'] != 'valid' or not missing else 'stale'
    return {'id': 'runner-containers', 'state': state, 'reasons': reasons,
            'next': None if state == 'valid' else RUNNER_CONTAINERS_NEXT}


def _ci_proofs(scripts, root):
    proofs = []
    for pid, tool, args in CI_PROOFS:
        result = _tool_json([os.path.join(scripts, tool), *args, '--root', root])
        proofs.append(proof(pid, result))
        if pid == 'runner-isolation':
            proofs.append(runner_containers(result))
    return proofs


def recordable(actions):
    """Ce que --record peut inscrire (pur) : {'translations': bool, 'ci-screenshots': bool}.

    `record --ready` inscrit TOUTES les fiches prêtes, glossaire compris : une seule commande pour les deux actions."""
    by_id = {a['id']: a for a in actions}
    tr, gl = by_id['translations'], by_id['glossary']
    translations = (tr['state'] != DONE and tr.get('readyUnits', 0) > 0) or gl['state'] == READY
    return {'translations': translations, 'ci-screenshots': by_id['ci-screenshots']['state'] == READY}


def reviewer_problem(reviewer):
    """Motif de refus du nom de l'expert (pur), None si acceptable."""
    if not reviewer or not reviewer.strip():
        return 'nom de l\'expert vide'
    if AI_REVIEWER.search(reviewer):
        return 'relecture HUMAINE : le nom ne doit mentionner aucune IA'
    return None


def _record(args, root, sheets, ci_sheet, actions):
    """Inscrit ce qui est prêt ; renvoie la liste des inscriptions faites (lève ToolFailed)."""
    todo = recordable(actions)
    done = []
    date = ['--date', args.date] if args.date else []
    who = ['--reviewer', args.reviewer, '--notes', args.notes]
    if todo['translations']:
        r = subprocess.run([sys.executable, '-I', os.path.join(args.scripts, 'translation-review.py'), '--root', root,
                            'record', '--ready', '--kind', 'human', '--sheet', sheets, *who, *date],
                           capture_output=True, text=True)
        if r.returncode != 0:
            raise ToolFailed(f'translation-review.py record --ready : code {r.returncode}\n'
                             f'{(r.stderr or r.stdout).strip()}')
        done.append('translations')
    if todo['ci-screenshots']:
        ci = [os.path.join(args.scripts, 'ci-screenshots.py')] + (
            ['--screenshots', args.screenshots] if args.screenshots else [])
        r = subprocess.run([sys.executable, '-I', *ci, 'review', '--sheet', ci_sheet, *who, *date],
                           capture_output=True, text=True)
        if r.returncode != 0:
            raise ToolFailed(f'ci-screenshots.py review : code {r.returncode}\n{(r.stderr or r.stdout).strip()}')
        done.append('ci-screenshots')
    return done


def handoff(actions, sheets, ci_sheet, proofs=()):
    """Dossier de relecture Markdown à remettre à l'expert (pur)."""
    pending = [a for a in actions if a['state'] != DONE]
    lines = ['# Relectures humaines avant la diffusion publique', '',
             'Généré par `python3 scripts/human-reviews.py --prepare` : ne rien inscrire à la main dans les registres,',
             'suivre les commandes ci-dessous. Une fiche déjà en partie cochée n\'est jamais réécrite.', '',
             f'Restantes : {len(pending)} sur {len(actions)}.', '',
             'Inscription en une fois de tout ce qui est entièrement coché (traductions, glossaire, jeu CI) :',
             '`python3 scripts/human-reviews.py --record ' + HUMAN + '` (nom de l\'expert, sans mention d\'IA).', '']
    for a in actions:
        lines += [f"## {TITLES[a['id']]}", '', f"- État : {a['state']}"]
        if a.get('total') is not None:
            lines.append(f"- Cases cochées : {a['ticked']}/{a['total']}")
        if a['id'] == 'translations' and a['state'] != DONE:
            lines.append(f"- Unités à relire : {a['pendingUnits']} (dont {a['readyUnits']} prête(s) à inscrire)")
        if a['state'] == DONE:
            lines += ['- Relecture humaine inscrite et à jour : rien à faire.', '']
            continue
        lines += [f"- Prochaine étape : `{a['next']}`", '', 'Procédure :', '']
        lines += [f'{i}. ' + step.format(sheets=sheets, ci_sheet=ci_sheet)
                  for i, step in enumerate(PROCEDURES[a['id']], 1)]
        lines.append('')
    if proofs:
        lines += ['## Preuves CI conservées dans le dépôt', '',
                  'Produites seulement par un vrai passage de la CI (DevPilot n\'a pas Docker) : à enregistrer puis '
                  'committer par une personne. Récupération en une fois (jeu de captures CI absent compris) : '
                  '`GITHUB_TOKEN=… python3 scripts/human-reviews.py --fetch-ci`.', '']
        for p in proofs:
            lines.append(f"- {PROOF_TITLES[p['id']]} : {p['state']}"
                         + (f" ; prochaine étape : {p['next']}" if p['next'] else ''))
        lines.append('')
    return '\n'.join(lines)


def _prepare(scripts, root, sheets, screenshots, ci_sheet):
    """Écrit les fiches possibles (aucune fiche en cours n'est réécrite : voir `sheet` des deux outils)."""
    tr = subprocess.run([sys.executable, '-I', os.path.join(scripts, 'translation-review.py'), '--root', root,
                         'sheet', '--pending', '--out', sheets], capture_output=True, text=True)
    if tr.returncode != 0:
        raise ToolFailed(f'translation-review.py sheet : code {tr.returncode}\n{tr.stderr.strip()}')
    ci = [os.path.join(scripts, 'ci-screenshots.py')] + (['--screenshots', screenshots] if screenshots else [])
    progress = _tool_json(ci + ['progress', '--json', '--sheet', ci_sheet])
    if progress['state'] in ('no-sheet', 'stale', 'in-progress'):
        r = subprocess.run([sys.executable, '-I', *ci, 'sheet', '--out', ci_sheet], capture_output=True, text=True)
        if r.returncode != 0:
            raise ToolFailed(f'ci-screenshots.py sheet : code {r.returncode}\n{r.stderr.strip()}')
    return tr.stdout.strip()


FETCH_PROOFS = ('compose-wait', 'runner-isolation')


def fetch_steps(ci_state, proofs):
    """Étapes de --fetch-ci (pur) : [(id, à faire, motif si sautée)].

    Le jeu CI n'est récupéré que s'il est absent (`no-set`) : en remplacer un déjà importé effacerait une relecture en
    cours ou faite. Une preuve n'est récupérée que si elle n'est pas `valid` (`runner-containers` en découle)."""
    states = {p['id']: p['state'] for p in proofs}
    steps = [('ci-screenshots', ci_state == 'no-set',
              None if ci_state == 'no-set' else f'jeu CI déjà importé ({ci_state}) : jamais remplacé ici')]
    for pid in FETCH_PROOFS:
        state = states.get(pid, 'missing')
        steps.append((pid, state != 'valid', None if state != 'valid' else 'preuve déjà valide'))
    return steps


def fetch_code(results):
    """Code de --fetch-ci d'après les codes des étapes lancées (pur) : 0 tout réussi, 1 sinon."""
    return 0 if all(code == 0 for code in results.values()) else 1


def _fetch_ci(args, root, ci_sheet):
    """Lance les étapes de --fetch-ci ; renvoie {étape: code} (lève ToolFailed si l'état est illisible)."""
    ci = [os.path.join(args.scripts, 'ci-screenshots.py')] + (
        ['--screenshots', args.screenshots] if args.screenshots else [])
    ci_state = _tool_json(ci + ['progress', '--json', '--sheet', ci_sheet])['state']
    out = sys.stderr if args.json else sys.stdout  # --json : la sortie standard reste du JSON
    results = {}
    for step, todo, reason in fetch_steps(ci_state, _ci_proofs(args.scripts, root)):
        if not todo:
            print(f'human-reviews: --fetch-ci : {step} sauté : {reason}', file=out)
            continue
        if step == 'ci-screenshots':
            command = [*ci, 'fetch', '--sheet-out', ci_sheet]
        else:
            command = [os.path.join(args.scripts, 'ci-evidence.py'), 'fetch', '--proof', step, '--root', root]
        r = subprocess.run([sys.executable, '-I', *command], capture_output=True, text=True)
        results[step] = r.returncode
        output = (r.stdout + r.stderr).strip()
        print(f"human-reviews: --fetch-ci : {step} {'récupéré' if r.returncode == 0 else 'refusé'}"
              + (f'\n{output}' if output else ''), file=out)
    return results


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


def _default_ci_sheet(root, screenshots):
    """Même défaut que ci-screenshots.py : review-sheets/ du dépôt, ou à côté d'un dossier de captures de test."""
    if screenshots:
        return os.path.join(os.path.dirname(os.path.abspath(screenshots)), 'review-sheets', 'ci-screenshots.md')
    return os.path.join(root, 'review-sheets', 'ci-screenshots.md')


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--root', default=ROOT, help=argparse.SUPPRESS)
    parser.add_argument('--screenshots', help=argparse.SUPPRESS)
    parser.add_argument('--scripts', default=os.path.join(ROOT, 'scripts'), help=argparse.SUPPRESS)
    parser.add_argument('--sheets', help='dossier des fiches de traduction (défaut review-sheets/translations)')
    parser.add_argument('--ci-sheet', help='fiche du jeu CI (défaut review-sheets/ci-screenshots.md)')
    parser.add_argument('--json', action='store_true')
    parser.add_argument('--strict', action='store_true')
    parser.add_argument('--prepare', action='store_true',
                        help='écrire les fiches possibles et le dossier de relecture (story #174)')
    parser.add_argument('--handoff', help='dossier de relecture (défaut review-sheets/human-reviews.md)')
    parser.add_argument('--record', action='store_true',
                        help='inscrire tout ce qui est entièrement coché (story #252)')
    parser.add_argument('--reviewer', help='nom de l\'expert (avec --record)')
    parser.add_argument('--notes', help='notes de relecture (avec --record)')
    parser.add_argument('--date', help='date de relecture AAAA-MM-JJ (avec --record, défaut aujourd\'hui)')
    parser.add_argument('--fetch-ci', action='store_true',
                        help='récupérer le jeu de captures CI et les preuves CI manquants (story #350)')
    args = parser.parse_args(argv)
    if args.fetch_ci:
        if args.record:
            parser.error('--fetch-ci et --record sont exclusifs')
        if not os.environ.get('GITHUB_TOKEN', '').strip():
            print('human-reviews: --fetch-ci refusé : GITHUB_TOKEN absent (jeton avec le droit « actions: read »)',
                  file=sys.stderr)
            return 2
    if args.record:
        if args.prepare:
            parser.error('--record et --prepare sont exclusifs')
        problem = reviewer_problem(args.reviewer)
        if problem or not args.notes:
            print(f"human-reviews: --record refusé : {problem or '--notes obligatoire'}", file=sys.stderr)
            return 2
    root = os.path.abspath(args.root)
    sheets = args.sheets or os.path.join(root, 'review-sheets', 'translations')
    ci_sheet = args.ci_sheet or _default_ci_sheet(root, args.screenshots)
    fetched = 0
    if args.fetch_ci:
        try:
            fetched = fetch_code(_fetch_ci(args, root, ci_sheet))
        except ToolFailed as e:
            print(f'human-reviews: échec de la récupération : {e}', file=sys.stderr)
            return 2
    if args.prepare:
        try:
            prepared = _prepare(args.scripts, root, sheets, args.screenshots, ci_sheet)
        except ToolFailed as e:
            print(f'human-reviews: échec de la préparation : {e}', file=sys.stderr)
            return 2
        if not args.json:
            print(f'human-reviews: {prepared}')
    translation = [os.path.join(args.scripts, 'translation-review.py'), '--root', root, 'progress', '--sheets', sheets,
                   '--json']
    ci = [os.path.join(args.scripts, 'ci-screenshots.py')]
    if args.screenshots:
        ci += ['--screenshots', args.screenshots]
    ci += ['progress', '--json', '--sheet', ci_sheet]
    try:
        units = _tool_json(translation)['units']
        ci_progress = _tool_json(ci)
        proofs = _ci_proofs(args.scripts, root)
    except ToolFailed as e:
        print(f'human-reviews: échec de l\'outillage : {e}', file=sys.stderr)
        return 2
    actions = summarize(units, ci_progress, _relative(sheets, root), _relative(ci_sheet, root))
    if args.record:
        if not any(recordable(actions).values()):
            print('human-reviews: rien à inscrire : aucune fiche entièrement cochée de la version actuelle',
                  file=sys.stderr)
            return 1
        try:
            recorded = _record(args, root, sheets, ci_sheet, actions)
            units = _tool_json(translation)['units']
            ci_progress = _tool_json(ci)
        except ToolFailed as e:
            print(f'human-reviews: échec de l\'inscription : {e}', file=sys.stderr)
            return 2
        actions = summarize(units, ci_progress, _relative(sheets, root), _relative(ci_sheet, root))
        if not args.json:
            print(f"human-reviews: inscrit : {', '.join(recorded)}")
            if 'ci-screenshots' in recorded:
                print('human-reviews: committer maintenant e2e/tests/__screenshots__/ci/ (commit humain)')
    if args.prepare:
        out = args.handoff or os.path.join(root, 'review-sheets', 'human-reviews.md')
        os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
        with open(out, 'w', encoding='utf-8') as f:
            f.write(handoff(actions, _relative(sheets, root), _relative(ci_sheet, root), proofs))
        if not args.json:
            print(f'human-reviews: dossier de relecture écrit dans {_relative(out, root)}')
    pending = [a for a in actions if a['state'] != DONE]
    if args.json:
        print(json.dumps({'actions': actions, 'pending': len(pending), 'ciProofs': proofs}, ensure_ascii=False,
                         indent=2))
    else:
        for a in actions:
            count = f"{a['ticked']}/{a['total']} case(s)" if a.get('total') is not None else ''
            if a['id'] == 'translations' and a['state'] != DONE:
                count += f", {a['pendingUnits']} unité(s) à relire dont {a['readyUnits']} prête(s)"
            print(f"{a['id']:17} {a['state']:12} {count}")
            if a['next']:
                print(f"                  -> {a['next']}")
        for p in proofs:
            print(f"{p['id']:17} {p['state']:12} preuve CI (registre acceptance/)")
            if p['next']:
                print(f"                  -> {p['next']}")
        print(f'human-reviews: {len(pending)} relecture(s) humaine(s) restante(s) sur {len(actions)} '
              + ('(diffusion publique refusée d\'ici là)' if pending else '(toutes inscrites)'))
    return 1 if (args.strict and pending) or fetched else 0


if __name__ == '__main__':
    sys.exit(main())
