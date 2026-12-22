// Story #248 : moteur d'exécution Python isolé (image learnai-python-runner, proxy restreint du socket Docker,
// service runner) dans les deux compose ; scripts de construction et de contrôle ; tableau d'audit relié aux tests.
// Sans Docker : configuration interpolée, faux docker, faux service HTTP.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, existsSync, mkdtempSync, writeFileSync, chmodSync, rmSync, mkdirSync } from 'node:fs'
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
  test('image versionnée 1.8.0 : même tag pour l\'image, le proxy et le service', () => {
    assert.equal(VERSION, '1.8.0')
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
      assert.deepEqual(volumesOf(services.runner), [
        { source: 'runner-state', target: '/var/lib/learnai-runner', readOnly: false },
        { source: 'runner-secret', target: '/run/learnai-runner-secret', readOnly: true }])
      assert.equal(services.runner.depends_on['docker-proxy'].condition, 'service_healthy')
      assert.equal(services.runner.depends_on['python-runner-image'].condition, 'service_healthy')
      // contrôle de l'image : mêmes limites que les conteneurs d'exécution
      const check = services['python-runner-image']
      assert.equal(String(check.user), '65534:65534')
      assert.equal(check.pids_limit, 64)
      assert.equal(check.mem_limit, '256m')
      assert.equal(check.memswap_limit, '256m')
      assert.equal(Number(check.cpus), 0.5)
      assert.deepEqual(check.tmpfs, ['/tmp:size=64m'])
      assert.equal(check.command.length, 1)
      assert.match(check.command[0], /print\('ok', flush=True\)/)
      assert.equal(check.restart, 'unless-stopped')
    })

    test(`story #254 : ${file} : jeton partagé backend -> runner sur le volume runner-secret`, () => {
      const { services, volumes } = loadCompose(join(ROOT, file)).config
      const backend = environmentOf(services.backend)
      const runner = environmentOf(services.runner)
      assert.equal(backend.PYTHON_RUNNER_TOKEN_FILE, '/var/lib/learnai-runner-secret/token')
      assert.equal(backend.PYTHON_RUNNER_TOKEN, '')
      assert.equal(runner.RUNNER_API_TOKEN_FILE, '/run/learnai-runner-secret/token')
      assert.equal(runner.RUNNER_API_TOKEN_REQUIRED, 'true')
      assert.ok(volumesOf(services.backend).some((v) => v.source === 'runner-secret'
        && v.target === '/var/lib/learnai-runner-secret' && !v.readOnly))
      assert.ok('runner-secret' in volumes)
      const members = Object.entries(services).filter(([, s]) => volumesOf(s).some((v) => v.source === 'runner-secret'))
        .map(([n]) => n).sort()
      assert.deepEqual(members, ['backend', 'runner'], 'seuls le backend et runner voient le jeton')
      // un jeton fourni par .env est transmis aux DEUX services
      const given = loadCompose(join(ROOT, file), { PYTHON_RUNNER_TOKEN: 'x'.repeat(40) }).config.services
      assert.equal(environmentOf(given.backend).PYTHON_RUNNER_TOKEN, 'x'.repeat(40))
      assert.equal(environmentOf(given.runner).RUNNER_API_TOKEN, 'x'.repeat(40))
    })

    test(`story #254 : ${file} : aucun service ne s'arrête (compatible « docker compose up --wait »)`, () => {
      const { services } = loadCompose(join(ROOT, file)).config
      for (const [name, service] of Object.entries(services)) {
        if (service.profiles) continue
        assert.notEqual(service.restart, 'no', `${name} : restart "no"`)
        for (const [dep, rule] of Object.entries(service.depends_on ?? {})) {
          assert.notEqual(rule.condition, 'service_completed_successfully', `${name} -> ${dep}`)
        }
      }
      const check = services['python-runner-image']
      assert.deepEqual(check.healthcheck.test.slice(0, 3), ['CMD', 'python3', '-I'])
      assert.match(check.healthcheck.test[4], /learnai-runner-image-ready/)
      assert.match(check.command[0], /learnai-runner-image-ready/)
      assert.match(check.command[0], /signal\.SIGTERM/)
    })
  }

  test('story #254 : la commande du contrôle de l\'image tourne vraiment (run.py) : ok, prête, arrêt par SIGTERM', async () => {
    const { services } = loadCompose(join(ROOT, 'docker-compose.yml')).config
    const code = services['python-runner-image'].command[0].replaceAll('/tmp/learnai-runner-image-ready', '__READY__')
    const dir = mkdtempSync(join(tmpdir(), 'runner-image-'))
    const ready = join(dir, 'ready')
    try {
      const child = spawn('python3', ['-I', '-B', join(ROOT, 'python-runner/run.py'), code.replaceAll('__READY__', ready)])
      let out = ''
      child.stdout.on('data', (d) => { out += d })
      for (let i = 0; i < 100 && !existsSync(ready); i++) await new Promise((r) => setTimeout(r, 50))
      assert.ok(existsSync(ready), 'fichier « prête » écrit')
      assert.equal(out, 'ok\n')
      const health = spawnSync('python3', ['-I', '-c', services['python-runner-image'].healthcheck.test[4]
        .replaceAll('/tmp/learnai-runner-image-ready', ready)])
      assert.equal(health.status, 0, 'healthcheck vert')
      const status = await new Promise((resolve) => { child.on('close', resolve); child.kill('SIGTERM') })
      assert.equal(status, 0, 'SIGTERM => arrêt propre')
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  })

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

  const SMOKE_TOKEN = 's'.repeat(40)
  const tokenDir = mkdtempSync(join(tmpdir(), 'runner-token-'))
  const TOKEN_FILE = join(tokenDir, 'token')
  writeFileSync(TOKEN_FILE, `${SMOKE_TOKEN}\n`)

  function smoke(port, env = {}) {
    return new Promise((resolve) => {
      const child = spawn('bash', [join(ROOT, 'scripts/python-runner-smoke.sh')], {
        env: { ...process.env, RUNNER_EXEC: '', RUNNER_HOST: '127.0.0.1', RUNNER_PORT: String(port),
          RUNNER_TOKEN_FILE: TOKEN_FILE, ...env } })
      let out = ''
      child.stdout.on('data', (d) => { out += d })
      child.stderr.on('data', (d) => { out += d })
      child.on('close', (status) => resolve({ status, out }))
    })
  }

  function service({ docker = 'UP', run = { status: 'OK', exitCode: 0, stdout: 'ok\n' }, authentication = 'REQUIRED',
    open = false } = {}) {
    const seen = []
    const handler = (req, res) => {
      let body = ''
      req.on('data', (d) => { body += d })
      req.on('end', () => {
        seen.push(`${req.method} ${req.url} ${body} ${req.headers['x-runner-token'] ?? ''}`.trim())
        res.setHeader('Content-Type', 'application/json')
        if (req.url === '/api/health') res.end(JSON.stringify({ status: 'UP', docker, image: IMAGE, authentication }))
        else if (req.url === '/api/runs' && req.method === 'POST' && !open && req.headers['x-runner-token'] !== SMOKE_TOKEN) {
          res.statusCode = 401
          res.end('{"status":"UNAUTHORIZED"}')
        } else if (req.url === '/api/runs' && req.method === 'POST') res.end(JSON.stringify(run))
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
    assert.ok(seen.includes(`POST /api/runs {"code":"print('ok')"} ${SMOKE_TOKEN}`), seen.join('\n'))
    assert.match(r.out, /sans jeton refusée \(401\)/)
  })

  test('story #254 : python-runner-smoke.sh échoue si le jeton manque ou si une exécution sans jeton passe', async () => {
    let r = await withService(service({ authentication: 'MISSING_TOKEN' }).handler, (port) => smoke(port))
    assert.notEqual(r.status, 0)
    assert.match(r.out, /jeton partagé avec le backend est absent/)
    r = await withService(service({ open: true }).handler, (port) => smoke(port))
    assert.notEqual(r.status, 0)
    assert.match(r.out, /SANS jeton n'est pas refusée/)
    r = await withService(service().handler, (port) => smoke(port, { RUNNER_TOKEN_FILE: join(tokenDir, 'absent') }))
    assert.notEqual(r.status, 0)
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
      'exec, volume, privileged', 'RUNNER_BUSY', 'learnai-python-runner:1.8.0', 'print(\'ok\')',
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

describe("story #254 : rapport du passage d'isolation sur le vrai Docker", () => {
  const SCRIPT = join(ROOT, 'scripts/runner-isolation-report.py')
  const REQUIRED = ['fiftyRunsIncludingFailuresLeaveNoOrphanInDockerPsA', 'theRunningContainerHasEveryLimit',
    'aNetworkCallFails', 'aForkBombIsStopped', 'anInfiniteLoopIsKilledAfterTenSecondsWithTimeout',
    'allocatingOneGigabyteGivesMemoryLimit', 'storyTwoFiftyOneAValidationSignsItsResultWithTheTokenReadOnStdin',
    'storyTwoFiftyFourADetailedValidationCarriesMessagesAndOutput', 'storyTwoSixtyThreeTheSupervisorStopsALearnerThatBlocksTheAlarm',
    'storyThreeHundredTwoTheTestsRunOutsideTheLearnerInterpreter', 'storyThreeHundredTwentyFiveTestObjectsAndNumpyCrossTheProtocol',
    'storyThreeHundredTwentySevenPandasAndSklearnLoadOnceAndFramesCrossByValue',
    'storyThreeHundredFiftyOneZonedDatesAndNullableColumnsCrossByValue']
  const surefire = (names, skipped = []) => `<?xml version="1.0"?><testsuite tests="${names.length + skipped.length}" failures="0" errors="0" skipped="${skipped.length}">`
    + names.map(n => `<testcase name="${n}"/>`).join('')
    + skipped.map(n => `<testcase name="${n}"><skipped/></testcase>`).join('') + '</testsuite>'
  function run(sure, proxy, extra = []) {
    const dir = mkdtempSync(join(tmpdir(), 'runner-report-'))
    try {
      writeFileSync(join(dir, 's.xml'), sure)
      writeFileSync(join(dir, 'p.log'), proxy)
      const out = join(dir, 'r.json')
      const b = spawnSync('python3', ['-I', SCRIPT, 'build', '--surefire', join(dir, 's.xml'), '--proxy-log', join(dir, 'p.log'),
        '--status', 'ok', '--image', 'learnai-python-runner:1.8.0', '--docker-version', '27.0', '--out', out, ...extra], { encoding: 'utf8' })
      assert.equal(b.status, 0, b.stderr)
      const c = spawnSync('python3', ['-I', SCRIPT, 'check', out, '--summary'], { encoding: 'utf8' })
      return { report: JSON.parse(readFileSync(out, 'utf8')), check: c }
    } finally { rmSync(dir, { recursive: true, force: true }) }
  }
  const PROXY_OK = 'test_x ... ok\n----\nRan 12 tests in 1.0s\n\nOK\n'

  test('un passage complet est prouvé et résumé', () => {
    const { report, check } = run(surefire(REQUIRED), PROXY_OK)
    assert.equal(report.format, 'learnai-runner-isolation/1')
    assert.equal(report.javaTests.tests, REQUIRED.length)
    assert.equal(report.proxyTests.ran, 12)
    assert.equal(check.status, 0, check.stderr)
    assert.match(check.stdout, /\| Verdict \| prouvé \|/)
  })

  test('tests Docker sautés, contrôle manquant, proxy sauté ou conteneur restant => non prouvé', () => {
    const skipped = run(surefire(REQUIRED.slice(1), [REQUIRED[0]]), PROXY_OK)
    assert.equal(skipped.check.status, 1)
    assert.match(skipped.check.stderr, /sautés/)
    assert.match(skipped.check.stderr, /fiftyRuns/)
    const proxy = run(surefire(REQUIRED), 'Ran 12 tests in 1.0s\n\nOK (skipped=12)\n')
    assert.equal(proxy.check.status, 1)
    assert.match(proxy.check.stderr, /proxy réel sautés/)
    const left = run(surefire(REQUIRED), PROXY_OK, ['--leftovers', '2'])
    assert.equal(left.check.status, 1)
    assert.match(left.check.stdout, /NON prouvé/)
    const none = run('', '')
    assert.equal(none.check.status, 1)
    assert.match(none.check.stderr, /n'a pas tourné/)
  })

  test('chaque contrôle exigé existe dans RealDockerIsolationTest ; le script et la CI publient le rapport', () => {
    const java = read('runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java')
    for (const name of REQUIRED) assert.match(java, new RegExp(`void ${name}\\(`), name)
    const script = read('scripts/python-runner-isolation-tests.sh')
    assert.match(script, /runner-isolation-report\.py" build/)
    assert.match(script, /runner-isolation-report\.py" check/)
    const ci = read('.github/workflows/ci.yml')
    assert.match(ci, /RUNNER_ISOLATION_REPORT: runner-isolation-report\.json/)
    assert.match(ci, /GITHUB_STEP_SUMMARY/)
    assert.match(ci, /name: runner-isolation-report/)
  })
})

describe("story #324 : preuve réelle d'isolation conservée dans le dépôt (acceptance/runner-isolation-evidence.json)", () => {
  const SCRIPT = join(ROOT, 'scripts/runner-isolation-report.py')
  const REQUIRED = ['fiftyRunsIncludingFailuresLeaveNoOrphanInDockerPsA', 'theRunningContainerHasEveryLimit',
    'aNetworkCallFails', 'aForkBombIsStopped', 'anInfiniteLoopIsKilledAfterTenSecondsWithTimeout',
    'allocatingOneGigabyteGivesMemoryLimit', 'storyTwoFiftyOneAValidationSignsItsResultWithTheTokenReadOnStdin',
    'storyTwoFiftyFourADetailedValidationCarriesMessagesAndOutput', 'storyTwoSixtyThreeTheSupervisorStopsALearnerThatBlocksTheAlarm',
    'storyThreeHundredTwoTheTestsRunOutsideTheLearnerInterpreter', 'storyThreeHundredTwentyFiveTestObjectsAndNumpyCrossTheProtocol',
    'storyThreeHundredTwentySevenPandasAndSklearnLoadOnceAndFramesCrossByValue',
    'storyThreeHundredFiftyOneZonedDatesAndNullableColumnsCrossByValue']
  const RUN = 'https://github.com/acme/learn-ai/actions/runs/123'
  function withRepo(fn) {
    const dir = mkdtempSync(join(tmpdir(), 'runner-evidence-'))
    try {
      for (const d of ['python-runner/tests', 'python-runner/__pycache__', 'docker-proxy', 'runner-service/src/main/java',
        'runner-service/src/test/java/com/learnai/runner', 'scripts']) mkdirSync(join(dir, d), { recursive: true })
      writeFileSync(join(dir, 'python-runner/VERSION'), '1.4.0\n')
      writeFileSync(join(dir, 'python-runner/validate.py'), 'print(1)\n')
      writeFileSync(join(dir, 'python-runner/tests/test_x.py'), '# test\n')
      writeFileSync(join(dir, 'docker-proxy/proxy.py'), '# proxy\n')
      writeFileSync(join(dir, 'runner-service/src/main/java/A.java'), 'class A {}\n')
      writeFileSync(join(dir, 'runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java'), 'class T {}\n')
      writeFileSync(join(dir, 'scripts/python-runner-isolation-tests.sh'), '#!/bin/bash\n')
      const sure = `<testsuite tests="${REQUIRED.length}" failures="0" errors="0" skipped="0">`
        + REQUIRED.map(n => `<testcase name="${n}"/>`).join('') + '</testsuite>'
      writeFileSync(join(dir, 's.xml'), sure)
      writeFileSync(join(dir, 'p.log'), 'Ran 12 tests in 1.0s\n\nOK\n')
      const py = (...args) => spawnSync('python3', ['-I', SCRIPT, ...args], { encoding: 'utf8' })
      const build = (status = 'ok') => {
        assert.equal(py('build', '--surefire', join(dir, 's.xml'), '--proxy-log', join(dir, 'p.log'), '--status', status,
          '--out', join(dir, 'r.json')).status, 0)
        return join(dir, 'r.json')
      }
      const evidence = (...args) => py('evidence', '--root', dir, '--evidence', join(dir, 'ev.json'), ...args)
      const record = (report, url = RUN) => py('record', report, '--run-url', url, '--root', dir, '--evidence', join(dir, 'ev.json'))
      fn({ dir, build, evidence, record })
    } finally { rmSync(dir, { recursive: true, force: true }) }
  }

  test('missing, puis valid après un passage prouvé, puis stale si une source surveillée change', () => withRepo(({ dir, build, evidence, record }) => {
    const none = evidence('--json', '--strict')
    assert.equal(none.status, 1)
    assert.equal(JSON.parse(none.stdout).state, 'missing')
    assert.match(JSON.parse(none.stdout).next, /job "python-runner".*record runner-isolation-report\.json --run-url/)
    assert.equal(evidence().status, 0, 'hors diffusion publique : simple avertissement')
    const ok = record(build())
    assert.equal(ok.status, 0, ok.stderr)
    const saved = JSON.parse(readFileSync(join(dir, 'ev.json'), 'utf8'))
    assert.equal(saved.format, 'learnai-runner-isolation-evidence/1')
    assert.equal(saved.runUrl, RUN)
    assert.deepEqual(saved.provenChecks, [...REQUIRED].sort())
    assert.deepEqual(Object.keys(saved.sourcesSha256), ['docker-proxy/proxy.py', 'python-runner/VERSION',
      'python-runner/validate.py', 'runner-service/src/main/java/A.java',
      'runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java', 'scripts/python-runner-isolation-tests.sh'])
    const valid = evidence('--json', '--strict')
    assert.equal(valid.status, 0, valid.stdout)
    assert.equal(JSON.parse(valid.stdout).state, 'valid')
    // les tests du moteur ne sont pas surveillés ; l'image l'est
    writeFileSync(join(dir, 'python-runner/tests/test_x.py'), '# changed\n')
    assert.equal(evidence('--strict').status, 0)
    writeFileSync(join(dir, 'python-runner/validate.py'), 'print(2)\n')
    const stale = evidence('--json', '--strict')
    assert.equal(stale.status, 1)
    const body = JSON.parse(stale.stdout)
    assert.equal(body.state, 'stale')
    assert.match(body.reasons.join(' '), /python-runner\/validate\.py/)
  }))

  test('rien enregistré si le rapport ne prouve rien ou si l\'URL n\'est pas celle d\'une exécution CI', () => withRepo(({ dir, build, record }) => {
    const failed = record(build('failed'))
    assert.equal(failed.status, 1)
    assert.match(failed.stderr, /nothing recorded/)
    assert.equal(existsSync(join(dir, 'ev.json')), false)
    assert.equal(record(build(), 'http://example.com/x').status, 2)
    assert.equal(existsSync(join(dir, 'ev.json')), false)
  }))

  test('la CI produit le registre (artefact) et devpilot-verify le vérifie (strict en diffusion publique)', () => {
    const ci = read('.github/workflows/ci.yml')
    assert.match(ci, /runner-isolation-report\.py record runner-isolation-report\.json --run-url "\$GITHUB_SERVER_URL\/\$GITHUB_REPOSITORY\/actions\/runs\/\$GITHUB_RUN_ID" --evidence runner-isolation-evidence\.json/)
    assert.match(ci, /\n\s+runner-isolation-evidence\.json\n/)
    const verify = read('devpilot-verify.sh')
    assert.match(verify, /runner-isolation-report\.py" evidence --strict/)
    assert.match(verify, /runner-isolation-report\.py" evidence\n/)
  })
})

describe('story #263 : un seul moteur en recette, moteur attendu vérifié de bout en bout', () => {
  test('recette : CODE_ENGINE=runner (jamais de repli sur le bac à sable) ; DevPilot : auto (sans socket Docker)', () => {
    const recette = environmentOf(loadCompose(join(ROOT, 'docker-compose.yml')).config.services.backend)
    const devpilot = environmentOf(loadCompose(join(ROOT, 'docker-compose.devpilot.yml')).config.services.backend)
    assert.equal(recette.CODE_ENGINE, 'runner')
    assert.equal(devpilot.CODE_ENGINE, 'auto')
    assert.match(read('backend/src/main/resources/application.yml'), /code-engine: \$\{CODE_ENGINE:auto\}/)
  })

  test('e2e.sh : moteur attendu runner-service (pile Docker = vrai runner-service, pile locale = faux) + police d\'emoji', () => {
    const script = read('scripts/e2e.sh')
    assert.equal((script.match(/export E2E_EXPECT_ENGINE="\$\{E2E_EXPECT_ENGINE-runner-service\}"/g) ?? []).length, 2)
    assert.match(script, /CODE_ENGINE=runner/)
    assert.match(script, /export E2E_RUNNER_DOWN_CMD="docker compose \$\{COMPOSE_FILES\[\*\]\} stop runner"/)
    assert.match(script, /e2e-browser-libs\.py" --emoji-font/)
    assert.match(script, /export FONTCONFIG_FILE=/)
    const spec = read('e2e/tests/exercise-run.spec.mjs')
    assert.match(spec, /toHaveAttribute\('data-engine', process\.env\.E2E_EXPECT_ENGINE\)/)
    assert.match(spec, /colouredPixelsOf\(/)
    // CI : le job e2e utilise la pile Docker de la recette (docker-compose.yml => vrai runner-service)
    const ci = read('.github/workflows/ci.yml')
    assert.match(ci, /COMPOSE_FILES: -f docker-compose\.yml -f e2e\/docker-compose\.e2e\.yml/)
    assert.match(ci, /E2E_STACK: docker/)
  })

  test('e2e-browser-libs.py --emoji-font : fonts.conf qui reprend le système et ajoute la police extraite', () => {
    const script = `
import importlib.util, json, sys
spec = importlib.util.spec_from_file_location("libs", sys.argv[1])
libs = importlib.util.module_from_spec(spec); spec.loader.exec_module(libs)
class Done:
    stdout = "Noto Color Emoji\\n"
class Nothing:
    stdout = ""
def missing(*a, **k):
    raise OSError("no fc-list")
print(json.dumps({
  "conf": libs.fonts_conf("/c/fonts&x", "/c/cache"),
  "present": libs.has_emoji_font(lambda *a, **k: Done()),
  "absent": libs.has_emoji_font(lambda *a, **k: Nothing()),
  "noTool": libs.has_emoji_font(missing),
  "package": libs.EMOJI_PACKAGE}))
`
    const r = spawnSync('python3', ['-I', '-c', script, join(ROOT, 'scripts/e2e-browser-libs.py')], { encoding: 'utf8' })
    assert.equal(r.status, 0, r.stderr)
    const out = JSON.parse(r.stdout)
    assert.match(out.conf, /<include ignore_missing="yes">\/etc\/fonts\/fonts\.conf<\/include>/)
    assert.match(out.conf, /<dir>\/c\/fonts&amp;x<\/dir>/)
    assert.match(out.conf, /<cachedir>\/c\/cache<\/cachedir>/)
    assert.deepEqual([out.present, out.absent, out.noTool], [true, false, false])
    assert.equal(out.package, 'fonts-noto-color-emoji')
  })

  test('python-runner : le harnais de validation est séparé en superviseur et exécutant', () => {
    const harness = read('python-runner/validate.py')
    assert.match(harness, /def hide_supervisor\(/)
    assert.match(harness, /pid = os\.fork\(\)/)
    // le jeton est lu APRÈS la création de l'exécutant
    assert.ok(harness.indexOf('pid = os.fork()') < harness.indexOf('token = read_token(stdin)'))
    assert.ok(existsSync(join(ROOT, 'docker-proxy/tests/test_attach_chain.py')))
  })
})

describe('story #339 : budget de chargement des bibliothèques et mesure du passage réel', () => {
  test('les deux compose donnent au runner un budget de chargement <= 5 s et au backend un délai qui le couvre', () => {
    for (const file of ['docker-compose.yml', 'docker-compose.devpilot.yml']) {
      const { services } = loadCompose(join(ROOT, file)).config
      const runner = environmentOf(services.runner)
      assert.equal(runner.RUNNER_PRELOAD_ALLOWANCE, 'PT5S', file)
      assert.equal(runner.RUNNER_TIMEOUT, 'PT10S', file)
      // 10 s d'exécution + 5 s de chargement + 5 s d'attente d'une place
      assert.equal(environmentOf(services.backend).PYTHON_RUNNER_CLIENT_TIMEOUT, 'PT20S', file)
    }
    const props = readFileSync(join(ROOT, 'runner-service/src/main/java/com/learnai/runner/RunnerProperties.java'), 'utf8')
    assert.match(props, /MAX_PRELOAD_ALLOWANCE = Duration\.ofSeconds\(5\)/)
    const validate = readFileSync(join(ROOT, 'python-runner/validate.py'), 'utf8')
    assert.match(validate, /MAX_PRELOAD_MS = 5000/)
    const real = readFileSync(join(ROOT, 'runner-service/src/test/java/com/learnai/runner/RealDockerIsolationTest.java'), 'utf8')
    assert.match(real, /@@learnai-measure@@ libraryLoadMs=/)
  })

  test('les mesures du XML surefire vont dans le rapport, le résumé, le registre et evidence --json', () => {
    const SCRIPT = join(ROOT, 'scripts/runner-isolation-report.py')
    const dir = mkdtempSync(join(tmpdir(), 'runner-measure-'))
    try {
      for (const d of ['python-runner', 'docker-proxy']) mkdirSync(join(dir, d), { recursive: true })
      writeFileSync(join(dir, 'python-runner/VERSION'), '1.8.0\n')
      writeFileSync(join(dir, 'docker-proxy/proxy.py'), '# proxy\n')
      const names = ['fiftyRunsIncludingFailuresLeaveNoOrphanInDockerPsA', 'theRunningContainerHasEveryLimit',
        'aNetworkCallFails', 'aForkBombIsStopped', 'anInfiniteLoopIsKilledAfterTenSecondsWithTimeout',
        'allocatingOneGigabyteGivesMemoryLimit', 'storyTwoFiftyOneAValidationSignsItsResultWithTheTokenReadOnStdin',
        'storyTwoFiftyFourADetailedValidationCarriesMessagesAndOutput', 'storyTwoSixtyThreeTheSupervisorStopsALearnerThatBlocksTheAlarm',
        'storyThreeHundredTwoTheTestsRunOutsideTheLearnerInterpreter', 'storyThreeHundredTwentyFiveTestObjectsAndNumpyCrossTheProtocol',
        'storyThreeHundredFiftyOneZonedDatesAndNullableColumnsCrossByValue']
      const last = 'storyThreeHundredTwentySevenPandasAndSklearnLoadOnceAndFramesCrossByValue'
      writeFileSync(join(dir, 's.xml'), `<testsuite tests="${names.length + 1}" failures="0" errors="0" skipped="0">`
        + names.map(n => `<testcase name="${n}"/>`).join('')
        + `<testcase name="${last}"><system-out><![CDATA[story #327 : validation en 8000 ms
@@learnai-measure@@ libraryLoadMs=3120 pandasSklearnValidationMs=8000
@@learnai-measure@@ broken=x
]]></system-out></testcase></testsuite>`)
      writeFileSync(join(dir, 'p.log'), 'Ran 12 tests in 1.0s\n\nOK\n')
      const py = (...args) => spawnSync('python3', ['-I', SCRIPT, ...args], { encoding: 'utf8' })
      assert.equal(py('build', '--surefire', join(dir, 's.xml'), '--proxy-log', join(dir, 'p.log'), '--status', 'ok',
        '--out', join(dir, 'r.json')).status, 0)
      const report = JSON.parse(readFileSync(join(dir, 'r.json'), 'utf8'))
      assert.deepEqual(report.measurements, { libraryLoadMs: 3120, pandasSklearnValidationMs: 8000 })
      assert.match(py('check', join(dir, 'r.json'), '--summary').stdout, /\| Mesure libraryLoadMs \| 3120 \|/)
      const ev = join(dir, 'ev.json')
      const rec = py('record', join(dir, 'r.json'), '--run-url', 'https://github.com/a/b/actions/runs/9', '--root', dir,
        '--evidence', ev)
      assert.equal(rec.status, 0, rec.stderr)
      assert.deepEqual(JSON.parse(readFileSync(ev, 'utf8')).measurements, report.measurements)
      const state = JSON.parse(py('evidence', '--root', dir, '--evidence', ev, '--json').stdout)
      assert.equal(state.state, 'valid')
      assert.deepEqual(state.measurements, report.measurements)
      assert.match(py('evidence', '--root', dir, '--evidence', ev).stdout, /measured by that run: libraryLoadMs = 3120/)
    } finally { rmSync(dir, { recursive: true, force: true }) }
  })
})
