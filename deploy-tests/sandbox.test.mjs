// Story #61 : conteneur d'exécution Python isolé SANS réseau (exercices de code), dans les deux compose.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, existsSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadCompose, environmentOf, volumesOf } from './lib/compose.mjs'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const read = (path) => readFileSync(join(ROOT, path), 'utf8')

describe('Story #61 : bac à sable des exercices de code', () => {
  for (const file of ['docker-compose.yml', 'docker-compose.devpilot.yml']) {
    test(`${file} : service sandbox isolé, sans réseau joignable, file partagée avec le backend`, () => {
      const { config } = loadCompose(join(ROOT, file), {})
      const { sandbox, backend } = config.services
      assert.ok(sandbox, 'service sandbox')
      assert.equal(sandbox.build.context.replace(/\/$/, '').split('/').pop(), 'sandbox')
      assert.equal(String(sandbox.build.args.RUN_TESTS), 'false')
      assert.equal(String(loadCompose(join(ROOT, file), { RUN_TESTS: 'true' }).config.services.sandbox.build.args.RUN_TESTS), 'true')
      // réseau : uniquement un réseau INTERNE dont il est le seul membre ; aucun port
      assert.deepEqual(sandbox.networks, ['sandbox-isolated'])
      assert.equal(config.networks['sandbox-isolated'].internal, true)
      for (const [name, service] of Object.entries(config.services)) {
        if (name !== 'sandbox') assert.ok(!(service.networks ?? []).includes('sandbox-isolated'), `${name} hors du réseau du bac à sable`)
      }
      assert.equal(sandbox.ports, undefined)
      assert.equal(sandbox.expose, undefined)
      assert.equal(sandbox.network_mode, undefined)
      assert.equal(sandbox.privileged, undefined)
      // durcissement
      assert.equal(sandbox.read_only, true)
      assert.deepEqual(sandbox.cap_drop, ['ALL'])
      assert.equal(sandbox.cap_add, undefined, 'aucune capacité ajoutée (refusé par DevPilot)')
      assert.equal(String(sandbox.user), '1001:1001', 'utilisateur non root')
      assert.ok(sandbox.security_opt.includes('no-new-privileges:true'))
      assert.ok(sandbox.pids_limit > 0 && sandbox.pids_limit <= 128)
      assert.ok(sandbox.mem_limit)
      assert.ok(sandbox.tmpfs.some((t) => t.startsWith('/tmp')))
      // file partagée : même volume nommé, même chemin, déclaré au backend
      const queue = (service) => volumesOf(service).find((v) => v.source === 'sandbox-queue')
      assert.equal(queue(sandbox).target, '/var/lib/learnai-sandbox')
      assert.equal(queue(backend).target, '/var/lib/learnai-sandbox')
      assert.equal(environmentOf(backend).CODE_SANDBOX_DIR, '/var/lib/learnai-sandbox')
      assert.equal(environmentOf(sandbox).CODE_SANDBOX_DIR, '/var/lib/learnai-sandbox')
      assert.equal(environmentOf(backend).CODE_SANDBOX_TIMEOUT, 'PT10S')
      assert.ok('sandbox-queue' in config.volumes)
      // Story #156 : isolation Landlock exigée en recette, signalée (auto) sur la pile de test DevPilot
      assert.equal(environmentOf(sandbox).CODE_SANDBOX_ISOLATION, file === 'docker-compose.yml' ? 'required' : 'auto')
      assert.equal(environmentOf(loadCompose(join(ROOT, file), { CODE_SANDBOX_ISOLATION: 'off' }).config.services.sandbox)
        .CODE_SANDBOX_ISOLATION, 'off')
      if (file === 'docker-compose.yml') {
        assert.equal(sandbox.runtime, 'runc')
        assert.equal(loadCompose(join(ROOT, file), { SANDBOX_RUNTIME: 'runsc' }).config.services.sandbox.runtime, 'runsc')
      } else {
        assert.equal(sandbox.runtime, undefined, 'pile DevPilot : runtime par défaut de l\'hôte')
      }
    })
  }

  test('image : deux étapes, tests facultatifs (RUN_TESTS), santé par battement, serveur en lecture seule', () => {
    const dockerfile = read('sandbox/Dockerfile')
    assert.equal((dockerfile.match(/^FROM /gm) ?? []).length, 2)
    assert.match(dockerfile, /^FROM python:\S+ AS build$/m)
    assert.match(dockerfile, /^ARG RUN_TESTS=false$/m)
    assert.match(dockerfile, /python3 -m unittest discover -s tests/)
    assert.match(dockerfile, /COPY --from=build /)
    assert.match(dockerfile, /^HEALTHCHECK .*\n.*--healthcheck/m)
    assert.match(dockerfile, /chown 1001:1001 \/var\/lib\/learnai-sandbox/)
    assert.match(dockerfile, /^USER 1001:1001$/m)
    assert.match(dockerfile, /CODE_SANDBOX_ISOLATION=auto/)
    assert.match(read('sandbox/.dockerignore'), /__pycache__/)
    for (const file of ['harness.py', 'sandbox_server.py', 'tests/test_sandbox.py']) assert.ok(existsSync(join(ROOT, 'sandbox', file)), file)
  })

  test('backend : dossier de la file créé pour l\'utilisateur app (uid 1001, comme dans l\'image du bac à sable)', () => {
    const dockerfile = read('backend/Dockerfile')
    assert.match(dockerfile, /useradd --system --uid 1001 app/)
    assert.match(dockerfile, /mkdir -p \/var\/lib\/learnai-sandbox && chown app \/var\/lib\/learnai-sandbox && chmod 700/)
  })

  test('devpilot-verify et la CI lancent les tests de sécurité du bac à sable', () => {
    assert.match(read('devpilot-verify.sh'), /python3 -m unittest discover -s "\$ROOT\/sandbox\/tests"/)
    assert.match(read('.github/workflows/ci.yml'), /unittest discover -s sandbox\/tests/)
  })
})
