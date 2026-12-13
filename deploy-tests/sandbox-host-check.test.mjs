// Story #161 : l'hôte de déploiement peut-il isoler le bac à sable ? (scripts/sandbox-host-check.py) : diagnostic
// statique (noyau >= 5.13, Landlock actif, profil seccomp de Docker, runtime gVisor) et ESSAI RÉEL dans le conteneur
// sandbox (`docker compose run ... sandbox --probe-isolation`, simulé ici par un faux docker) ; scripts/deploy.sh
// refuse de démarrer (code 6) un bac à sable qui refuserait lui-même de démarrer.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { chmodSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const CHECK = join(ROOT, 'scripts/sandbox-host-check.py')

// Faux docker : `info` (JSON de FAKE_INFO), `compose build sandbox`, `compose run ... --probe-isolation` (FAKE_PROBE).
const FAKE_DOCKER = `#!/usr/bin/env bash
echo "docker $* [isolation=\${CODE_SANDBOX_ISOLATION:-} runtime=\${SANDBOX_RUNTIME:-}]" >> "$FAKE_LOG"
case "$*" in
  "info --format {{json .}}") [ -n "\${FAKE_INFO:-}" ] && cat "$FAKE_INFO" || exit 1 ;;
  compose*" build sandbox") exit 0 ;;
  compose*"run --rm --no-deps -T sandbox --probe-isolation") echo "sandbox: starting"; echo "$FAKE_PROBE"
    case "$FAKE_PROBE" in *'"start": true'*) exit 0 ;; *) exit 2 ;; esac ;;
esac
exit 0
`

function box(fn) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-host-check-'))
  try {
    writeFileSync(join(dir, 'docker'), FAKE_DOCKER)
    chmodSync(join(dir, 'docker'), 0o755)
    const file = (name, content) => { writeFileSync(join(dir, name), content); return join(dir, name) }
    const log = join(dir, 'calls.log')
    writeFileSync(log, '')
    const run = (args, env = {}) => {
      const r = spawnSync('python3', ['-I', CHECK, '--docker-info-file', env.INFO ?? file('none.json', ''), ...args], {
        encoding: 'utf8',
        env: { PATH: process.env.PATH, DOCKER: join(dir, 'docker'), FAKE_LOG: log, ...env }
      })
      return { ...r, calls: readFileSync(log, 'utf8') }
    }
    fn({ dir, file, run, log })
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

const INFO = (version, runtimes = ['runc'], seccomp = 'builtin') => JSON.stringify({
  ServerVersion: version,
  SecurityOptions: ['name=apparmor', `name=seccomp,profile=${seccomp}`, 'name=cgroupns'],
  Runtimes: Object.fromEntries(runtimes.map((r) => [r, { path: r }]))
})

describe('scripts/sandbox-host-check.py', () => {
  test('hôte récent avec Landlock actif : OK en mode required', () => box(({ file, run }) => {
    const r = run(['--json', '--kernel-release', '6.8.0-45-generic', '--lsm-file', file('lsm', 'lockdown,capability,landlock,yama,apparmor')],
      { INFO: file('info.json', INFO('27.3.1')) })
    assert.equal(r.status, 0, r.stdout + r.stderr)
    const report = JSON.parse(r.stdout)
    assert.equal(report.landlock, 'possible')
    assert.equal(report.verdict, 'ok')
    assert.equal(report.probe, null)
  }))

  test('noyau < 5.13 : refusé en mode required, conseils (gVisor installé, ou auto assumé)', () => box(({ file, run }) => {
    const r = run(['--kernel-release', '5.10.0-28-amd64', '--lsm-file', file('lsm', 'capability,apparmor')],
      { INFO: file('info.json', INFO('24.0.7', ['runc', 'runsc'])) })
    assert.equal(r.status, 1)
    assert.match(r.stdout, /kernel 5\.10\.0-28-amd64 < 5\.13: no Landlock/)
    assert.match(r.stdout, /advice: gVisor is installed: SANDBOX_RUNTIME=runsc CODE_SANDBOX_ISOLATION=kernel/)
    assert.match(r.stdout, /CODE_SANDBOX_ISOLATION=auto/)
    assert.match(r.stdout, /REFUSED/)
    // le même hôte sous gVisor (mode kernel) : accepté
    const gvisor = run(['--json', '--mode', 'kernel', '--runtime', 'runsc', '--kernel-release', '5.10.0-28-amd64',
      '--lsm-file', file('lsm', 'capability,apparmor')], { INFO: file('info.json', INFO('24.0.7', ['runc', 'runsc'])) })
    assert.equal(gvisor.status, 0, gvisor.stdout)
    // gVisor n'a pas Landlock : required + runsc est toujours refusé
    const contradiction = run(['--json', '--mode', 'required', '--runtime', 'runsc', '--kernel-release', '6.8.0'],
      { INFO: file('info.json', INFO('24.0.7', ['runc', 'runsc'])) })
    assert.equal(contradiction.status, 1)
    assert.match(JSON.parse(contradiction.stdout).advice.join(' '), /use CODE_SANDBOX_ISOLATION=kernel/)
  }))

  test('Landlock absent de lsm= : refusé avec la marche à suivre ; mode auto accepté (avertissement)', () => box(({ file, run }) => {
    const lsm = file('lsm', 'lockdown,capability,yama,apparmor')
    const r = run(['--json', '--kernel-release', '6.1.0', '--lsm-file', lsm], { INFO: file('info.json', INFO('26.1.0')) })
    assert.equal(r.status, 1)
    const report = JSON.parse(r.stdout)
    assert.equal(report.landlock, 'impossible')
    assert.match(report.advice.join(' '), /add 'landlock' to the kernel parameter lsm=/)
    const auto = run(['--json', '--mode', 'auto', '--kernel-release', '6.1.0', '--lsm-file', lsm], { INFO: file('info.json', INFO('26.1.0')) })
    assert.equal(auto.status, 0)
  }))

  test('Docker < 23 avec son profil seccomp par défaut : signalé (l\'essai réel tranche)', () => box(({ file, run }) => {
    const r = run(['--json', '--kernel-release', '6.1.0', '--lsm-file', file('lsm', 'landlock')], { INFO: file('info.json', INFO('20.10.24')) })
    const report = JSON.parse(r.stdout)
    assert.equal(report.landlock, 'unknown')
    assert.match(report.findings.join(' '), /seccomp profile of Docker < 23\.0 may refuse/)
    assert.equal(r.status, 0) // incertain sans essai réel : non bloquant
  }))

  test('l\'essai RÉEL dans le conteneur fait foi (mode et runtime transmis à compose)', () => box(({ file, run }) => {
    const lsm = file('lsm', 'landlock')
    const info = file('info.json', INFO('27.0.0'))
    const refused = run(['--json', '--probe', '--compose', 'docker-compose.yml', '--kernel-release', '6.8.0', '--lsm-file', lsm],
      { INFO: info, CODE_SANDBOX_ISOLATION: 'required',
        FAKE_PROBE: '{"mode": "required", "measured": "none: landlock_create_ruleset failed (errno 1)", "uid": 1001, "start": false}' })
    assert.equal(refused.status, 1, refused.stdout)
    assert.equal(JSON.parse(refused.stdout).probe.measured, 'none: landlock_create_ruleset failed (errno 1)')
    assert.match(refused.calls, /compose -f docker-compose\.yml build sandbox \[isolation=required runtime=runc\]/)
    assert.match(refused.calls, /compose -f docker-compose\.yml run --rm --no-deps -T sandbox --probe-isolation/)
    const ok = run(['--probe', '--kernel-release', '6.8.0', '--lsm-file', lsm],
      { INFO: info, FAKE_PROBE: '{"mode": "required", "measured": "landlock-v4", "uid": 1001, "start": true}' })
    assert.equal(ok.status, 0, ok.stdout)
    assert.match(ok.stdout, /real probe in the sandbox container: landlock-v4 \(uid 1001\) -> starts/)
  }))
})

describe('scripts/deploy.sh : isolation du bac à sable vérifiée avant toute action', () => {
  const deploy = (env) => spawnSync('bash', [join(ROOT, 'scripts/deploy.sh')], {
    encoding: 'utf8',
    env: { PATH: process.env.PATH, PRE_BUILD_TESTS: 'true', ENV_FILE: '/nonexistent', DOCKER: '/bin/echo', ...env }
  })

  test('refus => code 6, aucune commande docker compose up', () => {
    const r = deploy({ SANDBOX_HOST_CHECK: 'false' })
    assert.equal(r.status, 6, r.stdout + r.stderr)
    assert.match(r.stderr, /refuserait de démarrer sur cet hôte/)
    assert.match(r.stderr, /Rien n'a été démarré/)
    assert.doesNotMatch(r.stdout, /compose up/)
  })

  test('accepté => déploiement poursuivi ; DEPLOY_SANDBOX_CHECK=0 saute avec ATTENTION', () => {
    const ok = deploy({ SANDBOX_HOST_CHECK: 'true' })
    assert.equal(ok.status, 0, ok.stdout + ok.stderr)
    assert.match(ok.stdout, /contrôle de l'isolation du bac à sable/)
    assert.match(ok.stdout, /compose up -d --build/)
    const skipped = deploy({ DEPLOY_SANDBOX_CHECK: '0', SANDBOX_HOST_CHECK: 'false' })
    assert.equal(skipped.status, 0, skipped.stderr)
    assert.match(skipped.stdout, /ATTENTION : isolation du bac à sable NON vérifiée/)
  })

  test('commande par défaut : essai réel sur le fichier compose déployé', () => {
    const script = readFileSync(join(ROOT, 'scripts/deploy.sh'), 'utf8')
    assert.match(script, /scripts\/sandbox-host-check\.py" --probe --compose "\$\{COMPOSE_FILE:-docker-compose\.yml\}"/)
  })
})
