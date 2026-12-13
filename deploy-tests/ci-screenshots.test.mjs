// Story #126 : import contrôlé du jeu de captures de référence de la CI (scripts/ci-screenshots.py), testé sans
// réseau : archives zip construites ici, API GitHub simulée par un serveur HTTP local.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, readdirSync, rmSync, existsSync } from 'node:fs'
import { spawn, spawnSync } from 'node:child_process'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts', 'ci-screenshots.py')
const PNG = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3])
const SCREENS = ['login-en-desktop.png', 'login-fr-mobile.png']
/** Scénario charter factice : vide = aucune contrainte sur le jeu local (les SCREENS ci-dessus suffisent). */
const NO_SPEC = '/nonexistent/charter.spec.mjs'

/** Dossier __screenshots__ factice : jeu local charter/ (2 captures + empreinte). */
function box() {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-ci-shots-'))
  const shots = join(dir, '__screenshots__')
  mkdirSync(join(shots, 'charter'), { recursive: true })
  for (const name of SCREENS) writeFileSync(join(shots, 'charter', name), PNG)
  writeFileSync(join(shots, 'charter', 'rendering.json'), '{"chromium":"local"}')
  return { dir, shots, done: () => rmSync(dir, { recursive: true, force: true }) }
}

/** Archive zip {chemin: contenu} écrite par Python (zipfile), comme l'artefact GitHub. */
function zip(dir, entries, name = 'artifact.zip') {
  const file = join(dir, name)
  const spec = Object.fromEntries(Object.entries(entries).map(([k, v]) => [k, Buffer.from(v).toString('base64')]))
  const r = spawnSync('python3', ['-I', '-c', [
    'import base64, json, sys, zipfile',
    'spec = json.loads(sys.argv[2])',
    'with zipfile.ZipFile(sys.argv[1], "w") as z:',
    '    [z.writestr(k, base64.b64decode(v)) for k, v in spec.items()]'
  ].join('\n'), file, JSON.stringify(spec)], { encoding: 'utf8' })
  assert.equal(r.status, 0, r.stderr)
  return file
}

const valid = () => ({
  'charter/login-en-desktop.png': PNG, 'charter/login-fr-mobile.png': PNG, 'charter/rendering.json': '{"chromium":"ci"}'
})

const run = (shots, args, env = {}, spec = NO_SPEC) => spawnSync('python3', ['-I', SCRIPT, '--screenshots', shots, '--spec', spec, ...args], {
  encoding: 'utf8', env: { PATH: process.env.PATH, ...env }
})

function runAsync(shots, args, env) {
  return new Promise((resolve) => {
    const child = spawn('python3', ['-I', SCRIPT, '--screenshots', shots, '--spec', NO_SPEC, ...args], { env: { PATH: process.env.PATH, ...env } })
    let stdout = ''
    let stderr = ''
    child.stdout.on('data', (d) => { stdout += d })
    child.stderr.on('data', (d) => { stderr += d })
    child.on('close', (status) => resolve({ status, stdout, stderr }))
  })
}

describe('ci-screenshots.py', () => {
  test('check warns while the CI set is missing, and fails only with --strict', () => {
    const b = box()
    try {
      const warn = run(b.shots, ['check'])
      assert.equal(warn.status, 0)
      assert.match(warn.stdout, /ATTENTION .*0\/2 ; manquantes : login \(2\) ; rendering\.json absent/)
      assert.match(warn.stdout, /e2e-screenshot-references-ci/)
      assert.equal(run(b.shots, ['check', '--strict']).status, 1)
    } finally { b.done() }
  })

  test('imports a reviewed artifact into ci/charter and then reports the set complete', () => {
    const b = box()
    try {
      const r = run(b.shots, ['import', '--zip', zip(b.dir, valid())])
      assert.equal(r.status, 0, r.stderr)
      assert.match(r.stdout, /2 capture\(s\) importée\(s\)/)
      assert.match(r.stdout, /À RELIRE/)
      assert.deepEqual(readdirSync(join(b.shots, 'ci', 'charter')).sort(), [...SCREENS, 'rendering.json'].sort())
      assert.equal(readFileSync(join(b.shots, 'ci', 'charter', 'rendering.json'), 'utf8'), '{"chromium":"ci"}')
      // Story #144 : complet mais pas encore relu par un humain => avertissement, échec en --strict.
      assert.match(r.stdout, /À RELIRE \(2 capture\(s\) sans relecture à jour : login \(2\)\)/)
      const unreviewed = run(b.shots, ['check', '--strict'])
      assert.equal(unreviewed.status, 1)
      assert.match(unreviewed.stdout, /jeu CI complet \(2 captures\) mais 2 capture\(s\) sans relecture humaine/)
    } finally { b.done() }
  })

  test('refuses unsafe or incomplete artifacts without touching the current set', () => {
    const b = box()
    try {
      assert.equal(run(b.shots, ['import', '--zip', zip(b.dir, valid(), 'good.zip')]).status, 0)
      const cases = {
        traversal: [{ ...valid(), '../evil.png': PNG }, /entrée inattendue/],
        nested: [{ ...valid(), 'charter/sub/x.png': PNG }, /entrée inattendue/],
        notPng: [{ ...valid(), 'charter/login-en-desktop.png': 'GIF89a' }, /pas une image PNG/],
        noRendering: [{ 'charter/login-en-desktop.png': PNG, 'charter/login-fr-mobile.png': PNG }, /rendering\.json absent/],
        missing: [{ 'charter/login-en-desktop.png': PNG, 'charter/rendering.json': '{"a":1}' }, /manquantes \['login-fr-mobile\.png'\]/],
        extra: [{ ...valid(), 'charter/other-en-desktop.png': PNG }, /en trop \['other-en-desktop\.png'\]/],
        script: [{ ...valid(), 'charter/run.sh': 'echo' }, /fichier inattendu/],
        otherTopLevel: [{ ...valid(), 'other.json': '{}' }, /entrée inattendue/]
      }
      for (const [name, [entries, message]] of Object.entries(cases)) {
        const r = run(b.shots, ['import', '--zip', zip(b.dir, entries, `${name}.zip`)])
        assert.equal(r.status, 2, name)
        assert.match(r.stderr, message, name)
      }
      writeFileSync(join(b.dir, 'not.zip'), 'plain text')
      assert.match(run(b.shots, ['import', '--zip', join(b.dir, 'not.zip')]).stderr, /pas une archive zip/)
      // Le jeu importé précédemment est intact.
      assert.equal(readFileSync(join(b.shots, 'ci', 'charter', 'rendering.json'), 'utf8'), '{"chromium":"ci"}')
      assert.equal(existsSync(join(b.dir, 'evil.png')), false)
    } finally { b.done() }
  })

  test('fetches the latest artifact through the GitHub API with the token from the environment', async () => {
    const b = box()
    const archive = readFileSync(zip(b.dir, valid()))
    const requests = []
    const server = createServer((req, res) => {
      requests.push({ url: req.url, auth: req.headers.authorization })
      if (req.url.startsWith('/repos/owner/repo/actions/artifacts')) {
        res.setHeader('Content-Type', 'application/json')
        res.end(JSON.stringify({ artifacts: [
          { id: 1, name: 'e2e-screenshot-references-ci', expired: false, created_at: '2026-12-01T00:00:00Z', archive_download_url: `http://127.0.0.1:${server.address().port}/download/1`, workflow_run: { id: 10 } },
          { id: 2, name: 'e2e-screenshot-references-ci', expired: false, created_at: '2026-12-05T00:00:00Z', archive_download_url: `http://127.0.0.1:${server.address().port}/download/2`, workflow_run: { id: 20 } },
          { id: 3, name: 'e2e-screenshot-references-ci', expired: true, created_at: '2026-12-07T00:00:00Z', archive_download_url: 'http://127.0.0.1:1/expired' }
        ] }))
      } else if (req.url === '/download/2') {
        // Comme GitHub : redirection vers le stockage (autre hôte) où le jeton ne doit pas partir.
        res.statusCode = 302
        res.setHeader('Location', `http://localhost:${server.address().port}/blob/2`)
        res.end()
      } else if (req.url === '/blob/2') {
        res.end(archive)
      } else {
        res.statusCode = 404
        res.end()
      }
    })
    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve))
    try {
      const env = { GITHUB_API_URL: `http://127.0.0.1:${server.address().port}`, GITHUB_REPOSITORY: 'owner/repo' }
      const noToken = await runAsync(b.shots, ['fetch'], env)
      assert.equal(noToken.status, 2)
      assert.match(noToken.stderr, /GITHUB_TOKEN absent/)
      assert.equal(requests.length, 0)

      const r = await runAsync(b.shots, ['fetch'], { ...env, GITHUB_TOKEN: 'test-token' })
      assert.equal(r.status, 0, r.stderr)
      assert.match(r.stdout, /artefact 2 du passage 20/)
      assert.deepEqual(requests.map((q) => q.url), ['/repos/owner/repo/actions/artifacts?name=e2e-screenshot-references-ci&per_page=20', '/download/2', '/blob/2'])
      assert.deepEqual(requests.map((q) => q.auth), ['Bearer test-token', 'Bearer test-token', undefined])
      assert.deepEqual(readdirSync(join(b.shots, 'ci', 'charter')).sort(), [...SCREENS, 'rendering.json'].sort())
    } finally {
      server.close()
      b.done()
    }
  })

  // Story #144 : relecture HUMAINE du jeu CI tracée (fiche cochée -> ci/review.json), invalidée par un réimport.
  test('records a human review from a fully ticked sheet of the current set, then reports the set reviewed', () => {
    const b = box()
    try {
      assert.equal(run(b.shots, ['sheet', '--out', join(b.dir, 'early.md')]).status, 2, 'no sheet without a CI set')
      assert.equal(run(b.shots, ['import', '--zip', zip(b.dir, valid())]).status, 0)
      const sheetFile = join(b.dir, 'sheet.md')
      const s = run(b.shots, ['sheet', '--out', sheetFile])
      assert.equal(s.status, 0, s.stderr)
      const sheet = readFileSync(sheetFile, 'utf8')
      assert.match(sheet, /^## login$/m)
      assert.equal((sheet.match(/^- \[ \] \{capture:login-[a-z-]+\.png:[0-9a-f]{64}\}/gm) || []).length, 2)
      const review = (file, args = []) => run(b.shots, ['review', '--sheet', file, '--reviewer', 'Jeanne Martin', '--date', '2026-12-09', ...args])

      const partial = join(b.dir, 'partial.md')
      writeFileSync(partial, sheet.replace('- [ ]', '- [x]'))
      assert.match(review(partial).stderr, /non cochée\(s\) : login-fr-mobile\.png/)
      const ticked = sheet.replaceAll('- [ ]', '- [x]')
      const removed = join(b.dir, 'removed.md')
      writeFileSync(removed, ticked.split('\n').filter((l) => !l.includes('login-fr-mobile')).join('\n'))
      assert.match(review(removed).stderr, /retirée\(s\) de la fiche : login-fr-mobile\.png/)
      const full = join(b.dir, 'full.md')
      writeFileSync(full, ticked)
      const ai = run(b.shots, ['review', '--sheet', full, '--reviewer', 'Claude (AI-assisted)'])
      assert.equal(ai.status, 2)
      assert.match(ai.stderr, /HUMAINE/)
      assert.equal(existsSync(join(b.shots, 'ci', 'review.json')), false)

      const ok = review(full, ['--notes', 'compared with charter/'])
      assert.equal(ok.status, 0, ok.stderr)
      const register = JSON.parse(readFileSync(join(b.shots, 'ci', 'review.json'), 'utf8'))
      assert.equal(register.format, 'learnai-ci-screenshots-review/1')
      assert.equal(register.reviewer, 'Jeanne Martin')
      assert.deepEqual(Object.keys(register.captures).sort(), [...SCREENS].sort())
      const done = run(b.shots, ['check', '--strict'])
      assert.equal(done.status, 0, done.stdout)
      assert.match(done.stdout, /jeu CI complet \(2 captures \+ rendering\.json\), relu par Jeanne Martin le 2026-12-09/)

      // Artefact suivant (contient le registre committé, ignoré) : une capture changée redevient « à relire ».
      const changed = { ...valid(), 'charter/login-fr-mobile.png': Buffer.concat([PNG, Buffer.from([9])]), 'review.json': '{"forged":true}' }
      const again = run(b.shots, ['import', '--zip', zip(b.dir, changed, 'next.zip')])
      assert.equal(again.status, 0, again.stderr)
      assert.match(again.stdout, /À RELIRE \(1 capture\(s\) sans relecture à jour : login \(1\)\)/)
      assert.equal(JSON.parse(readFileSync(join(b.shots, 'ci', 'review.json'), 'utf8')).reviewer, 'Jeanne Martin')
      const stale = run(b.shots, ['check', '--strict'])
      assert.equal(stale.status, 1)
      assert.match(stale.stdout, /1 capture\(s\) sans relecture humaine à jour : login \(1\)/)
      assert.match(review(full).stderr, /pas celle du jeu CI actuel.*login-fr-mobile\.png/)
    } finally { b.done() }
  })

  // Story #144 : le jeu local (liste de référence du jeu CI) suit exactement les écrans de charter.spec.mjs.
  test('names the screens of charter.spec.mjs missing from (or orphaned in) the local set', () => {
    const b = box()
    try {
      const spec = join(b.dir, 'charter.spec.mjs')
      writeFileSync(spec, "await checkScreen(page, testInfo, 'login', lang)\nawait checkScreen(page, testInfo, 'glossary', lang)\n")
      for (const name of ['login-en-mobile.png', 'login-fr-desktop.png']) writeFileSync(join(b.shots, 'charter', name), PNG)
      const gap = run(b.shots, ['check'], {}, spec)
      assert.equal(gap.status, 1)
      assert.match(gap.stdout, /jeu local charter\/ différent des écrans de charter\.spec\.mjs ; absentes : glossary \(4\)/)
      for (const lang of ['en', 'fr']) for (const project of ['desktop', 'mobile']) writeFileSync(join(b.shots, 'charter', `glossary-${lang}-${project}.png`), PNG)
      writeFileSync(join(b.shots, 'charter', 'old-en-desktop.png'), PNG)
      assert.match(run(b.shots, ['check'], {}, spec).stdout, /en trop : old \(1\)/)
      rmSync(join(b.shots, 'charter', 'old-en-desktop.png'))
      const ok = run(b.shots, ['check'], {}, spec)
      assert.equal(ok.status, 0)
      assert.match(ok.stdout, /0\/8 ; manquantes : glossary \(4\), login \(4\)/)
    } finally { b.done() }
  })

  test('the shipped local set covers every screen of charter.spec.mjs, review-quiz and glossary included', () => {
    const r = spawnSync('python3', ['-I', SCRIPT, 'check'], { encoding: 'utf8' })
    assert.equal(r.status, 0, r.stdout + r.stderr)
    assert.doesNotMatch(r.stdout, /jeu local charter\/ différent/)
    if (!existsSync(join(ROOT, 'e2e', 'tests', '__screenshots__', 'ci', 'charter'))) {
      assert.match(r.stdout, /glossary \(4\)/)
      assert.match(r.stdout, /review-quiz \(4\)/)
    }
  })
  // Story #162 : l'import écrit la fiche du jeu importé ; « progress » suit son remplissage jusqu'à « ready ».
  test('import writes the review sheet and progress follows its ticking up to ready', () => {
    const b = box()
    try {
      const progress = () => JSON.parse(run(b.shots, ['progress', '--json']).stdout)
      assert.equal(progress().state, 'no-set')
      const imported = run(b.shots, ['import', '--zip', zip(b.dir, valid())])
      assert.equal(imported.status, 0, imported.stderr)
      const sheetFile = join(b.dir, 'review-sheets', 'ci-screenshots.md')
      assert.match(imported.stdout, /fiche de 2 capture\(s\) écrite/)
      const sheet = readFileSync(sheetFile, 'utf8')
      assert.deepEqual(progress(), { state: 'in-progress', ticked: 0, total: 2, screens: { login: [0, 2] }, stale: [] })
      writeFileSync(sheetFile, sheet.replace('- [ ]', '- [x]'))
      assert.equal(progress().ticked, 1)
      writeFileSync(sheetFile, sheet.replaceAll('- [ ]', '- [x]'))
      const done = run(b.shots, ['progress'])
      assert.match(done.stdout, /relecture ready \(2\/2/)
      assert.match(done.stdout, /review --sheet/)
      // Story #164 : relecture inscrite pour tout le jeu => « reviewed » (plus rien à faire, sauf committer)
      assert.equal(run(b.shots, ['review', '--sheet', sheetFile, '--reviewer', 'Dr Expert']).status, 0)
      assert.deepEqual(progress(), { state: 'reviewed', ticked: 2, total: 2, screens: {}, stale: [] })
      // un réimport changé rend la fiche périmée
      const changed = { ...valid(), 'charter/login-fr-mobile.png': Buffer.concat([PNG, Buffer.from([7])]) }
      const other = join(b.dir, 'other.md')
      assert.equal(run(b.shots, ['import', '--zip', zip(b.dir, changed, 'n.zip'), '--sheet-out', other]).status, 0)
      assert.ok(existsSync(other))
      const stale = progress()
      assert.equal(stale.state, 'stale')
      assert.deepEqual(stale.stale, ['login-fr-mobile.png'])
    } finally { b.done() }
  })
})
