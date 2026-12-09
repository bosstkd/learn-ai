// Story #118 : chaque écran routé de l'apprenant parcouru dans un vrai navigateur, en FRANÇAIS puis en ANGLAIS,
// projets desktop (1280 px) et mobile (375 px) : inscription, connexion, vérification d'email, positionnement,
// tableau de bord, roadmap, lecture de cours (+ quiz de rappel), points clés, examen et correction, révisions
// espacées. Sur chaque écran : textes de l'interface dans la langue choisie, AUCUNE clé de traduction brute
// affichée, et tout bloc de contenu pédagogique porte la langue dans laquelle il est servi (story #129 : variante
// française livrée => lang="fr", sinon repli anglais lang="en" + mention « Contenu disponible en anglais uniquement »).
import { test, expect } from '@playwright/test'
import { readFileSync, readdirSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { logIn, registerAccount } from '../support.mjs'

const REMOTE = process.env.E2E_STACK === 'remote'
test.skip(REMOTE, 'scénarios de la pile de test (comptes créés par l\'API, journal du backend)')

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..')
const LOCALES = join(ROOT, 'frontend', 'src', 'locales')
const COURSE = 'python-basics'

/** Catalogue complet (entrée + écrans paresseux) d'une langue, tel que livré. */
function catalogOf(lang) {
  const dirs = ['', ...readdirSync(LOCALES, { withFileTypes: true }).filter((e) => e.isDirectory()).map((e) => e.name)]
  return Object.assign({}, ...dirs.map((d) => JSON.parse(readFileSync(join(LOCALES, d, `${lang}.json`), 'utf8'))))
}
const CATALOGS = { fr: catalogOf('fr'), en: catalogOf('en') }
// Premiers segments des clés (« exam », « dashboard »…) : une clé brute affichée ressemble à « exam.submit ».
const NAMESPACES = [...new Set(Object.keys(CATALOGS.en).map((k) => k.split('.')[0]))]
const RAW_KEY = new RegExp(`\\b(?:${NAMESPACES.join('|')})\\.[a-zA-Z][\\w.]*`, 'g')

// Contenu pédagogique : leçons, points clés, énoncés/options/corrections d'examen et de quiz, cartes, titres.
const CONTENT = [
  '[data-test="markdown"]', '.inline-text', '[data-test="course-heading"]', '[data-test="section-title"]',
  '[data-test="exam-heading"]', '[data-test="question-prompt"]', '.placement-option span', '[data-test="card-course"]',
  '[data-test="step-description"]', '[data-test="roadmap-description"]', '.toc-title'
].join(', ')

// Bonnes réponses du thème « programmation » du questionnaire livré : l'étape Python est validée par le positionnement
// (les autres thèmes répondus « I don't know ») => flashcards à réviser, cours et examen ouverts.
const PLACEMENT = JSON.parse(readFileSync(join(ROOT, 'backend', 'src', 'main', 'resources', 'placement', 'ai-engineer.json'), 'utf8'))
const PROGRAMMING = Object.fromEntries(PLACEMENT.domains.find((d) => d.id === 'programming').knowledge.map((q) => [q.id, q.correctOptionId]))

/** Texte de l'interface hors contenu anglais (blocs lang="en", code) : aucune clé de traduction brute. */
async function expectNoRawKey(page, where) {
  // nœuds texte un par un, séparés par une espace (deux éléments voisins ne forment jamais une fausse clé)
  const text = await page.evaluate(() => {
    const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT)
    const parts = []
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      if (!node.parentElement.closest('[lang="en"], pre, code, script, style')) parts.push(node.nodeValue)
    }
    return parts.join(' ')
  })
  expect(text.match(RAW_KEY) ?? [], `${where} : clés brutes affichées`).toEqual([])
  // attributs lus par les aides techniques
  const labels = await page.evaluate(() => [...document.querySelectorAll('[aria-label], [title], [placeholder]')]
    .map((e) => [e.getAttribute('aria-label'), e.getAttribute('title'), e.getAttribute('placeholder')].filter(Boolean).join(' ')))
  expect(labels.join(' ').match(RAW_KEY) ?? [], `${where} : clés brutes dans les attributs`).toEqual([])
}

/**
 * Chaque bloc de contenu affiché porte (lui ou un parent) la langue dans laquelle il est servi : en anglais, toujours
 * "en" ; en français, "fr" (variante livrée) ou "en" (repli). Renvoie leur nombre.
 */
async function expectContentMarkedEnglish(page, lang, where) {
  const blocks = await page.evaluate((selectors) => [...document.querySelectorAll(selectors)].map((e) => ({
    html: e.outerHTML.slice(0, 100), lang: e.closest('[lang]:not(html)')?.getAttribute('lang') ?? null
  })), CONTENT)
  const allowed = lang === 'fr' ? ['en', 'fr'] : ['en']
  expect(blocks.filter((b) => !allowed.includes(b.lang)).map((b) => b.html), `${where} : contenu sans langue`).toEqual([])
  return blocks.length
}

async function checkScreen(page, lang, where) {
  await expect(page.locator('html')).toHaveAttribute('lang', lang)
  await expectNoRawKey(page, where)
  return expectContentMarkedEnglish(page, lang, where)
}

for (const lang of ['fr', 'en']) {
  const tr = (key) => CATALOGS[lang][key]

  test(`every learner screen in ${lang === 'fr' ? 'French' : 'English'}, without raw keys, content marked with its language`,
    async ({ browser, baseURL, request }, testInfo) => {
      test.setTimeout(240_000)
      const context = await browser.newContext({
        baseURL, ignoreHTTPSErrors: true, locale: lang === 'fr' ? 'fr-FR' : 'en-US', viewport: testInfo.project.use.viewport
      })
      // choix de langue mémorisé (comme après un clic sur FR | EN) : appliqué dès le premier affichage
      await context.addInitScript((l) => localStorage.setItem('learnai.locale', l), lang)
      const page = await context.newPage()

      // --- inscription, connexion, vérification d'email (sans jeton : saisie du code)
      await page.goto('register')
      await expect(page.locator('h1')).toHaveText(tr('register.title'))
      await checkScreen(page, lang, 'register')
      await page.goto('login')
      await expect(page.locator('h1')).toHaveText(tr('login.title'))
      await checkScreen(page, lang, 'login')
      await page.goto('verify-email')
      await expect(page.locator('h1')).toHaveText(tr('verify.title'))
      await expect(page.locator('[data-test="verify-code-form"]')).toBeVisible()
      await checkScreen(page, lang, 'verify-email')

      // --- tableau de bord (accueil après connexion)
      const email = await registerAccount(request)
      await logIn(page, email)
      await expect(page.locator('[data-test="dashboard-heading"]')).toHaveText(tr('dashboard.title'))
      await expect(page.locator('[data-test="dashboard-courses-count"]')).toBeVisible()
      await expect(page.locator('[data-test="nav-dashboard"]')).toHaveText(tr('nav.dashboard'))
      await checkScreen(page, lang, 'dashboard')

      // --- positionnement : intro, questions (contenu anglais), résultat
      await page.goto('placement')
      await expect(page.locator('h1')).toHaveText(tr('placement.title'))
      await page.locator('[data-test="start"]').click()
      let questions = 0
      const level = page.locator('[data-test="placement-level"]')
      for (;;) {
        // question suivante affichée, ou résultat après la dernière
        await expect(page.locator('fieldset[data-test^="question-"], [data-test="placement-level"]').first()).toBeVisible()
        if (await level.count()) break
        const fieldset = page.locator('fieldset[data-test^="question-"]')
        const id = (await fieldset.getAttribute('data-test')).slice('question-'.length)
        if (questions === 0) expect(await checkScreen(page, lang, 'placement question')).toBeGreaterThan(1)
        const option = id === PLACEMENT.goalQuestion.id ? PLACEMENT.goalQuestion.options[0].id : (PROGRAMMING[id] ?? 'idk')
        await fieldset.locator(`[data-test="option-${option}"]`).check()
        await page.locator('[data-test="next"]').click()
        // attendre que cette question soit remplacée (question suivante ou résultat) avant de continuer
        await expect(page.locator(`fieldset[data-test="question-${id}"]`)).toHaveCount(0, { timeout: 15_000 })
        questions++
        if (questions > 40) throw new Error('placement questionnaire did not end')
      }
      await expect(page.locator('[data-test="placement-level"]')).toBeVisible()
      await checkScreen(page, lang, 'placement result')

      // --- roadmap
      await page.goto('roadmap')
      await expect(page.locator('[data-test="course-status"]').first()).toBeVisible()
      await expect(page.locator('[data-test="nav-roadmap"]')).toHaveText(tr('nav.roadmap'))
      expect(await checkScreen(page, lang, 'roadmap')).toBeGreaterThan(0)
      // Story #129 : titres et descriptions des modules dans la langue choisie (variante française livrée)
      await expect(page.locator('[data-test="step-python"] [data-test="step-description"]')).toHaveAttribute('lang', lang)

      // --- lecture de cours (+ quiz de rappel de fin de section)
      await page.goto(`courses/${COURSE}?section=1`)
      await expect(page.locator('[data-test="course-heading"]')).toBeVisible()
      await expect(page.locator('[data-test="course-section"] [data-test="markdown"]').first()).toBeVisible()
      // Story #131 : tout le contenu livré est traduit : leçon servie dans la langue choisie, sans repli
      await expect(page.locator('[data-test="english-content-badge"]')).toHaveCount(0)
      await expect(page.locator('[data-test="content-fallback"]')).toHaveCount(0)
      await expect(page.locator('[data-test="course-heading"]')).toHaveAttribute('lang', lang)
      const recall = page.locator('[data-test="section-recall"]')
      await expect(recall).toBeVisible()
      await expect(recall.locator('h2, h3').first()).toHaveText(tr('recall.title'))
      // Story #43 : questions affichées au démarrage du quiz, section masquée pendant la réponse.
      await recall.locator('[data-test="recall-start"]').click()
      await expect(page.locator('[data-test="section-hidden"]')).toBeVisible()
      const recallForm = recall.locator('form[data-test^="recall-form-"]').first()
      await recallForm.locator('input[type="radio"]').first().check()
      await recallForm.locator('[data-test^="recall-submit-"]').click()
      await expect(recall.locator('[data-test^="recall-feedback-"]').first()).toBeVisible()
      expect(await checkScreen(page, lang, 'course + recall quiz')).toBeGreaterThan(3)

      // --- points clés du cours
      await page.goto(`courses/${COURSE}/takeaways`)
      await expect(page.locator('[data-test="takeaways-section-1"]')).toBeVisible()
      await expect(page.locator('[data-test="english-content-badge"]')).toHaveCount(0)
      expect(await checkScreen(page, lang, 'takeaways')).toBeGreaterThan(0)

      // --- examen : consignes et questions dans la langue choisie ; puis correction
      await page.goto(`courses/${COURSE}/exam`)
      const slides = page.locator('[data-test^="exam-slide-"]')
      await expect(slides.first()).toBeVisible({ timeout: 15_000 })
      await expect(page.locator('[data-test="english-content-badge"]')).toHaveCount(0)
      expect(await checkScreen(page, lang, 'exam')).toBeGreaterThan(5)
      const count = await slides.count()
      for (let i = 1; i <= count; i++) {
        const slide = page.locator(`[data-test="exam-slide-${i}"]`)
        await expect(slide).toBeVisible()
        const radio = slide.locator('input[type="radio"]').first()
        if (await radio.count()) await radio.check()
        else await slide.locator('input.exam-answer').fill('my answer')
        if (i < count) await page.locator('[data-test="exam-next"]').click()
      }
      await expect(page.locator('[data-test="exam-submit"]')).toHaveText(tr('exam.submit'))
      await page.locator('[data-test="exam-submit"]').click()
      await expect(page.locator('[data-test="exam-result"]')).toBeVisible()
      await expect(page.locator('[data-test="exam-status"]')).toHaveText(/./)
      expect([tr('exam.statusValidated'), tr('exam.statusNotValidated')])
        .toContain((await page.locator('[data-test="exam-status"]').textContent()).trim())
      expect(await checkScreen(page, lang, 'exam correction')).toBeGreaterThan(5)

      // --- révisions espacées (cartes des cours validés par le positionnement)
      await page.goto('reviews')
      await expect(page.locator('[data-test="reviews-heading"]')).toHaveText(tr('reviews.title'))
      await expect(page.locator('[data-test="card-front"]')).toBeVisible()
      await page.locator('[data-test="show-answer"]').click()
      await expect(page.locator('[data-test="card-back"]')).toBeVisible()
      expect(await checkScreen(page, lang, 'reviews')).toBeGreaterThan(1)

      // --- story #140 : quiz de révision mixte (cours validés par le positionnement), corrigé dans la langue choisie
      await page.goto('reviews/quiz')
      await expect(page.locator('[data-test="quiz-heading"]')).toHaveText(tr('reviewQuiz.title'))
      const quizForm = page.locator('form[data-test^="recall-form-"]').first()
      await expect(quizForm).toBeVisible()
      const quizRadio = quizForm.locator('input[type="radio"]').first()
      if (await quizRadio.count()) await quizRadio.check()
      else await quizForm.locator('input.exam-answer').fill('my answer')
      await quizForm.locator('[data-test^="recall-submit-"]').click()
      await expect(page.locator('[data-test^="recall-feedback-"]').first()).toBeVisible()
      expect(await checkScreen(page, lang, 'mixed review quiz')).toBeGreaterThan(1)

      await context.close()
    })
}

// Story #129 : changer de langue au milieu d'une leçon (variante française livrée de python-oop-and-modules) recharge
// le texte dans la nouvelle langue, à la MÊME section, sans revenir au début ; le code des blocs est identique.
test('switching language mid-lesson reloads the text at the same section, code unchanged', async ({ browser, baseURL }, testInfo) => {
  test.setTimeout(120_000)
  const context = await browser.newContext({
    baseURL, ignoreHTTPSErrors: true, locale: 'en-US', viewport: testInfo.project.use.viewport
  })
  await context.addInitScript(() => localStorage.setItem('learnai.locale', 'en'))
  const page = await context.newPage()
  const email = await registerAccount(page.request)
  await logIn(page, email)
  await expect(page.locator('[data-test="dashboard-heading"]')).toBeVisible()
  await page.goto('courses/python-oop-and-modules?section=2')
  const title = page.locator('[data-test="section-title"]')
  await expect(title).toHaveText('Virtual environments and pip')
  const code = await page.locator('[data-test="course-section"] pre').first().textContent()

  await page.locator('[data-test="language-fr"]').click()
  await expect(title).toHaveText('Environnements virtuels et pip')
  await expect(title).toHaveAttribute('lang', 'fr')
  await expect(page).toHaveURL(/section=2/)
  await expect(page.locator('[data-test="section-position"]')).toContainText('2')
  await expect(page.locator('[data-test="course-section"] [data-test="content-fallback"]')).toHaveCount(0)
  expect(await page.locator('[data-test="course-section"] pre').first().textContent()).toBe(code)

  await page.locator('[data-test="language-en"]').click()
  await expect(title).toHaveText('Virtual environments and pip')
  await context.close()
})

// Story #130 : examen dont la variante française est livrée (python-oop-and-modules). Énoncés en français, langue
// changée AVANT l'envoi : mêmes questions (identifiants), réponses conservées, aucun nouveau tirage ; puis correction
// relue dans l'autre langue avec le même score. Projets desktop et mobile.
const OOP = 'python-oop-and-modules'
const OOP_SECTIONS = readFileSync(join(ROOT, 'backend', 'src', 'main', 'resources', 'courses', `${OOP}.md`), 'utf8')
  .split('\n').filter((l) => /^## /.test(l)).length
const FR_EXAM = JSON.parse(readFileSync(join(ROOT, 'backend', 'src', 'main', 'resources', 'i18n', 'fr', 'exams', `${OOP}.json`), 'utf8'))

test('switching language mid-exam keeps the same questions, answers and score', async ({ browser, baseURL }, testInfo) => {
  test.setTimeout(120_000)
  const context = await browser.newContext({
    baseURL, ignoreHTTPSErrors: true, locale: 'fr-FR', viewport: testInfo.project.use.viewport
  })
  await context.addInitScript(() => localStorage.setItem('learnai.locale', 'fr'))
  const page = await context.newPage()
  const email = await registerAccount(page.request)
  await logIn(page, email)
  // toutes les sections lues (condition d'accès à l'examen, story #22)
  const csrf = await (await page.request.get('api/auth/csrf')).json()
  for (let n = 1; n <= OOP_SECTIONS; n++) {
    const saved = await page.request.put(`api/progress/${OOP}`, { data: { section: n }, headers: { [csrf.headerName]: csrf.token } })
    expect(saved.ok()).toBeTruthy()
  }

  await page.goto(`courses/${OOP}/exam`)
  const slides = page.locator('[data-test^="exam-slide-"]')
  await expect(slides.first()).toBeVisible({ timeout: 15_000 })
  const firstPrompt = page.locator('[data-test="exam-slide-1"] legend .inline-text')
  await expect(firstPrompt).toHaveAttribute('lang', 'fr')
  const frPrompts = new Set(FR_EXAM.questions.map((q) => q.prompt.replace(/`/g, '')))
  expect(frPrompts.has((await firstPrompt.textContent()).trim())).toBeTruthy()
  await expect(page.locator('[data-test="content-fallback"]')).toHaveCount(0)
  const ids = await page.locator('fieldset[data-test^="question-"]').evaluateAll((els) => els.map((e) => e.dataset.test))

  const count = await slides.count()
  for (let i = 1; i <= count; i++) {
    const slide = page.locator(`[data-test="exam-slide-${i}"]`)
    const radio = slide.locator('input[type="radio"]').first()
    if (await radio.count()) await radio.check()
    else await slide.locator('input.exam-answer').fill('réseau')
    if (i < count) await page.locator('[data-test="exam-next"]').click()
  }

  await page.locator('[data-test="language-en"]').click()
  await expect(firstPrompt).toHaveAttribute('lang', 'en')
  expect(await page.locator('fieldset[data-test^="question-"]').evaluateAll((els) => els.map((e) => e.dataset.test))).toEqual(ids)
  expect(await page.locator('input[type="radio"]:checked').count()).toBeGreaterThan(0)
  await expect(page.locator('[data-test="exam-reloaded"]')).toHaveCount(0)
  await page.locator('[data-test="exam-submit"]').click()
  await expect(page.locator('[data-test="exam-result"]')).toBeVisible()
  const score = await page.locator('[data-test="exam-score"]').textContent()

  await page.locator('[data-test="language-fr"]').click()
  await expect(page.locator('[data-test^="explanation-"] .inline-text').first()).toHaveAttribute('lang', 'fr')
  expect((await page.locator('[data-test="exam-score"]').textContent()).replace(/\D+/g, ' ').trim())
    .toBe(score.replace(/\D+/g, ' ').trim())
  await context.close()
})
