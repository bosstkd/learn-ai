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
  fake('docker')
  fake('mvn', '[ "${FAKE_MVN_FAILS:-0}" = "1" ] && exit 1')
  fake('npm', 'case "$*" in test*) [ "${FAKE_NPM_TEST_FAILS:-0}" = "1" ] && exit 1 ;; esac')
  const avx = join(dir, 'cpuinfo')
  writeFileSync(avx, 'flags\t\t: fpu avx avx2\n')
  const run = (name, env = {}, args = [], path = `${bin}:/usr/bin:/bin`) => {
    const r = spawnSync(process.env.BASH_BIN ?? '/bin/bash', [script(name), ...args], {
      encoding: 'utf8',
      env: { PATH: path, DOCKER: join(bin, 'docker'), CPUINFO: avx, ENV_FILE: join(dir, 'absent'), ...env }
    })
    return { ...r, calls: existsSync(log) ? readFileSync(log, 'utf8').trim().split('\n') : [] }
  }
  try {
    fn({ run, dir, bin })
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
