// Story #164 : suivi unique des trois relectures humaines qui bloquent la diffusion publique
// (scripts/human-reviews.py) : traductions, glossaire, jeu de captures de la CI. Dépôt et jeu de captures factices :
// chaque action est menée de « not-started » à « done » avec les vrais outils (translation-review.py,
// ci-screenshots.py), et la commande suivante proposée est vérifiée à chaque étape.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, readdirSync, rmSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts', 'human-reviews.py')
const TR = join(ROOT, 'scripts', 'translation-review.py')
const CI = join(ROOT, 'scripts', 'ci-screenshots.py')
const RES = 'backend/src/main/resources'
const PNG = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3])
const SCREENS = ['login-en-desktop.png', 'login-fr-mobile.png']
const NO_SPEC = '/nonexistent/charter.spec.mjs'

function withRepo(fn) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-human-reviews-'))
  try {
    for (const d of ['courses', 'roadmap', 'glossary', 'i18n/fr/courses', 'i18n/fr/roadmap']) {
      mkdirSync(join(dir, RES, d), { recursive: true })
    }
    writeFileSync(join(dir, RES, 'courses/intro.md'), '# Intro\n\n## One\n\nA neural network learns.\n')
    writeFileSync(join(dir, RES, 'i18n/fr/courses/intro.md'),
      '# Intro\n\n## Un\n\nUn **réseau de neurones (neural network)** apprend.\n')
    writeFileSync(join(dir, RES, 'roadmap/r.json'), '{"title":"Title"}\n')
    writeFileSync(join(dir, RES, 'i18n/fr/roadmap/r.json'), '{"title":"Titre"}\n')
    writeFileSync(join(dir, RES, 'glossary/definitions.json'), JSON.stringify({
      terms: [{ term: 'neural network', definition: { en: 'A model made of layers.', fr: 'Modèle en couches.' } }]
    }))
    writeFileSync(join(dir, RES, 'i18n/glossary-fr.txt'), 'réseau de neurones = neural network\n')
    const shots = join(dir, 'e2e', '__screenshots__')
    mkdirSync(join(shots, 'charter'), { recursive: true })
    for (const name of SCREENS) writeFileSync(join(shots, 'charter', name), PNG)
    writeFileSync(join(shots, 'charter', 'rendering.json'), '{"chromium":"local"}')
    const tr = (...args) => spawnSync('python3', [TR, '--root', dir, ...args], { encoding: 'utf8' })
    const ci = (...args) => spawnSync('python3', ['-I', CI, '--screenshots', shots, '--spec', NO_SPEC, ...args],
      { encoding: 'utf8' })
    const status = (...args) => spawnSync('python3', ['-I', SCRIPT, '--root', dir, '--screenshots', shots, ...args],
      { encoding: 'utf8' })
    const json = () => {
      const r = status('--json')
      assert.equal(r.status, 0, r.stderr)
      return Object.fromEntries(JSON.parse(r.stdout).actions.map((a) => [a.id, a]))
    }
    assert.equal(tr('record', 'all', '--kind', 'ai-assisted', '--reviewer', 'Bot (IA)', '--notes', 'auto').status, 0)
    fn({ dir, shots, tr, ci, status, json })
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

const tick = (file) => writeFileSync(file, readFileSync(file, 'utf8').replaceAll('- [ ]', '- [x]'))

function zip(dir) {
  const file = join(dir, 'artifact.zip')
  const entries = { 'charter/login-en-desktop.png': PNG, 'charter/login-fr-mobile.png': PNG, 'charter/rendering.json': Buffer.from('{"chromium":"ci"}') }
  const spec = Object.fromEntries(Object.entries(entries).map(([k, v]) => [k, Buffer.from(v).toString('base64')]))
  const r = spawnSync('python3', ['-I', '-c', [
    'import base64, json, sys, zipfile',
    'with zipfile.ZipFile(sys.argv[1], "w") as z:',
    '    [z.writestr(k, base64.b64decode(v)) for k, v in json.loads(sys.argv[2]).items()]'
  ].join('\n'), file, JSON.stringify(spec)], { encoding: 'utf8' })
  assert.equal(r.status, 0, r.stderr)
  return file
}

// Story #338 : preuve dérivée des conteneurs jetables, fonction pure appelée directement.
function runnerContainers(isolation) {
  const r = spawnSync('python3', ['-I', '-c', [
    'import importlib.util, json, sys',
    's = importlib.util.spec_from_file_location("h", sys.argv[1]); m = importlib.util.module_from_spec(s); s.loader.exec_module(m)',
    'try:',
    '    print(json.dumps(m.runner_containers(json.loads(sys.argv[2]))))',
    'except m.ToolFailed as e:',
    '    print(json.dumps({"error": str(e)}))'
  ].join('\n'), SCRIPT, JSON.stringify(isolation)], { encoding: 'utf8' })
  assert.equal(r.status, 0, r.stderr)
  return JSON.parse(r.stdout)
}

describe('human-reviews.py', () => {
  test('story #338: the disposable containers proof follows the isolation proof and its container checks', () => {
    const checks = ['fiftyRunsIncludingFailuresLeaveNoOrphanInDockerPsA', 'theRunningContainerHasEveryLimit']
    assert.equal(runnerContainers({ state: 'missing', reasons: ['none'], containerChecks: checks }).state, 'missing')
    assert.deepEqual(runnerContainers({ state: 'valid', reasons: [], containerChecks: checks, provenChecks: [...checks, 'x'] }),
      { id: 'runner-containers', state: 'valid', reasons: [], next: null })
    const partial = runnerContainers({ state: 'valid', reasons: [], containerChecks: checks, provenChecks: [checks[1]] })
    assert.equal(partial.state, 'stale')
    assert.deepEqual(partial.reasons, [`container checks not proven: ${checks[0]}`])
    assert.equal(runnerContainers({ state: 'stale', reasons: ['changed'], containerChecks: checks, provenChecks: checks }).state, 'stale')
    assert.match(runnerContainers({ state: 'valid', reasons: [] }).error, /contrôles de conteneur absente/)
    assert.match(runnerContainers({ state: 'weird', containerChecks: checks }).error, /état de preuve inconnu/)
    // les contrôles de conteneur font partie des contrôles EXIGÉS de la preuve d'isolation, et sont des tests réels
    const lists = spawnSync('python3', ['-I', '-c', 'import importlib.util,json,sys;s=importlib.util.spec_from_file_location("r",sys.argv[1]);m=importlib.util.module_from_spec(s);s.loader.exec_module(m);print(json.dumps([m.CONTAINER_CHECKS,m.REQUIRED_CHECKS]))', join(ROOT, 'scripts', 'runner-isolation-report.py')], { encoding: 'utf8' })
    const [container, required] = JSON.parse(lists.stdout)
    assert.deepEqual(container, checks)
    const source = readFileSync(join(ROOT, 'runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java'), 'utf8')
    for (const name of container) {
      assert.ok(required.includes(name), name)
      assert.match(source, new RegExp(`@Test\\s+void ${name}\\(`))
    }
  })

  test('nothing started: three pending actions, each with its first command; --strict fails', () => withRepo(({ status, json }) => {
    const actions = json()
    assert.equal(actions.translations.state, 'not-started')
    assert.equal(actions.translations.pendingUnits, 2)
    assert.match(actions.translations.next, /translation-review\.py sheet --pending --out /)
    assert.equal(actions.glossary.state, 'not-started')
    assert.match(actions.glossary.next, /sheet glossary:definitions/)
    assert.equal(actions['ci-screenshots'].state, 'not-started')
    assert.match(actions['ci-screenshots'].next, /update_screenshots.*ci-screenshots\.py fetch/)
    const text = status()
    assert.equal(text.status, 0)
    assert.match(text.stdout, /3 relecture\(s\) humaine\(s\) restante\(s\) sur 3 \(diffusion publique refusée/)
    assert.equal(status('--strict').status, 1)
  }))

  test('the translations then the glossary are followed up to a recorded human review', () => withRepo(({ dir, tr, json }) => {
    const sheets = join(dir, 'review-sheets', 'translations')
    assert.equal(tr('sheet', '--pending', '--out', sheets).status, 0)
    assert.deepEqual(readdirSync(sheets).sort(), ['course_intro.md', 'glossary_definitions.md', 'roadmap_r.md'])
    let actions = json()
    assert.equal(actions.translations.state, 'in-progress')
    assert.match(actions.translations.next, /cocher les fiches/)
    tick(join(sheets, 'roadmap_r.md'))
    actions = json()
    assert.equal(actions.translations.state, 'in-progress')
    assert.equal(actions.translations.readyUnits, 1)
    assert.match(actions.translations.next, /record --ready --kind human --sheet review-sheets\/translations/)
    tick(join(sheets, 'course_intro.md'))
    assert.equal(json().translations.state, 'ready')
    // record --ready inscrit aussi le glossaire s'il est prêt : on ne le coche qu'après
    const human = ['--kind', 'human', '--reviewer', 'Dr Expert', '--notes', 'ok']
    assert.equal(tr('record', '--ready', ...human, '--sheet', sheets).status, 0)
    actions = json()
    assert.equal(actions.translations.state, 'done')
    assert.equal(actions.translations.next, null)
    assert.equal(actions.glossary.state, 'in-progress')
    tick(join(sheets, 'glossary_definitions.md'))
    actions = json()
    assert.equal(actions.glossary.state, 'ready')
    assert.match(actions.glossary.next, /record glossary:definitions --kind human --sheet review-sheets\/translations\/glossary_definitions\.md/)
    assert.equal(tr('record', 'glossary:definitions', ...human, '--sheet', join(sheets, 'glossary_definitions.md')).status, 0)
    assert.equal(json().glossary.state, 'done')
    // une traduction modifiée redevient à relire, fiche périmée => nouvelle fiche proposée
    writeFileSync(join(dir, RES, 'i18n/fr/roadmap/r.json'), '{"title":"Parcours"}\n')
    tr('record', 'roadmap:r', '--kind', 'ai-assisted', '--reviewer', 'Bot (IA)', '--notes', 'auto')
    actions = json()
    assert.equal(actions.translations.state, 'in-progress')
    assert.match(actions.translations.next, /sheet --pending .*périmées/)
  }))

  test('the CI screenshot set goes from absent to reviewed; only then is everything done', () => withRepo(({ dir, tr, ci, status, json }) => {
    assert.equal(ci('import', '--zip', zip(dir)).status, 0)
    let action = json()['ci-screenshots']
    assert.equal(action.state, 'in-progress')
    assert.equal(action.total, 2)
    const sheet = join(dir, 'e2e', 'review-sheets', 'ci-screenshots.md')
    tick(sheet)
    const ready = spawnSync('python3', ['-I', SCRIPT, '--root', dir, '--screenshots', join(dir, 'e2e', '__screenshots__'),
      '--ci-sheet', sheet, '--json'], { encoding: 'utf8' })
    action = JSON.parse(ready.stdout).actions.find((a) => a.id === 'ci-screenshots')
    assert.equal(action.state, 'ready')
    assert.match(action.next, /ci-screenshots\.py review --sheet .*committer/)
    assert.equal(ci('review', '--sheet', sheet, '--reviewer', 'Dr Expert').status, 0)
    assert.equal(json()['ci-screenshots'].state, 'done')
    // les traductions restent à relire : --strict échoue encore ; tout inscrit => 0
    assert.equal(status('--strict').status, 1)
    const sheets = join(dir, 'review-sheets', 'translations')
    tr('sheet', '--pending', '--out', sheets)
    for (const f of readdirSync(sheets)) tick(join(sheets, f))
    assert.equal(tr('record', '--ready', '--kind', 'human', '--reviewer', 'Dr Expert', '--notes', 'ok', '--sheet', sheets).status, 0)
    const done = status('--strict')
    assert.equal(done.status, 0, done.stdout)
    assert.match(done.stdout, /0 relecture\(s\) humaine\(s\) restante\(s\) sur 3 \(toutes inscrites\)/)
  }))

  test('a failing tool is reported with code 2', () => {
    const r = spawnSync('python3', ['-I', SCRIPT, '--root', '/nonexistent/learnai', '--scripts', '/nonexistent/scripts'], { encoding: 'utf8' })
    assert.equal(r.status, 2)
    assert.match(r.stderr, /échec de l'outillage/)
  })

  test('the real repository lists the three actions without failing', () => {
    const r = spawnSync('python3', ['-I', SCRIPT, '--json'], { encoding: 'utf8' })
    assert.equal(r.status, 0, r.stderr)
    assert.deepEqual(JSON.parse(r.stdout).actions.map((a) => a.id), ['translations', 'glossary', 'ci-screenshots'])
    assert.deepEqual(JSON.parse(r.stdout).ciProofs.map((p) => p.id), ['compose-wait', 'runner-isolation', 'runner-containers'])
  })

  // Story #324 : les preuves CI conservées dans le dépôt (compose up --wait, isolation réelle du moteur) sont rappelées
  // avec leur commande suivante, sans compter dans --strict (réservé aux relectures humaines).
  test('the CI proofs are listed with their next command, a recorded proof shows as valid', () => withRepo(({ dir, status }) => {
    let r = status('--json')
    let body = JSON.parse(r.stdout)
    assert.deepEqual(body.ciProofs.map((p) => [p.id, p.state]), [['compose-wait', 'missing'], ['runner-isolation', 'missing'], ['runner-containers', 'missing']])
    assert.match(body.ciProofs[2].next, /no Docker socket in DevPilot.*ci-evidence\.py fetch --proof runner-isolation/)
    assert.match(body.ciProofs[0].next, /compose-wait-check\.py record/)
    assert.match(body.ciProofs[1].next, /job "python-runner".*runner-isolation-report\.py record/)
    const text = status()
    assert.match(text.stdout, /runner-isolation +missing +preuve CI/)
    const handoff = join(dir, 'h.md')
    assert.equal(status('--prepare', '--handoff', handoff).status, 0)
    assert.match(readFileSync(handoff, 'utf8'), /## Preuves CI conservées dans le dépôt[\s\S]*Isolation réelle du moteur d'exécution Python \(job CI « python-runner »\) : missing/)
    // passage réel simulé : rapport prouvé => registre enregistré => preuve valide
    mkdirSync(join(dir, 'python-runner'), { recursive: true })
    writeFileSync(join(dir, 'python-runner', 'VERSION'), '1.4.0\n')
    const REPORT = join(ROOT, 'scripts', 'runner-isolation-report.py')
    const checks = spawnSync('python3', ['-I', '-c', 'import importlib.util,sys;s=importlib.util.spec_from_file_location("r",sys.argv[1]);m=importlib.util.module_from_spec(s);s.loader.exec_module(m);print(",".join(m.REQUIRED_CHECKS))', REPORT], { encoding: 'utf8' }).stdout.trim().split(',')
    writeFileSync(join(dir, 's.xml'), `<testsuite tests="${checks.length}" failures="0" errors="0" skipped="0">${checks.map((n) => `<testcase name="${n}"/>`).join('')}</testsuite>`)
    writeFileSync(join(dir, 'p.log'), 'Ran 3 tests in 1s\n\nOK\n')
    const py = (...a) => spawnSync('python3', ['-I', REPORT, ...a], { encoding: 'utf8' })
    assert.equal(py('build', '--surefire', join(dir, 's.xml'), '--proxy-log', join(dir, 'p.log'), '--status', 'ok', '--out', join(dir, 'r.json')).status, 0)
    const rec = py('record', join(dir, 'r.json'), '--run-url', 'https://github.com/acme/learn-ai/actions/runs/9', '--root', dir)
    assert.equal(rec.status, 0, rec.stderr)
    body = JSON.parse(status('--json').stdout)
    assert.deepEqual(body.ciProofs[1], { id: 'runner-isolation', state: 'valid', reasons: [], next: null })
    // Story #338 : les conteneurs jetables sont prouvés par la même preuve d'isolation
    assert.deepEqual(body.ciProofs[2], { id: 'runner-containers', state: 'valid', reasons: [], next: null })
    // registre qui ne prouve pas les contrôles de conteneur => conteneurs NON prouvés (stale), commande suivante donnée
    const evidenceFile = join(dir, 'acceptance', 'runner-isolation-evidence.json')
    const evidence = JSON.parse(readFileSync(evidenceFile, 'utf8'))
    evidence.provenChecks = evidence.provenChecks.filter((n) => n !== 'fiftyRunsIncludingFailuresLeaveNoOrphanInDockerPsA')
    writeFileSync(evidenceFile, JSON.stringify(evidence))
    body = JSON.parse(status('--json').stdout)
    assert.equal(body.ciProofs[1].state, 'stale')
    assert.equal(body.ciProofs[2].state, 'stale')
    assert.ok(body.ciProofs[2].reasons.some((x) => /container checks not proven: fiftyRunsIncludingFailuresLeaveNoOrphanInDockerPsA/.test(x)))
    assert.match(body.ciProofs[2].next, /no Docker socket in DevPilot/)
    assert.match(status().stdout, /runner-containers +stale +preuve CI/)
    assert.match(readFileSync(handoff, 'utf8'), /Conteneurs jetables du runner-service \(déduits de la preuve d'isolation\) : missing/)
    // --strict ne regarde que les relectures humaines
    assert.equal(status('--strict').status, 1)
  }))

  // Story #174 : préparer d'un coup le dossier de l'expert, sans jamais perdre une fiche déjà en partie cochée.
  test('--prepare writes every sheet it can and the handoff file, nothing is recorded', () => withRepo(({ dir, shots, status, json }) => {
    const handoff = join(dir, 'handoff.md')
    const r = status('--prepare', '--handoff', handoff)
    assert.equal(r.status, 0, r.stderr)
    const sheets = join(dir, 'review-sheets', 'translations')
    assert.deepEqual(readdirSync(sheets).sort(), ['course_intro.md', 'glossary_definitions.md', 'roadmap_r.md'])
    const text = readFileSync(handoff, 'utf8')
    assert.equal(text.split('\n').filter((l) => l.startsWith('# ')).length, 1)
    assert.match(text, /Restantes : 3 sur 3/)
    assert.match(text, /## Glossaire[\s\S]*record glossary:definitions --kind human --sheet review-sheets\/translations\/glossary_definitions\.md/)
    assert.match(text, /## Jeu de captures[\s\S]*update_screenshots[\s\S]*ci-screenshots\.py fetch/)
    assert.match(text, /record --ready --kind human --sheet review-sheets\/translations/)
    const actions = json()
    assert.equal(actions.translations.state, 'in-progress')
    assert.equal(actions.glossary.state, 'in-progress')
    // aucun registre modifié : toujours ai-assisted
    const register = JSON.parse(readFileSync(join(dir, RES, 'translation-reviews.json'), 'utf8'))
    assert.ok(JSON.stringify(register).includes('ai-assisted'))
    assert.ok(!JSON.stringify(register).includes('"human"'))
  }))

  test('a sheet already being ticked is kept by --prepare and by sheet; --force rewrites it', () => withRepo(({ dir, tr, ci, status, json }) => {
    const sheets = join(dir, 'review-sheets', 'translations')
    assert.equal(tr('sheet', '--pending', '--out', sheets).status, 0)
    const course = join(sheets, 'course_intro.md')
    const lines = readFileSync(course, 'utf8').split('\n')
    const first = lines.findIndex((l) => l.startsWith('- [ ]'))
    lines[first] = lines[first].replace('- [ ]', '- [x]')
    writeFileSync(course, lines.join('\n'))
    const partial = readFileSync(course, 'utf8')
    assert.equal(status('--prepare', '--handoff', join(dir, 'h.md')).status, 0)
    assert.equal(readFileSync(course, 'utf8'), partial)
    const again = tr('sheet', '--pending', '--out', sheets)
    assert.match(again.stdout, /1 sheet\(s\) already being ticked kept .*course:intro/)
    assert.equal(readFileSync(course, 'utf8'), partial)
    assert.equal(json().translations.ticked, 1)
    // version changée : la fiche périmée est réécrite
    writeFileSync(join(dir, RES, 'i18n/fr/courses/intro.md'),
      '# Intro\n\n## Un\n\nUn **réseau de neurones (neural network)** apprend vite.\n')
    tr('sheet', '--pending', '--out', sheets)
    assert.notEqual(readFileSync(course, 'utf8'), partial)
    assert.ok(!readFileSync(course, 'utf8').includes('- [x]'))
    // --force
    writeFileSync(course, readFileSync(course, 'utf8').replace('- [ ]', '- [x]'))
    assert.equal(tr('sheet', 'course:intro', '--force', '--out', sheets).status, 0)
    assert.ok(!readFileSync(course, 'utf8').includes('- [x]'))
    // jeu CI : fiche en cours gardée par --prepare et par sheet, réécrite avec --force
    assert.equal(ci('import', '--zip', zip(dir)).status, 0)
    const ciSheet = join(dir, 'e2e', 'review-sheets', 'ci-screenshots.md')
    writeFileSync(ciSheet, readFileSync(ciSheet, 'utf8').replace('- [ ]', '- [x]'))
    const ticked = readFileSync(ciSheet, 'utf8')
    assert.equal(status('--prepare', '--handoff', join(dir, 'h.md')).status, 0)
    assert.equal(readFileSync(ciSheet, 'utf8'), ticked)
    assert.match(ci('sheet', '--out', ciSheet).stdout, /gardée/)
    assert.equal(readFileSync(ciSheet, 'utf8'), ticked)
    assert.equal(ci('sheet', '--out', ciSheet, '--force').status, 0)
    assert.ok(!readFileSync(ciSheet, 'utf8').includes('- [x]'))
  }))

  test('--prepare without a CI set only writes the translation sheets, and reports a failing tool with code 2', () => withRepo(({ dir, status }) => {
    const r = status('--prepare', '--json', '--handoff', join(dir, 'h.md'))
    assert.equal(r.status, 0, r.stderr)
    assert.equal(JSON.parse(r.stdout).actions.find((a) => a.id === 'ci-screenshots').state, 'not-started')
    assert.ok(!readdirSync(join(dir, 'e2e')).includes('review-sheets'))
    const bad = spawnSync('python3', ['-I', SCRIPT, '--root', dir, '--scripts', '/nonexistent/scripts', '--prepare'], { encoding: 'utf8' })
    assert.equal(bad.status, 2)
    assert.match(bad.stderr, /échec de la préparation/)
  }))

  // Story #252 : inscrire en UNE commande tout ce que l'expert a entièrement coché (traductions, glossaire, jeu CI).
  test('--record refuses an AI reviewer or missing notes before recording anything, and does nothing when nothing is ticked', () => withRepo(({ dir, status }) => {
    const register = () => readFileSync(join(dir, RES, 'translation-reviews.json'), 'utf8')
    const before = register()
    for (const reviewer of ['Claude', 'Expert (IA)', 'AI reviewer', 'GPT']) {
      const r = status('--record', '--reviewer', reviewer, '--notes', 'ok')
      assert.equal(r.status, 2, reviewer)
      assert.match(r.stderr, /mention.*IA|aucune IA/)
    }
    assert.equal(status('--record', '--reviewer', 'Dr Expert').status, 2)
    assert.equal(status('--record', '--prepare', '--reviewer', 'Dr Expert', '--notes', 'ok').status, 2)
    assert.equal(status('--prepare', '--handoff', join(dir, 'h.md')).status, 0)
    assert.match(readFileSync(join(dir, 'h.md'), 'utf8'), /human-reviews\.py --record --reviewer "NOM"/)
    const none = status('--record', '--reviewer', 'Dr Expert', '--notes', 'ok')
    assert.equal(none.status, 1)
    assert.match(none.stderr, /rien à inscrire/)
    assert.equal(register(), before)
  }))

  test('--record records only the fully ticked translation sheets, then the glossary', () => withRepo(({ dir, tr, status, json }) => {
    const sheets = join(dir, 'review-sheets', 'translations')
    assert.equal(tr('sheet', '--pending', '--out', sheets).status, 0)
    tick(join(sheets, 'roadmap_r.md'))
    const human = ['--reviewer', 'Dr Expert', '--notes', 'relu', '--date', '2026-12-16']
    const first = status('--record', ...human)
    assert.equal(first.status, 0, first.stderr)
    assert.match(first.stdout, /inscrit : translations/)
    let actions = json()
    assert.equal(actions.translations.pendingUnits, 1)
    assert.equal(actions.glossary.state, 'in-progress')
    const entries = JSON.parse(readFileSync(join(dir, RES, 'translation-reviews.json'), 'utf8'))
    assert.match(JSON.stringify(entries), /Dr Expert/)
    assert.match(JSON.stringify(entries), /2026-12-16/)
    tick(join(sheets, 'course_intro.md'))
    tick(join(sheets, 'glossary_definitions.md'))
    assert.equal(status('--record', ...human).status, 0)
    actions = json()
    assert.equal(actions.translations.state, 'done')
    assert.equal(actions.glossary.state, 'done')
    assert.equal(actions['ci-screenshots'].state, 'not-started')
  }))

  test('--record records the CI set too; once all three are recorded --strict passes', () => withRepo(({ dir, tr, ci, status }) => {
    assert.equal(ci('import', '--zip', zip(dir)).status, 0)
    const ciSheet = join(dir, 'e2e', 'review-sheets', 'ci-screenshots.md')
    tick(ciSheet)
    const sheets = join(dir, 'review-sheets', 'translations')
    tr('sheet', '--pending', '--out', sheets)
    for (const f of readdirSync(sheets)) tick(join(sheets, f))
    const r = status('--record', '--ci-sheet', ciSheet, '--reviewer', 'Dr Expert', '--notes', 'relu')
    assert.equal(r.status, 0, r.stderr)
    assert.match(r.stdout, /inscrit : translations, ci-screenshots/)
    assert.match(r.stdout, /committer maintenant e2e\/tests\/__screenshots__\/ci\//)
    const review = JSON.parse(readFileSync(join(dir, 'e2e', '__screenshots__', 'ci', 'review.json'), 'utf8'))
    assert.equal(review.reviewer, 'Dr Expert')
    const done = status('--strict', '--ci-sheet', ciSheet)
    assert.equal(done.status, 0, done.stdout)
    assert.match(done.stdout, /0 relecture\(s\) humaine\(s\) restante\(s\) sur 3/)
  }))
})
