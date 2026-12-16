// Story #250 : bouton « Run » d'un exercice de code dans un VRAI navigateur (Chromium), projets desktop (1280 px)
// et mobile (390 px) : exécution réussie (stdout/stderr séparés, Unicode, double clic = une exécution, contraste de
// la console >= 4,5:1 en clair et en sombre), erreur de syntaxe (type, ligne, message ; pas de page d'erreur),
// délai dépassé (bouton désactivé + indicateur pendant l'exécution) et service coupé (message, page utilisable,
// bouton Copier d'une leçon toujours ancré). Pile locale : e2e/fake-runner.py (E2E_RUNNER_CONTROL) ; pile Docker :
// vrai runner-service arrêté par E2E_RUNNER_DOWN_CMD / relancé par E2E_RUNNER_UP_CMD.
import { test, expect } from '@playwright/test'
import { execSync } from 'node:child_process'
import { logIn, registerAccount } from '../support.mjs'

const REMOTE = process.env.E2E_STACK === 'remote'
test.skip(REMOTE, 'scénarios de la pile de test (comptes créés par l\'API, service d\'exécution contrôlé)')

const COURSE = 'python-basics'

/** Ouvre l'examen de python-basics (toutes les sections lues) d'un nouveau compte, à 1280 ou 390 px. */
async function openExercise(page, testInfo, { theme = null, locale = null } = {}) {
  await page.setViewportSize(testInfo.project.name === 'mobile' ? { width: 390, height: 844 } : { width: 1280, height: 800 })
  // thème = préférence du système (compte sans thème choisi) ; langue choisie avant la connexion
  if (theme) await page.emulateMedia({ colorScheme: theme })
  if (locale) await page.addInitScript((l) => localStorage.setItem('learnai.locale', l), locale)
  const email = await registerAccount(page.request)
  await logIn(page, email)
  const csrf = await (await page.request.get('api/auth/csrf')).json()
  const course = await (await page.request.get(`api/courses/${COURSE}`)).json()
  for (const section of course.sections) {
    const saved = await page.request.put(`api/progress/${COURSE}`, { data: { section: section.order }, headers: { [csrf.headerName]: csrf.token } })
    expect(saved.ok()).toBeTruthy()
  }
  await page.goto(`courses/${COURSE}/exam`)
  await expect(page.locator('[data-test="code-editor"]')).toBeVisible({ timeout: 15_000 })
}

async function execute(page, code) {
  await page.locator('[data-test="code-editor"]').fill(code)
  await page.locator('[data-test="code-exercise-execute"]').click()
}

/** Rapport de contraste WCAG entre la couleur du texte et le fond d'un élément. */
async function contrastOf(locator) {
  return locator.evaluate((el) => {
    const parse = (c) => c.match(/[\d.]+/g).slice(0, 3).map(Number)
    const lum = (rgb) => {
      const [r, g, b] = rgb.map((v) => { const s = v / 255; return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4 })
      return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
    const style = getComputedStyle(el)
    const [a, b] = [lum(parse(style.color)), lum(parse(style.backgroundColor))]
    return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05)
  })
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
  test(`Run a Python program: stdout and stderr apart, Unicode, one run per double click (${theme} theme)`, async ({ page }, testInfo) => {
    await openExercise(page, testInfo, { theme })
    const runs = []
    page.on('request', (r) => { if (r.url().includes('/api/exercises/') && r.method() === 'POST') runs.push(r.url()) })
    await page.locator('[data-test="code-editor"]').fill("import sys\nprint('Bonjour é 🎉')\nprint('warning ✓', file=sys.stderr)\n")
    const answered = page.waitForResponse((r) => r.url().includes('/api/exercises/grade-label/run'))
    await page.locator('[data-test="code-exercise-execute"]').dblclick()
    expect((await answered).status()).toBe(200)
    const console_ = page.locator('[data-test="code-console"]')
    await expect(console_).toHaveAttribute('data-state', 'ok')
    await expect(page.locator('[data-test="code-console-stdout"]')).toHaveText('Bonjour é 🎉\n')
    await page.locator('[data-test="code-console-tab-stderr"]').click()
    await expect(page.locator('[data-test="code-console-stderr"]')).toHaveText('warning ✓\n')
    expect(runs).toHaveLength(1)
    expect(await contrastOf(page.locator('[data-test="code-console-stderr"]'))).toBeGreaterThanOrEqual(4.5)
    expect(await contrastOf(page.locator('[data-test="code-editor"]'))).toBeGreaterThanOrEqual(4.5)
    await expect(page.locator('html')).toHaveAttribute('data-theme', theme)
    // Vérification visuelle manuelle (story #250) : E2E_EXERCISE_CAPTURES=<dossier> enregistre la zone de l'exercice.
    if (process.env.E2E_EXERCISE_CAPTURES) {
      await page.locator('[data-test="code-exercise"]').screenshot({
        path: `${process.env.E2E_EXERCISE_CAPTURES}/exercise-run-${theme}-${testInfo.project.name}.png`, animations: 'disabled'
      })
    }
    // rien ne déborde horizontalement (390 px compris)
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
  })
}

test('Run a program with a syntax error: Python type, line and message in the console, no error page', async ({ page }, testInfo) => {
  await openExercise(page, testInfo)
  await execute(page, "x = 1\nprint('missing'\n")
  await expect(page.locator('[data-test="code-console"]')).toHaveAttribute('data-state', 'error')
  await expect(page.locator('[data-test="code-console-message"]')).toHaveText('Your code has a syntax error.')
  await expect(page.locator('[data-test="code-console-error-type"]')).toHaveText('SyntaxError')
  await expect(page.locator('[data-test="code-console-error-line"]')).toHaveText(/line 2/)
  await expect(page.locator('[data-test="code-console-error-message"]')).toContainText('never closed')
  await expect(page.locator('[data-test="code-console-stderr"]')).toContainText('SyntaxError')
  await expect(page).toHaveURL(/\/exam$/)
  await expect(page.locator('[data-test="code-exercise-title"]')).toBeVisible()
})

test('Run an endless loop: button disabled with a loading indicator, then the time-out message', async ({ page }, testInfo) => {
  test.setTimeout(90_000)
  await openExercise(page, testInfo)
  await execute(page, 'while True:\n    pass\n')
  const button = page.locator('[data-test="code-exercise-execute"]')
  await expect(button).toBeDisabled()
  await expect(button).toHaveAttribute('aria-busy', 'true')
  await expect(page.locator('[data-test="code-exercise-execute-spinner"]')).toBeVisible()
  await expect(page.locator('[data-test="code-console"]')).toHaveAttribute('data-state', 'limit', { timeout: 30_000 })
  await expect(page.locator('[data-test="code-console-message"]')).toHaveText(/^Your program was stopped after \d+ s: look for an endless loop/)
  await expect(button).toBeEnabled()
})

test('Run with the runner service stopped: clear message in French, page still usable', async ({ page }, testInfo) => {
  test.skip(!process.env.E2E_RUNNER_CONTROL && !process.env.E2E_RUNNER_DOWN_CMD, 'service d\'exécution non contrôlable ici')
  await openExercise(page, testInfo, { locale: 'fr' })
  await runnerDown()
  try {
    await execute(page, "print('bonjour')\n")
    await expect(page.locator('[data-test="code-console"]')).toHaveAttribute('data-state', 'unavailable', { timeout: 20_000 })
    await expect(page.locator('[data-test="code-console-message"]')).toHaveText(/^Le service d'exécution est indisponible pour le moment/)
    // énoncé lisible, éditeur modifiable, boutons utilisables
    await expect(page.locator('[data-test="code-exercise-prompt"]')).toBeVisible()
    await page.locator('[data-test="code-editor"]').fill("print('encore')\n")
    await expect(page.locator('[data-test="code-editor"]')).toHaveValue("print('encore')\n")
    await expect(page.locator('[data-test="code-exercise-execute"]')).toBeEnabled()
    // bouton Copier d'une leçon : visible, utilisable, ancré en haut à droite de son bloc
    await page.goto(`courses/${COURSE}?section=1`)
    const block = page.locator('[data-test="code-block"]').first()
    await block.scrollIntoViewIfNeeded()
    const copy = block.locator('[data-test="code-copy"]')
    await expect(copy).toBeEnabled()
    const [b, c] = [await block.boundingBox(), await copy.boundingBox()]
    expect(Math.abs((b.x + b.width) - (c.x + c.width))).toBeLessThan(16)
    expect(Math.abs(b.y - c.y)).toBeLessThan(16)
    expect(c.width).toBeGreaterThanOrEqual(44)
    expect(c.height).toBeGreaterThanOrEqual(44)
  } finally {
    await runnerUp()
  }
})
