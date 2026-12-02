// Cohérence du test navigateur de bout en bout (e2e/, exécuté par la CI avec Docker et Chromium) :
// vérifiable sans Docker ni navigateur. Lancement : node --test deploy-tests/*.test.mjs
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { withCourses, SOURCE, TARGET } from '../e2e/generate-roadmap.mjs'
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

  test('la CI exécute le scénario sur la pile complète avec un vrai MongoDB', () => {
    const ci = read('.github/workflows/ci.yml')
    assert.match(ci, /^ {2}e2e:/m)
    assert.match(ci, /-f docker-compose\.yml -f e2e\/docker-compose\.e2e\.yml/)
    assert.match(ci, /node e2e\/generate-roadmap\.mjs 100/)
    assert.match(ci, /npx playwright install --with-deps chromium/)
    assert.match(ci, /MONGO_IMAGE: mongo:7/)
  })
})
