// Story #46 : déploiement conteneurisé en une commande, tests Java et Vitest passés AVANT la construction des
// images (scripts/pre-build-tests.sh appelé par scripts/deploy.sh ; job CI « images » dépendant des tests).
// Sans Docker : `docker`, `mvn` et `npm` sont des doubles qui journalisent leurs appels.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, writeFileSync, chmodSync, rmSync, readFileSync, existsSync, mkdirSync, symlinkSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadCompose } from './lib/compose.mjs'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const script = (name) => join(ROOT, 'scripts', name)
const read = (path) => readFileSync(join(ROOT, path), 'utf8')

function withBox(fn) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-prebuild-'))
  const bin = join(dir, 'bin')
  mkdirSync(bin)
  const log = join(dir, 'calls.log')
  const fake = (name, body = '') => {
    const path = join(bin, name)
    writeFileSync(path, `#!/usr/bin/env bash\necho "${name} $* @ $(pwd)" >> "${log}"\n${body}\nexit 0\n`)
    chmodSync(path, 0o755)
  }
  fake('docker', 'case "$*" in "compose build"*) [ "${FAKE_DOCKER_BUILD_FAILS:-0}" = "1" ] && exit 1 ;; esac\n'
    + 'case "$*" in "compose build"*|"compose up"*) echo "RUN_TESTS=${RUN_TESTS:-} $*" >> "' + log + '.env" ;; esac')
  fake('mvn', '[ "${FAKE_MVN_FAILS:-0}" = "1" ] && exit 1')
  fake('npm', 'case "$*" in test*) [ "${FAKE_NPM_TEST_FAILS:-0}" = "1" ] && exit 1 ;; esac')
  // Story #153 : versions des outils de l'hôte (deploy.sh choisit où lancer les tests).
  fake('java', 'echo "openjdk version \\"${FAKE_JAVA_VERSION:-17.0.12}\\" 2024-07-16" >&2')
  fake('node', 'echo "v${FAKE_NODE_VERSION:-22.11.0}"')
  const avx = join(dir, 'cpuinfo')
  writeFileSync(avx, 'flags\t\t: fpu avx avx2\n')
  const run = (name, env = {}, args = [], path = `${bin}:/usr/bin:/bin`) => {
    const r = spawnSync(process.env.BASH_BIN ?? '/bin/bash', [script(name), ...args], {
      encoding: 'utf8',
      env: { PATH: path, DOCKER: join(bin, 'docker'), CPUINFO: avx, ENV_FILE: join(dir, 'absent'), SANDBOX_HOST_CHECK: 'true', ...env }
    })
    const builds = existsSync(log + '.env') ? readFileSync(log + '.env', 'utf8').trim().split('\n') : []
    return { ...r, builds, calls: existsSync(log) ? readFileSync(log, 'utf8').trim().split('\n') : [] }
  }
  // PATH sans les outils de test (seulement ceux qu'utilisent les scripts) : le vrai Java/Maven/Node n'est jamais vu.
  let bareCount = 0
  const bare = (without) => {
    const isolated = join(dir, `bare-${++bareCount}`)
    mkdirSync(isolated)
    for (const tool of ['bash', 'sh', 'dirname', 'sed', 'grep', 'head', 'tail', 'tr', 'cat', 'date', 'seq', 'mkdir',
      'chmod', 'rm', 'printf']) {
      const found = spawnSync('bash', ['-c', `command -v ${tool}`], { encoding: 'utf8' }).stdout.trim()
      if (found.startsWith('/')) symlinkSync(found, join(isolated, tool))
    }
    for (const tool of ['docker', 'mvn', 'npm', 'java', 'node'].filter((t) => !without.includes(t))) {
      symlinkSync(join(bin, tool), join(isolated, tool))
    }
    return isolated
  }
  try {
    fn({ run, dir, bin, bare })
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

describe('scripts/pre-build-tests.sh', () => {
  test('tests Java (réacteur racine) puis npm ci et Vitest dans frontend/', () => withBox(({ run }) => {
    const r = run('pre-build-tests.sh')
    assert.equal(r.status, 0, r.stderr)
    assert.deepEqual(r.calls, [
      `mvn -B -q -pl prose-markdown,backend test @ ${ROOT}`,
      `npm ci --no-audit --no-fund @ ${join(ROOT, 'frontend')}`,
      `npm test @ ${join(ROOT, 'frontend')}`
    ])
    assert.match(r.stdout, /tests Java et Vitest réussis/)
  }))

  test('échec des tests Java : arrêt immédiat, Vitest non lancé', () => withBox(({ run }) => {
    const r = run('pre-build-tests.sh', { FAKE_MVN_FAILS: '1' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /ÉCHEC des tests Java/)
    assert.equal(r.calls.filter((c) => c.startsWith('npm')).length, 0)
  }))

  test('échec de Vitest : code non nul', () => withBox(({ run }) => {
    const r = run('pre-build-tests.sh', { FAKE_NPM_TEST_FAILS: '1' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /ÉCHEC des tests Vitest/)
  }))

  test('outil absent : refus explicite (jamais de tests sautés en silence)', () => withBox(({ run, dir }) => {
    // PATH isolé : seulement bash et dirname (le vrai Maven de la machine ne doit jamais être lancé ici).
    const isolated = join(dir, 'isolated')
    mkdirSync(isolated)
    for (const tool of ['bash', 'dirname']) {
      const found = spawnSync('bash', ['-c', `command -v ${tool}`], { encoding: 'utf8' }).stdout.trim()
      symlinkSync(found, join(isolated, tool))
    }
    const r = run('pre-build-tests.sh', {}, [], isolated)
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /mvn introuvable/)
    assert.match(r.stderr, /--skip-tests/)
    assert.deepEqual(r.calls, [])
  }))
})

describe('scripts/deploy.sh : tests avant construction des images', () => {
  test('par défaut : scripts/pre-build-tests.sh puis docker compose up -d --build', () => withBox(({ run }) => {
    const r = run('deploy.sh')
    assert.equal(r.status, 0, r.stderr)
    const firstDocker = r.calls.findIndex((c) => c.startsWith('docker'))
    const lastTest = r.calls.findLastIndex((c) => c.startsWith('npm test'))
    assert.ok(lastTest >= 0 && firstDocker > lastTest, r.calls.join('\n'))
    assert.ok(r.calls.some((c) => c.startsWith('docker compose up -d --build')), r.calls.join('\n'))
  }))

  test('tests en échec : code 5, aucune commande Docker', () => withBox(({ run }) => {
    const r = run('deploy.sh', { PRE_BUILD_TESTS: 'false' })
    assert.equal(r.status, 5)
    assert.match(r.stderr, /aucune image construite/)
    assert.equal(r.calls.filter((c) => c.startsWith('docker')).length, 0)
    const viaScript = run('deploy.sh', { FAKE_NPM_TEST_FAILS: '1' })
    assert.equal(viaScript.status, 5)
    assert.equal(viaScript.calls.filter((c) => c.startsWith('docker')).length, 0)
  }))

  test('--skip-tests / DEPLOY_SKIP_TESTS=1 : ATTENTION, aucun test lancé', () => withBox(({ run }) => {
    for (const [env, args] of [[{}, ['--skip-tests']], [{ DEPLOY_SKIP_TESTS: '1' }, []]]) {
      const r = run('deploy.sh', { PRE_BUILD_TESTS: 'false', ...env }, args)
      assert.equal(r.status, 0, r.stderr)
      assert.match(r.stdout, /SAUTÉS/)
      assert.ok(r.calls.some((c) => c.startsWith('docker compose up -d --build')))
      assert.equal(r.calls.filter((c) => c.startsWith('mvn') || c.startsWith('npm')).length, 0)
    }
  }))
})

describe('Story #153 : tests dans les images quand l\'hôte n\'a pas les outils', () => {
  test('hôte outillé (Java 17, Maven, Node.js 22) : tests sur l\'hôte, images construites sans RUN_TESTS', () =>
    withBox(({ run, bare }) => {
      const r = run('deploy.sh', {}, [], bare([]))
      assert.equal(r.status, 0, r.stderr)
      assert.ok(r.calls.some((c) => c.startsWith('npm test')), r.calls.join('\n'))
      assert.equal(r.calls.filter((c) => c.startsWith('docker compose build')).length, 0)
      assert.deepEqual(r.builds.map((b) => b.split(' ')[0]), ['RUN_TESTS='])
    }))

  for (const [why, without, env, shown] of [
    ['sans Maven', ['mvn'], {}, /Maven/],
    ['sans Node.js', ['node', 'npm'], {}, /Node\.js 22/],
    ['Java trop ancien', [], { FAKE_JAVA_VERSION: '11.0.2' }, /Java 17 \(trouvé : 11\)/],
    ['Node.js trop ancien', [], { FAKE_NODE_VERSION: '18.19.0' }, /Node\.js 22 \(trouvé : 18\)/]
  ]) {
    test(`${why} : tests DANS la construction des images (RUN_TESTS=true), puis démarrage`, () =>
      withBox(({ run, bare }) => {
        const r = run('deploy.sh', env, [], bare(without))
        assert.equal(r.status, 0, r.stderr)
        assert.match(r.stdout, shown)
        assert.match(r.stdout, /DANS la construction/)
        assert.equal(r.calls.filter((c) => c.startsWith('mvn') || c.startsWith('npm')).length, 0)
        const build = r.calls.findIndex((c) => c.startsWith('docker compose build backend web'))
        const up = r.calls.findIndex((c) => c.startsWith('docker compose up -d --build'))
        assert.ok(build >= 0 && up > build, r.calls.join('\n'))
        assert.deepEqual(r.builds, ['RUN_TESTS=true compose build backend web',
          'RUN_TESTS=true compose up -d --build'])
      }))
  }

  test('tests en échec dans les images : code 5, rien n\'est démarré', () => withBox(({ run, bare }) => {
    const r = run('deploy.sh', { FAKE_DOCKER_BUILD_FAILS: '1' }, [], bare(['mvn']))
    assert.equal(r.status, 5)
    assert.match(r.stderr, /aucune image construite/)
    assert.equal(r.calls.filter((c) => c.startsWith('docker compose up')).length, 0)
  }))

  test('--tests-in-images force les images ; --tests-on-host refuse sans outils (code 5)', () =>
    withBox(({ run, bare }) => {
      const forced = run('deploy.sh', {}, ['--tests-in-images'], bare([]))
      assert.equal(forced.status, 0, forced.stderr)
      assert.equal(forced.calls.filter((c) => c.startsWith('mvn') || c.startsWith('npm')).length, 0)
      assert.ok(forced.calls.some((c) => c.startsWith('docker compose build backend web')))
      const viaEnv = run('deploy.sh', { DEPLOY_TESTS: 'images' }, [], bare([]))
      assert.ok(viaEnv.calls.some((c) => c.startsWith('docker compose build backend web')))

      const refused = run('deploy.sh', {}, ['--tests-on-host'], bare(['mvn']))
      assert.equal(refused.status, 5)
      assert.match(refused.stderr, /outils absents : Maven/)
      // journal commun aux appels de cette boîte : seuls les appels de ce lancement comptent
      assert.equal(refused.calls.slice(viaEnv.calls.length).filter((c) => c.startsWith('docker')).length, 0)

      const unknown = run('deploy.sh', { DEPLOY_TESTS: 'nowhere' }, [], bare([]))
      assert.equal(unknown.status, 2)
    }))

  test('--skip-tests prime : ni tests ni RUN_TESTS', () => withBox(({ run, bare }) => {
    const r = run('deploy.sh', {}, ['--skip-tests'], bare(['mvn', 'node', 'npm']))
    assert.equal(r.status, 0, r.stderr)
    assert.equal(r.calls.filter((c) => c.startsWith('docker compose build')).length, 0)
    assert.deepEqual(r.builds, ['RUN_TESTS= compose up -d --build'])
  }))
})

describe('Story #153 : étape de test facultative des Dockerfiles (RUN_TESTS)', () => {
  test('backend : RUN_TESTS=false par défaut, tests Java avant l\'empaquetage en mode strict', () => {
    const file = read('backend/Dockerfile')
    assert.match(file, /^ARG RUN_TESTS=false$/m)
    const test = file.indexOf('mvn -B -q -f backend/pom.xml test')
    const pkg = file.indexOf('-Dmaven.test.skip=true package')
    assert.ok(test > 0 && pkg > test)
    assert.match(file, /if \[ "\$RUN_TESTS" = "true" \]/)
    assert.match(file, /LEARNAI_TRIAGE_STRICT=1 mvn -B -q -f prose-markdown\/pom.xml test/)
    // fichiers hors backend/ lus par les tests : copiés et autorisés par la liste blanche
    // (story #155 : frontend/ entier est dans la liste blanche du contexte racine, commun avec l'image web)
    const ignore = read('.dockerignore').split('\n')
    for (const path of ['frontend/src/locales/error-codes.json', 'scripts/course-review.py']) {
      assert.match(file, new RegExp(`COPY ${path} ${path}`))
      assert.ok(ignore.includes(`!${path}`) || ignore.includes(`!${path.split('/')[0]}`), path)
    }
  })

  test('backend : seuls ces deux fichiers sont lus hors de backend/ par les tests Java', () => {
    const out = spawnSync('grep', ['-rhoE', '"\\.\\./[^"]+"', join(ROOT, 'backend/src/test')], { encoding: 'utf8' })
    const paths = [...new Set(out.stdout.trim().split('\n').filter(Boolean).map((p) => p.slice(4, -1)))].sort()
    assert.deepEqual(paths, ['frontend/src/locales/error-codes.json', 'scripts/course-review.py'])
  })

  test('front : RUN_TESTS=false par défaut, Vitest avant le build, AUCUN test sauté (story #155)', () => {
    const file = read('frontend/Dockerfile')
    assert.match(file, /^ARG RUN_TESTS=false$/m)
    const test = file.indexOf('&& npm test;')
    const build = file.indexOf('npm run build')
    assert.ok(test > 0 && build > test)
    assert.doesNotMatch(read('frontend/tests/markdown.test.js'), /LEARNAI_TESTS_IN_IMAGE/)
  })

  test('compose (recette et devpilot) : RUN_TESTS transmis aux deux images, false par défaut', () => {
    for (const file of ['docker-compose.yml', 'docker-compose.devpilot.yml']) {
      for (const [env, expected] of [[{}, 'false'], [{ RUN_TESTS: 'true' }, 'true']]) {
        const { config } = loadCompose(join(ROOT, file), env)
        for (const service of ['backend', 'web']) {
          assert.equal(String(config.services[service].build.args.RUN_TESTS), expected, `${file} ${service}`)
        }
      }
    }
  })
})

describe('Story #46 : critères d\'acceptation de la configuration', () => {
  test('CI : les images ne sont construites qu\'après les tests JUnit et Vitest', () => {
    const { jobs } = loadCompose(join(ROOT, '.github/workflows/ci.yml')).config
    assert.ok(jobs.images.needs.includes('backend'))
    assert.ok(jobs.images.needs.includes('frontend'))
    assert.match(jobs.backend.steps.map((s) => s.run ?? '').join('\n'), /mvn -B -pl prose-markdown,backend verify/)
    assert.ok(jobs.frontend.steps.some((s) => s.run === 'npm test'))
  })

  test('Dockerfiles multi-étapes du front et de l\'API', () => {
    for (const file of ['frontend/Dockerfile', 'backend/Dockerfile']) {
      assert.ok((read(file).match(/^FROM /gm) ?? []).length >= 2, file)
      assert.match(read(file), /AS build/)
    }
  })

  test('docker compose : web (HTTPS), backend et MongoDB avec volume persistant, sans étape manuelle', () => {
    const { config } = loadCompose(join(ROOT, 'docker-compose.yml'), {})
    assert.ok(config.services.web && config.services.backend && config.services.mongo)
    assert.ok(config.volumes['mongo-data'] !== undefined)
    assert.ok(config.services.mongo.volumes.some((v) => String(v.source ?? v).startsWith('mongo-data')))
    assert.equal(String(config.services.web.environment.TLS_ENABLED), 'true')
  })

  test('Nginx : /api relayé vers Spring Boot, fichiers statiques en cache long', () => {
    const conf = read('frontend/nginx/locations.conf')
    assert.match(conf, /location \/api\/ \{[^}]*proxy_pass http:\/\/backend:8080;/s)
    assert.match(conf, /location \/assets\/ \{[^}]*expires 1y;[^}]*immutable/s)
    assert.match(read('frontend/nginx/https.conf'), /listen 8443 ssl/)
  })
})
