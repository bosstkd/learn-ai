// Cohérence du test navigateur de bout en bout (e2e/, lancé par scripts/e2e.sh : en local sans Docker par
// ./devpilot-verify.sh dès que la machine le permet (E2E=auto), ou sur la pile Docker par la CI) : vérifiable sans
// Docker ni navigateur.
// Lancement : node --test deploy-tests/*.test.mjs
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, mkdtempSync, mkdirSync, writeFileSync, chmodSync, rmSync, readdirSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { withCourses, SOURCE, TARGET } from '../e2e/generate-roadmap.mjs'
import { median } from '../e2e/stats.mjs'
import { chromiumTable } from '../e2e/browser-deps.mjs'
import { loadCompose, environmentOf } from './lib/compose.mjs'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const read = (path) => readFileSync(join(ROOT, path), 'utf8')

describe('test navigateur de bout en bout (e2e/)', () => {
  test('la roadmap générée compte 100 modules et garde les vraies étapes, prérequis et cours', () => {
    const base = JSON.parse(readFileSync(SOURCE, 'utf8'))
    const perf = withCourses(base, 100)
    const courses = perf.steps.flatMap((s) => s.courses)
    assert.equal(courses.length, 100)
    assert.equal(new Set(courses.map((c) => c.id)).size, 100, 'identifiants uniques')
    assert.deepEqual(perf.steps.map((s) => s.id), base.steps.map((s) => s.id))
    assert.deepEqual(perf.steps.map((s) => s.prerequisites), base.steps.map((s) => s.prerequisites))
    base.steps.forEach((s, i) => assert.deepEqual(perf.steps[i].courses.slice(0, s.courses.length), s.courses))
    assert.ok(courses.every((c) => !('durationMinutes' in c)), 'durée calculée par le backend, jamais dans le JSON')
    assert.equal(base.steps.flatMap((s) => s.courses).length < 100, true, 'la source n\'est pas modifiée')
  })

  test('la surcharge compose charge cette roadmap et écrit le lien de vérification dans le journal', () => {
    const { config } = loadCompose(join(ROOT, 'e2e/docker-compose.e2e.yml'))
    const backend = config.services.backend
    assert.deepEqual(Object.keys(config.services), ['backend', 'web'])
    // story #119 : image web construite AVEC la page de référence /styleguide (e2e/tests/styleguide.spec.mjs)
    assert.deepEqual(config.services.web, { build: { args: { STYLEGUIDE: 'true' } } })
    assert.equal(backend.privileged, undefined)
    assert.equal(backend.network_mode, undefined)
    const env = environmentOf(backend)
    assert.equal(env.ROADMAP_SEED_FILE, 'file:/config/perf-roadmap.json')
    assert.equal(env.MAIL_HOST, '', 'pas de SMTP : lien écrit dans le journal')
    assert.equal(env.REGISTER_MAX_ATTEMPTS, '1000', 'les scénarios créent de nombreux comptes depuis la même adresse')
    assert.equal(env.REGISTER_POW_ADDRESS_MAX_EXTRA_BITS, '0')
    assert.deepEqual(backend.configs, [{ source: 'perf-roadmap', target: '/config/perf-roadmap.json' }])
    assert.equal(join(ROOT, config.configs['perf-roadmap'].file), TARGET)
    assert.match(read('backend/src/main/java/com/learnai/mail/LoggingVerificationMailer.java'),
      /verification email for \{\} not sent\. Link: \{\}/, 'format lu par le test (email puis lien avec token=)')
  })

  test('le scénario mesure 100 modules en moins de 2 s avec les sélecteurs réels de l\'interface', () => {
    const spec = read('e2e/tests/dashboard.spec.mjs')
    assert.match(spec, /const MODULES = 100/)
    assert.match(spec, /const MAX_MS = 2000/)
    // Inscription réelle : preuve de travail résolue comme dans le navigateur (outils communs e2e/support.mjs).
    const support = read('e2e/support.mjs')
    assert.match(spec, /from '\.\.\/support\.mjs'/)
    assert.match(support, /api\/auth\/register-challenge/)
    assert.match(support, /proof/)
    const login = read('frontend/src/views/LoginView.vue')
    for (const selector of ['email', 'password', 'submit']) {
      assert.match(spec, new RegExp(`data-test="${selector}"`))
      // story #120 : champs de la charte (UiField test-id="…" => data-test sur le champ), bouton data-test direct
      assert.match(login, new RegExp(`(data-test|test-id)="${selector}"`))
    }
    assert.match(read('frontend/src/components/RoadmapStep.vue'), /data-test="course-status"/)
    assert.match(spec, /data-test="dashboard-courses-count"/)
    assert.match(read('frontend/src/views/DashboardView.vue'), /data-test="dashboard-courses-count"/)
    assert.match(read('frontend/src/App.vue'), /data-test="nav-roadmap"/)
  })

  test('la mesure simule un client distant, à froid, et retient la médiane de plusieurs passages', () => {
    const spec = read('e2e/tests/dashboard.spec.mjs')
    assert.match(spec, /Network\.emulateNetworkConditions/)
    assert.match(spec, /latencyMs: Number\(process\.env\.E2E_LATENCY_MS \?\? 80\)/)
    assert.match(spec, /downloadKbps: Number\(process\.env\.E2E_DOWNLOAD_KBPS \?\? 10_000\)/)
    assert.match(spec, /const RUNS = Number\(process\.env\.E2E_RUNS \?\? 5\)/)
    assert.match(spec, /const WARMUP = Number\(process\.env\.E2E_WARMUP \?\? 1\)/)
    assert.match(spec, /browser\.newContext\(/, 'un contexte neuf (cache vide) par mesure')
    assert.match(spec, /expect\(result\)\.toBeLessThan\(MAX_MS\)/)
    assert.match(spec, /const result = median\(timings\)/)
    assert.equal(median([2500, 400, 450]), 450, 'une mesure isolée ralentie ne fait pas échouer')
    assert.equal(median([400, 2500, 2600, 450]), 1475)
    assert.equal(median([3000, 2900, 450]), 2900, 'une lenteur répétée est détectée')
    assert.throws(() => median([]))
  })

  test('le bouton Copy d\'un exemple de code est cliqué dans le vrai navigateur et le presse-papiers relu', () => {
    const spec = read('e2e/tests/dashboard.spec.mjs')
    assert.match(spec, /grantPermissions\(\['clipboard-read', 'clipboard-write'\]/)
    assert.match(spec, /data-test="code-copy"/)
    assert.match(spec, /button\.click\(\)/)
    assert.match(spec, /navigator\.clipboard\.readText\(\)/)
    // bouton rendu par le composant unique de bloc de code (story #106), monté par MarkdownContent
    assert.match(read('frontend/src/components/CodeBlock.vue'), /data-test="code-copy"/)
    assert.match(read('frontend/src/components/MarkdownContent.vue'), /h\(CodeBlock,/)
    assert.match(read('backend/src/main/resources/courses/python-basics.md'), /^```python/m,
      'le cours ouvert par le test contient un exemple de code délimité')
  })

  test('recette de livraison (E2E_STACK=remote) : seul le test de copie est rejoué contre l\'application déployée', () => {
    const dir = mkdtempSync(join(tmpdir(), 'e2e-remote-'))
    try {
      const calls = join(dir, 'calls.log')
      const fake = (name) => {
        const path = join(dir, name)
        writeFileSync(path, `#!/usr/bin/env bash\necho "${name} $* | stack=\${E2E_STACK:-} url=\${E2E_BASE_URL:-} pwd=$(basename "$PWD")" >> "${calls}"\n`)
        chmodSync(path, 0o755)
        return path
      }
      fake('npm')
      const npx = fake('npx')
      const run = (env) => spawnSync('bash', [join(ROOT, 'scripts/e2e.sh')], {
        encoding: 'utf8',
        env: { PATH: `${dir}:${process.env.PATH}`, HOME: dir, NPX: npx, E2E_BROWSER_LIBS: 'off', E2E_STACK: 'remote', ...env }
      })
      const secret = 'not-a-real-password-123'
      const ok = run({ E2E_BASE_URL: 'https://recette.example/test/learn-ai/', E2E_EMAIL: 'operator@example.com', E2E_PASSWORD: secret })
      assert.equal(ok.status, 0, ok.stderr + ok.stdout)
      const log = readFileSync(calls, 'utf8')
      assert.match(log, /npx playwright install chromium/)
      assert.match(log, /npx playwright test --grep the Copy button of a course code example \| stack=remote url=https:\/\/recette\.example\/test\/learn-ai\/ pwd=e2e/)
      assert.doesNotMatch(log, /generate-roadmap|docker|mvn/, 'rien n\'est construit ni démarré')
      assert.ok(!(ok.stdout + ok.stderr + log).includes(secret), 'mot de passe jamais affiché ni passé en argument')
      // le titre filtré est bien celui du test de copie du scénario
      assert.match(read('e2e/tests/dashboard.spec.mjs'), /test\('the Copy button of a course code example /)
      assert.match(read('e2e/tests/dashboard.spec.mjs'), /test\.skip\(REMOTE,/)

      rmSync(calls)
      const missing = run({ E2E_BASE_URL: 'https://recette.example/test/learn-ai/' })
      assert.notEqual(missing.status, 0)
      assert.match(missing.stderr, /variable\(s\) manquante\(s\) : E2E_EMAIL E2E_PASSWORD/)
      const relative = run({ E2E_BASE_URL: 'recette.example/test/learn-ai', E2E_EMAIL: 'a@b.c', E2E_PASSWORD: secret })
      assert.notEqual(relative.status, 0)
      assert.match(relative.stderr, /E2E_BASE_URL doit être une adresse http\(s\):\/\/ absolue terminée par « \/ »/)
      const unknown = run({ E2E_STACK: 'prod' })
      assert.notEqual(unknown.status, 0)
      assert.match(unknown.stderr, /E2E_STACK inconnu : prod \(local\|docker\|remote\)/)
      assert.throws(() => readFileSync(calls), 'aucune installation avant le contrôle des paramètres')
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  })

  test('le test de copie vérifie qu\'une seconde copie d\'affilée est annoncée de nouveau (région vidée puis réécrite)', () => {
    const spec = read('e2e/tests/dashboard.spec.mjs')
    assert.match(spec, /new MutationObserver/)
    assert.match(spec, /toEqual\(\['', 'Copied!'\]\)/)
    assert.match(read('frontend/src/components/CodeBlock.vue'), /ANNOUNCE_RESET_MS/)
    // story #109 : vérifié aussi dans l'ARBRE D'ACCESSIBILITÉ de Chromium (ce que lisent les lecteurs d'écran),
    // horloge de la page contrôlée : état vide observé, puis message réexposé 100 ms plus tard
    assert.match(spec, /Accessibility\.getPartialAXTree/)
    assert.match(spec, /Accessibility\.queryAXTree/)
    assert.match(spec, /page\.clock\.install\(\)/)
    assert.match(spec, /page\.clock\.runFor\(100\)/)
    assert.match(spec, /live: 'polite', atomic: true, text: ''/)
    assert.match(spec, /live: 'polite', atomic: true, text: 'Copied!'/)
  })

  test('recette de livraison : le compte de recette du .env (ACCEPTANCE_ACCOUNT_*) sert par défaut (story #109)', () => {
    const dir = mkdtempSync(join(tmpdir(), 'e2e-acceptance-'))
    try {
      const calls = join(dir, 'calls.log')
      for (const name of ['npm', 'npx']) {
        writeFileSync(join(dir, name), `#!/usr/bin/env bash\necho "${name} $* | stack=\${E2E_STACK:-} email=\${E2E_EMAIL:-} pw=\${E2E_PASSWORD:+set}" >> "${calls}"\n`)
        chmodSync(join(dir, name), 0o755)
      }
      const secret = 'acceptance-secret-456'
      const run = (env) => spawnSync('bash', [join(ROOT, 'scripts/e2e.sh')], {
        encoding: 'utf8',
        env: { PATH: `${dir}:${process.env.PATH}`, HOME: dir, NPX: join(dir, 'npx'), E2E_BROWSER_LIBS: 'off', E2E_STACK: 'remote',
          E2E_BASE_URL: 'https://recette.example/test/learn-ai/', ...env }
      })
      const ok = run({ ACCEPTANCE_ACCOUNT_EMAIL: 'acceptance@example.com', ACCEPTANCE_ACCOUNT_PASSWORD: secret })
      assert.equal(ok.status, 0, ok.stderr + ok.stdout)
      const log = readFileSync(calls, 'utf8')
      assert.match(log, /npx playwright test --grep the Copy button of a course code example \| stack=remote email=acceptance@example\.com pw=set/)
      assert.ok(!(ok.stdout + ok.stderr + log).includes(secret), 'mot de passe jamais affiché')
      // E2E_EMAIL/E2E_PASSWORD explicites restent prioritaires
      rmSync(calls)
      assert.equal(run({ ACCEPTANCE_ACCOUNT_EMAIL: 'acceptance@example.com', ACCEPTANCE_ACCOUNT_PASSWORD: secret,
        E2E_EMAIL: 'operator@example.com', E2E_PASSWORD: secret }).status, 0)
      assert.match(readFileSync(calls, 'utf8'), /email=operator@example\.com pw=set/)
      const none = run({})
      assert.notEqual(none.status, 0)
      assert.match(none.stderr, /ACCEPTANCE_ACCOUNT_EMAIL\/ACCEPTANCE_ACCOUNT_PASSWORD du compte de recette/)
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  })

  test('la pile locale démarre le backend avec un compte de recette puis REJOUE le mode remote contre elle (story #109)', () => {
    // Copie du script dans un faux dépôt (ROOT = dossier parent du script) : faux java, curl, node et npx.
    const dir = mkdtempSync(join(tmpdir(), 'e2e-rehearsal-'))
    try {
      const repo = join(dir, 'repo')
      const bin = join(dir, 'bin')
      for (const d of ['scripts', 'backend/target', 'frontend', 'e2e']) mkdirSync(join(repo, d), { recursive: true })
      for (const d of [bin]) mkdirSync(d, { recursive: true })
      writeFileSync(join(repo, 'scripts/e2e.sh'), read('scripts/e2e.sh'))
      writeFileSync(join(repo, 'backend/target/learn-ai-backend-1.0.0.jar'), '')
      const calls = join(dir, 'calls.log')
      const fake = (name, body) => {
        writeFileSync(join(bin, name), `#!/usr/bin/env bash\n${body}\n`)
        chmodSync(join(bin, name), 0o755)
      }
      fake('java', `ok=no; [[ "\${ACCEPTANCE_ACCOUNT_PASSWORD:-}" =~ ^e2e-[0-9a-f]{24}$ ]] && ok=yes; echo "java $* | account=\${ACCEPTANCE_ACCOUNT_EMAIL:-} password-ok=$ok" >> "${calls}"`)
      fake('curl', 'exit 0')
      fake('node', 'exit 0')
      fake('npx', `echo "npx $* | stack=\${E2E_STACK:-} url=\${E2E_BASE_URL:-} email=\${E2E_EMAIL:-} pw=\${E2E_PASSWORD:+set}" >> "${calls}"`)
      const run = (env) => spawnSync('bash', [join(repo, 'scripts/e2e.sh'), '--local-stack'], {
        encoding: 'utf8',
        env: { PATH: `${bin}:${process.env.PATH}`, HOME: dir, NPX: join(bin, 'npx'), LEARNAI_TEST_MONGO: '127.0.0.1:27099', ...env }
      })
      const ok = run({})
      assert.equal(ok.status, 0, ok.stderr + ok.stdout)
      const log = readFileSync(calls, 'utf8').trim().split('\n')
      assert.match(log[0], /^java -jar .*learn-ai-backend-1\.0\.0\.jar \| account=acceptance-e2e@example\.com password-ok=yes$/)
      assert.match(log[1], /^npx playwright test \| stack= url=http:\/\/127\.0\.0\.1:18090\/ /, 'scénario complet d\'abord')
      assert.match(log[2], /^npx playwright test --grep the Copy button of a course code example \| stack=remote url=http:\/\/127\.0\.0\.1:18090\/ email=acceptance-e2e@example\.com pw=set$/,
        'puis la recette de livraison (mode remote) contre la même pile, avec le compte de recette')
      assert.equal(log.length, 3)
      assert.match(ok.stdout + ok.stderr, /recette de livraison \(mode remote\)/)

      rmSync(calls)
      assert.equal(run({ E2E_REMOTE_REHEARSAL: '0' }).status, 0)
      assert.equal(readFileSync(calls, 'utf8').trim().split('\n').filter((l) => l.startsWith('npx')).length, 1)
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  })

  test('la pile Docker transmet le compte de recette au backend et rejoue aussi le mode remote (story #109)', () => {
    const script = read('scripts/e2e.sh')
    const docker = script.slice(script.indexOf('  docker)\n'))
    assert.match(docker, /acceptance_account[^\n]*\n\s*docker compose "\$\{COMPOSE_FILES\[@\]\}" up/)
    assert.match(docker, /rehearse_remote/)
    for (const file of ['docker-compose.yml', 'docker-compose.devpilot.yml']) {
      const raw = environmentOf(loadCompose(join(ROOT, file), {}).raw.services.backend)
      assert.equal(raw.ACCEPTANCE_ACCOUNT_EMAIL, '${ACCEPTANCE_ACCOUNT_EMAIL:-}', file)
      assert.equal(raw.ACCEPTANCE_ACCOUNT_PASSWORD, '${ACCEPTANCE_ACCOUNT_PASSWORD:-}', `${file} : aucun mot de passe par défaut`)
    }
  })

  test('scripts/e2e.sh : pile locale sans Docker (vrai MongoDB, backend, vite preview) ou pile Docker', () => {
    const script = read('scripts/e2e.sh')
    assert.match(script, /node "\$ROOT\/e2e\/generate-roadmap\.mjs" 100/)
    assert.match(script, /COMPOSE_FILES=\(-f docker-compose\.yml -f e2e\/docker-compose\.e2e\.yml\)/)
    assert.match(script, /REAL_MONGO_CMD="bash '\$ROOT\/scripts\/e2e\.sh' --local-stack" bash "\$ROOT\/scripts\/real-mongo-tests\.sh"/)
    assert.equal(join(ROOT, 'e2e/.generated/perf-roadmap.json'), TARGET)
    assert.match(script, /ROADMAP_SEED_FILE="file:\$ROOT\/e2e\/\.generated\/perf-roadmap\.json"/)
    assert.match(script, /MAIL_HOST=""/)
    assert.match(script, /REGISTER_MAX_ATTEMPTS=1000 REGISTER_POW_ADDRESS_MAX_EXTRA_BITS=0/)
    assert.match(script, /API_PROXY_TARGET="http:\/\/127\.0\.0\.1:\$API_PORT"/)
    assert.match(script, /vite\.js preview/)
    assert.match(script, /BASE_HREF=\/ STYLEGUIDE=true npm run build/, 'pile locale : page /styleguide incluse (story #119)')
    assert.ok(JSON.parse(read('e2e/package.json')).devDependencies['@axe-core/playwright'], 'axe-core pour Playwright (story #119)')
    assert.match(script, /scripts\/e2e-browser-libs\.py/)
    assert.match(read('frontend/vite.config.js'), /preview: \{ proxy: apiProxy \}/)
    assert.match(read('frontend/vite.config.js'), /process\.env\.API_PROXY_TARGET/)
    const libs = read('scripts/e2e-browser-libs.py')
    assert.match(libs, /gpgv/, 'InRelease Debian vérifié')
    assert.match(libs, /hashlib\.sha256\(data\)\.hexdigest\(\) != fields\["SHA256"\]/, 'chaque .deb vérifié')
  })

  test('real-mongo-tests.sh lance REAL_MONGO_CMD contre le mongod démarré puis l\'arrête', () => {
    const dir = mkdtempSync(join(tmpdir(), 'learnai-e2e-'))
    try {
      const mongod = join(dir, 'mongod')
      // Faux mongod : « --version », puis « --fork » écrit le pid d'un processus qui attend.
      writeFileSync(mongod, `#!/usr/bin/env bash
[ "$1" = "--version" ] && { echo "db version v0.0-fake"; exit 0; }
while [ $# -gt 0 ]; do [ "$1" = "--pidfilepath" ] && pidfile="$2"; shift; done
sleep 30 & echo $! > "$pidfile"
`)
      chmodSync(mongod, 0o755)
      const out = join(dir, 'out')
      const r = spawnSync('bash', [join(ROOT, 'scripts/real-mongo-tests.sh')], {
        encoding: 'utf8',
        env: { PATH: process.env.PATH, HOME: dir, MONGOD: mongod, REAL_MONGO_PORT: '27555',
          REAL_MONGO_CMD: `echo "$LEARNAI_TEST_MONGO" > '${out}'` }
      })
      assert.equal(r.status, 0, r.stderr + r.stdout)
      assert.equal(readFileSync(out, 'utf8').trim(), '127.0.0.1:27555')
      assert.doesNotMatch(r.stdout, /tests vrai MongoDB/, 'pas de tests Maven')
      const failing = spawnSync('bash', [join(ROOT, 'scripts/real-mongo-tests.sh')], {
        encoding: 'utf8',
        env: { PATH: process.env.PATH, HOME: dir, MONGOD: mongod, REAL_MONGO_PORT: '27555', REAL_MONGO_CMD: 'exit 3' }
      })
      assert.notEqual(failing.status, 0, 'l\'échec de la commande est propagé')
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  })

  test('la CI exécute le scénario sur la pile Docker complète avec un vrai MongoDB', () => {
    const ci = read('.github/workflows/ci.yml')
    assert.match(ci, /^ {2}e2e:/m)
    assert.match(ci, /-f docker-compose\.yml -f e2e\/docker-compose\.e2e\.yml/)
    assert.match(ci, /npx playwright install --with-deps chromium/)
    assert.match(ci, /E2E_STACK: docker/)
    assert.match(ci, /run: bash scripts\/e2e\.sh/)
    assert.match(ci, /MONGO_IMAGE: mongo:7/)
  })

  // --- Story #88 : exécuté par défaut là où c'est possible ; bibliothèques de Chromium sans table à la main ---

  test('devpilot-verify.sh lance le test navigateur par défaut (E2E=auto) dès que la plate-forme le permet', () => {
    const verify = read('devpilot-verify.sh')
    assert.match(verify, /case "\$\{E2E:-auto\}" in/)
    assert.match(verify, /auto\)\n {4}if E2E_REASON="\$\(bash "\$ROOT\/scripts\/e2e\.sh" --supported 2>&1\)"; then\n.*\n {6}bash "\$ROOT\/scripts\/e2e\.sh"/)
    assert.match(verify, /1\)\n.*\n {4}bash "\$ROOT\/scripts\/e2e\.sh" ;;/)
    assert.match(verify, /0\) echo "\(E2E=0 : test navigateur SAUTÉ\)" ;;/)
    assert.match(verify, /\*\) echo "E2E doit valoir auto, 1 ou 0/)
  })

  test('scripts/e2e.sh --supported : Linux x86_64 Debian/Ubuntu ou macOS, sinon la raison', () => {
    const dir = mkdtempSync(join(tmpdir(), 'learnai-e2e-supported-'))
    try {
      const release = (content) => {
        const file = join(dir, `os-release-${Math.random()}`)
        writeFileSync(file, content)
        return file
      }
      const run = (env) => spawnSync('bash', [join(ROOT, 'scripts/e2e.sh'), '--supported'], {
        encoding: 'utf8', env: { PATH: process.env.PATH, HOME: dir, ...env }
      })
      const tools = ['java', 'python3', 'curl', 'node', 'gpgv', 'dpkg-deb', 'dpkg-query', 'ldd']
      const bin = join(dir, 'bin')
      spawnSync('mkdir', ['-p', bin])
      for (const tool of tools) {
        writeFileSync(join(bin, tool), '#!/bin/sh\nexit 0\n')
        chmodSync(join(bin, tool), 0o755)
      }
      const path = `${bin}:/usr/bin:/bin`
      const debian = release('PRETTY_NAME="Debian GNU/Linux 12 (bookworm)"\nID=debian\nVERSION_ID="12"\n')
      const ubuntu = release('NAME="Ubuntu"\nID=ubuntu\nVERSION_ID="24.04"\n')
      const fedora = release('NAME="Fedora Linux"\nID=fedora\n')
      const linux = { PATH: path, E2E_UNAME_S: 'Linux', E2E_UNAME_M: 'x86_64' }
      assert.equal(run({ ...linux, E2E_OS_RELEASE: debian }).status, 0)
      assert.equal(run({ ...linux, E2E_OS_RELEASE: ubuntu }).status, 0)
      const other = run({ ...linux, E2E_OS_RELEASE: fedora })
      assert.equal(other.status, 1)
      assert.match(other.stderr, /distribution fedora/)
      assert.match(other.stderr, /playwright install-deps/)
      assert.equal(run({ ...linux, E2E_OS_RELEASE: fedora, E2E_BROWSER_LIBS: 'off' }).status, 0, 'dépendances déjà installées')
      assert.equal(run({ PATH: path, E2E_UNAME_S: 'Darwin', E2E_UNAME_M: 'arm64' }).status, 0)
      const arm = run({ ...linux, E2E_UNAME_M: 'aarch64', E2E_OS_RELEASE: debian })
      assert.equal(arm.status, 1)
      assert.match(arm.stderr, /architecture aarch64/)
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  })

  test('la table des bibliothèques de Chromium vient du Playwright installé (e2e/browser-deps.mjs)', () => {
    const deps = {
      'debian12-x64': { chromium: ['libnss3', 'libgbm1'], lib2package: { 'libnss3.so': 'libnss3', 'libgbm.so.1': 'libgbm1' } },
      'debian12-arm64': { chromium: [] }
    }
    assert.deepEqual(chromiumTable('debian12-x64', deps), {
      key: 'debian12-x64', packages: ['libnss3', 'libgbm1'], lib2package: { 'libnss3.so': 'libnss3', 'libgbm.so.1': 'libgbm1' }
    })
    assert.equal(chromiumTable('fedora40-x64', deps), null)
    assert.equal(chromiumTable('debian12-arm64', deps), null, 'sans lib2package')
    const libs = read('scripts/e2e-browser-libs.py')
    assert.doesNotMatch(libs, /"libatk-1\.0\.so\.0":/, 'plus aucune table maintenue à la main')
    assert.match(libs, /e2e", "browser-deps\.mjs"/)
  })

  test('avec Playwright installé (e2e/node_modules) : sa table couvre Debian 12 et Ubuntu 24.04', (t) => {
    const r = spawnSync(process.execPath, [join(ROOT, 'e2e/browser-deps.mjs'), 'debian12-x64'], { encoding: 'utf8' })
    if (r.status !== 0 && /Cannot find|ERR_MODULE_NOT_FOUND|MODULE_NOT_FOUND/.test(r.stderr)) {
      t.skip('Playwright non installé (npm ci --prefix e2e)')
      return
    }
    assert.equal(r.status, 0, r.stderr)
    const table = JSON.parse(r.stdout)
    assert.ok(table.packages.includes('libnss3'))
    assert.equal(table.lib2package['libnss3.so'], 'libnss3')
    const unknown = spawnSync(process.execPath, [join(ROOT, 'e2e/browser-deps.mjs'), 'plan9-x64'], { encoding: 'utf8' })
    assert.equal(unknown.status, 2)
    assert.match(unknown.stderr, /no dependency table for "plan9-x64"/)
  })

  test('e2e-browser-libs.py : table de Playwright, sinon index Contents, sinon échec clair', () => {
    const script = `
import importlib.util, json, sys
spec = importlib.util.spec_from_file_location("libs", sys.argv[1])
libs = importlib.util.module_from_spec(spec); spec.loader.exec_module(libs)
table = {"key": "debian12-x64", "lib2package": {"libnss3.so": "libnss3"}}
calls = []
def lookup(missing):
    calls.append(list(missing))
    return {"libnew.so.1": "libnew1"}
out = {}
out["table"] = libs.packages_for(["libnss3.so"], table, lookup)
out["tableCalls"] = list(calls)
out["contents"] = libs.packages_for(["libnss3.so", "libnew.so.1"], table, lookup)
out["contentsCalls"] = calls
try:
    libs.packages_for(["libnone.so.9"], table, lambda m: {})
except SystemExit as e:
    out["error"] = str(e)
lines = ["usr/lib/x86_64-linux-gnu/libnew.so.1                     libs/libnew1,libs/libnew1-dbg\\n",
         "usr/share/doc/libnew1/copyright                          doc/libnew1\\n",
         "lib/x86_64-linux-gnu/libold.so.2                         oldlibs/libold2\\n"]
out["lookup"] = libs.contents_lookup(lines, {"usr/lib/x86_64-linux-gnu/libnew.so.1": "libnew.so.1",
                                             "lib/x86_64-linux-gnu/libold.so.2": "libold.so.2"})
out["release"] = libs.os_release('ID=debian\\nVERSION_ID="12"\\nVERSION_CODENAME=bookworm\\n')
out["key"] = [libs.playwright_key("debian", "12", "x86_64"), libs.playwright_key("ubuntu", "24.04", "aarch64")]
print(json.dumps(out))
`
    const r = spawnSync('python3', ['-I', '-c', script, join(ROOT, 'scripts/e2e-browser-libs.py')], { encoding: 'utf8' })
    assert.equal(r.status, 0, r.stderr)
    const out = JSON.parse(r.stdout)
    assert.deepEqual(out.table, ['libnss3'])
    assert.deepEqual(out.tableCalls, [], 'index Contents seulement si la table ne suffit pas')
    assert.deepEqual(out.contents, ['libnew1', 'libnss3'])
    assert.deepEqual(out.contentsCalls, [['libnew.so.1']])
    assert.match(out.error, /no package provides \['libnone\.so\.9'\]/)
    assert.deepEqual(out.lookup, { 'libnew.so.1': 'libnew1', 'libold.so.2': 'libold2' })
    assert.deepEqual(out.release, ['debian', '12', 'bookworm'])
    assert.deepEqual(out.key, ['debian12-x64', 'ubuntu24.04-arm64'])
  })

  // --- Story #106 : tests de mise en page du front dans un vrai navigateur (mode navigateur de Vitest) ---

  test('Playwright : même version dans e2e/, frontend/ et l\'image Docker du job CI frontend-browser', () => {
    const e2e = JSON.parse(read('e2e/package.json')).devDependencies['@playwright/test']
    const front = JSON.parse(read('frontend/package.json'))
    assert.equal(front.devDependencies.playwright, e2e, 'navigateurs du cache ~/.cache/ms-playwright partagés')
    assert.equal(front.devDependencies['@vitest/browser'], front.devDependencies.vitest.replace(/^\^/, ''))
    assert.equal(front.scripts['test:browser'], 'vitest run --config vitest.browser.config.js')
    const { config } = loadCompose(join(ROOT, '.github/workflows/ci.yml'))
    const job = config.jobs['frontend-browser']
    assert.equal(job.container.image, `mcr.microsoft.com/playwright:v${e2e}-noble`)
    const runs = job.steps.map((s) => s.run ?? '').join('\n')
    assert.match(runs, /bash scripts\/browser-tests\.sh --captures browser-captures/)
    assert.equal(job.steps.find((s) => (s.run ?? '').includes('browser-tests.sh')).env.BROWSER_LIBS, 'off')
    assert.ok(config.jobs.images.needs.includes('frontend-browser'))
  })

  test('devpilot-verify.sh lance les tests navigateur du front par défaut (BROWSER_TESTS=auto)', () => {
    const verify = read('devpilot-verify.sh')
    assert.match(verify, /case "\$\{BROWSER_TESTS:-auto\}" in/)
    assert.match(verify, /auto\)\n {4}if BROWSER_REASON="\$\(bash "\$ROOT\/scripts\/browser-tests\.sh" --supported 2>&1\)"; then\n.*\n {6}bash "\$ROOT\/scripts\/browser-tests\.sh"/)
    assert.match(verify, /0\) echo "\(BROWSER_TESTS=0 : tests navigateur du front SAUTÉS\)" ;;/)
    const config = read('frontend/vitest.browser.config.js')
    assert.match(config, /provider: 'playwright'/)
    assert.match(config, /include: \['tests-browser\/\*\*\/\*\.browser\.test\.js'\]/)
    const layout = read('frontend/tests-browser/CodeBlockLayout.browser.test.js')
    assert.match(layout, /const WIDTHS = \[1280, 375\]/)
  })

  test('scripts/browser-tests.sh --supported : Linux x86_64 Debian/Ubuntu ou macOS, sinon la raison', () => {
    const dir = mkdtempSync(join(tmpdir(), 'browser-tests-'))
    try {
      const release = join(dir, 'os-release')
      const run = (env) => spawnSync('bash', [join(ROOT, 'scripts/browser-tests.sh'), '--supported'],
        { encoding: 'utf8', env: { ...process.env, BROWSER_OS_RELEASE: release, ...env } })
      writeFileSync(release, 'ID=alpine\n')
      assert.equal(run({ BROWSER_UNAME_S: 'Darwin', BROWSER_UNAME_M: 'arm64' }).status, 0)
      const windows = run({ BROWSER_UNAME_S: 'MINGW64_NT', BROWSER_UNAME_M: 'x86_64' })
      assert.equal(windows.status, 1)
      assert.match(windows.stderr, /système MINGW64_NT non pris en charge/)
      assert.match(run({ BROWSER_UNAME_S: 'Linux', BROWSER_UNAME_M: 'aarch64' }).stderr, /architecture aarch64/)
      const alpine = run({ BROWSER_UNAME_S: 'Linux', BROWSER_UNAME_M: 'x86_64' })
      assert.equal(alpine.status, 1)
      assert.match(alpine.stderr, /distribution alpine/)
      assert.equal(run({ BROWSER_UNAME_S: 'Linux', BROWSER_UNAME_M: 'x86_64', BROWSER_LIBS: 'off' }).status, 0)
      const usage = spawnSync('bash', [join(ROOT, 'scripts/browser-tests.sh'), '--bogus'], { encoding: 'utf8' })
      assert.equal(usage.status, 2)
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  })
})

// Story #123 : captures de référence comparées EN CI : jeu de références propre à chaque environnement de rendu
// (e2e/capturePolicy.mjs, sans dépendance), mode strict en CI, réenregistrement à la demande.
describe('captures de référence par environnement (story #123)', async () => {
  const { captureAction, missingReferenceMessage, pendingAcceptance, referenceSegments, renderingMismatchMessage, screenshotSet, DEFAULT_SET } = await import('../e2e/capturePolicy.mjs')
  const { parse } = await import('yaml')
  const local = { browser: '143.0.7499.4', fonts: [241.47, 269.72, 1] }
  const ci = { browser: '143.0.7499.4', fonts: [238.1, 270.5, 1] }

  test('chaque jeu a son dossier : local = dossiers historiques, ci = __screenshots__/ci/<groupe>', () => {
    assert.equal(screenshotSet(undefined), DEFAULT_SET)
    assert.equal(screenshotSet(' '), 'local')
    assert.equal(screenshotSet('ci'), 'ci')
    assert.throws(() => screenshotSet('../x'), /E2E_SCREENSHOT_SET invalide/)
    assert.deepEqual(referenceSegments('local', 'charter'), ['charter'])
    assert.deepEqual(referenceSegments('ci', 'charter'), ['ci', 'charter'])
  })

  test('décision : comparée si le rendu est celui du jeu ; en CI (strict) un autre rendu fait échouer au lieu de joindre', () => {
    assert.equal(captureAction({ off: true, referenceExists: true, recorded: local, current: local }), 'off')
    assert.equal(captureAction({ referenceExists: false, recorded: null, current: ci }), 'record', 'amorçage du jeu (local)')
    // story #124 : en CI (strict), référence absente => enregistrée pour l'artefact PUIS échec : plus de passage vert
    // qui réenregistre le jeu sans rien comparer ; seul le réenregistrement demandé passe
    assert.equal(captureAction({ referenceExists: false, recorded: null, current: ci, strict: true }), 'record-and-fail')
    assert.equal(captureAction({ update: true, referenceExists: false, recorded: null, current: ci, strict: true }), 'record')
    assert.match(missingReferenceMessage('ci', 'ci/charter/login-en-desktop.png'), /e2e-screenshot-references-ci[\s\S]*e2e\/tests\/__screenshots__\/ci\//)
    assert.equal(captureAction({ update: true, referenceExists: true, recorded: local, current: ci, strict: true }), 'record')
    assert.equal(captureAction({ referenceExists: true, recorded: ci, current: { ...ci }, strict: true }), 'compare')
    assert.equal(captureAction({ referenceExists: true, recorded: local, current: ci }), 'attach')
    assert.equal(captureAction({ referenceExists: true, recorded: local, current: ci, strict: true }), 'fail')
    assert.equal(captureAction({ referenceExists: true, recorded: null, current: ci, strict: true }), 'fail', 'empreinte absente')
    // story #149 : jeu en attente d'acceptation (nouvelle charte) : jamais comparé ni figé, sauf réenregistrement demandé
    const pending = { ...local, pendingAcceptance: 'story #149' }
    assert.equal(captureAction({ referenceExists: true, recorded: pending, current: { ...local } }), 'attach')
    assert.equal(captureAction({ referenceExists: true, recorded: pending, current: { ...local }, strict: true }), 'attach')
    assert.equal(captureAction({ referenceExists: false, recorded: pending, current: local }), 'attach', 'jamais figé avant acceptation')
    assert.equal(captureAction({ update: true, referenceExists: true, recorded: pending, current: local }), 'record')
    assert.match(renderingMismatchMessage('ci', local, ci), /E2E_UPDATE_SCREENSHOTS=1 E2E_SCREENSHOT_SET=ci/)
  })

  test('les captures de la charte passent par cette politique, avec un rendering.json par jeu', () => {
    const captures = read('e2e/captures.mjs')
    assert.match(captures, /from '\.\/capturePolicy\.mjs'/)
    assert.match(captures, /E2E_SCREENSHOT_SET/)
    assert.match(captures, /E2E_SCREENSHOTS_STRICT === '1'/)
    assert.match(captures, /toHaveScreenshot\(\[\.\.\.segments, fileName\]/)
    assert.match(captures, /action === 'record-and-fail'\) throw new Error\(missingReferenceMessage/, 'story #124 : capture absente en CI => échec')
    assert.match(read('e2e/playwright.config.mjs'), /snapshotPathTemplate: '\{testDir\}\/__screenshots__\/\{arg\}\{ext\}'/)
    assert.ok(JSON.parse(read('e2e/tests/__screenshots__/charter/rendering.json')).browser, 'jeu local présent')
  })

  test('story #159 : le jeu local de la charte v2 est FIGÉ (plus de marque pendingAcceptance) et complet', () => {
    const rendering = JSON.parse(read('e2e/tests/__screenshots__/charter/rendering.json'))
    assert.equal(pendingAcceptance(rendering), null, 'captures v2 réenregistrées, relues et committées : comparées à chaque passage')
    assert.equal(captureAction({ referenceExists: true, recorded: rendering, current: { ...rendering } }), 'compare')
    const screens = [...read('e2e/tests/charter.spec.mjs').matchAll(/checkScreen\(page, testInfo, '([a-z-]+)'/g)].map((m) => m[1])
    assert.ok(screens.length >= 11, `écrans de la charte : ${screens}`)
    const files = new Set(readdirSync(join(ROOT, 'e2e/tests/__screenshots__/charter')))
    for (const screen of screens) {
      for (const lang of ['en', 'fr']) {
        for (const project of ['desktop', 'mobile']) assert.ok(files.has(`${screen}-${lang}-${project}.png`), `${screen}-${lang}-${project}.png`)
      }
    }
  })

  test('CI : jeu « ci », mode strict, système figé, réenregistrement manuel et artefact du jeu', () => {
    const workflow = parse(read('.github/workflows/ci.yml'))
    const job = workflow.jobs.e2e
    assert.equal(job['runs-on'], 'ubuntu-24.04', 'polices du système figées')
    assert.equal(job.env.E2E_SCREENSHOT_SET, 'ci')
    assert.equal(job.env.E2E_SCREENSHOTS_STRICT, '1')
    assert.match(job.env.E2E_UPDATE_SCREENSHOTS, /inputs\.update_screenshots == 'true' && '1' \|\| '0'/)
    assert.equal(workflow.on.workflow_dispatch.inputs.update_screenshots.type, 'boolean')
    const upload = job.steps.find((s) => s.with?.name === 'e2e-screenshot-references-ci')
    assert.equal(upload.with.path, 'e2e/tests/__screenshots__/ci')
    assert.equal(upload.if, 'always()')
  })
})
