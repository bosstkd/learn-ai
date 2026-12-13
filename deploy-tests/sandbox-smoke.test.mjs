// Story #156 : contrôles RÉELS du bac à sable (scripts/sandbox-smoke-checks.sh), exécutés ici SANS Docker contre un
// vrai sandbox_server.py local (préfixes d'exécution vides) ; le démarrage Docker (DOCKER_SMOKE=1, job CI
// « images ») lance exactement le même script dans les conteneurs backend et sandbox, sous l'uid 1001.
import { test, describe, before } from 'node:test'
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { existsSync, mkdtempSync, readFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { CHECKS, ROOT, currentUid, landlockAvailable, missingPython, startSandbox } from './lib/sandbox-server.mjs'

function checks(env) {
  return spawnSync('bash', [CHECKS], {
    encoding: 'utf8', timeout: 120000,
    env: { ...process.env, SANDBOX_EXEC: '', BACKEND_EXEC: '', SANDBOX_SMOKE_TIMEOUT: '10', ...env }
  })
}

describe('scripts/sandbox-smoke-checks.sh contre un vrai bac à sable', { skip: missingPython() }, () => {
  let landlock = false
  before(() => { landlock = landlockAvailable() })

  test('serveur vivant sous l\'uid attendu, travail du backend exécuté, file inaccessible à l\'apprenant', async () => {
    const sandbox = await startSandbox(landlock ? 'required' : 'auto')
    try {
      const r = checks({ SANDBOX_QUEUE: sandbox.queue, SANDBOX_EXPECTED_UID: currentUid(),
        SANDBOX_EXPECTED_ISOLATION: landlock ? 'landlock' : 'any' })
      assert.equal(r.status, 0, r.stdout + r.stderr)
      assert.match(r.stdout, new RegExp(`serveur vivant sous l'uid ${currentUid()}`))
      assert.match(r.stdout, /travail déposé par le backend exécuté \(2\/2/)
      assert.match(r.stdout, /la file partagée est inaccessible au code de l'apprenant/)
      if (landlock) assert.match(r.stdout, /isolation landlock-v\d+/)
    } finally {
      await sandbox.stop()
    }
  })

  // Story #161 : attente « kernel » (Landlock ou gVisor) et rapport JSON du passage.
  test('attente kernel et passage consigné dans SANDBOX_SMOKE_REPORT', async () => {
    const sandbox = await startSandbox(landlock ? 'required' : 'auto')
    const report = join(mkdtempSync(join(tmpdir(), 'learnai-sandbox-report-')), 'report.jsonl')
    try {
      const r = checks({ SANDBOX_QUEUE: sandbox.queue, SANDBOX_EXPECTED_UID: currentUid(),
        SANDBOX_EXPECTED_ISOLATION: 'kernel', SANDBOX_SMOKE_REPORT: report, SANDBOX_SMOKE_LABEL: 'kernel sandbox' })
      if (!landlock) {
        assert.notEqual(r.status, 0)
        assert.match(r.stderr, /isolation Landlock ou gVisor absente/)
        assert.equal(existsSync(report), false)
        return
      }
      assert.equal(r.status, 0, r.stdout + r.stderr)
      const pass = JSON.parse(readFileSync(report, 'utf8').trim())
      assert.equal(pass.label, 'kernel sandbox')
      assert.equal(String(pass.uid), currentUid())
      assert.match(pass.isolation, /^landlock-v\d+/)
      assert.equal(pass.escapeBlocked, true)
    } finally {
      await sandbox.stop()
    }
  })

  test('échec si le serveur ne tourne pas sous l\'uid attendu (ex. nobody au lieu de 1001)', async () => {
    const sandbox = await startSandbox()
    try {
      const r = checks({ SANDBOX_QUEUE: sandbox.queue, SANDBOX_EXPECTED_UID: '65534', SANDBOX_EXPECTED_ISOLATION: 'any' })
      assert.notEqual(r.status, 0)
      assert.match(r.stderr, new RegExp(`le serveur tourne sous l'uid ${currentUid()} \\(attendu 65534\\)`))
    } finally {
      await sandbox.stop()
    }
  })

  test('échec si Landlock est exigé mais que le serveur tourne sans (CODE_SANDBOX_ISOLATION=off)', async () => {
    const sandbox = await startSandbox('off')
    try {
      const r = checks({ SANDBOX_QUEUE: sandbox.queue, SANDBOX_EXPECTED_UID: currentUid() })
      assert.notEqual(r.status, 0)
      assert.match(r.stderr, /isolation Landlock absente : off/)
    } finally {
      await sandbox.stop()
    }
  })

  test('échec explicite sans bac à sable (aucun battement)', () => {
    const r = checks({ SANDBOX_QUEUE: join(ROOT, 'no-such-queue'), SANDBOX_SMOKE_TIMEOUT: '1' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /aucun battement/)
  })

  test('le démarrage Docker réel lance ces contrôles pour les deux piles, Landlock exigé en recette', () => {
    const smoke = readFileSync(join(ROOT, 'scripts/docker-smoke-test.sh'), 'utf8')
    assert.match(smoke, /scripts\/sandbox-smoke-checks\.sh/)
    assert.match(smoke, /exec -T sandbox/)
    assert.match(smoke, /exec -T backend/)
    assert.match(smoke, /sandbox_checks "\$PROJECT" docker-compose\.yml "recette sandbox" "\$\{SMOKE_SANDBOX_ISOLATION:-\$RECETTE_ISOLATION\}"/)
    assert.match(smoke, /sandbox_checks "\$PROJECT-devpilot" docker-compose\.devpilot\.yml/)
    assert.match(smoke, /RECETTE_ISOLATION=landlock\n\[ "\$\{SANDBOX_RUNTIME:-runc\}" = "runsc" \] && RECETTE_ISOLATION=kernel/)
  })
})
