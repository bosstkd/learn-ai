// Story #151 : charte v2 sur l'ÉVALUATION, dans un VRAI navigateur (Chromium) : examen (questions), résultat réussi
// et échoué avec leur correction, révision espacée (carte retournée, état vide), quiz de révision mixte (corrigé, état
// vide), quiz hebdomadaire (corrigé, verrouillé).
// Matrice : thème clair/sombre x français/anglais x 375/1280 px :
// - ZÉRO violation axe-core (WCAG 2.0/2.1 A et AA) ;
// - aucun texte tronqué ni débordant (scrollWidth <= clientWidth), document jamais plus large que l'écran ;
// puis : juste/faux distingués SANS la couleur (icône de forme différente + texte FR/EN, liseré plein/pointillé),
// célébration de la réussite (illustration + animation <= 800 ms, neutralisée sous prefers-reduced-motion), aucune
// célébration après un échec, bouton Copier des corrections dans les deux thèmes (focus visible, copie réelle), choix
// de réponse au clavier avec focus visible dans les deux thèmes, contraste des titres en dégradé.
// Avec CAPTURES : assessment-<écran>-<thème>-<langue>-<largeur>.png.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cdp, page, userEvent } from '@vitest/browser/context'
import { mount } from '@vue/test-utils'
import { createMemoryHistory } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import axe from 'axe-core'
import App from '../src/App.vue'
import { createAppRouter } from '../src/router'
import { changeLocale, setLocale } from '../src/i18n'
import { useThemeStore } from '../src/stores/theme'
import { AA_TEXT, contrast, gradientStops } from '../src/contrast.js'
import '../src/style.css'
import { jsonResponse, loginAs, sampleFlashcards, sampleRoadmap, sampleRoadmaps, settle } from '../tests/helpers'
import { backgroundBehind, clippedTexts, offscreen } from './screenChecks.js'

const THEMES = ['light', 'dark']
const LANGS = ['en', 'fr']
const WIDTHS = [375, 1280]
const AXE_TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']
const CAPTURES = import.meta.env.VITE_CAPTURES || ''
const MAX_CELEBRATION_MS = 800

// --- Contenu réaliste (le français est plus long) --------------------------------------------------------------
const CODE = 'squares = [n * n for n in range(10)]  # a deliberately long comment that overflows a phone screen'
const TEXT = {
  en: {
    course: 'Python data structures: lists, dictionaries, sets and comprehensions in practice',
    choice: 'Which expression builds the list of the first ten square numbers with a `list comprehension`?',
    a: 'A comprehension such as `[n * n for n in range(10)]`', b: 'A loop that appends to a dictionary of squares',
    c: 'A call to `map()` that returns a generator, never a list',
    tf: 'A dictionary keeps the insertion order of its keys since Python 3.7.',
    short: 'Which keyword defines a function?',
    explanation: `The comprehension reads in one line and builds the list directly:\n\n\`\`\`python\n${CODE}\n\`\`\`\n\nA loop works too, but it is longer.`,
    tfWhy: 'Insertion order is guaranteed by the language since Python 3.7.', shortWhy: 'The `def` keyword starts a function definition.',
    section: 'Comprehensions and generator expressions', step: 'Machine learning foundations',
    front: 'Which values does `range(3)` produce, and why does the range stop before its upper bound?',
    back: '0, 1, 2', why: 'range(n) stops before n: the upper bound is excluded, like slices.'
  },
  fr: {
    course: 'Structures de données en Python : listes, dictionnaires, ensembles et compréhensions',
    choice: 'Quelle expression construit la liste des dix premiers carrés avec une `compréhension de liste` ?',
    a: 'Une compréhension comme `[n * n for n in range(10)]`', b: 'Une boucle qui ajoute les carrés dans un dictionnaire',
    c: 'Un appel à `map()` qui renvoie un générateur, jamais une liste',
    tf: 'Un dictionnaire conserve l’ordre d’insertion de ses clés depuis Python 3.7.',
    short: 'Quel mot-clé définit une fonction ?',
    explanation: `La compréhension se lit en une ligne et construit directement la liste :\n\n\`\`\`python\n${CODE}\n\`\`\`\n\nUne boucle fonctionne aussi, mais elle est plus longue.`,
    tfWhy: 'L’ordre d’insertion est garanti par le langage depuis Python 3.7.', shortWhy: 'Le mot-clé `def` ouvre la définition d’une fonction.',
    section: 'Compréhensions et expressions génératrices', step: 'Fondamentaux de l’apprentissage automatique supervisé',
    front: 'Quelles valeurs produit `range(3)`, et pourquoi la plage s’arrête-t-elle avant sa borne supérieure ?',
    back: '0, 1, 2', why: 'range(n) s’arrête avant n : la borne supérieure est exclue, comme pour les tranches.'
  }
}
const report = (lang) => ({ language: lang, fallback: false, fallbackFields: [], fields: 20 })

let lang = 'en'
let scenario = {}

function examQuestions() {
  const x = TEXT[lang]
  return [
    { id: 'comprehension', type: 'CHOICE', prompt: x.choice, options: [{ id: 'a', label: x.a }, { id: 'b', label: x.b }, { id: 'c', label: x.c }] },
    { id: 'order', type: 'TRUE_FALSE', prompt: x.tf, options: [{ id: 'true', label: lang === 'fr' ? 'Vrai' : 'True' }, { id: 'false', label: lang === 'fr' ? 'Faux' : 'False' }] },
    { id: 'def', type: 'SHORT_ANSWER', prompt: x.short, options: [], maxAnswerLength: 200 }
  ]
}

function exam() {
  return {
    courseId: 'python-basics', courseTitle: TEXT[lang].course, passThresholdPercent: 80, questions: examQuestions(),
    questionBankSize: 15, history: null, localization: report(lang), codeExercise: false, repeatedQuestions: 0, recalledQuestions: 0
  }
}

function latestCorrection(passed) {
  const x = TEXT[lang]
  const section = { order: 2, title: x.section, confirmed: true }
  const corrections = [
    { questionId: 'comprehension', answer: passed ? 'a' : 'b', correctOptionId: 'a', expectedAnswer: null, correct: passed, explanation: x.explanation, section },
    { questionId: 'order', answer: 'true', correctOptionId: 'true', expectedAnswer: null, correct: true, explanation: x.tfWhy, section },
    { questionId: 'def', answer: passed ? 'def' : 'function', correctOptionId: null, expectedAnswer: 'def', correct: passed, explanation: x.shortWhy, section }
  ]
  const result = {
    courseId: 'python-basics', correct: passed ? 3 : 1, total: 3, scorePercent: passed ? 100 : 33, passThresholdPercent: 80, passed, corrections,
    validation: passed ? { courseId: 'python-basics', stepId: 'python', stepValidated: true, unlockedSteps: [{ id: 'ml', title: x.step }] } : null,
    history: null
  }
  const answers = Object.fromEntries(corrections.map((c) => [c.questionId, c.answer]))
  return { exam: exam(), answers, result, attemptedAt: '2026-12-10T10:00:00Z', localization: report(lang) }
}

function reviewQuiz() {
  const x = TEXT[lang]
  const q = examQuestions()
  return {
    roadmapId: 'ai-engineer', validatedCourses: 2, countsTowardsExam: false, localization: report(lang),
    questions: [
      { id: 'python-basics:comprehension', courseId: 'python-basics', courseTitle: x.course, question: q[0] },
      { id: 'python-data:order', courseId: 'python-data', courseTitle: x.course, question: q[1] }
    ]
  }
}

function quizAnswer(body) {
  const x = TEXT[lang]
  return {
    id: body.questionId, questionId: 'comprehension', givenAnswer: body.answer, correct: body.answer === 'a', expectedAnswer: 'a',
    expectedLabel: x.a, explanation: x.tfWhy, section: 2, localization: report(lang)
  }
}

function weeklyQuiz() {
  const x = TEXT[lang]
  const q = examQuestions()
  const item = (id, question, correction = null) => ({ id, stepId: 'python', stepTitle: x.step, courseId: 'python-basics', courseTitle: x.course, question, correction })
  return {
    roadmapId: 'ai-engineer', weekStart: '2026-12-07', nextWeekStart: '2026-12-14', reviewThresholdPercent: 60, completed: false, summary: null,
    localization: report(lang),
    questions: [
      item('python-basics:comprehension', q[0], { id: 'python-basics:comprehension', givenAnswer: 'b', correct: false, expectedAnswer: 'a', expectedLabel: x.a, explanation: x.tfWhy, section: 2 }),
      item('python-basics:order', q[1])
    ]
  }
}

function flashcards() {
  const x = TEXT[lang]
  const deck = sampleFlashcards({ localization: report(lang) })
  deck.cards = scenario.empty ? [] : deck.cards.map((c) => ({ ...c, courseTitle: x.course, front: x.front, back: x.back, explanation: x.why }))
  return deck
}

function api(url, options = {}) {
  const path = String(url)
  if (path.includes('/attempts/latest')) return jsonResponse(200, latestCorrection(scenario.passed))
  if (path.includes('/api/exams/')) return jsonResponse(200, exam())
  if (path.includes('/api/reviews/due')) return jsonResponse(200, flashcards())
  if (path.includes('/api/reviews/quiz/answers')) return jsonResponse(200, quizAnswer(JSON.parse(options.body)))
  if (path.includes('/api/reviews/quiz')) {
    return scenario.empty ? jsonResponse(404, { code: 'REVIEW_QUIZ_EMPTY', message: 'x', errors: {} }) : jsonResponse(200, reviewQuiz())
  }
  if (path.includes('/api/reviews/weekly-quiz')) {
    return scenario.empty ? jsonResponse(404, { code: 'WEEKLY_QUIZ_LOCKED', message: 'x', errors: {}, params: { min: 2 } }) : jsonResponse(200, weeklyQuiz())
  }
  if (path.endsWith('/roadmaps')) return jsonResponse(200, sampleRoadmaps())
  if (path.includes('/roadmap')) return jsonResponse(200, sampleRoadmap())
  if (path.includes('/auth/csrf')) return jsonResponse(200, {})
  if (options.method && options.method !== 'GET') return jsonResponse(204, null)
  return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
}

async function click(root, test) {
  root.querySelector(`[data-test="${test}"]`).click()
  await settle()
}

/** Écrans du périmètre : chemin, scénario du faux serveur, élément attendu, préparation éventuelle. */
const SCREENS = {
  exam: { path: '/courses/python-basics/exam', ready: '[data-test="exam-nav"]' },
  passed: { path: '/courses/python-basics/exam?correction=1', scenario: { passed: true }, ready: '[data-test="exam-celebration"]' },
  failed: { path: '/courses/python-basics/exam?correction=1', scenario: { passed: false }, ready: '[data-test="exam-result"]' },
  reviews: {
    path: '/reviews', ready: '[data-test="card-front"]',
    prepare: async (root) => {
      await click(root, 'show-answer')
      await vi.waitFor(() => expect(root.querySelector('[data-test="rate-good"]')).not.toBeNull())
    }
  },
  reviewsEmpty: { path: '/reviews', scenario: { empty: true }, ready: '[data-test="reviews-empty"]' },
  quiz: {
    path: '/reviews/quiz', ready: '[data-test="quiz-item-0"]',
    prepare: async (root) => {
      root.querySelector('[data-test="recall-option-comprehension-b"]').click()
      await settle()
      await click(root, 'recall-submit-comprehension')
      await vi.waitFor(() => expect(root.querySelector('[data-test="recall-feedback-comprehension"]')).not.toBeNull())
    }
  },
  quizEmpty: { path: '/reviews/quiz', scenario: { empty: true }, ready: '[data-test="quiz-empty"]' },
  weekly: { path: '/reviews/weekly', ready: '[data-test="recall-feedback-comprehension"]' },
  weeklyLocked: { path: '/reviews/weekly', scenario: { empty: true }, ready: '[data-test="weekly-locked-text"]' }
}

let wrapper
beforeEach(() => {
  localStorage.clear()
  sessionStorage.clear()
  lang = 'en'
  scenario = {}
  vi.stubGlobal('fetch', vi.fn(api))
})
afterEach(async () => {
  wrapper?.unmount()
  wrapper = null
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
  document.documentElement.removeAttribute('data-theme')
  setLocale('en')
  localStorage.clear() // langue et thème mémorisés : les autres fichiers de test démarrent en anglais, thème clair
  sessionStorage.clear()
  await cdp().send('Emulation.setEmulatedMedia', { features: [] })
})

function unmountScreen() {
  wrapper?.unmount()
  wrapper = null
  document.body.innerHTML = ''
  sessionStorage.clear()
}

async function open(name, { width = 1280, theme = 'light', language = 'en', waitAnimations = true } = {}) {
  const screen = SCREENS[name]
  lang = language
  scenario = screen.scenario ?? {}
  await page.viewport(width, 900)
  await changeLocale(language)
  localStorage.clear()
  localStorage.setItem('learnai.locale', language)
  localStorage.setItem('learnai.theme', theme)
  loginAs({ id: 'u1', email: 'ada.lovelace@example.com', locale: language, theme })
  const pinia = createPinia()
  setActivePinia(pinia)
  useThemeStore(pinia).apply(theme)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push(screen.path)
  await router.isReady()
  const holder = document.createElement('div')
  document.body.appendChild(holder)
  wrapper = mount(App, { global: { plugins: [pinia, router] }, attachTo: holder })
  await settle()
  await vi.waitFor(() => expect(holder.querySelector(screen.ready)).not.toBeNull(), { timeout: 10000 })
  if (screen.prepare) await screen.prepare(holder)
  await vi.waitFor(() => expect(holder.querySelector('[aria-busy="true"]')).toBeNull(), { timeout: 10000 })
  expect(document.documentElement.getAttribute('data-theme')).toBe(theme)
  expect(document.documentElement.lang).toBe(language)
  if (waitAnimations) {
    await Promise.all(document.getAnimations().map((a) => a.finished.catch(() => null)))
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
  }
  return holder
}

const seconds = (v) => Math.max(0, ...String(v).split(',').map((x) => (x.trim().endsWith('ms') ? parseFloat(x) / 1000 : parseFloat(x)) || 0))
/** Durée totale (délai + durée x répétitions) de l'animation CSS la plus longue sous `root`, en ms. */
function longestAnimationMs(root) {
  let longest = 0
  for (const el of [root, ...root.querySelectorAll('*')]) {
    const style = getComputedStyle(el)
    if (style.animationName === 'none') continue
    const count = parseFloat(style.animationIterationCount) || 1
    longest = Math.max(longest, (seconds(style.animationDelay) + seconds(style.animationDuration) * count) * 1000)
  }
  return longest
}
const animatedElements = (root) => [root, ...root.querySelectorAll('*')].filter((el) => getComputedStyle(el).animationName !== 'none')

describe.each(THEMES)('screens of story #151 in the %s theme', (theme) => {
  describe.each(LANGS)('in %s', (language) => {
    describe.each(WIDTHS)('at %i px', (width) => {
      it.each(Object.keys(SCREENS))('%s: zero axe-core violation, no clipped or overflowing text', async (name) => {
        const root = await open(name, { width, theme, language })
        const results = await axe.run(root, { runOnly: { type: 'tag', values: AXE_TAGS }, resultTypes: ['violations'] })
        const summary = results.violations.map((v) => `${v.id}: ${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(' | ')} — ${v.nodes[0]?.failureSummary ?? ''}`)
        expect(summary).toEqual([])
        expect(document.documentElement.scrollWidth, 'document wider than the screen').toBeLessThanOrEqual(window.innerWidth)
        expect(offscreen(root)).toEqual([])
        expect(clippedTexts(root)).toEqual([])
        if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/assessment-${name}-${theme}-${language}-${width}.png` })
      })
    })
  })

  it('every screen title drawn with a gradient keeps AA contrast at both ends of the gradient', async () => {
    for (const name of ['exam', 'passed', 'reviews', 'quiz', 'weekly']) {
      const root = await open(name, { theme })
      const title = root.querySelector('h1.ui-gradient-title')
      expect(title, `${name}: gradient title`).not.toBeNull()
      const stops = gradientStops(getComputedStyle(title).backgroundImage)
      expect(stops).toHaveLength(2)
      const background = backgroundBehind(title)
      for (const stop of stops) expect(contrast(stop, background), `${name}: ${stop} / ${background}`).toBeGreaterThanOrEqual(AA_TEXT)
      unmountScreen()
    }
  })

  it('correction: the Copy button of a code block stays anchored, 44 px, copies, with a visible keyboard focus', async () => {
    for (const width of WIDTHS) {
      const root = await open('failed', { width, theme })
      const block = root.querySelector('[data-test="explanation-comprehension"] [data-test="code-block"]')
      const button = block.querySelector('[data-test="code-copy"]')
      const b = block.getBoundingClientRect()
      const r = button.getBoundingClientRect()
      expect(Math.abs(b.right - r.right)).toBeLessThanOrEqual(16)
      expect(Math.abs(r.top - b.top)).toBeLessThanOrEqual(16)
      expect(r.width).toBeGreaterThanOrEqual(44)
      expect(r.height).toBeGreaterThanOrEqual(44)
      expect(contrast(getComputedStyle(button).color, backgroundBehind(button))).toBeGreaterThanOrEqual(AA_TEXT)
      document.body.focus()
      for (let i = 0; i < 200 && document.activeElement !== button; i++) await userEvent.tab()
      expect(document.activeElement).toBe(button)
      expect(button.matches(':focus-visible')).toBe(true)
      const focused = getComputedStyle(button)
      expect(focused.outlineStyle).toBe('solid')
      expect(parseFloat(focused.outlineWidth)).toBeGreaterThanOrEqual(2)
      expect(contrast(focused.outlineColor, getComputedStyle(block.querySelector('pre')).backgroundColor)).toBeGreaterThanOrEqual(3)
      await userEvent.keyboard('{Enter}')
      await vi.waitFor(() => expect(block.querySelector('[data-test="code-copy-status"]').dataset.state).toBe('copied'))
      expect((await navigator.clipboard.readText()).trimEnd()).toBe(CODE)
      unmountScreen()
    }
  })

  it('answer choices are selected with the keyboard, with a visible focus on the choice', async () => {
    const root = await open('exam', { theme })
    const first = root.querySelector('[data-test="option-comprehension-a"]')
    document.body.focus()
    for (let i = 0; i < 100 && document.activeElement !== first; i++) await userEvent.tab()
    expect(document.activeElement).toBe(first)
    await userEvent.keyboard('{ArrowDown}')
    const second = root.querySelector('[data-test="option-comprehension-b"]')
    expect(document.activeElement).toBe(second)
    expect(second.checked).toBe(true)
    expect(root.querySelector('[data-test="exam-answered"]').textContent).toMatch(/1/)
    await userEvent.keyboard(' ')
    expect(second.checked).toBe(true)
    // focus visible : contour du bouton radio + anneau autour du choix entier, contrastés sur la surface
    expect(second.matches(':focus-visible')).toBe(true)
    const radio = getComputedStyle(second)
    expect(radio.outlineStyle).toBe('solid')
    expect(parseFloat(radio.outlineWidth)).toBeGreaterThanOrEqual(2)
    const surface = backgroundBehind(second.closest('fieldset'))
    expect(contrast(radio.outlineColor, surface)).toBeGreaterThanOrEqual(3)
    const label = second.closest('label')
    expect(getComputedStyle(label).boxShadow).not.toBe('none')
    // choix sélectionné marqué (liseré de la couleur primaire), distinct d'un choix non sélectionné
    // (transition border-color : la couleur calculée n'évolue qu'au fil de l'animation, on attend sa fin)
    await vi.waitFor(() => expect(getComputedStyle(label).borderTopColor)
      .not.toBe(getComputedStyle(first.closest('label')).borderTopColor), { timeout: 2000 })
    // réponse courte : champ atteint au clavier, focus visible aussi
    await root.querySelector('[data-test="exam-goto-3"]').click()
    await settle()
    const input = root.querySelector('[data-test="answer-def"]')
    input.focus()
    await userEvent.keyboard('def')
    expect(input.value).toBe('def')
    expect(getComputedStyle(input).outlineStyle).toBe('solid')
  })
})

describe('correction: right and wrong answers are told apart without colour (story #151)', () => {
  it.each(LANGS)('icon of a different shape plus a %s text, solid or dashed outline', async (language) => {
    const root = await open('failed', { language })
    const words = { en: { right: 'Correct.', wrong: 'Incorrect.', option: 'Correct answer', given: 'Your answer, incorrect' },
      fr: { right: 'Réponse juste.', wrong: 'Réponse fausse.', option: 'Bonne réponse', given: 'Votre réponse, fausse' } }[language]
    const wrong = root.querySelector('[data-test="correction-status-comprehension"]')
    const right = root.querySelector('[data-test="correction-status-order"]')
    expect(wrong.textContent.trim()).toBe(words.wrong)
    expect(right.textContent.trim()).toBe(words.right)
    const shape = (el) => el.querySelector('svg').innerHTML
    expect(shape(wrong)).not.toBe(shape(right))
    for (const el of [wrong, right]) expect(el.querySelector('svg').getBoundingClientRect().width).toBeGreaterThanOrEqual(16)
    // options : texte visible sur la bonne réponse et sur la réponse donnée fausse
    expect(root.querySelector('[data-test="option-mark-comprehension-a"]').textContent.trim()).toBe(words.option)
    expect(root.querySelector('[data-test="option-mark-comprehension-b"]').textContent.trim()).toBe(words.given)
    expect(root.querySelector('[data-test="option-mark-comprehension-c"]')).toBeNull()
    // texte lu par les aides techniques (arbre d'accessibilité du navigateur) : jamais une icône seule
    const { frameTree } = await cdp().send('Page.getFrameTree')
    const frames = [frameTree.frame.id, ...(frameTree.childFrames ?? []).map((f) => f.frame.id)]
    const texts = []
    for (const frameId of frames) {
      for (const n of (await cdp().send('Accessibility.getFullAXTree', { frameId })).nodes) texts.push(n.name?.value ?? '')
    }
    for (const word of [words.right, words.wrong, words.option, words.given]) expect(texts.some((x) => x.includes(word)), word).toBe(true)
    // en niveaux de gris : liseré plein (juste) et pointillé (faux)
    const correctOption = root.querySelector('[data-test="option-comprehension-a"]').closest('label')
    const wrongOption = root.querySelector('[data-test="option-comprehension-b"]').closest('label')
    expect(getComputedStyle(correctOption).borderTopStyle).toBe('solid')
    expect(getComputedStyle(wrongOption).borderTopStyle).toBe('dashed')
    expect(getComputedStyle(root.querySelector('[data-test="correction-comprehension"]')).borderLeftStyle).toBe('dashed')
    expect(getComputedStyle(root.querySelector('[data-test="correction-order"]')).borderLeftStyle).toBe('solid')
  })

  it('the quizzes mark their corrections the same way', async () => {
    const root = await open('quiz', { language: 'fr' })
    const status = root.querySelector('[data-test="recall-status-comprehension"]')
    expect(status.querySelector('svg [d]')).not.toBeNull()
    expect(status.textContent.trim()).toBe('Pas tout à fait.')
    expect(root.querySelector('[data-test="recall-option-mark-comprehension-a"]').textContent.trim()).toBe('Bonne réponse')
    expect(root.querySelector('[data-test="recall-option-mark-comprehension-b"]').textContent.trim()).toBe('Votre réponse, fausse')
  })
})

describe('celebration of a passed exam (story #151)', () => {
  it.each(THEMES)('a passed exam shows the success illustration and a celebration of at most 800 ms (%s)', async (theme) => {
    const root = await open('passed', { theme, waitAnimations: false })
    const result = root.querySelector('[data-test="exam-result"]')
    const illustration = result.querySelector('[data-test="exam-celebration"] [data-test="illustration-success"]')
    expect(illustration.getBoundingClientRect().width).toBeGreaterThan(40)
    const names = animatedElements(result).map((el) => getComputedStyle(el).animationName)
    expect(names).toContain('ui-celebrate')
    const longest = longestAnimationMs(result)
    expect(longest).toBeGreaterThan(300)
    expect(longest).toBeLessThanOrEqual(MAX_CELEBRATION_MS)
    // les animations réelles se terminent bien dans le délai
    for (const a of document.getAnimations()) expect(a.effect.getComputedTiming().endTime).toBeLessThanOrEqual(MAX_CELEBRATION_MS)
  })

  it('it is neutralised under prefers-reduced-motion', async () => {
    await cdp().send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'reduce' }] })
    const root = await open('passed', { theme: 'dark', waitAnimations: false })
    expect(root.querySelector('[data-test="illustration-success"]')).not.toBeNull()
    expect(longestAnimationMs(root)).toBeLessThanOrEqual(10)
  })

  it('a failed exam shows no celebration at all', async () => {
    const root = await open('failed', { waitAnimations: false })
    const result = root.querySelector('[data-test="exam-result"]')
    expect(result.querySelector('[data-test="exam-celebration"]')).toBeNull()
    expect(root.querySelector('[data-test="illustration-success"]')).toBeNull()
    expect(animatedElements(result)).toEqual([])
  })
})

describe('empty states of the reviews and quizzes (story #151)', () => {
  it.each([['reviewsEmpty', 'reviews-empty'], ['quizEmpty', 'quiz-empty'], ['weeklyLocked', 'weekly-locked-text']])('%s shows the empty-state illustration', async (name, test) => {
    const root = await open(name)
    const state = root.querySelector(`[data-test="${test}"]`)
    const empty = state.classList.contains('empty-state') ? state : (state.closest('.empty-state') ?? state.querySelector('.empty-state'))
    expect(empty.querySelector('[data-test="illustration-empty"]').getBoundingClientRect().width).toBeGreaterThan(40)
  })
})

describe('reduced motion (story #151)', () => {
  it.each(['exam', 'failed', 'reviews', 'quiz'])('%s: animations and transitions are neutralised under prefers-reduced-motion', async (name) => {
    await cdp().send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'reduce' }] })
    const root = await open(name, { theme: 'dark' })
    for (const el of [root, ...root.querySelectorAll('*')]) {
      const style = getComputedStyle(el)
      expect(seconds(style.transitionDuration) * 1000, String(el.className)).toBeLessThanOrEqual(10)
      expect(seconds(style.animationDuration) * 1000, String(el.className)).toBeLessThanOrEqual(10)
    }
  })
})
