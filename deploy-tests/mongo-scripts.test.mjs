// MongoDB 4.4 par défaut faute d'AVX : choix automatique de l'image (scripts/mongo-image.sh), déploiement
// (scripts/deploy.sh) et montée de version 4.4 -> 7.0 des données (scripts/mongo-upgrade.sh), testés SANS
// Docker : `docker` est un double (variable DOCKER) qui journalise ses appels, /proc/cpuinfo est simulé.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, writeFileSync, chmodSync, rmSync, readFileSync, existsSync, readdirSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const script = (name) => join(ROOT, 'scripts', name)

const FAKE_DOCKER = `#!/usr/bin/env bash
echo "docker $*" >> "$FAKE_LOG"
[ -n "\${CONTENT_REQUIRE_HUMAN_REVIEW:-}" ] && echo "$* CONTENT_REQUIRE_HUMAN_REVIEW=$CONTENT_REQUIRE_HUMAN_REVIEW" >> "$FAKE_LOG.env"
case "$*" in
  "compose ps -a -q mongo") [ -n "\${FAKE_MONGO_IMAGE:-}" ] && echo abc123 ;;
  "inspect --format {{.Config.Image}} abc123") echo "$FAKE_MONGO_IMAGE" ;;
  "volume inspect "*) [ "\${FAKE_NO_VOLUME:-0}" = "1" ] && exit 1 ;;
  exec*setFeatureCompatibilityVersion*) [ "\${FAKE_FCV_FAILS:-}" != "" ] && case "$*" in *"'\${FAKE_FCV_FAILS}'"*) echo 0; exit 0 ;; esac; echo 1 ;;
  exec*ping*) [ "\${FAKE_NEVER_READY:-0}" = "1" ] || echo 1 ;;
  exec*learnai-inventory*)
    if [ -f "$FAKE_LOG.inv" ] && [ -n "\${FAKE_INVENTORY_AFTER:-}" ]; then echo "learnai-inventory: $FAKE_INVENTORY_AFTER"
    elif [ "\${FAKE_INVENTORY_EMPTY:-0}" != "1" ]; then echo "learnai-inventory: learnai.users docs=2 indexes=_id_,uk_users_email!"; fi
    touch "$FAKE_LOG.inv" ;;
  exec*learnai-upgrade-seed*) echo "learnai-upgrade-seed: 2" ;;
  exec*learnai-upgrade-check*) echo "learnai-upgrade-check: \${FAKE_CHECK:-OK} fcv=7.0 users=2" ;;
  "compose exec -T mongo"*mongodump*) [ "\${FAKE_DUMP_FAILS:-0}" = "1" ] || echo "ARCHIVE-BYTES" ;;
  info) [ "\${FAKE_DOCKER_DENIED:-0}" = "1" ] && { echo "permission denied" >&2; exit 1; } ;;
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
      env: { PATH: process.env.PATH, DOCKER: docker, FAKE_LOG: log, MONGO_UPGRADE_WAIT_TRIES: '2', PRE_BUILD_TESTS: 'true', SANDBOX_HOST_CHECK: 'true', ...env }
    })
    return { ...r, calls: existsSync(log) ? readFileSync(log, 'utf8').trim().split('\n') : [] }
  }
  try {
    fn({ run, avx, noAvx, dir })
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
  // Story #111 : le compte de recette (recette de livraison) doit être déclaré sur l'environnement de test.
  test('compte de recette : déclaré (.env ou environnement), absent = ATTENTION, exigé = refus code 4', () => withBox(({ run, avx, dir }) => {
    const envFile = join(dir, 'env')
    writeFileSync(envFile, 'MAIL_PASSWORD=x\nexport ACCEPTANCE_ACCOUNT_EMAIL="recette@example.org"\nACCEPTANCE_ACCOUNT_PASSWORD=\'a-strong-pass-123\'\n')
    const declared = run('deploy.sh', { CPUINFO: avx, ENV_FILE: envFile })
    assert.equal(declared.status, 0, declared.stderr)
    assert.match(declared.stdout, /compte de recette déclaré : recette@example\.org/)
    assert.doesNotMatch(declared.stdout, /a-strong-pass/, 'mot de passe jamais affiché')

    const viaEnv = run('deploy.sh', { CPUINFO: avx, ENV_FILE: join(dir, 'absent'), ACCEPTANCE_ACCOUNT_EMAIL: 'r@example.org', ACCEPTANCE_ACCOUNT_PASSWORD_FILE: '/run/secret' })
    assert.match(viaEnv.stdout, /compte de recette déclaré : r@example\.org/)

    writeFileSync(envFile, 'ACCEPTANCE_ACCOUNT_EMAIL=recette@example.org\n')
    const warned = run('deploy.sh', { CPUINFO: avx, ENV_FILE: envFile })
    assert.equal(warned.status, 0)
    assert.match(warned.stdout, /ATTENTION : aucun compte de recette déclaré/)
    assert.equal(warned.calls.at(-1), 'docker compose up -d --build')

    const required = run('deploy.sh', { CPUINFO: avx, ENV_FILE: envFile }, ['--require-acceptance-account'])
    assert.equal(required.status, 4)
    assert.match(required.stderr, /Rien n'a été démarré/)
    assert.equal(required.calls.length, warned.calls.length, 'pile non démarrée (aucun appel à docker)')

    // diffusion publique : pas de compte de recette attendu
    const pub = run('deploy.sh', { CPUINFO: avx, ENV_FILE: envFile, COURSE_REVIEW_CHECK: 'true', TRANSLATION_REVIEW_CHECK: 'true' }, ['--public'])
    assert.equal(pub.status, 0, pub.stderr)
    assert.doesNotMatch(pub.stdout, /compte de recette/)
  }))

  test('première installation sur machine AVX : compose démarré avec mongo:7', () => withBox(({ run, avx }) => {
    const r = run('deploy.sh', { CPUINFO: avx })
    assert.equal(r.status, 0, r.stderr)
    assert.match(r.stdout, /image MongoDB mongo:7/)
    assert.equal(r.calls.at(-1), 'docker compose up -d --build')
  }))

  test('machine sans AVX : mongo:4.4, rappel de la bascule automatique sur machine AVX', () => withBox(({ run, noAvx, avx }) => {
    const r = run('deploy.sh', { CPUINFO: noAvx, FAKE_MONGO_IMAGE: 'mongo:4.4' })
    assert.equal(r.status, 0, r.stderr)
    assert.match(r.stdout, /mongo:4\.4/)
    assert.match(r.stdout, /processeur sans AVX/)
    assert.match(r.stdout, /automatique au premier\s+deploy: déploiement sur une machine AVX/)
    assert.ok(!r.calls.some((c) => c.includes('mongodump')))
    // 4.4 imposée par MONGO_IMAGE sur une machine AVX : pas de rappel trompeur.
    const forced = run('deploy.sh', { CPUINFO: avx, MONGO_IMAGE: 'mongo:4.4' })
    assert.equal(forced.status, 0)
    assert.doesNotMatch(forced.stdout, /sans AVX/)
  }))

  test('données 4.4, machine AVX, --no-upgrade-mongo (ou MONGO_AUTO_UPGRADE=0) : refuse le saut direct vers 7', () => withBox(({ run, avx }) => {
    for (const [env, args] of [[{}, ['--no-upgrade-mongo']], [{ MONGO_AUTO_UPGRADE: '0' }, []]]) {
      const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:4.4', ...env }, args)
      assert.equal(r.status, 2)
      assert.match(r.stderr, /mongo-upgrade\.sh --yes/)
      assert.match(r.stderr, /--upgrade-mongo/)
      assert.ok(!r.calls.some((c) => c.includes(' up ') || c.includes('mongodump')), 'pile non redémarrée')
    }
  }))

  // Story #104 : la bascule ne dépend plus d'une option : premier déploiement sur une machine AVX = mongo:7.
  test('données 4.4 et machine AVX, SANS option : sauvegarde, montée vérifiée puis mongo:7 automatiquement', () => withBox(({ run, avx, dir }) => {
    const backups = join(dir, 'backups')
    const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:4.4', BACKUP_DIR: backups })
    assert.equal(r.status, 0, r.stderr)
    assert.equal(readdirSync(backups).length, 1)
    assert.ok(r.calls.some((c) => c.endsWith('mongo:7.0')))
    assert.match(r.stdout, /contrôle d'intégrité OK/)
    assert.equal(r.calls.at(-1), 'docker compose up -d --build')
    assert.match(r.stdout, /image MongoDB mongo:7/)
  }))

  test('montée de version échouée (intégrité) : pile non redémarrée, emplacement de la sauvegarde indiqué', () => withBox(({ run, avx, dir }) => {
    const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:4.4', BACKUP_DIR: join(dir, 'b'),
      FAKE_INVENTORY_AFTER: 'learnai.users docs=1 indexes=_id_' })
    assert.equal(r.status, 1)
    assert.match(r.stderr, /pile NON redémarrée\. Sauvegarde des données 4\.4 : .*learnai-before-mongo7-.*\.archive/)
    assert.ok(!r.calls.some((c) => c.includes('up -d --build')))
  }))

  test('--upgrade-mongo, données 4.4 et machine AVX : sauvegarde vérifiée, montée 5.0 -> 6.0 -> 7.0 puis démarrage en mongo:7', () => withBox(({ run, avx, dir }) => {
    const backups = join(dir, 'backups')
    const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:4.4', BACKUP_DIR: backups, COMPOSE_PROJECT_NAME: 'learnai' }, ['--upgrade-mongo'])
    assert.equal(r.status, 0, r.stderr)
    const files = readdirSync(backups)
    assert.equal(files.length, 1)
    assert.match(files[0], /^learnai-before-mongo7-.*\.archive$/)
    assert.equal(readFileSync(join(backups, files[0]), 'utf8').trim(), 'ARCHIVE-BYTES')
    const dump = r.calls.findIndex((c) => c.includes('mongodump'))
    const first = r.calls.findIndex((c) => c.endsWith('mongo:5.0'))
    const last = r.calls.findIndex((c) => c.endsWith('mongo:7.0'))
    assert.ok(dump >= 0 && dump < first && first < last, r.calls.join('\n'))
    // Story #31 : identifiants MongoDB lus dans le conteneur, jamais sur la ligne de commande de l'hôte.
    assert.match(r.calls[dump], /MONGO_INITDB_ROOT_USERNAME:\+--username/)
    assert.match(r.calls[dump], /--archive/)
    assert.equal(r.calls.at(-1), 'docker compose up -d --build')
    assert.match(r.stdout, /image MongoDB mongo:7/)
  }))

  test('--upgrade-mongo : sauvegarde impossible => rien n\'est modifié', () => withBox(({ run, avx, dir }) => {
    const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:4.4', BACKUP_DIR: join(dir, 'b'), FAKE_DUMP_FAILS: '1', DEPLOY_BACKUP_TRIES: '1' }, ['--upgrade-mongo'])
    assert.equal(r.status, 1)
    assert.match(r.stderr, /sauvegarde impossible/)
    assert.ok(!r.calls.some((c) => c.includes('mongo:5.0') || c.includes('up -d --build')))
    assert.deepEqual(readdirSync(join(dir, 'b')), [])
  }))

  test('--upgrade-mongo sans AVX : reste en 4.4, aucune montée (option toujours utilisable)', () => withBox(({ run, noAvx }) => {
    const r = run('deploy.sh', { CPUINFO: noAvx, FAKE_MONGO_IMAGE: 'mongo:4.4' }, ['--upgrade-mongo'])
    assert.equal(r.status, 0, r.stderr)
    assert.ok(!r.calls.some((c) => c.includes('mongodump') || c.includes('mongo:5.0')))
    assert.match(r.stdout, /mongo:4\.4/)
  }))

  test('données déjà en 7 : redéploiement normal', () => withBox(({ run, avx }) => {
    const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:7' })
    assert.equal(r.status, 0, r.stderr)
  }))

  // Story #97 : la diffusion publique exige la relecture humaine de chaque cours et l'impose au backend.
  test('--public refuse de déployer sans relecture humaine complète : rien n\'est démarré', () =>
    withBox(({ run, avx }) => {
      const r = run('deploy.sh', { CPUINFO: avx, COURSE_REVIEW_CHECK: 'false' }, ['--public'])
      assert.equal(r.status, 3)
      assert.match(r.stderr, /relecture HUMAINE/)
      assert.match(r.stderr, /record --kind human/)
      assert.deepEqual(r.calls, [])
    }))

  test('--public avec relecture humaine : backend démarré avec CONTENT_REQUIRE_HUMAN_REVIEW=true', () =>
    withBox(({ run, avx, dir }) => {
      const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:7', COURSE_REVIEW_CHECK: 'true', TRANSLATION_REVIEW_CHECK: 'true' },
        ['--public', '--build-arg-ignored'])
      assert.equal(r.status, 0, r.stderr)
      assert.ok(r.calls.includes('docker compose up -d --build --build-arg-ignored'), r.calls.join('\n'))
      const env = readFileSync(join(dir, 'docker.log.env'), 'utf8')
      assert.match(env, /^compose up -d --build --build-arg-ignored CONTENT_REQUIRE_HUMAN_REVIEW=true$/m)
      // Sans --public, la variable n'est pas imposée.
      const plain = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:7' })
      assert.equal(plain.status, 0)
      assert.equal(readFileSync(join(dir, 'docker.log.env'), 'utf8'), env)
    }))

  test('--public par défaut : contrôle réel du registre (scripts/course-review.py check --require-human)', () =>
    withBox(({ run, avx }) => {
      const check = spawnSync('python3', [script('course-review.py'), 'check', '--require-human'], { encoding: 'utf8' })
      const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:7' }, ['--public'])
      // Même verdict que le registre (aujourd'hui : aucun cours relu par un humain => refus).
      assert.equal(r.status === 0, check.status === 0, r.stdout + r.stderr)
    }))

  // Story #141 : la diffusion publique exige AUSSI la relecture humaine de chaque traduction française.
  test('--public refuse de déployer sans relecture humaine des traductions : code 3, rien n\'est démarré', () =>
    withBox(({ run, avx }) => {
      const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:7', COURSE_REVIEW_CHECK: 'true',
        TRANSLATION_REVIEW_CHECK: 'false' }, ['--public'])
      assert.equal(r.status, 3)
      assert.match(r.stderr, /traduction française/)
      assert.match(r.stderr, /translation-review\.py sheet --pending/)
      assert.match(r.stderr, /record <unité> --kind human/)
      assert.deepEqual(r.calls, [])
    }))

  test('--public par défaut : contrôle réel du registre des traductions (translation-review.py --require-human)', () =>
    withBox(({ run, avx }) => {
      const check = spawnSync('python3', [script('translation-review.py'), 'check', '--require-human'],
        { encoding: 'utf8' })
      const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:7', COURSE_REVIEW_CHECK: 'true' },
        ['--public'])
      // Même verdict que le registre (aujourd'hui : traductions seulement « ai-assisted » => refus).
      assert.equal(r.status === 0, check.status === 0, r.stdout + r.stderr)
      if (check.status !== 0) {
        assert.equal(r.status, 3)
        assert.deepEqual(r.calls, [])
      }
    }))

  test('--public et --upgrade-mongo se combinent dans n\'importe quel ordre', () => withBox(({ run, avx }) => {
    const r = run('deploy.sh', { CPUINFO: avx, FAKE_MONGO_IMAGE: 'mongo:7', COURSE_REVIEW_CHECK: 'true', TRANSLATION_REVIEW_CHECK: 'true' },
      ['--upgrade-mongo', '--public'])
    assert.equal(r.status, 0, r.stderr)
    assert.ok(r.calls.includes('docker compose up -d --build'), r.calls.join('\n'))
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

  // Story #104 : chaque montée RÉELLE se vérifie elle-même (inventaire 5.0 avant / 7.0 après).
  test('contrôle d\'intégrité : inventaire relevé en 5.0 (avant FCV) et en 7.0 (après), identiques => OK', () => withBox(({ run, avx }) => {
    const r = run('mongo-upgrade.sh', { CPUINFO: avx }, ['--yes'])
    assert.equal(r.status, 0, r.stderr)
    const inventories = r.calls.map((c, i) => [c, i]).filter(([c]) => c.includes('learnai-inventory'))
    assert.equal(inventories.length, 2)
    const fcv = r.calls.map((c, i) => [c, i]).filter(([c]) => c.includes('setFeatureCompatibilityVersion'))
    assert.ok(inventories[0][1] < fcv[0][1], 'avant toute modification')
    assert.ok(inventories[1][1] > fcv[2][1], 'après la dernière étape')
    const text = readFileSync(script('mongo-upgrade.sh'), 'utf8')
    assert.match(text, /countDocuments/)
    assert.match(text, /i\.unique/)
    assert.match(r.stdout, /inventaire avant : learnai\.users docs=2 indexes=_id_,uk_users_email!/)
    assert.match(r.stdout, /contrôle d'intégrité OK/)
  }))

  test('contrôle d\'intégrité : documents ou index différents après la montée => échec (restaurer la sauvegarde)', () => withBox(({ run, avx }) => {
    const r = run('mongo-upgrade.sh', { CPUINFO: avx, FAKE_INVENTORY_AFTER: 'learnai.users docs=2 indexes=_id_' }, ['--yes'])
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /données différentes après la montée de version/)
    assert.match(r.stderr, /restaurer la sauvegarde/)
    assert.equal(r.calls.at(-1), 'docker rm -f learnai-mongo-upgrade')
  }))

  test('contrôle d\'intégrité : inventaire illisible avant la montée => arrêt avant toute modification', () => withBox(({ run, avx }) => {
    const r = run('mongo-upgrade.sh', { CPUINFO: avx, FAKE_INVENTORY_EMPTY: '1' }, ['--yes'])
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /inventaire des données illisible/)
    assert.ok(!r.calls.some((c) => c.includes('setFeatureCompatibilityVersion')))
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

describe('scripts/mongo-upgrade-test.sh (montée 4.4 -> 7.0 RÉELLE avec Docker : logique vérifiée ici)', () => {
  test('vrai 4.4 initialisé, mongo-upgrade.sh sur ce volume, vrai 7 contrôlé, puis nettoyage', () => withBox(({ run, avx }) => {
    const r = run('mongo-upgrade-test.sh', { CPUINFO: avx })
    assert.equal(r.status, 0, r.stderr)
    const runs = r.calls.filter((c) => c.startsWith('docker run'))
    assert.deepEqual(runs, [
      'docker run -d --name learnai-upgrade-test-seed -v learnai-upgrade-test_mongo-data:/data/db mongo:4.4',
      ...['5.0', '6.0', '7.0'].map((v) => `docker run -d --name learnai-mongo-upgrade -v learnai-upgrade-test_mongo-data:/data/db mongo:${v}`),
      'docker run -d --name learnai-upgrade-test-check -v learnai-upgrade-test_mongo-data:/data/db mongo:7'
    ])
    assert.ok(r.calls.includes('docker volume create learnai-upgrade-test_mongo-data'))
    assert.match(r.stdout, /OK : données 4\.4 montées en 7\.0/)
    assert.equal(r.calls.at(-1), 'docker volume rm -f learnai-upgrade-test_mongo-data')
  }))

  test('données ou featureCompatibilityVersion incorrectes après la montée : échec, volume supprimé quand même', () => withBox(({ run, avx }) => {
    const r = run('mongo-upgrade-test.sh', { CPUINFO: avx, FAKE_CHECK: 'KO' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /données après la montée de version/)
    assert.equal(r.calls.at(-1), 'docker volume rm -f learnai-upgrade-test_mongo-data')
  }))

  test('étape refusée par mongo-upgrade.sh : échec du test', () => withBox(({ run, avx }) => {
    const r = run('mongo-upgrade-test.sh', { CPUINFO: avx, FAKE_FCV_FAILS: '5.0' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /ÉCHEC : scripts\/mongo-upgrade\.sh/)
    assert.ok(!r.calls.some((c) => c.endsWith('mongo:7')))
  }))

  test('sans AVX : refusé avant tout appel à Docker ; exécuté par la CI et par devpilot-verify.sh (MONGO_UPGRADE_TEST=1)', () => withBox(({ run, noAvx }) => {
    const r = run('mongo-upgrade-test.sh', { CPUINFO: noAvx })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /AVX/)
    assert.equal(r.calls.length, 0)
    assert.match(readFileSync(join(ROOT, '.github/workflows/ci.yml'), 'utf8'), /bash scripts\/mongo-upgrade-test\.sh/)
    const verify = readFileSync(join(ROOT, 'devpilot-verify.sh'), 'utf8')
    assert.match(verify, /case "\$\{MONGO_UPGRADE_TEST:-auto\}"/)
    assert.match(verify, /mongo-upgrade-test\.sh" --supported/)
  }))

  test('--supported (devpilot-verify, MONGO_UPGRADE_TEST=auto) : possible avec Docker accessible + AVX, sinon la raison, sans rien lancer', () => withBox(({ run, avx, noAvx }) => {
    const ok = run('mongo-upgrade-test.sh', { CPUINFO: avx }, ['--supported'])
    assert.equal(ok.status, 0, ok.stderr)
    assert.deepEqual(ok.calls, ['docker info'])
    const denied = run('mongo-upgrade-test.sh', { CPUINFO: avx, FAKE_DOCKER_DENIED: '1' }, ['--supported'])
    assert.notEqual(denied.status, 0)
    assert.match(denied.stderr, /permission refusée/)
    const old = run('mongo-upgrade-test.sh', { CPUINFO: noAvx }, ['--supported'])
    assert.notEqual(old.status, 0)
    assert.match(old.stderr, /AVX/)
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

  test('story #155 : REAL_MONGO_MAVEN_PROJECT=backend (image) = backend/pom.xml seul, bibliothèque déjà installée', () => {
    const dir = mkdtempSync(join(tmpdir(), 'learnai-realmongo-'))
    try {
      const mvn = join(dir, 'mvn')
      writeFileSync(mvn, '#!/usr/bin/env bash\necho "mvn $*" >> "$FAKE_LOG"\n')
      chmodSync(mvn, 0o755)
      const log = join(dir, 'log')
      const run = (project) => spawnSync('bash', [script('real-mongo-tests.sh')], {
        encoding: 'utf8',
        env: { PATH: process.env.PATH, MVN: mvn, FAKE_LOG: log, LEARNAI_TEST_MONGO: 'db.local:27017',
          ...(project ? { REAL_MONGO_MAVEN_PROJECT: project } : {}) }
      })
      const image = run('backend')
      assert.equal(image.status, 0, image.stderr)
      const call = readFileSync(log, 'utf8')
      assert.match(call, /-f \S*\/backend\/pom\.xml test -Dtest=Real\*IntegrationTest,\*RealMongoIntegrationTest/)
      assert.doesNotMatch(call, /-am/)
      rmSync(log)
      assert.equal(run('').status, 0)
      assert.match(readFileSync(log, 'utf8'), /-f \S*\/pom\.xml -pl backend -am test/)
      const invalid = run('other')
      assert.notEqual(invalid.status, 0)
      assert.match(invalid.stderr, /REAL_MONGO_MAVEN_PROJECT invalide/)
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  })

  test('binaires téléchargés vérifiés par SHA-256, exécuté par la CI (4.4 ET 7.0) et par défaut par devpilot-verify.sh (REAL_MONGO=auto)', () => {
    const text = readFileSync(script('real-mongo-tests.sh'), 'utf8')
    const hashes = [...text.matchAll(/MONGO_SHA256=([0-9a-f]+)/g)].map((m) => m[1])
    assert.equal(hashes.length, 7)
    for (const h of hashes) assert.match(h, /^[0-9a-f]{64}$/)
    assert.match(text, /SSL_SHA256_amd64=[0-9a-f]{64}/)
    assert.match(text, /SSL_SHA256_arm64=[0-9a-f]{64}/)
    const ci = readFileSync(join(ROOT, '.github/workflows/ci.yml'), 'utf8')
    assert.match(ci, /REAL_MONGO_VERSION=4\.4 bash scripts\/real-mongo-tests\.sh/)
    assert.match(ci, /REAL_MONGO_VERSION=7\.0 bash scripts\/real-mongo-tests\.sh/)
    const verify = readFileSync(join(ROOT, 'devpilot-verify.sh'), 'utf8')
    assert.match(verify, /REAL_MONGO.*\n.*\n\s*bash "\$ROOT\/scripts\/real-mongo-tests\.sh"/)
    // Par défaut dès que la plate-forme le permet (choix vérifié à blanc), sinon sauté avec la raison.
    assert.match(verify, /case "\$\{REAL_MONGO:-auto\}" in/)
    assert.match(verify, /REAL_MONGO_DRY_RUN=1 bash "\$ROOT\/scripts\/real-mongo-tests\.sh"/)
  })
})

describe('scripts/real-mongo-tests.sh : version et archive selon la plate-forme (MongoDB 7 dès que possible)', () => {
  function plan(env) {
    const dir = mkdtempSync(join(tmpdir(), 'learnai-realmongo-plan-'))
    try {
      const avx = join(dir, 'avx')
      writeFileSync(avx, 'flags\t\t: fpu sse avx avx2\n')
      const noAvx = join(dir, 'no-avx')
      writeFileSync(noAvx, 'flags\t\t: fpu sse sse4_2\n')
      const armV82 = join(dir, 'arm82')
      writeFileSync(armV82, 'Features\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp\n')
      const armV80 = join(dir, 'arm80')
      writeFileSync(armV80, 'Features\t: fp asimd evtstrm crc32 cpuid\n')
      const cpus = { avx, noAvx, armV82, armV80 }
      const r = spawnSync('bash', [script('real-mongo-tests.sh')], {
        encoding: 'utf8',
        env: { PATH: process.env.PATH, REAL_MONGO_DRY_RUN: '1', ...env, CPUINFO: cpus[env.CPUINFO] ?? '/nonexistent' }
      })
      return { ...r, plan: Object.fromEntries(r.stdout.trim().split('\n').filter(Boolean).map((l) => l.split('='))) }
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  }

  test('Linux x86_64 : 7.0 avec AVX (OpenSSL 3, sans libssl1.1), 4.4 sans AVX (libssl1.1)', () => {
    const seven = plan({ REAL_MONGO_OS: 'Linux', REAL_MONGO_ARCH: 'x86_64', CPUINFO: 'avx' })
    assert.equal(seven.status, 0, seven.stderr)
    assert.equal(seven.plan.version, '7.0')
    assert.match(seven.plan.url, /^https:\/\/fastdl\.mongodb\.org\/linux\/mongodb-linux-x86_64-ubuntu2204-7\.0\.\d+\.tgz$/)
    assert.equal(seven.plan['libssl1.1'], 'none')
    const four = plan({ REAL_MONGO_OS: 'Linux', REAL_MONGO_ARCH: 'x86_64', CPUINFO: 'noAvx' })
    assert.equal(four.plan.version, '4.4')
    assert.match(four.plan.url, /debian10-4\.4\.\d+\.tgz$/)
    assert.equal(four.plan['libssl1.1'], 'amd64')
  })

  test('Linux aarch64 : 7.0 si ARMv8.2 (atomics), sinon 4.4 avec libssl1.1 arm64', () => {
    assert.match(plan({ REAL_MONGO_OS: 'Linux', REAL_MONGO_ARCH: 'aarch64', CPUINFO: 'armV82' }).plan.url, /aarch64-ubuntu2204-7\.0/)
    const old = plan({ REAL_MONGO_OS: 'Linux', REAL_MONGO_ARCH: 'arm64', CPUINFO: 'armV80' })
    assert.match(old.plan.url, /aarch64-ubuntu2004-4\.4/)
    assert.equal(old.plan['libssl1.1'], 'arm64')
  })

  test('macOS Intel et Apple Silicon : 7.0 (osx) ; 4.4 imposée = binaire Intel', () => {
    assert.match(plan({ REAL_MONGO_OS: 'Darwin', REAL_MONGO_ARCH: 'arm64' }).plan.url, /\/osx\/mongodb-macos-arm64-7\.0\.\d+\.tgz$/)
    assert.match(plan({ REAL_MONGO_OS: 'Darwin', REAL_MONGO_ARCH: 'x86_64' }).plan.url, /\/osx\/mongodb-macos-x86_64-7\.0/)
    const forced = plan({ REAL_MONGO_OS: 'Darwin', REAL_MONGO_ARCH: 'arm64', REAL_MONGO_VERSION: '4.4' })
    assert.match(forced.plan.url, /mongodb-macos-x86_64-4\.4/)
    assert.equal(forced.plan['libssl1.1'], 'none')
  })

  test('REAL_MONGO_VERSION impose la version ; valeur ou plate-forme inconnue : message explicite', () => {
    assert.equal(plan({ REAL_MONGO_OS: 'Linux', REAL_MONGO_ARCH: 'x86_64', CPUINFO: 'noAvx', REAL_MONGO_VERSION: '7.0' }).plan.version, '7.0')
    const bad = plan({ REAL_MONGO_OS: 'Linux', REAL_MONGO_ARCH: 'x86_64', REAL_MONGO_VERSION: '6.0' })
    assert.notEqual(bad.status, 0)
    assert.match(bad.stderr, /REAL_MONGO_VERSION invalide/)
    const other = plan({ REAL_MONGO_OS: 'FreeBSD', REAL_MONGO_ARCH: 'amd64' })
    assert.notEqual(other.status, 0)
    assert.match(other.stderr, /MONGOD=/)
  })
})
