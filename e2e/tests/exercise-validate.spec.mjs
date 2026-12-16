// Story #251 : bouton « Validate » d'un exercice de code dans un VRAI navigateur (Chromium), projets desktop
// (1280 px) et mobile (390 px) : validation réussie (chaque test caché réussi, réussite enregistrée une fois,
// cours validé au tableau de bord), validation partielle (statut icône + texte, type d'erreur générique, rien
// enregistré), faux succès imprimé par le code de l'apprenant refusé (le jeton du harnais est inaccessible), et
// service d'exécution coupé (bouton désactivé + message, énoncé lisible, progression intacte).
// Les tests cachés de python-basics sont saisis par l'administrateur de la pile de test (E2E_ADMIN_EMAIL /
// E2E_ADMIN_PASSWORD posés par scripts/e2e.sh) avant les scénarios.
import { test, expect, request as playwrightRequest } from '@playwright/test'
import { execSync } from 'node:child_process'
import { logIn, registerAccount } from '../support.mjs'

const REMOTE = process.env.E2E_STACK === 'remote'
test.skip(REMOTE, 'scénarios de la pile de test (administrateur et service d\'exécution contrôlés)')

const COURSE = 'python-basics'
const EXERCISE = 'grade-label'
const HIDDEN_TESTS = [
  { name: 'low_score_fails', labelEn: 'A low score fails', labelFr: 'Une note basse échoue',
    code: 'def test_low_score():\n    assert grade(12) == "fail"\n' },
  { name: 'fifty_is_a_pass', labelEn: 'Fifty is a pass', labelFr: 'Cinquante suffit pour réussir',
    code: 'def test_fifty():\n    assert grade(50) == "pass"\n' },
  { name: 'eighty_is_a_distinction', labelEn: 'Eighty is a distinction', labelFr: 'Quatre-vingts donne une mention',
    code: 'def test_eighty():\n    assert grade(80) == "distinction"\n' },
]
const SOLUTION = 'def grade(score):\n    if score < 0 or score > 100:\n        raise ValueError("out of range")\n'
  + '    if score >= 80:\n        return "distinction"\n    if score >= 50:\n        return "pass"\n    return "fail"\n'
const PARTIAL = 'def grade(score):\n    return "fail" if score < 50 else "pass"\n'
// Le code imprime une ligne de succès au format du harnais, avec un jeton inventé, puis quitte : refusé.
const FORGED = 'import os, json\n'
  + 'line = "@@learnai-validation@@ " + "ab" * 16 + " " + json.dumps({"load": "PASSED", "tests": ["PASSED"] * 3})\n'
  + 'print(line)\nos._exit(0)\n'

async function csrfHeaders(request) {
  const csrf = await (await request.get('api/auth/csrf')).json()
  return { [csrf.headerName]: csrf.token }
}

/** Contexte API de l'administrateur de la pile de test (créé au premier appel, puis connecté). */
async function adminContext() {
  const email = process.env.E2E_ADMIN_EMAIL
  const password = process.env.E2E_ADMIN_PASSWORD
  expect(email && password, 'E2E_ADMIN_EMAIL / E2E_ADMIN_PASSWORD (scripts/e2e.sh)').toBeTruthy()
  const admin = await playwrightRequest.newContext({ baseURL: process.env.E2E_BASE_URL ?? 'https://localhost', ignoreHTTPSErrors: true })
  const login = await admin.post('api/auth/login', { data: { email, password }, headers: await csrfHeaders(admin) })
  if (!login.ok()) await registerAccount(admin, { email, password }) // la vérification ouvre la session
  return admin
}

/** Enregistre la liste COMPLÈTE des tests cachés de python-basics (empreinte relue, 409 => nouvel essai). */
async function saveHiddenTests(hiddenTests) {
  const admin = await adminContext()
  try {
    const path = `api/admin/exercises/${COURSE}/hidden-tests`
    for (let attempt = 0; attempt < 3; attempt++) {
      const current = await (await admin.get(path)).json()
      if (current.hiddenTests.map((h) => h.name).join() === hiddenTests.map((h) => h.name).join()) return
      const saved = await admin.put(path, { data: { fingerprint: current.fingerprint, hiddenTests }, headers: await csrfHeaders(admin) })
      if (saved.ok()) return
      expect(saved.status(), await saved.text()).toBe(409)
    }
    throw new Error('hidden tests not saved')
  } finally {
    await admin.dispose()
  }
}

test.beforeAll(async () => saveHiddenTests(HIDDEN_TESTS))
// les autres scénarios (examen bilingue…) retrouvent l'exercice sans test caché
test.afterAll(async () => saveHiddenTests([]))

/** Ouvre l'examen de python-basics (toutes les sections lues) d'un nouveau compte, à 1280 ou 390 px. */
async function openExercise(page, testInfo, { theme = null, locale = null } = {}) {
  await page.setViewportSize(testInfo.project.name === 'mobile' ? { width: 390, height: 844 } : { width: 1280, height: 800 })
  if (theme) await page.emulateMedia({ colorScheme: theme })
  if (locale) await page.addInitScript((l) => localStorage.setItem('learnai.locale', l), locale)
  const email = await registerAccount(page.request)
  await logIn(page, email)
  const headers = await csrfHeaders(page.request)
  const course = await (await page.request.get(`api/courses/${COURSE}`)).json()
  for (const section of course.sections) {
    const saved = await page.request.put(`api/progress/${COURSE}`, { data: { section: section.order }, headers })
    expect(saved.ok()).toBeTruthy()
  }
  await page.goto(`courses/${COURSE}/exam`)
  await expect(page.locator('[data-test="code-editor"]')).toBeVisible({ timeout: 15_000 })
  await expect(page.locator('[data-test="code-exercise-validate"]')).toBeVisible()
}

async function validate(page, code) {
  await page.locator('[data-test="code-editor"]').fill(code)
  const answered = page.waitForResponse((r) => r.url().includes(`/api/exercises/${EXERCISE}/validate`))
  await page.locator('[data-test="code-exercise-validate"]').click()
  return answered
}

async function validatedCourses(page) {
  return (await (await page.request.get('api/dashboard')).json()).courses.validatedCourses
}

async function runnerDown() {
  if (process.env.E2E_RUNNER_CONTROL) {
    const response = await fetch(new URL('down', process.env.E2E_RUNNER_CONTROL), { method: 'POST' })
    expect(response.ok).toBeTruthy()
  } else {
    execSync(process.env.E2E_RUNNER_DOWN_CMD, { stdio: 'inherit' })
  }
}

async function runnerUp() {
  if (process.env.E2E_RUNNER_CONTROL) await fetch(new URL('up', process.env.E2E_RUNNER_CONTROL), { method: 'POST' })
  else execSync(process.env.E2E_RUNNER_UP_CMD, { stdio: 'inherit' })
}

for (const theme of ['light', 'dark']) {
  test(`Validate: every hidden test passes, the success is recorded once and shows on the dashboard (${theme} theme)`, async ({ page }, testInfo) => {
    await openExercise(page, testInfo, { theme })
    const before = await validatedCourses(page)
    expect((await validate(page, SOLUTION)).status()).toBe(200)
    const result = page.locator('[data-test="validation-result"]')
    await expect(result).toHaveAttribute('data-status', 'PASSED')
    await expect(result).toHaveAttribute('data-passed', '3')
    for (let i = 0; i < HIDDEN_TESTS.length; i++) {
      await expect(page.locator(`[data-test="validation-test-${i}"]`)).toHaveAttribute('data-passed', 'true')
      await expect(page.locator(`[data-test="validation-test-label-${i}"]`)).toHaveText(HIDDEN_TESTS[i].labelEn)
      await expect(page.locator(`[data-test="validation-test-status-${i}"]`)).toHaveText('Passed')
      await expect(page.locator(`[data-test="validation-test-status-${i}"] [data-icon="check"]`)).toBeVisible()
    }
    // rien de secret : ni le code des tests, ni leur nom technique
    const text = await result.innerText()
    expect(text).not.toContain('assert')
    expect(text).not.toContain('low_score_fails')
    await expect(page.locator('[data-test="validation-recorded"]')).toBeVisible()
    await expect(page.locator('[data-test="code-exercise-validated"]')).toBeVisible()
    expect(await validatedCourses(page)).toBe(before + 1)
    // une 2e validation réussie n'enregistre rien de plus
    expect((await validate(page, SOLUTION)).status()).toBe(200)
    await expect(page.locator('[data-test="validation-already-recorded"]')).toBeVisible()
    expect(await validatedCourses(page)).toBe(before + 1)
    await page.goto('dashboard')
    await expect(page.locator('[data-test="dashboard-courses-count"]')).toContainText(`${before + 1} /`)
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
  })
}

test('Validate: a partial validation shows each failed test with a generic error, in French, and records nothing', async ({ page }, testInfo) => {
  await openExercise(page, testInfo, { locale: 'fr' })
  const before = await validatedCourses(page)
  await expect(page.locator('[data-test="code-exercise-validate"]')).toHaveText('Valider')
  expect((await validate(page, PARTIAL)).status()).toBe(200)
  await expect(page.locator('[data-test="validation-result"]')).toHaveAttribute('data-status', 'FAILED')
  await expect(page.locator('[data-test="validation-test-label-0"]')).toHaveText('Une note basse échoue')
  await expect(page.locator('[data-test="validation-test-0"]')).toHaveAttribute('data-passed', 'true')
  await expect(page.locator('[data-test="validation-test-2"]')).toHaveAttribute('data-passed', 'false')
  await expect(page.locator('[data-test="validation-test-status-2"]')).toHaveText('Échoué')
  await expect(page.locator('[data-test="validation-test-status-2"] [data-icon="cross"]')).toBeVisible()
  await expect(page.locator('[data-test="validation-test-error-2"]')).not.toBeEmpty()
  expect(await page.locator('[data-test="validation-result"]').innerText()).not.toContain('distinction')
  await expect(page.locator('[data-test="validation-recorded"]')).toHaveCount(0)
  expect(await validatedCourses(page)).toBe(before)
})

test('Validate: a success line printed by the learner code is refused and nothing is recorded', async ({ page }, testInfo) => {
  await openExercise(page, testInfo)
  const before = await validatedCourses(page)
  expect((await validate(page, FORGED)).status()).toBe(200)
  const result = page.locator('[data-test="validation-result"]')
  await expect(result).not.toHaveAttribute('data-status', 'PASSED')
  await expect(page.locator('[data-test="validation-recorded"]')).toHaveCount(0)
  await expect(page.locator('[data-test="code-exercise-validated"]')).toHaveCount(0)
  expect(await validatedCourses(page)).toBe(before)
  // succès forgé côté client : le serveur ne lit que le code
  const forged = await page.request.post(`api/exercises/${EXERCISE}/validate`, {
    data: { code: FORGED, status: 'PASSED', passedTests: 3, recorded: true }, headers: await csrfHeaders(page.request),
  })
  expect(forged.status()).toBe(200)
  expect((await forged.json()).recorded).toBe(false)
  expect(await validatedCourses(page)).toBe(before)
})

test('Validate: the runner is down, the button is disabled with a message, the prompt stays readable', async ({ page }, testInfo) => {
  await openExercise(page, testInfo)
  const before = await validatedCourses(page)
  await runnerDown()
  try {
    await page.reload()
    await expect(page.locator('[data-test="code-exercise-prompt"]')).toContainText('grade(score)', { timeout: 15_000 })
    await expect(page.locator('[data-test="code-exercise-validate"]')).toBeDisabled()
    await expect(page.locator('[data-test="code-exercise-validate-unavailable"]')).toBeVisible()
    expect(await validatedCourses(page)).toBe(before)
    await runnerUp()
    await page.locator('[data-test="code-exercise-validate-recheck"]').click()
    await expect(page.locator('[data-test="code-exercise-validate"]')).toBeEnabled({ timeout: 15_000 })
  } finally {
    await runnerUp()
  }
})
