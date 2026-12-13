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

describe('human-reviews.py', () => {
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
  })
})
