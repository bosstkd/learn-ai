// Story #118 : chaque écran routé de l'apprenant parcouru dans un vrai navigateur, en FRANÇAIS puis en ANGLAIS,
// projets desktop (1280 px) et mobile (375 px) : inscription, connexion, vérification d'email, positionnement,
// tableau de bord, roadmap, lecture de cours (+ quiz de rappel), points clés, examen et correction, révisions
// espacées. Sur chaque écran : textes de l'interface dans la langue choisie, AUCUNE clé de traduction brute
// affichée, et en français tout bloc de contenu pédagogique (anglais) porte lang="en" ; badge « Contenu en anglais ».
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

/** En français : chaque bloc de contenu affiché est (dans) un élément lang="en" ; renvoie leur nombre. */
async function expectContentMarkedEnglish(page, lang, where) {
  const blocks = await page.evaluate((selectors) => [...document.querySelectorAll(selectors)].map((e) => ({
    html: e.outerHTML.slice(0, 100), lang: e.closest('[lang]')?.getAttribute('lang') ?? null
  })), CONTENT)
  if (lang === 'fr') expect(blocks.filter((b) => b.lang !== 'en').map((b) => b.html), `${where} : contenu sans lang="en"`).toEqual([])
  return blocks.length
}

async function checkScreen(page, lang, where) {
  await expect(page.locator('html')).toHaveAttribute('lang', lang)
  await expectNoRawKey(page, where)
  return expectContentMarkedEnglish(page, lang, where)
}

for (const lang of ['fr', 'en']) {
  const tr = (key) => CATALOGS[lang][key]

  test(`every learner screen in ${lang === 'fr' ? 'French' : 'English'}, without raw keys, content kept in English`,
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

      // --- lecture de cours (+ quiz de rappel de fin de section)
      await page.goto(`courses/${COURSE}?section=1`)
      await expect(page.locator('[data-test="course-heading"]')).toBeVisible()
      await expect(page.locator('[data-test="course-section"] [data-test="markdown"]').first()).toBeVisible()
      await expect(page.locator('[data-test="english-content-badge"]')).toHaveCount(lang === 'fr' ? 1 : 0)
      if (lang === 'fr') await expect(page.locator('[data-test="english-content-badge"]')).toHaveText('Contenu en anglais')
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
      await expect(page.locator('[data-test="english-content-badge"]')).toHaveCount(lang === 'fr' ? 1 : 0)
      expect(await checkScreen(page, lang, 'takeaways')).toBeGreaterThan(0)

      // --- examen : consignes dans la langue, questions en anglais ; puis correction
      await page.goto(`courses/${COURSE}/exam`)
      const slides = page.locator('[data-test^="exam-slide-"]')
      await expect(slides.first()).toBeVisible({ timeout: 15_000 })
      await expect(page.locator('[data-test="english-content-badge"]')).toHaveCount(lang === 'fr' ? 1 : 0)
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

      await context.close()
    })
}
