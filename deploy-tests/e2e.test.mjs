// Cohérence du test navigateur de bout en bout (e2e/, lancé par scripts/e2e.sh : en local sans Docker avec
// E2E=1 ./devpilot-verify.sh, ou sur la pile Docker par la CI) : vérifiable sans Docker ni navigateur.
// Lancement : node --test deploy-tests/*.test.mjs
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, mkdtempSync, writeFileSync, chmodSync, rmSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { withCourses, SOURCE, TARGET } from '../e2e/generate-roadmap.mjs'
import { median } from '../e2e/stats.mjs'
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
    assert.deepEqual(Object.keys(config.services), ['backend'])
    assert.equal(backend.privileged, undefined)
    assert.equal(backend.network_mode, undefined)
    const env = environmentOf(backend)
    assert.equal(env.ROADMAP_SEED_FILE, 'file:/config/perf-roadmap.json')
    assert.equal(env.MAIL_HOST, '', 'pas de SMTP : lien écrit dans le journal')
    assert.deepEqual(backend.configs, [{ source: 'perf-roadmap', target: '/config/perf-roadmap.json' }])
    assert.equal(join(ROOT, config.configs['perf-roadmap'].file), TARGET)
    assert.match(read('backend/src/main/java/com/learnai/mail/LoggingVerificationMailer.java'),
      /verification email for \{\} not sent\. Link: \{\}/, 'format lu par le test (email puis lien avec token=)')
  })

  test('le scénario mesure 100 modules en moins de 2 s avec les sélecteurs réels de l\'interface', () => {
    const spec = read('e2e/tests/dashboard.spec.mjs')
    assert.match(spec, /const MODULES = 100/)
    assert.match(spec, /const MAX_MS = 2000/)
    // Inscription réelle : preuve de travail résolue comme dans le navigateur.
    assert.match(spec, /api\/auth\/register-challenge/)
    assert.match(spec, /proof/)
    const login = read('frontend/src/views/LoginView.vue')
    for (const selector of ['email', 'password', 'submit']) {
      assert.match(spec, new RegExp(`data-test="${selector}"`))
      assert.match(login, new RegExp(`data-test="${selector}"`))
    }
    assert.match(read('frontend/src/components/RoadmapStep.vue'), /data-test="course-status"/)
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

  test('scripts/e2e.sh : pile locale sans Docker (vrai MongoDB, backend, vite preview) ou pile Docker', () => {
    const script = read('scripts/e2e.sh')
    assert.match(script, /node "\$ROOT\/e2e\/generate-roadmap\.mjs" 100/)
    assert.match(script, /COMPOSE_FILES=\(-f docker-compose\.yml -f e2e\/docker-compose\.e2e\.yml\)/)
    assert.match(script, /REAL_MONGO_CMD="bash '\$ROOT\/scripts\/e2e\.sh' --local-stack" bash "\$ROOT\/scripts\/real-mongo-tests\.sh"/)
    assert.equal(join(ROOT, 'e2e/.generated/perf-roadmap.json'), TARGET)
    assert.match(script, /ROADMAP_SEED_FILE="file:\$ROOT\/e2e\/\.generated\/perf-roadmap\.json"/)
    assert.match(script, /MAIL_HOST=""/)
    assert.match(script, /API_PROXY_TARGET="http:\/\/127\.0\.0\.1:\$API_PORT"/)
    assert.match(script, /vite\.js preview/)
    assert.match(script, /scripts\/e2e-browser-libs\.py/)
    assert.match(read('frontend/vite.config.js'), /preview: \{ proxy: apiProxy \}/)
    assert.match(read('frontend/vite.config.js'), /process\.env\.API_PROXY_TARGET/)
    assert.match(read('devpilot-verify.sh'), /if \[ "\$\{E2E:-0\}" = "1" \]; then\n.*\n  bash "\$ROOT\/scripts\/e2e\.sh"/)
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
})
