// Story #265 : scripts/compose-wait-check.py relit l'état RÉEL des conteneurs après « docker compose up --wait » (job CI
// « images », scripts/docker-smoke-test.sh) et le consigne ; ici sans Docker, avec des sorties enregistrées de
// `docker compose ps --format json` aux deux formats de Compose (tableau JSON avant 2.21, une ligne par conteneur après).
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, writeFileSync, readFileSync, rmSync, existsSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadCompose } from './lib/compose.mjs'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts/compose-wait-check.py')

function servicesOf(file) {
  const { services } = loadCompose(join(ROOT, file)).config
  return Object.entries(services).filter(([, s]) => !s.profiles).map(([name]) => name)
}

function healthyRows(services) {
  return services.map((name) => ({ Service: name, State: 'running', Health: name === 'python-runner-image' || name === 'backend' ? 'healthy' : '', ExitCode: 0 }))
}

function withDir(fn) {
  const dir = mkdtempSync(join(tmpdir(), 'compose-wait-'))
  try { return fn(dir) } finally { rmSync(dir, { recursive: true, force: true }) }
}

function assess(dir, services, psText, label = 'recette', extra = []) {
  writeFileSync(join(dir, 'services.txt'), services.join('\n') + '\n')
  writeFileSync(join(dir, 'ps.json'), psText)
  return spawnSync('python3', [SCRIPT, 'assess', '--project', 'p', '--file', 'docker-compose.yml', '--label', label,
    '--report', join(dir, 'report.jsonl'), '--services-file', join(dir, 'services.txt'), '--ps-file', join(dir, 'ps.json'),
    ...extra], { encoding: 'utf8' })
}

const check = (dir, ...args) => spawnSync('python3', [SCRIPT, 'check', join(dir, 'report.jsonl'), ...args], { encoding: 'utf8' })
const report = (dir) => readFileSync(join(dir, 'report.jsonl'), 'utf8').trim().split('\n').map((l) => JSON.parse(l))

describe('scripts/compose-wait-check.py', () => {
  for (const file of ['docker-compose.yml', 'docker-compose.devpilot.yml']) {
    test(`${file} : tous les services (sans profil) running, image du moteur saine => consigné OK (2 formats de ps)`, () => {
      const services = servicesOf(file)
      assert.ok(services.includes('python-runner-image'))
      withDir((dir) => {
        const rows = healthyRows(services)
        const lines = assess(dir, services, rows.map((r) => JSON.stringify(r)).join('\n'))
        assert.equal(lines.status, 0, lines.stderr)
        const array = assess(dir, services, JSON.stringify(rows), 'devpilot')
        assert.equal(array.status, 0, array.stderr)
        const [first, second] = report(dir)
        assert.equal(first.format, 'learnai-compose-wait/1')
        assert.equal(first.ok, true)
        assert.equal(second.label, 'devpilot')
        assert.deepEqual(first.services['python-runner-image'], { state: 'running', health: 'healthy', exitCode: 0 })
        assert.equal(check(dir, '--expect', 'recette,devpilot').status, 0)
      })
    })
  }

  test('service arrêté, malsain, absent, ou image du moteur sans santé => code 1 et problème nommé', () => {
    const services = ['backend', 'python-runner-image', 'web', 'runner']
    withDir((dir) => {
      const rows = [
        { Service: 'backend', State: 'running', Health: 'unhealthy' },
        { Service: 'python-runner-image', State: 'exited', ExitCode: 0, Status: 'Exited (0) 3 seconds ago' },
        { Service: 'web', State: 'running', Status: 'Up 4 seconds (health: starting)' }
      ]
      const r = assess(dir, services, rows.map((x) => JSON.stringify(x)).join('\n'))
      assert.equal(r.status, 1)
      assert.match(r.stderr, /backend: unhealthy/)
      assert.match(r.stderr, /python-runner-image: exited \(exit code 0\)/)
      assert.match(r.stderr, /web: starting/)
      assert.match(r.stderr, /runner: no container/)
      const noHealth = assess(dir, ['python-runner-image'], JSON.stringify([{ Service: 'python-runner-image', State: 'running' }]), 'x')
      assert.equal(noHealth.status, 1)
      assert.match(noHealth.stderr, /healthy required/)
      assert.equal(report(dir).length, 2)
      assert.equal(check(dir, '--expect', 'recette').status, 1)
    })
  })

  test('check : libellé manquant, dernière ligne en échec, rapport vide ou absent => 1 ; dernière ligne correcte => 0', () => {
    withDir((dir) => {
      assert.equal(check(dir).status, 1, 'rapport absent')
      writeFileSync(join(dir, 'report.jsonl'), '')
      assert.match(check(dir).stderr, /never checked/)
      const ok = { Service: 'python-runner-image', State: 'running', Health: 'healthy' }
      const ko = { ...ok, State: 'exited' }
      assess(dir, ['python-runner-image'], JSON.stringify(ko))
      assert.equal(check(dir, '--expect', 'recette').status, 1)
      assess(dir, ['python-runner-image'], JSON.stringify(ok))
      const good = check(dir, '--expect', 'recette', '--summary')
      assert.equal(good.status, 0, good.stderr)
      assert.match(good.stdout, /\| recette \| python-runner-image \(running\/healthy\) \| OK \|/)
      const missing = check(dir, '--expect', 'recette,devpilot')
      assert.equal(missing.status, 1)
      assert.match(missing.stderr, /devpilot: missing/)
    })
  })

  test('docker en échec ou sortie illisible => code 2, rien consigné', () => {
    withDir((dir) => {
      const r = assess(dir, ['web'], 'not json')
      assert.equal(r.status, 2)
      assert.equal(existsSync(join(dir, 'report.jsonl')), false)
      const fake = join(dir, 'docker')
      writeFileSync(fake, '#!/bin/sh\necho boom >&2\nexit 3\n', { mode: 0o755 })
      const failed = spawnSync('python3', [SCRIPT, 'assess', '--project', 'p', '--file', 'f.yml', '--label', 'l',
        '--report', join(dir, 'report.jsonl'), '--docker', fake], { encoding: 'utf8' })
      assert.equal(failed.status, 2)
      assert.match(failed.stderr, /boom/)
    })
  })

  test('CI : job « images » garde le rapport et le vérifie', () => {
    const ci = readFileSync(join(ROOT, '.github/workflows/ci.yml'), 'utf8')
    assert.match(ci, /compose-wait-report\.jsonl/)
    assert.match(ci, /compose-wait-check\.py check compose-wait-report\.jsonl --expect recette,recette-restart,devpilot --summary/)
  })
})
