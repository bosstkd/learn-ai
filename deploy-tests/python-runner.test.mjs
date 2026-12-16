// Story #248 : moteur d'exécution Python isolé (image learnai-python-runner, proxy restreint du socket Docker,
// service runner) dans les deux compose ; scripts de construction et de contrôle ; tableau d'audit relié aux tests.
// Sans Docker : configuration interpolée, faux docker, faux service HTTP.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, existsSync, mkdtempSync, writeFileSync, chmodSync, rmSync } from 'node:fs'
import { spawnSync, spawn } from 'node:child_process'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadCompose, environmentOf, volumesOf } from './lib/compose.mjs'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const read = (path) => readFileSync(join(ROOT, path), 'utf8')
const VERSION = read('python-runner/VERSION').trim()
const IMAGE = `learnai-python-runner:${VERSION}`
const FILES = ['docker-compose.yml', 'docker-compose.devpilot.yml']
const networksOf = (service) => Array.isArray(service.networks) ? service.networks : Object.keys(service.networks ?? {})

describe('Story #248 : moteur d\'exécution Python dans les deux compose', () => {
  test('image versionnée 1.1.0 : même tag pour l\'image, le proxy et le service', () => {
    assert.equal(VERSION, '1.1.0')
    for (const file of FILES) {
      const { services } = loadCompose(join(ROOT, file)).config
      assert.equal(services['python-runner-image'].image, IMAGE, file)
      assert.equal(services['python-runner-image'].build.args.RUNNER_VERSION, VERSION)
      assert.equal(environmentOf(services['docker-proxy']).DOCKER_PROXY_IMAGE, IMAGE)
      assert.equal(environmentOf(services.runner).RUNNER_IMAGE, IMAGE)
      const other = loadCompose(join(ROOT, file), { PYTHON_RUNNER_VERSION: '1.1.1' }).config.services
      assert.equal(environmentOf(other.runner).RUNNER_IMAGE, 'learnai-python-runner:1.1.1')
      assert.equal(environmentOf(other['docker-proxy']).DOCKER_PROXY_IMAGE, 'learnai-python-runner:1.1.1')
    }
    assert.match(read('runner-service/src/main/resources/application.yml'), new RegExp(`RUNNER_IMAGE:${IMAGE}`))
    assert.match(read('docker-proxy/proxy.py'), new RegExp(`DEFAULT_IMAGE = "${IMAGE}"`))
  })

  for (const file of FILES) {
    test(`${file} : seul docker-proxy a le socket Docker (recette), ni le backend ni web ; réseaux internes`, () => {
      const { config } = loadCompose(join(ROOT, file))
      const { services, networks } = config
      for (const [name, service] of Object.entries(services)) {
        const socket = volumesOf(service).filter((v) => v.source.includes('docker.sock') || v.target.includes('docker.sock'))
        if (name === 'docker-proxy' && file === 'docker-compose.yml') {
          assert.deepEqual(socket, [{ source: '/var/run/docker.sock', target: '/var/run/docker.sock', readOnly: true }])
        } else {
          assert.deepEqual(socket, [], `${file} : ${name} n'a pas accès au socket Docker`)
        }
        const env = environmentOf(service)
        assert.equal(env.DOCKER_HOST, undefined, `${name} : DOCKER_HOST`)
        assert.equal(service.privileged, undefined)
      }
      for (const name of ['runner-api', 'runner-docker', 'runner-image-check']) {
        assert.equal(networks[name].internal, true, `${name} interne`)
      }
      const members = (net) => Object.entries(services).filter(([, s]) => networksOf(s).includes(net)).map(([n]) => n).sort()
      assert.deepEqual(members('runner-docker'), ['docker-proxy', 'runner'])
      assert.deepEqual(members('runner-api'), ['backend', 'runner'])
      assert.deepEqual(members('runner-image-check'), ['python-runner-image'])
      assert.deepEqual(networksOf(services['docker-proxy']), ['runner-docker'])
      assert.deepEqual(networksOf(services.runner).sort(), ['runner-api', 'runner-docker'])
      assert.ok(!networksOf(services.web).some((n) => n.startsWith('runner')), 'web (Nginx) hors des réseaux du moteur')
      for (const name of ['runner', 'docker-proxy', 'python-runner-image']) {
        assert.equal(services[name].ports, undefined, `${name} : aucun port publié`)
        assert.equal(services[name].read_only, true)
        assert.deepEqual(services[name].cap_drop, ['ALL'])
        assert.ok(services[name].security_opt.includes('no-new-privileges:true'))
      }
      assert.deepEqual(services.runner.expose, ['8090'])
      assert.equal(environmentOf(services.runner).RUNNER_DOCKER_URL, 'http://docker-proxy:2375')
      assert.equal(environmentOf(services.runner).RUNNER_MAX_CONCURRENT, '4')
      assert.equal(environmentOf(services.runner).RUNNER_QUEUE_WAIT, 'PT5S')
      assert.equal(environmentOf(services.runner).RUNNER_TIMEOUT, 'PT10S')
      assert.deepEqual(volumesOf(services.runner), [{ source: 'runner-state', target: '/var/lib/learnai-runner', readOnly: false }])
      assert.equal(services.runner.depends_on['docker-proxy'].condition, 'service_healthy')
      assert.equal(services.runner.depends_on['python-runner-image'].condition, 'service_completed_successfully')
      // contrôle de l'image : mêmes limites que les conteneurs d'exécution
      const check = services['python-runner-image']
      assert.equal(String(check.user), '65534:65534')
      assert.equal(check.pids_limit, 64)
      assert.equal(check.mem_limit, '256m')
      assert.equal(check.memswap_limit, '256m')
      assert.equal(Number(check.cpus), 0.5)
      assert.deepEqual(check.tmpfs, ['/tmp:size=64m'])
      assert.deepEqual(check.command, ["print('ok')"])
      assert.equal(check.restart, 'no')
    })
  }

  test('images : Python 3.12 slim non root, bibliothèques figées, proxy et service en deux étapes', () => {
    const runner = read('python-runner/Dockerfile')
    assert.match(runner, /^FROM python:3\.12-slim$/m)
    assert.match(runner, /^USER 65534:65534$/m)
    assert.match(runner, /pip install --no-cache-dir --no-deps .*requirements\.txt/)
    const pins = read('python-runner/requirements.txt').split('\n').filter((l) => l && !l.startsWith('#'))
    for (const name of ['numpy', 'pandas', 'scikit-learn']) assert.ok(pins.some((l) => l.startsWith(`${name}==`)), name)
    for (const line of pins) assert.match(line, /^[\w.-]+==\d[\w.]*$/, line)
    for (const dockerfile of ['docker-proxy/Dockerfile', 'runner-service/Dockerfile']) {
      const text = read(dockerfile)
      assert.equal((text.match(/^FROM /gm) ?? []).length, 2, dockerfile)
      assert.match(text, /^ARG RUN_TESTS=false$/m)
      assert.match(text, /^HEALTHCHECK /m)
    }
    assert.match(read('runner-service/Dockerfile'), /^USER runner$/m)
    assert.doesNotMatch(read('runner-service/Dockerfile'), /docker\.sock/)
  })
})

describe('scripts du moteur d\'exécution', () => {
  function fakeDocker(dir, body = 'echo "$@" >> "$FAKE_LOG"; [ "$1" = image ] && exit 1; exit 0') {
    const path = join(dir, 'docker')
    writeFileSync(path, `#!/usr/bin/env bash\n${body}\n`)
    chmodSync(path, 0o755)
    return path
  }

  test('build-python-runner.sh construit le tag de python-runner/VERSION', () => {
    const dir = mkdtempSync(join(tmpdir(), 'learnai-runner-'))
    try {
      const log = join(dir, 'calls.log')
      const r = spawnSync('bash', [join(ROOT, 'scripts/build-python-runner.sh'), '--run-tests'], {
        encoding: 'utf8', env: { ...process.env, DOCKER: fakeDocker(dir), FAKE_LOG: log } })
      assert.equal(r.status, 0, r.stderr)
      const calls = readFileSync(log, 'utf8')
      assert.match(calls, new RegExp(`build --build-arg RUN_TESTS=true --build-arg RUNNER_VERSION=${VERSION} .* -t ${IMAGE} \\S+python-runner`))
      assert.equal(spawnSync('bash', [join(ROOT, 'scripts/build-python-runner.sh'), '--bad'], { encoding: 'utf8' }).status, 2)
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  })

  test('python-runner-isolation-tests.sh --supported donne la raison quand Docker manque', () => {
    const r = spawnSync('/bin/bash', [join(ROOT, 'scripts/python-runner-isolation-tests.sh'), '--supported'], {
      encoding: 'utf8', env: { ...process.env, PATH: '/nonexistent' } })
    assert.notEqual(r.status, 0)
    assert.match(r.stdout, /docker absent/)
  })

  async function withService(handler, fn) {
    const server = createServer(handler)
    await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve))
    try {
      return await fn(server.address().port)
    } finally {
      server.close()
    }
  }

  function smoke(port, env = {}) {
    return new Promise((resolve) => {
      const child = spawn('bash', [join(ROOT, 'scripts/python-runner-smoke.sh')], {
        env: { ...process.env, RUNNER_EXEC: '', RUNNER_HOST: '127.0.0.1', RUNNER_PORT: String(port), ...env } })
      let out = ''
      child.stdout.on('data', (d) => { out += d })
      child.stderr.on('data', (d) => { out += d })
      child.on('close', (status) => resolve({ status, out }))
    })
  }

  function service({ docker = 'UP', run = { status: 'OK', exitCode: 0, stdout: 'ok\n' } } = {}) {
    const seen = []
    const handler = (req, res) => {
      let body = ''
      req.on('data', (d) => { body += d })
      req.on('end', () => {
        seen.push(`${req.method} ${req.url} ${body}`)
        res.setHeader('Content-Type', 'application/json')
        if (req.url === '/api/health') res.end(JSON.stringify({ status: 'UP', docker, image: IMAGE }))
        else if (req.url === '/api/runs' && req.method === 'POST') res.end(JSON.stringify(run))
        else { res.statusCode = 404; res.end('{}') }
      })
    }
    return { seen, handler }
  }

  test('python-runner-smoke.sh : santé verte puis print(\'ok\') réussi', async () => {
    const { seen, handler } = service()
    const r = await withService(handler, (port) => smoke(port))
    assert.equal(r.status, 0, r.out)
    assert.match(r.out, /santé verte/)
    assert.match(r.out, /print\('ok'\) exécuté/)
    assert.ok(seen.includes(`POST /api/runs {"code":"print('ok')"}`), seen.join('\n'))
  })

  test('python-runner-smoke.sh échoue si le moteur Docker est injoignable ou si l\'exécution échoue', async () => {
    let r = await withService(service({ docker: 'UNAVAILABLE' }).handler, (port) => smoke(port))
    assert.notEqual(r.status, 0)
    assert.match(r.out, /proxy du socket Docker ou moteur injoignable/)
    r = await withService(service({ run: { status: 'RUNNER_UNAVAILABLE' } }).handler, (port) => smoke(port))
    assert.notEqual(r.status, 0)
    r = await withService(service({ docker: 'UNAVAILABLE' }).handler, (port) => smoke(port, { RUNNER_EXPECT_DOCKER: '0' }))
    assert.equal(r.status, 0, r.out)
    r = await smoke(1)
    assert.notEqual(r.status, 0)
  })

  test('docker-smoke-test.sh contrôle le moteur en recette (exécution) et sur la pile DevPilot (santé)', () => {
    const script = read('scripts/docker-smoke-test.sh')
    assert.match(script, /runner_checks "\$PROJECT" docker-compose\.yml "recette runner" 1/)
    assert.match(script, /runner_checks "\$PROJECT-devpilot" docker-compose\.devpilot\.yml "devpilot runner" 0/)
  })
})

describe('tableau d\'audit de #61 (docs/08-audit-exercice-pratique.md)', () => {
  const doc = read('docs/08-audit-exercice-pratique.md')

  test('couvre le modèle, l\'évaluation, l\'éditeur, l\'énoncé bilingue, Copier, les codes d\'erreur et CourseProgress', () => {
    assert.match(doc, /\| Domaine \| Livré \| Manquant \| À réutiliser \| Tests existants \|/)
    for (const row of ['Modèle d\'exercice', 'Évaluation actuelle', 'Rendu de l\'éditeur', 'Énoncé bilingue (#130)',
      'Bouton Copier (#106/#107)', 'Codes d\'erreur (#117)', 'CourseProgress']) {
      assert.match(doc, new RegExp(`^\\| ${row.replace(/[()/#]/g, '\\$&')} \\|`, 'm'), row)
    }
    assert.match(read('docs/README.md'), /08-audit-exercice-pratique\.md/)
  })

  test('chaque exigence de la story est reliée à au moins un test qui existe', () => {
    const tables = doc.split('\n').filter((l) => l.startsWith('| ') && !l.startsWith('| ---'))
    const cited = [...doc.matchAll(/`((?:backend|frontend|runner-service|python-runner|docker-proxy|sandbox|deploy-tests)\/[^`]+\.(?:java|js|mjs|py))`/g)].map((m) => m[1])
    assert.ok(cited.length > 20)
    for (const path of cited) assert.ok(existsSync(join(ROOT, path)), `test cité absent : ${path}`)
    // toutes les tables d'exigences (#248, puis #251), sans leurs lignes d'en-tête
    const requirements = tables.slice(tables.findIndex((l) => l.startsWith('| Exigence')) + 1)
      .filter((l) => !l.startsWith('| Exigence'))
    assert.ok(requirements.length >= 14, 'toutes les exigences de la story')
    for (const row of requirements) assert.match(row, /`[^`]+\.(java|js|mjs|py)`/, `exigence sans test : ${row}`)
    for (const keyword of ['50 exécutions', 'tmpfs 64 Mo', '10 s', 'MEMORY_LIMIT', 'OUTPUT_TRUNCATED', 'fork bomb',
      'exec, volume, privileged', 'RUNNER_BUSY', 'learnai-python-runner:1.1.0', 'print(\'ok\')',
      // story #251
      'jeton', 'faux succès', 'Réussite enregistrée une fois', 'service coupé']) {
      assert.ok(requirements.some((r) => r.includes(keyword)), keyword)
    }
  })
})

describe('vérification et CI', () => {
  test('devpilot-verify.sh et la CI lancent les tests du moteur (Java, image, proxy)', () => {
    const verify = read('devpilot-verify.sh')
    assert.match(verify, /-pl prose-markdown,backend,runner-service verify/)
    assert.match(verify, /python3 -m unittest discover -s "\$ROOT\/python-runner\/tests"/)
    assert.match(verify, /python3 -m unittest discover -s "\$ROOT\/docker-proxy\/tests"/)
    assert.match(verify, /python-runner-isolation-tests\.sh/)
    const ci = read('.github/workflows/ci.yml')
    assert.match(ci, /bash scripts\/python-runner-isolation-tests\.sh/)
    assert.match(ci, /runner-service/)
    assert.match(read('pom.xml'), /<module>runner-service<\/module>/)
  })
})
