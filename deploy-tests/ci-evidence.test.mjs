// Story #326 : adoption des preuves CI (scripts/ci-evidence.py) à partir des artefacts des jobs « python-runner » et
// « images », testée sans réseau : faux dépôt, rapports produits par les vrais outils, API GitHub simulée.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync, existsSync } from 'node:fs'
import { spawn, spawnSync } from 'node:child_process'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts', 'ci-evidence.py')
const ISOLATION = join(ROOT, 'scripts', 'runner-isolation-report.py')
const COMPOSE = join(ROOT, 'scripts', 'compose-wait-check.py')
const RUN = 'https://github.com/acme/learn-ai/actions/runs/777'
const REQUIRED = ['fiftyRunsIncludingFailuresLeaveNoOrphanInDockerPsA', 'theRunningContainerHasEveryLimit',
  'aNetworkCallFails', 'aForkBombIsStopped', 'anInfiniteLoopIsKilledAfterTenSecondsWithTimeout',
  'allocatingOneGigabyteGivesMemoryLimit', 'storyTwoFiftyOneAValidationSignsItsResultWithTheTokenReadOnStdin',
  'storyTwoFiftyFourADetailedValidationCarriesMessagesAndOutput', 'storyTwoSixtyThreeTheSupervisorStopsALearnerThatBlocksTheAlarm',
  'storyThreeHundredTwoTheTestsRunOutsideTheLearnerInterpreter', 'storyThreeHundredTwentyFiveTestObjectsAndNumpyCrossTheProtocol',
    'storyThreeHundredTwentySevenPandasAndSklearnLoadOnceAndFramesCrossByValue',
    'storyThreeHundredFiftyOneZonedDatesAndNullableColumnsCrossByValue']

const py = (script, args, env = {}) => spawnSync('python3', ['-I', script, ...args], { encoding: 'utf8', env: { PATH: process.env.PATH, ...env } })

/** Faux dépôt : sources surveillées des deux preuves. */
function repo() {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-ci-evidence-'))
  for (const d of ['python-runner', 'docker-proxy', 'runner-service/src/main/java', 'runner-service/src/test/java/com/learnai/runner', 'scripts', 'work']) {
    mkdirSync(join(dir, d), { recursive: true })
  }
  writeFileSync(join(dir, 'python-runner/VERSION'), '1.5.0\n')
  writeFileSync(join(dir, 'docker-proxy/proxy.py'), '# proxy\n')
  writeFileSync(join(dir, 'runner-service/src/main/java/A.java'), 'class A {}\n')
  writeFileSync(join(dir, 'runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java'), 'class T {}\n')
  writeFileSync(join(dir, 'scripts/python-runner-isolation-tests.sh'), '#!/bin/bash\n')
  for (const name of ['docker-compose.yml', 'docker-compose.devpilot.yml']) writeFileSync(join(dir, name), `${name}\n`)
  return { dir, done: () => rmSync(dir, { recursive: true, force: true }) }
}

/** Ce que produit le job « python-runner » : rapport + registre (record de la CI). */
function isolationArtifact(dir, { status = 'ok', runUrl = RUN } = {}) {
  const w = join(dir, 'work')
  writeFileSync(join(w, 's.xml'), `<testsuite tests="${REQUIRED.length}" failures="0" errors="0" skipped="0">`
    + REQUIRED.map((n) => `<testcase name="${n}"/>`).join('') + '</testsuite>')
  writeFileSync(join(w, 'p.log'), 'Ran 12 tests in 1.0s\n\nOK\n')
  assert.equal(py(ISOLATION, ['build', '--surefire', join(w, 's.xml'), '--proxy-log', join(w, 'p.log'), '--status', status,
    '--out', join(w, 'runner-isolation-report.json')]).status, 0)
  const files = { 'runner-isolation-report.json': readFileSync(join(w, 'runner-isolation-report.json'), 'utf8') }
  if (status === 'ok') {
    const r = py(ISOLATION, ['record', join(w, 'runner-isolation-report.json'), '--run-url', runUrl, '--root', dir, '--evidence', join(w, 'ev.json')])
    assert.equal(r.status, 0, r.stderr)
    files['runner-isolation-evidence.json'] = readFileSync(join(w, 'ev.json'), 'utf8')
  } else {
    files['runner-isolation-evidence.json'] = '{}'
  }
  return files
}

/** Ce que produit le job « images » : rapport des trois piles relevé sur un vrai moteur + registre. */
function composeArtifact(dir) {
  const w = join(dir, 'work')
  writeFileSync(join(w, 'engine.json'), JSON.stringify({ Version: '27.3.1', ApiVersion: '1.47', Os: 'linux', Arch: 'amd64' }))
  writeFileSync(join(w, 'services.txt'), 'python-runner-image\n')
  writeFileSync(join(w, 'ps.json'), JSON.stringify([{ ID: 'd'.repeat(64), Service: 'python-runner-image', State: 'running', Health: 'healthy' }]))
  for (const label of ['recette', 'recette-restart', 'devpilot']) {
    const r = py(COMPOSE, ['assess', '--project', 'p', '--file', 'f', '--label', label, '--report', join(w, 'compose-wait-report.jsonl'),
      '--services-file', join(w, 'services.txt'), '--ps-file', join(w, 'ps.json'), '--engine-file', join(w, 'engine.json'), '--compose-version', '2.29.1'])
    assert.equal(r.status, 0, r.stderr)
  }
  const r = py(COMPOSE, ['record', join(w, 'compose-wait-report.jsonl'), '--run-url', RUN, '--root', dir, '--evidence', join(w, 'cw.json')])
  assert.equal(r.status, 0, r.stderr)
  return { 'compose-wait-report.jsonl': readFileSync(join(w, 'compose-wait-report.jsonl'), 'utf8'),
    'compose-wait-evidence.json': readFileSync(join(w, 'cw.json'), 'utf8') }
}

function zip(file, entries) {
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

const evidenceState = (script, dir) => JSON.parse(py(script, ['evidence', '--root', dir, '--json']).stdout).state

describe('story #326 : import d\'une archive téléchargée', () => {
  test('preuve d\'isolation : registre de la CI adopté tel quel puis valide (state missing -> valid)', () => {
    const { dir, done } = repo()
    try {
      assert.equal(evidenceState(ISOLATION, dir), 'missing')
      const files = isolationArtifact(dir)
      // l'artefact du job contient aussi les rapports surefire : ignorés
      const archive = zip(join(dir, 'work', 'a.zip'), { ...files, 'runner-service/target/surefire-reports/TEST-x.xml': '<x/>' })
      const r = py(SCRIPT, ['import', '--proof', 'runner-isolation', '--zip', archive, '--run-url', RUN, '--root', dir])
      assert.equal(r.status, 0, r.stderr)
      assert.match(r.stdout, /acceptance\/runner-isolation-evidence\.json/)
      assert.equal(readFileSync(join(dir, 'acceptance/runner-isolation-evidence.json'), 'utf8'), files['runner-isolation-evidence.json'])
      assert.equal(evidenceState(ISOLATION, dir), 'valid')
    } finally { done() }
  })

  test('preuve compose up --wait adoptée', () => {
    const { dir, done } = repo()
    try {
      const archive = zip(join(dir, 'work', 'c.zip'), composeArtifact(dir))
      const r = py(SCRIPT, ['import', '--proof', 'compose-wait', '--zip', archive, '--run-url', RUN, '--root', dir])
      assert.equal(r.status, 0, r.stderr)
      assert.equal(evidenceState(COMPOSE, dir), 'valid')
    } finally { done() }
  })

  test('refus sans rien écrire : rapport en échec, autre passage, sources différentes, contenu inattendu, URL', () => {
    const { dir, done } = repo()
    const target = join(dir, 'acceptance/runner-isolation-evidence.json')
    const imp = (files, url = RUN) => py(SCRIPT, ['import', '--proof', 'runner-isolation', '--zip', zip(join(dir, 'work', 'x.zip'), files), '--run-url', url, '--root', dir])
    try {
      const failed = imp(isolationArtifact(dir, { status: 'failed' }))
      assert.equal(failed.status, 1)
      assert.match(failed.stderr, /ne prouve rien/)
      const other = imp(isolationArtifact(dir, { runUrl: 'https://github.com/acme/learn-ai/actions/runs/1' }))
      assert.equal(other.status, 1)
      assert.match(other.stderr, /autre passage/)
      const files = isolationArtifact(dir)
      writeFileSync(join(dir, 'python-runner/VERSION'), '1.6.0\n')
      const changed = imp(files)
      assert.equal(changed.status, 1)
      assert.match(changed.stderr, /autre version des sources \(python-runner\/VERSION\).*python-runner/)
      writeFileSync(join(dir, 'python-runner/VERSION'), '1.5.0\n')
      // rapport rangé ailleurs que là où le job le dépose : non lu
      const nested = imp({ 'runner-service/runner-isolation-report.json': files['runner-isolation-report.json'],
        'runner-isolation-evidence.json': files['runner-isolation-evidence.json'] })
      assert.equal(nested.status, 1)
      assert.match(nested.stderr, /runner-isolation-report\.json absent/)
      const partial = imp({ 'runner-isolation-report.json': files['runner-isolation-report.json'] })
      assert.match(partial.stderr, /runner-isolation-evidence\.json absent/)
      assert.equal(imp(files, 'http://example.com/x').status, 2)
      assert.equal(existsSync(target), false)
    } finally { done() }
  })
})

function runAsync(args, env) {
  return new Promise((resolve) => {
    const child = spawn('python3', ['-I', SCRIPT, ...args], { env: { PATH: process.env.PATH, ...env } })
    let stdout = ''
    let stderr = ''
    child.stdout.on('data', (d) => { stdout += d })
    child.stderr.on('data', (d) => { stderr += d })
    child.on('close', (status) => resolve({ status, stdout, stderr }))
  })
}

describe('story #326 : fetch par l\'API GitHub', () => {
  test('les deux preuves du dernier passage sont téléchargées et inscrites ; jeton jamais affiché', async () => {
    const { dir, done } = repo()
    const archives = {
      iso: readFileSync(zip(join(dir, 'work', 'iso.zip'), isolationArtifact(dir))),
      bad: readFileSync(zip(join(dir, 'work', 'bad.zip'), { 'compose-wait-report.jsonl': '{}\n', 'compose-wait-evidence.json': '{}' })),
      cw: readFileSync(zip(join(dir, 'work', 'cw.zip'), { ...composeArtifact(dir), 'smoke-report.txt': 'ok\n', 'sandbox-smoke-report.jsonl': '{}\n' }))
    }
    const seen = []
    const server = createServer((req, res) => {
      seen.push({ url: req.url, auth: req.headers.authorization })
      const base = `http://127.0.0.1:${server.address().port}`
      const art = (id, name, run, created) => ({ id, name, expired: false, created_at: created,
        workflow_run: { id: run, head_sha: 'abcdef1234567890' }, archive_download_url: `${base}/download/${id}` })
      const perRun = req.url.match(/^\/repos\/acme\/learn-ai\/actions\/runs\/(\d+)\/artifacts/)
      if (perRun || req.url.startsWith('/repos/acme/learn-ai/actions/artifacts')) {
        const all = [art(1, 'runner-isolation-report', 700, '2026-12-01'), art(2, 'runner-isolation-report', 777, '2026-12-10'),
          art(3, 'smoke-report-0', 777, '2026-12-10'), art(4, 'smoke-report-1', 777, '2026-12-10'), art(5, 'e2e-results', 777, '2026-12-11')]
        const name = new URL(req.url, base).searchParams.get('name')
        const listed = all.filter((a) => (!name || a.name === name) && (!perRun || a.workflow_run.id === Number(perRun[1])))
        res.end(JSON.stringify({ artifacts: listed }))
      } else if (req.url === '/download/2') res.end(archives.iso)
      else if (req.url === '/download/3') res.end(archives.bad)
      else if (req.url === '/download/4') res.end(archives.cw)
      else { res.statusCode = 404; res.end() }
    })
    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve))
    try {
      const env = { GITHUB_API_URL: `http://127.0.0.1:${server.address().port}`, GITHUB_REPOSITORY: 'acme/learn-ai', GITHUB_SERVER_URL: 'https://github.com' }
      const noToken = await runAsync(['fetch', '--root', dir], env)
      assert.equal(noToken.status, 2)
      assert.match(noToken.stderr, /GITHUB_TOKEN absent/)
      const r = await runAsync(['fetch', '--root', dir], { ...env, GITHUB_TOKEN: 'secret-token-326' })
      assert.equal(r.status, 0, r.stderr + r.stdout)
      assert.doesNotMatch(r.stdout + r.stderr, /secret-token-326/)
      assert.match(r.stdout, /runner-isolation : artefact runner-isolation-report du passage 777/)
      assert.match(r.stdout, /compose-wait : artefact smoke-report-0 .*\n.*smoke-report-1/)
      assert.ok(seen.every((s) => s.auth === 'Bearer secret-token-326'))
      assert.equal(evidenceState(ISOLATION, dir), 'valid')
      assert.equal(evidenceState(COMPOSE, dir), 'valid')
      assert.match(readFileSync(join(dir, 'acceptance/runner-isolation-evidence.json'), 'utf8'), /actions\/runs\/777/)
      const none = await runAsync(['fetch', '--root', dir, '--run-id', '999', '--proof', 'compose-wait'], { ...env, GITHUB_TOKEN: 't' })
      assert.equal(none.status, 1)
      assert.match(none.stderr, /aucun artefact smoke-report-\* disponible pour le passage 999.*images/)
    } finally {
      server.close()
      done()
    }
  })
})

describe('story #326 : la commande est citée là où l\'on cherche la prochaine étape', () => {
  test('evidence --json des deux outils, dossier des relectures et documentation', () => {
    const { dir, done } = repo()
    try {
      assert.match(JSON.parse(py(ISOLATION, ['evidence', '--root', dir, '--json']).stdout).next, /ci-evidence\.py fetch --proof runner-isolation/)
      assert.match(JSON.parse(py(COMPOSE, ['evidence', '--root', dir, '--json']).stdout).next, /ci-evidence\.py fetch --proof compose-wait/)
    } finally { done() }
    assert.match(readFileSync(join(ROOT, 'docs/06-recette-de-livraison.md'), 'utf8'), /ci-evidence\.py fetch/)
  })
})
