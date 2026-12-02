// MongoDB 4.4 par défaut faute d'AVX : choix automatique de l'image (scripts/mongo-image.sh), déploiement
// (scripts/deploy.sh) et montée de version 4.4 -> 7.0 des données (scripts/mongo-upgrade.sh), testés SANS
// Docker : `docker` est un double (variable DOCKER) qui journalise ses appels, /proc/cpuinfo est simulé.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, writeFileSync, chmodSync, rmSync, readFileSync, existsSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const script = (name) => join(ROOT, 'scripts', name)

const FAKE_DOCKER = `#!/usr/bin/env bash
echo "docker $*" >> "$FAKE_LOG"
case "$*" in
  "compose ps -a -q mongo") [ -n "\${FAKE_MONGO_IMAGE:-}" ] && echo abc123 ;;
  "inspect --format {{.Config.Image}} abc123") echo "$FAKE_MONGO_IMAGE" ;;
  "volume inspect "*) [ "\${FAKE_NO_VOLUME:-0}" = "1" ] && exit 1 ;;
  exec*setFeatureCompatibilityVersion*) [ "\${FAKE_FCV_FAILS:-}" != "" ] && case "$*" in *"'\${FAKE_FCV_FAILS}'"*) echo 0; exit 0 ;; esac; echo 1 ;;
  exec*ping*) echo 1 ;;
esac
exit 0
`

function withBox(fn) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-mongo-'))
  const docker = join(dir, 'docker')
  writeFileSync(docker, FAKE_DOCKER)
  chmodSync(docker, 0o755)
  const avx = join(dir, 'cpuinfo-avx')
  writeFileSync(avx, 'flags\t\t: fpu sse sse2 avx avx2\n')
  const noAvx = join(dir, 'cpuinfo-no-avx')
  writeFileSync(noAvx, 'flags\t\t: fpu sse sse2 sse4_2\n')
  const log = join(dir, 'docker.log')
  const run = (name, env = {}, args = []) => {
    const r = spawnSync('bash', [script(name), ...args], {
      encoding: 'utf8',
      env: { PATH: process.env.PATH, DOCKER: docker, FAKE_LOG: log, MONGO_UPGRADE_WAIT_TRIES: '2', ...env }
    })
    return { ...r, calls: existsSync(log) ? readFileSync(log, 'utf8').trim().split('\n') : [] }
  }
  try {
    fn({ run, avx, noAvx })
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

describe('scripts/mongo-image.sh', () => {
  test('mongo:7 avec AVX, mongo:4.4 sans, MONGO_IMAGE prioritaire', () => withBox(({ run, avx, noAvx }) => {
    assert.equal(run('mongo-image.sh', { CPUINFO: avx }).stdout.trim(), 'mongo:7')
    assert.equal(run('mongo-image.sh', { CPUINFO: noAvx }).stdout.trim(), 'mongo:4.4')
    assert.equal(run('mongo-image.sh', { CPUINFO: noAvx, MONGO_IMAGE: 'mongo:7.0.14' }).stdout.trim(), 'mongo:7.0.14')
    // « avx2 » seul ne suffit pas à tromper la recherche du mot « avx » (mot entier).
    assert.equal(run('mongo-image.sh', { CPUINFO: avx }).status, 0)
  }))
})

describe('scripts/deploy.sh', () => {
  test('première installation sur machine AVX : compose démarré avec mongo:7', () => withBox(({ run, avx }) => {
    const r = run('deploy.sh', { CPUINFO: avx })
    assert.equal(r.status, 0, r.stderr)
    assert.match(r.stdout, /image MongoDB mongo:7/)
    assert.equal(r.calls.at(-1), 'docker compose up -d --build')
  }))

  test('machine sans AVX : mongo:4.4', () => withBox(({ run, noAvx }) => {
    const r = run('deploy.sh', { CPUINFO: noAvx, FAKE_MONGO_IMAGE: 'mongo:4.4' })
    assert.equal(r.status, 0, r.stderr)
    assert.match(r.stdout, /mongo:4\.4/)
  }))

  test('données 4.4 et machine AVX : refuse le saut direct vers 7 et indique la montée de version', () => withBox(({ run, avx }) => {
    const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:4.4' })
    assert.equal(r.status, 2)
    assert.match(r.stderr, /mongo-upgrade\.sh --yes/)
    assert.ok(!r.calls.some((c) => c.includes(' up ')), 'pile non redémarrée')
  }))

  test('données déjà en 7 : redéploiement normal', () => withBox(({ run, avx }) => {
    const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:7' })
    assert.equal(r.status, 0, r.stderr)
  }))
})

describe('scripts/mongo-upgrade.sh', () => {
  test('exige --yes (sauvegarde préalable) et un processeur AVX', () => withBox(({ run, avx, noAvx }) => {
    assert.match(run('mongo-upgrade.sh', { CPUINFO: avx }).stderr, /sauvegarde/)
    const r = run('mongo-upgrade.sh', { CPUINFO: noAvx }, ['--yes'])
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /AVX/)
    assert.equal(r.calls.length, 0)
  }))

  test('4.4 -> 5.0 -> 6.0 -> 7.0 sur le volume, FCV relevée à chaque étape (confirm en 7.0)', () => withBox(({ run, avx }) => {
    const r = run('mongo-upgrade.sh', { CPUINFO: avx, COMPOSE_PROJECT_NAME: 'learnai' }, ['--yes'])
    assert.equal(r.status, 0, r.stderr)
    assert.ok(r.calls.includes('docker compose stop web backend mongo'))
    const started = r.calls.filter((c) => c.startsWith('docker run'))
    assert.deepEqual(started, ['5.0', '6.0', '7.0'].map((v) =>
      `docker run -d --name learnai-mongo-upgrade -v learnai_mongo-data:/data/db mongo:${v}`))
    const fcv = r.calls.filter((c) => c.includes('setFeatureCompatibilityVersion'))
    assert.equal(fcv.length, 3)
    assert.match(fcv[0], /'5\.0'\}\)/)
    assert.match(fcv[2], /'7\.0', confirm: true/)
  }))

  test('étape refusée : arrêt immédiat, conteneur temporaire supprimé', () => withBox(({ run, avx }) => {
    const r = run('mongo-upgrade.sh', { CPUINFO: avx, FAKE_FCV_FAILS: '6.0' }, ['--yes'])
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /6\.0 refusée/)
    assert.ok(!r.calls.some((c) => c.endsWith('mongo:7.0')))
    assert.equal(r.calls.at(-1), 'docker rm -f learnai-mongo-upgrade')
  }))

  test('volume introuvable : rien n\'est arrêté', () => withBox(({ run, avx }) => {
    const r = run('mongo-upgrade.sh', { CPUINFO: avx, FAKE_NO_VOLUME: '1', MONGO_VOLUME: 'x' }, ['--yes'])
    assert.notEqual(r.status, 0)
    assert.ok(!r.calls.some((c) => c.includes('stop')))
  }))
})

describe('scripts/real-mongo-tests.sh (tests vrai MongoDB sans Docker)', () => {
  test('serveur fourni : lance seulement les tests vrai MongoDB contre lui', () => {
    const dir = mkdtempSync(join(tmpdir(), 'learnai-realmongo-'))
    try {
      const mvn = join(dir, 'mvn')
      writeFileSync(mvn, '#!/usr/bin/env bash\necho "mvn $* LEARNAI_TEST_MONGO=$LEARNAI_TEST_MONGO" >> "$FAKE_LOG"\n')
      chmodSync(mvn, 0o755)
      const log = join(dir, 'log')
      const r = spawnSync('bash', [script('real-mongo-tests.sh')], {
        encoding: 'utf8',
        env: { PATH: process.env.PATH, MVN: mvn, FAKE_LOG: log, LEARNAI_TEST_MONGO: 'db.local:27017' }
      })
      assert.equal(r.status, 0, r.stderr)
      const call = readFileSync(log, 'utf8')
      assert.match(call, /-Dtest=Real\*IntegrationTest,\*RealMongoIntegrationTest/)
      assert.match(call, /LEARNAI_TEST_MONGO=db\.local:27017/)
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  })

  test('binaires téléchargés vérifiés par SHA-256, exécuté par la CI et par devpilot-verify.sh (REAL_MONGO=1)', () => {
    const text = readFileSync(script('real-mongo-tests.sh'), 'utf8')
    assert.match(text, /MONGO_SHA256=[0-9a-f]{64}/)
    assert.match(text, /SSL_SHA256=[0-9a-f]{64}/)
    assert.match(text, /sha256sum -c/)
    assert.match(readFileSync(join(ROOT, '.github/workflows/ci.yml'), 'utf8'), /bash scripts\/real-mongo-tests\.sh/)
    assert.match(readFileSync(join(ROOT, 'devpilot-verify.sh'), 'utf8'), /REAL_MONGO.*\n.*\n\s*bash "\$ROOT\/scripts\/real-mongo-tests\.sh"/)
  })
})
