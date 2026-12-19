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
      assert.match(good.stdout, /\| recette \| simulé \| python-runner-image \(running\/healthy\) \| OK \|/)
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

  test('story #281 : un relevé sur sorties enregistrées est « simulé » et ne prouve rien avec --require-real-engine', () => {
    withDir((dir) => {
      const rows = [{ ID: 'a'.repeat(64), Service: 'python-runner-image', State: 'running', Health: 'healthy' }]
      assert.equal(assess(dir, ['python-runner-image'], JSON.stringify(rows)).status, 0)
      assert.deepEqual(report(dir)[0].engine, { simulated: true })
      assert.equal(report(dir)[0].services['python-runner-image'].id, 'aaaaaaaaaaaa')
      assert.equal(check(dir, '--expect', 'recette').status, 0)
      const strict = check(dir, '--expect', 'recette', '--require-real-engine')
      assert.equal(strict.status, 1)
      assert.match(strict.stderr, /recette: simulated/)
    })
  })

  test('story #281 : moteur identifié et conteneurs identifiés => preuve ; conteneur sans identifiant ou version inconnue => refus', () => {
    withDir((dir) => {
      const engine = join(dir, 'engine.json')
      writeFileSync(engine, JSON.stringify({ Version: '27.3.1', ApiVersion: '1.47', Os: 'linux', Arch: 'amd64', KernelVersion: '6.8' }))
      const rows = [{ ID: 'b'.repeat(64), Service: 'python-runner-image', State: 'running', Health: 'healthy' }]
      const ok = assess(dir, ['python-runner-image'], JSON.stringify(rows), 'recette', ['--engine-file', engine, '--compose-version', 'v2.29.1'])
      assert.equal(ok.status, 0, ok.stderr)
      assert.deepEqual(report(dir)[0].engine, { server: '27.3.1', api: '1.47', os: 'linux', arch: 'amd64', kernel: '6.8', compose: '2.29.1' })
      const good = check(dir, '--expect', 'recette', '--require-real-engine', '--summary')
      assert.equal(good.status, 0, good.stderr)
      assert.match(good.stdout, /\| recette \| Docker 27\.3\.1 \(linux\/amd64\), Compose 2\.29\.1 \|/)
      assert.match(good.stdout, /on a real Docker engine/)
      // conteneur sans identifiant (jamais observé sur un vrai moteur)
      assess(dir, ['python-runner-image'], JSON.stringify([{ ...rows[0], ID: '' }]), 'recette', ['--engine-file', engine, '--compose-version', '2.29.1'])
      assert.match(check(dir, '--expect', 'recette', '--require-real-engine').stderr, /no container id/)
      // version du serveur inconnue
      writeFileSync(engine, JSON.stringify({ ApiVersion: '1.47', Os: 'linux' }))
      assess(dir, ['python-runner-image'], JSON.stringify(rows), 'recette', ['--engine-file', engine, '--compose-version', '2.29.1'])
      assert.match(check(dir, '--expect', 'recette', '--require-real-engine').stderr, /Docker server version unknown/)
      // sortie de docker version illisible => code 2, rien consigné de plus
      writeFileSync(engine, 'not json')
      const before = report(dir).length
      assert.equal(assess(dir, ['python-runner-image'], JSON.stringify(rows), 'recette', ['--engine-file', engine]).status, 2)
      assert.equal(report(dir).length, before)
    })
  })

  test('story #281 : sans sorties enregistrées, le moteur est lu par docker version et docker compose version', () => {
    withDir((dir) => {
      const fake = join(dir, 'docker')
      writeFileSync(fake, `#!/bin/sh
case "$*" in
  "version --format {{json .Server}}") echo '{"Version":"26.1.0","ApiVersion":"1.45","Os":"linux","Arch":"arm64"}' ;;
  "compose version --short") echo '2.27.0' ;;
  *"config --services") echo web ;;
  *"ps -a --format json") echo '{"ID":"cccccccccccc","Service":"web","State":"running"}' ;;
  *) exit 9 ;;
esac
`, { mode: 0o755 })
      const r = spawnSync('python3', [SCRIPT, 'assess', '--project', 'p', '--file', 'f.yml', '--label', 'devpilot',
        '--report', join(dir, 'report.jsonl'), '--docker', fake, '--require', 'web'], { encoding: 'utf8' })
      assert.equal(r.status, 1) // web sans contrôle de santé alors qu'exigé sain
      assert.equal(report(dir)[0].engine.server, '26.1.0')
      assert.equal(report(dir)[0].engine.compose, '2.27.0')
      assert.equal(report(dir)[0].services.web.id, 'cccccccccccc')
    })
  })

  test('CI : job « images » garde le rapport et exige une preuve relevée sur un vrai moteur Docker', () => {
    const ci = readFileSync(join(ROOT, '.github/workflows/ci.yml'), 'utf8')
    assert.match(ci, /compose-wait-report\.jsonl/)
    assert.match(ci, /compose-wait-check\.py check compose-wait-report\.jsonl --expect recette,recette-restart,devpilot --require-real-engine --summary/)
    assert.match(readFileSync(join(ROOT, 'scripts/docker-smoke-test.sh'), 'utf8'), /compose-wait-check\.py" check "\$WAIT_REPORT" --expect "\$expected" --require-real-engine/)
  })

  describe('story #302 : la preuve réelle du job CI « images » est conservée dans le dépôt', () => {
    const RUN = 'https://github.com/acme/learn-ai/actions/runs/123456'
    const ENGINE = { Version: '27.3.1', ApiVersion: '1.47', Os: 'linux', Arch: 'amd64' }

    // faux dépôt : les deux fichiers compose (empreintes) + rapport réel des trois piles
    function realReport(dir, labels = ['recette', 'recette-restart', 'devpilot']) {
      for (const name of ['docker-compose.yml', 'docker-compose.devpilot.yml']) writeFileSync(join(dir, name), `${name}\n`)
      writeFileSync(join(dir, 'engine.json'), JSON.stringify(ENGINE))
      const rows = [{ ID: 'd'.repeat(64), Service: 'python-runner-image', State: 'running', Health: 'healthy' }]
      for (const label of labels) {
        assess(dir, ['python-runner-image'], JSON.stringify(rows), label, ['--engine-file', join(dir, 'engine.json'), '--compose-version', '2.29.1'])
      }
    }
    const record = (dir, ...args) => spawnSync('python3', [SCRIPT, 'record', join(dir, 'report.jsonl'), '--root', dir,
      '--evidence', join(dir, 'evidence.json'), ...args], { encoding: 'utf8' })
    const evidence = (dir, ...args) => spawnSync('python3', [SCRIPT, 'evidence', '--root', dir, '--evidence', join(dir, 'evidence.json'), ...args], { encoding: 'utf8' })

    test('un rapport réel complet est enregistré (exécution, moteur, empreintes) et reconnu valide', () => {
      withDir((dir) => {
        realReport(dir)
        const r = record(dir, '--run-url', RUN)
        assert.equal(r.status, 0, r.stderr)
        const saved = JSON.parse(readFileSync(join(dir, 'evidence.json'), 'utf8'))
        assert.equal(saved.format, 'learnai-compose-wait-evidence/1')
        assert.equal(saved.runUrl, RUN)
        assert.deepEqual(Object.keys(saved.stacks).sort(), ['devpilot', 'recette', 'recette-restart'])
        assert.equal(saved.stacks.recette.engine.server, '27.3.1')
        assert.match(saved.composeSha256['docker-compose.yml'], /^[0-9a-f]{64}$/)
        const ok = evidence(dir, '--strict', '--json')
        assert.equal(ok.status, 0, ok.stderr)
        assert.equal(JSON.parse(ok.stdout).state, 'valid')
        // fichier compose modifié depuis l'exécution CI => périmée (échec seulement en strict)
        writeFileSync(join(dir, 'docker-compose.yml'), 'changed\n')
        assert.equal(evidence(dir).status, 0)
        const stale = evidence(dir, '--strict', '--json')
        assert.equal(stale.status, 1)
        assert.equal(JSON.parse(stale.stdout).state, 'stale')
        assert.match(JSON.parse(stale.stdout).reasons.join(), /docker-compose\.yml changed/)
      })
    })

    test('rapport simulé, pile manquante ou URL invalide : rien n\'est enregistré', () => {
      withDir((dir) => {
        realReport(dir, ['recette', 'devpilot'])
        const missing = record(dir, '--run-url', RUN)
        assert.equal(missing.status, 1)
        assert.match(missing.stderr, /recette-restart: missing/)
        assert.equal(existsSync(join(dir, 'evidence.json')), false)
        assert.equal(record(dir, '--run-url', 'http://example.com/x').status, 2)
        // relevé simulé (sorties enregistrées sans moteur)
        assess(dir, ['python-runner-image'], JSON.stringify([{ ID: 'e'.repeat(64), Service: 'python-runner-image', State: 'running', Health: 'healthy' }]), 'recette-restart')
        assert.match(record(dir, '--run-url', RUN).stderr, /recette-restart: simulated/)
        assert.equal(existsSync(join(dir, 'evidence.json')), false)
        const none = evidence(dir, '--strict', '--json')
        assert.equal(none.status, 1)
        assert.equal(JSON.parse(none.stdout).state, 'missing')
        assert.match(JSON.parse(none.stdout).next, /compose-wait-check\.py record/)
      })
    })

    test('CI et devpilot-verify : registre produit par le job « images », vérifié (strict en diffusion publique)', () => {
      const ci = readFileSync(join(ROOT, '.github/workflows/ci.yml'), 'utf8')
      assert.match(ci, /compose-wait-check\.py record compose-wait-report\.jsonl --run-url "\$GITHUB_SERVER_URL\/\$GITHUB_REPOSITORY\/actions\/runs\/\$GITHUB_RUN_ID" --evidence compose-wait-evidence\.json/)
      assert.match(ci, /compose-wait-evidence\.json/)
      const verify = readFileSync(join(ROOT, 'devpilot-verify.sh'), 'utf8')
      assert.match(verify, /compose-wait-check\.py" evidence --strict/)
      assert.match(verify, /compose-wait-check\.py" evidence\n/)
    })
  })
})
