// Story #120 : écrans de l'apprenant refondus sur la charte (inscription, connexion, vérification d'email,
// questionnaire de positionnement, roadmap, lecture de cours, points clés) dans un vrai Chromium, projets desktop
// (1280 px) et mobile (375 px) :
// - axe-core (WCAG 2.0/2.1 A et AA) : AUCUNE violation, contraste compris, en français et en anglais ;
// - aucun défilement horizontal, y compris en pseudo-langue allongée de 40 % (window.__learnaiPseudoLocale, builds de
//   test seulement) ;
// - captures de RÉFÉRENCE de chaque écran (deux tailles, deux langues) : e2e/tests/__screenshots__/charter/ (voir
//   captures.mjs : comparées quand la machine rend le texte comme celle qui les a enregistrées, réécrites par
//   E2E_UPDATE_SCREENSHOTS=1) ;
// - story #142 : quiz de révision MIXTE (questions FIXES, voir stableReviewQuiz, une question corrigée) et glossaire
//   (liste complète) contrôlés comme les autres écrans (axe, largeur, pseudo-langue, captures `review-quiz-*`,
//   `glossary-*`) ;
// - bouton « Copy » des blocs de code toujours ancré en haut à droite, utilisable au clavier et au toucher, et qui
//   signale un échec (#106/#107).
import { test, expect } from '@playwright/test'
import AxeBuilder from '@axe-core/playwright'
import { readFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { logIn, registerAccount } from '../support.mjs'
import { captureScreen } from '../captures.mjs'

const REMOTE = process.env.E2E_STACK === 'remote'
test.skip(REMOTE, 'écrans de la pile de test (comptes créés par l\'API, pseudo-langue des builds de test)')

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..')
const WCAG_AA = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']
const COURSE = 'python-basics'
// Réponses du questionnaire livré (comme bilingual.spec.mjs) : l'étape Python validée par le positionnement.
const PLACEMENT = JSON.parse(readFileSync(join(ROOT, 'backend', 'src', 'main', 'resources', 'placement', 'ai-engineer.json'), 'utf8'))
const PROGRAMMING = Object.fromEntries(PLACEMENT.domains.find((d) => d.id === 'programming').knowledge.map((q) => [q.id, q.correctOptionId]))
/**
 * Story #142 : questions FIXES du quiz mixte (le tirage est aléatoire : une capture de référence exige le même
 * contenu à chaque passage) : un choix, un vrai/faux et une réponse courte de deux cours validés par le positionnement.
 */
const QUIZ_IDS = ['python-basics:why', 'python-data-structures:tf-unique-keys', 'python-basics:docstring']
const QUIZ_CHOICE = { id: 'why', answer: JSON.parse(readFileSync(join(ROOT, 'backend', 'src', 'main', 'resources', 'exams', 'python-basics.json'), 'utf8'))
  .questions.find((q) => q.id === 'why').correctOptionId }
/** Éléments dont le texte change d'un passage à l'autre (email du compte créé) : masqués sur les captures. */
const DYNAMIC = ['[data-test="current-user"]']

/** Contexte neuf à la taille du projet, langue mémorisée (comme après un clic sur FR | EN). */
async function openContext(browser, baseURL, testInfo, lang) {
  const { viewport, isMobile, hasTouch } = testInfo.project.use
  const context = await browser.newContext({
    baseURL, ignoreHTTPSErrors: true, viewport, isMobile, hasTouch, locale: lang === 'fr' ? 'fr-FR' : 'en-US'
  })
  await context.addInitScript((l) => localStorage.setItem('learnai.locale', l), lang)
  return context
}

/** axe-core WCAG AA : aucune violation, et la règle de contraste a bien été évaluée. */
async function expectAccessible(page, where) {
  const results = await new AxeBuilder({ page }).withTags(WCAG_AA).analyze()
  const summary = results.violations.map((v) => `${v.id}: ${v.nodes.map((n) => `${n.target.join(' ')} — ${n.failureSummary}`).join(' | ')}`)
  expect(summary, `${where} : violations axe-core`).toEqual([])
  expect(results.passes.some((r) => r.id === 'color-contrast'), `${where} : contraste évalué`).toBe(true)
}

/** Ni la page ni un élément visible ne dépassent la largeur de l'écran (hors zones à défilement propre : code). */
async function expectNoHorizontalScroll(page, where) {
  const problems = await page.evaluate(() => {
    const width = document.documentElement.clientWidth
    const out = []
    if (document.documentElement.scrollWidth > width) out.push(`page: ${document.documentElement.scrollWidth} > ${width}`)
    const scrolls = (el) => {
      for (let p = el.parentElement; p; p = p.parentElement) {
        if (['auto', 'scroll'].includes(getComputedStyle(p).overflowX) && p !== document.documentElement && p !== document.body) return true
      }
      return false
    }
    for (const el of document.body.querySelectorAll('*')) {
      if (!el.getClientRects().length || scrolls(el)) continue
      const style = getComputedStyle(el)
      if (style.position === 'fixed' || style.visibility === 'hidden' || el.closest('.visually-hidden')) continue
      const rect = el.getBoundingClientRect()
      if (rect.width && (rect.left < -1 || rect.right > width + 1)) {
        out.push(`${el.tagName.toLowerCase()}.${[...el.classList].join('.')} ${el.dataset.test ?? ''} (${Math.round(rect.left)}..${Math.round(rect.right)})`)
      }
    }
    return out.slice(0, 10)
  })
  expect(problems, `${where} : défilement horizontal`).toEqual([])
}

/** Contrôles d'un écran affiché : accessibilité, largeur, capture de référence. */
async function checkScreen(page, testInfo, name, lang) {
  await page.evaluate(() => document.fonts.ready)
  await expectAccessible(page, `${name} (${lang})`)
  await expectNoHorizontalScroll(page, `${name} (${lang})`)
  // roadmap (100 modules sur la pile de test) : capture de l'écran visible, depuis le haut de la page
  const fullPage = name !== 'roadmap'
  if (!fullPage) await page.evaluate(() => window.scrollTo(0, 0))
  await captureScreen(page, testInfo, `${name}-${lang}`, { mask: DYNAMIC.map((s) => page.locator(s)), fullPage })
}

/** Passe l'écran affiché en pseudo-langue (+40 %) puis vérifie l'absence de défilement horizontal. */
async function checkPseudo(page, name) {
  await page.evaluate(() => window.__learnaiPseudoLocale())
  await expect(page.locator('html')).toHaveAttribute('lang', 'en-XA')
  await expect(page.locator('main')).toContainText('⟦')
  await expectNoHorizontalScroll(page, `${name} (pseudo)`)
}

/** Questionnaire de positionnement de bout en bout ; `onQuestion` appelé sur la 1re question. */
async function answerPlacement(page, onQuestion) {
  let questions = 0
  const level = page.locator('[data-test="placement-level"]')
  for (;;) {
    await expect(page.locator('fieldset[data-test^="question-"], [data-test="placement-level"]').first()).toBeVisible()
    if (await level.count()) return
    const fieldset = page.locator('fieldset[data-test^="question-"]')
    const id = (await fieldset.getAttribute('data-test')).slice('question-'.length)
    const option = id === PLACEMENT.goalQuestion.id ? PLACEMENT.goalQuestion.options[0].id : (PROGRAMMING[id] ?? 'idk')
    await fieldset.locator(`[data-test="option-${option}"]`).check()
    if (questions === 0 && onQuestion) await onQuestion()
    await page.locator('[data-test="next"]').click()
    await expect(page.locator(`fieldset[data-test="question-${id}"]`)).toHaveCount(0, { timeout: 15_000 })
    if (++questions > 40) throw new Error('placement questionnaire did not end')
  }
}

/** Ouvre une section du cours et attend le rendu complet (Markdown, blocs de code, quiz de rappel). */
async function openCourse(page) {
  await page.goto(`courses/${COURSE}?section=1`)
  await expect(page.locator('[data-test="course-heading"]')).toBeVisible()
  await expect(page.locator('[data-test="course-section"] [data-test="markdown"]').first()).not.toHaveAttribute('aria-busy', 'true')
  await expect(page.locator('[data-test="code-block"]').first()).toBeVisible({ timeout: 15_000 })
  await expect(page.locator('[data-test="section-recall"]')).toBeVisible()
}

/**
 * Story #142 : le vrai tirage du quiz mixte (GET reviews/quiz) est servi avec les questions QUIZ_IDS, relues par le
 * vrai serveur (GET reviews/quiz/questions : textes dans la langue de la requête, options dans l'ordre du fichier) ;
 * les corrections restent celles du serveur (POST reviews/quiz/answers).
 */
async function stableReviewQuiz(page) {
  await page.route((url) => url.pathname.endsWith('/api/reviews/quiz'), async (route) => {
    const real = await route.fetch()
    const quiz = await real.json()
    const textsUrl = new URL(route.request().url())
    textsUrl.pathname += '/questions'
    textsUrl.searchParams.set('ids', QUIZ_IDS.join(','))
    const texts = await (await route.fetch({ url: textsUrl.toString() })).json()
    expect(texts.questions.map((q) => q.id), 'questions fixes du quiz mixte').toEqual(QUIZ_IDS)
    await route.fulfill({ response: real, json: { ...quiz, questions: texts.questions, localization: texts.localization } })
  })
}

/** Quiz mixte affiché (questions fixes) ; `answer` : la question à choix est corrigée (bonne réponse). */
async function openReviewQuiz(page, { answer = false } = {}) {
  await page.goto('reviews/quiz')
  await expect(page.locator('[data-test="quiz-item-2"]')).toBeVisible()
  if (!answer) return
  await page.locator(`[data-test="recall-option-${QUIZ_CHOICE.id}-${QUIZ_CHOICE.answer}"]`).check()
  await page.locator(`[data-test="recall-submit-${QUIZ_CHOICE.id}"]`).click()
  await expect(page.locator(`[data-test="recall-status-${QUIZ_CHOICE.id}"]`)).toBeVisible()
}

/** Glossaire affiché (liste complète). */
async function openGlossary(page) {
  await page.goto('glossary')
  await expect(page.locator('[data-test="glossary-term-neural-network"]')).toBeVisible()
}

for (const lang of ['en', 'fr']) {
  test(`charter screens in ${lang === 'fr' ? 'French' : 'English'}: axe-core WCAG AA, no horizontal scroll, reference captures`,
    async ({ browser, baseURL, request }, testInfo) => {
      test.setTimeout(240_000)
      const context = await openContext(browser, baseURL, testInfo, lang)
      const page = await context.newPage()
      try {
        // --- accès
        await page.goto('register')
        await expect(page.locator('[data-test="email"]')).toBeVisible()
        await checkScreen(page, testInfo, 'register', lang)
        // erreurs de saisie affichées (champ en erreur, message) : contrastes de l'état d'erreur
        await page.locator('[data-test="submit"]').click()
        await expect(page.locator('[data-test="email-error"]')).toBeVisible()
        await expectAccessible(page, `register errors (${lang})`)
        await page.goto('login')
        await expect(page.locator('[data-test="email"]')).toBeVisible()
        await checkScreen(page, testInfo, 'login', lang)
        await page.goto('verify-email')
        await expect(page.locator('[data-test="verify-code-form"]')).toBeVisible()
        await checkScreen(page, testInfo, 'verify-email', lang)

        // --- positionnement : introduction, question (réponse choisie), résultat
        const email = await registerAccount(request)
        await logIn(page, email)
        await page.goto('placement')
        await expect(page.locator('[data-test="placement-intro"]')).toBeVisible()
        await checkScreen(page, testInfo, 'placement-intro', lang)
        await page.locator('[data-test="start"]').click()
        await answerPlacement(page, () => checkScreen(page, testInfo, 'placement-question', lang))
        await checkScreen(page, testInfo, 'placement-result', lang)

        // --- roadmap (déblocage progressif : modules validés, disponibles et verrouillés ; prérequis dépliés)
        await page.goto('roadmap')
        await expect(page.locator('[data-test="course-status"]').first()).toBeVisible()
        await expect(page.locator('[data-test="step-python"]')).toHaveAttribute('data-status', 'VALIDATED')
        const locked = page.locator('li.step[data-status="LOCKED"]').first()
        await locked.locator('[data-test="prerequisites-toggle"]').click()
        await expect(locked.locator('[data-test="prerequisites"]')).toBeVisible()
        await checkScreen(page, testInfo, 'roadmap', lang)

        // --- lecture de cours et points clés
        await openCourse(page)
        await checkScreen(page, testInfo, 'course', lang)
        await page.goto(`courses/${COURSE}/takeaways`)
        await expect(page.locator('[data-test="takeaways-section-1"]')).toBeVisible()
        await expect(page.locator('[data-test="takeaways-section-1"] [data-test="markdown"]').first()).not.toHaveAttribute('aria-busy', 'true')
        await checkScreen(page, testInfo, 'takeaways', lang)

        // --- story #142 : quiz de révision mixte (cours validés par le positionnement), une question corrigée
        await stableReviewQuiz(page)
        await openReviewQuiz(page)
        await expectAccessible(page, `review-quiz unanswered (${lang})`)
        await openReviewQuiz(page, { answer: true })
        await expect(page.locator('[data-test="quiz-progress"]')).toContainText('1')
        await checkScreen(page, testInfo, 'review-quiz', lang)

        // --- story #142 : glossaire (liste complète)
        await openGlossary(page)
        await checkScreen(page, testInfo, 'glossary', lang)
      } finally {
        await context.close()
      }
    })
}

test('charter screens in the pseudo-language (+40%): no horizontal scroll at 375 px', async ({ browser, baseURL, request }, testInfo) => {
  test.skip(testInfo.project.name !== 'mobile', 'pseudo-langue : mesurée à 375 px (projet mobile)')
  test.setTimeout(240_000)
  const context = await openContext(browser, baseURL, testInfo, 'en')
  const page = await context.newPage()
  try {
    for (const [path, ready] of [['register', '[data-test="email"]'], ['login', '[data-test="email"]'], ['verify-email', '[data-test="verify-code-form"]']]) {
      await page.goto(path)
      await expect(page.locator(ready)).toBeVisible()
      await checkPseudo(page, path)
    }
    const email = await registerAccount(request)
    await logIn(page, email)
    await page.goto('placement')
    await expect(page.locator('[data-test="placement-intro"]')).toBeVisible()
    await checkPseudo(page, 'placement-intro')
    await page.reload()
    await page.locator('[data-test="start"]').click()
    await answerPlacement(page, async () => {
      await checkPseudo(page, 'placement-question')
    })
    await checkPseudo(page, 'placement-result')
    await page.goto('roadmap')
    await expect(page.locator('[data-test="course-status"]').first()).toBeVisible()
    const locked = page.locator('li.step[data-status="LOCKED"]').first()
    await locked.locator('[data-test="prerequisites-toggle"]').click()
    await checkPseudo(page, 'roadmap')
    await openCourse(page)
    await checkPseudo(page, 'course')
    await page.goto(`courses/${COURSE}/takeaways`)
    await expect(page.locator('[data-test="takeaways-section-1"]')).toBeVisible()
    await checkPseudo(page, 'takeaways')
    await stableReviewQuiz(page)
    await openReviewQuiz(page, { answer: true })
    await checkPseudo(page, 'review-quiz')
    await openGlossary(page)
    await checkPseudo(page, 'glossary')
  } finally {
    await context.close()
  }
})

test('Copy button on the restyled course: anchored top right, keyboard, touch, failure reported', async ({ browser, baseURL, request }, testInfo) => {
  const context = await openContext(browser, baseURL, testInfo, 'en')
  await context.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: new URL(baseURL).origin })
  const page = await context.newPage()
  try {
    await logIn(page, await registerAccount(request))
    await openCourse(page)
    const block = page.locator('[data-test="code-block"]').first()
    const button = block.locator('[data-test="code-copy"]')
    const status = block.locator('[data-test="code-copy-status"]')
    await block.scrollIntoViewIfNeeded()
    // ancré en haut à droite du bloc (#106), zone tactile >= 44 x 44 px (#107)
    const b = await block.boundingBox()
    const c = await button.boundingBox()
    expect(Math.abs(b.x + b.width - (c.x + c.width))).toBeLessThanOrEqual(8)
    expect(Math.abs(c.y - b.y)).toBeLessThanOrEqual(8)
    expect(c.width).toBeGreaterThanOrEqual(44)
    expect(c.height).toBeGreaterThanOrEqual(44)
    // clavier : focus visible puis Entrée
    const expected = await block.locator('pre code').textContent()
    await button.focus()
    expect(await button.evaluate((el) => el.matches(':focus-visible') || document.activeElement === el)).toBe(true)
    await page.keyboard.press('Enter')
    await expect(status).toHaveAttribute('data-state', 'copied')
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(expected)
    // toucher (projet mobile) ou clic (desktop)
    await page.evaluate(() => navigator.clipboard.writeText('reset'))
    if (testInfo.project.use.hasTouch) await button.tap()
    else await button.click()
    await expect(status).toHaveAttribute('data-state', 'copied')
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(expected)
    // échec signalé : écriture refusée par le navigateur
    await page.evaluate(() => {
      navigator.clipboard.writeText = () => Promise.reject(new Error('denied'))
      document.execCommand = () => false
    })
    await button.click()
    await expect(status).toHaveAttribute('data-state', 'failed')
    await expect(status).toHaveText(/Copy failed/)
  } finally {
    await context.close()
  }
})
