// Story #264 : charte v2 de l'écran de RÉSULTATS DE VALIDATION d'un exercice (bouton « Validate », story #251), dans
// un VRAI navigateur (Chromium), dans la page d'examen réelle (App + routeur, faux serveur).
// Matrice : thème clair/sombre x français/anglais x 375/1280 px x scénario (réussite enregistrée avec module débloqué,
// échec partiel avec erreurs génériques, erreur de syntaxe, service d'exécution indisponible) :
// - ZÉRO violation axe-core (WCAG 2.0/2.1 A et AA) ;
// - aucun texte tronqué ni débordant, aucun élément hors écran, document jamais plus large que l'écran ;
// puis : réussi/échoué marqués par une icône de forme différente ET un texte (jamais la couleur seule), textes
// contrastés (AA) sur leur fond dans les deux thèmes, bouton « Validate » atteint au clavier avec un focus visible,
// bouton désactivé + message quand le service d'exécution est indisponible.
// Avec CAPTURES : validation-<scénario>-<thème>-<langue>-<largeur>.png.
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
import { AA_TEXT, contrast } from '../src/contrast.js'
import '../src/style.css'
import { jsonResponse, loginAs, sampleRoadmap, sampleRoadmaps, settle } from '../tests/helpers'
import { backgroundBehind, clippedTexts, offscreen } from './screenChecks.js'

const THEMES = ['light', 'dark']
const LANGS = ['en', 'fr']
const WIDTHS = [375, 1280]
const AXE_TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']
const CAPTURES = import.meta.env.VITE_CAPTURES || ''

// Libellés longs (le français l'est plus) : un libellé de test caché peut être une phrase entière.
const LABELS = {
  en: [
    'An empty text gives an empty dictionary of word frequencies',
    'Words are counted without taking upper and lower case into account',
    'Punctuationless sentences with repeated words are counted exactly once per occurrence'
  ],
  fr: [
    'Un texte vide donne un dictionnaire de fréquences de mots vide',
    'Les mots sont comptés sans tenir compte des majuscules et des minuscules',
    // 3e libellé sans variante française : servi en anglais (repli signalé)
    'Punctuationless sentences with repeated words are counted exactly once per occurrence'
  ]
}
const STEP = { en: 'Machine learning foundations', fr: 'Fondamentaux de l’apprentissage automatique supervisé' }

let lang = 'en'
let scenario = 'passed'

function localization() {
  return lang === 'fr'
    ? { language: 'fr', fallback: true, fallbackFields: ['exercise:python-basics.hiddenTests[2]'], fields: 10 }
    : { language: 'en', fallback: false, fallbackFields: [], fields: 10 }
}

function exam() {
  return {
    courseId: 'python-basics', courseTitle: lang === 'fr' ? 'Les bases de Python' : 'Python basics', passThresholdPercent: 80,
    questions: [{ id: 'def', type: 'SHORT_ANSWER', prompt: lang === 'fr' ? 'Quel mot-clé définit une fonction ?' : 'Which keyword defines a function?', options: [], maxAnswerLength: 200 }],
    questionBankSize: 15, history: null, localization: localization(), codeExercise: true, repeatedQuestions: 0, recalledQuestions: 0
  }
}

function exercise() {
  return {
    courseId: 'python-basics', exerciseId: 'word-frequencies',
    title: lang === 'fr' ? 'Compter les mots' : 'Count the words',
    prompt: lang === 'fr' ? 'Écrivez `word_frequencies(text)`.' : 'Write `word_frequencies(text)`.',
    starterCode: 'def word_frequencies(text):\n    pass\n',
    tests: ['counts repeated words'], timeoutSeconds: 10, maxCodeLength: 20000, sandboxAvailable: true,
    best: null, last: null, lastCode: null, runs: 0, localization: localization(),
    validation: { available: true, testCount: 3, runnerAvailable: scenario !== 'unavailable', passedAt: null }
  }
}

function validation() {
  const labels = LABELS[lang]
  const test = (i, passed, error = null) => ({ index: i + 1, label: labels[i], passed, error })
  const base = { exerciseId: 'word-frequencies', courseId: 'python-basics', total: 3, timeoutSeconds: 10, localization: localization() }
  if (scenario === 'failed') {
    return { ...base, status: 'FAILED', passedTests: 1, tests: [test(0, true), test(1, false, 'ASSERTION'), test(2, false, 'TIMEOUT')], recorded: false, exercisePassedAt: null, courseValidated: false, unlockedSteps: [] }
  }
  if (scenario === 'syntax') {
    return { ...base, status: 'SYNTAX_ERROR', passedTests: 0, tests: [0, 1, 2].map((i) => test(i, false, 'SYNTAX_ERROR')), recorded: false, exercisePassedAt: null, courseValidated: false, unlockedSteps: [] }
  }
  return {
    ...base, status: 'PASSED', passedTests: 3, tests: [0, 1, 2].map((i) => test(i, true)), recorded: true,
    exercisePassedAt: '2026-12-16T10:00:00Z', courseValidated: true, unlockedSteps: [{ id: 'ml', title: STEP[lang] }]
  }
}

function api(url, options = {}) {
  const path = String(url)
  if (path.endsWith('/validate')) return jsonResponse(200, validation())
  if (path.includes('/exercise')) return jsonResponse(200, exercise())
  if (path.includes('/api/exams/')) return jsonResponse(200, exam())
  if (path.endsWith('/roadmaps')) return jsonResponse(200, sampleRoadmaps())
  if (path.includes('/roadmap')) return jsonResponse(200, sampleRoadmap())
  if (path.includes('/auth/csrf')) return jsonResponse(200, {})
  if (options.method && options.method !== 'GET') return jsonResponse(204, null)
  return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
}

const SCENARIOS = ['passed', 'failed', 'syntax', 'unavailable']

let wrapper
beforeEach(() => {
  localStorage.clear()
  sessionStorage.clear()
  lang = 'en'
  scenario = 'passed'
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

/** Page d'examen avec l'exercice ; « Validate » cliqué sauf si le service est indisponible. */
async function open(name, { width = 1280, theme = 'light', language = 'en', validate = true } = {}) {
  lang = language
  scenario = name
  await page.viewport(width, 900)
  await changeLocale(language)
  localStorage.setItem('learnai.locale', language)
  localStorage.setItem('learnai.theme', theme)
  loginAs({ id: 'u1', email: 'ada.lovelace@example.com', locale: language, theme })
  const pinia = createPinia()
  setActivePinia(pinia)
  useThemeStore(pinia).apply(theme)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push('/courses/python-basics/exam')
  await router.isReady()
  const holder = document.createElement('div')
  document.body.appendChild(holder)
  wrapper = mount(App, { global: { plugins: [pinia, router] }, attachTo: holder })
  await settle()
  await vi.waitFor(() => expect(holder.querySelector('[data-test="code-exercise-validate"]')).not.toBeNull(), { timeout: 10000 })
  if (validate && name !== 'unavailable') {
    holder.querySelector('[data-test="code-exercise-validate"]').click()
    await vi.waitFor(() => expect(holder.querySelector('[data-test="validation-result"]')).not.toBeNull(), { timeout: 10000 })
  }
  await settle()
  await vi.waitFor(() => expect(holder.querySelector('[aria-busy="true"]')).toBeNull(), { timeout: 10000 })
  await Promise.all(document.getAnimations().map((a) => a.finished.catch(() => null)))
  await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
  expect(document.documentElement.getAttribute('data-theme')).toBe(theme)
  expect(document.documentElement.lang).toBe(language)
  return holder
}

describe.each(THEMES)('validation results of a code exercise in the %s theme (story #264)', (theme) => {
  describe.each(LANGS)('in %s', (language) => {
    describe.each(WIDTHS)('at %i px', (width) => {
      it.each(SCENARIOS)('%s: zero axe-core violation, no clipped, overflowing or offscreen text', async (name) => {
        const root = await open(name, { width, theme, language })
        const scope = root.querySelector('[data-test="code-exercise"]')
        expect(scope).not.toBeNull()
        const results = await axe.run(root, { runOnly: { type: 'tag', values: AXE_TAGS }, resultTypes: ['violations'] })
        const summary = results.violations.map((v) => `${v.id}: ${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(' | ')} — ${v.nodes[0]?.failureSummary ?? ''}`)
        expect(summary).toEqual([])
        expect(document.documentElement.scrollWidth, 'document wider than the screen').toBeLessThanOrEqual(window.innerWidth)
        expect(offscreen(root)).toEqual([])
        expect(clippedTexts(root)).toEqual([])
        // libellés des tests : jamais coupés (retour à la ligne) ni plus larges que le résultat
        const result = root.querySelector('[data-test="validation-result"]')
        if (result) {
          const box = result.getBoundingClientRect()
          for (const label of result.querySelectorAll('[data-test^="validation-test-label-"]')) {
            const r = label.getBoundingClientRect()
            expect(r.right, label.textContent).toBeLessThanOrEqual(box.right + 1)
            expect(label.scrollWidth).toBeLessThanOrEqual(label.clientWidth + 1)
          }
        }
        if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/validation-${name}-${theme}-${language}-${width}.png` })
      })
    })
  })

  it('passed and failed tests are told apart by an icon of a different shape and a text, contrasted on their background', async () => {
    const root = await open('failed', { theme })
    const passed = root.querySelector('[data-test="validation-test-status-0"]')
    const failed = root.querySelector('[data-test="validation-test-status-1"]')
    expect(passed.textContent.trim()).toBe('Passed')
    expect(failed.textContent.trim()).toBe('Failed')
    expect(passed.querySelector('[data-icon="check"]')).not.toBeNull()
    expect(failed.querySelector('[data-icon="cross"]')).not.toBeNull()
    expect(passed.querySelector('svg').innerHTML).not.toBe(failed.querySelector('svg').innerHTML)
    const texts = [
      ...root.querySelectorAll('[data-test="validation-summary"], [data-test^="validation-test-label-"], [data-test^="validation-test-error-"], [data-test^="validation-test-status-"]')
    ]
    expect(texts.length).toBeGreaterThanOrEqual(7)
    for (const el of texts) {
      expect(contrast(getComputedStyle(el).color, backgroundBehind(el)), `${el.dataset.test}`).toBeGreaterThanOrEqual(AA_TEXT)
    }
  })

  it('the Validate button is reached with the keyboard with a visible focus, and the result is announced', async () => {
    const root = await open('passed', { theme, validate: false })
    const button = root.querySelector('[data-test="code-exercise-validate"]')
    document.body.focus()
    for (let i = 0; i < 200 && document.activeElement !== button; i++) {
      // l'éditeur de code garde Tab pour indenter : Échap puis Tab en sort (story #61)
      if (document.activeElement?.dataset?.test === 'code-editor') await userEvent.keyboard('{Escape}')
      await userEvent.tab()
    }
    expect(document.activeElement).toBe(button)
    expect(button.matches(':focus-visible')).toBe(true)
    const focused = getComputedStyle(button)
    expect(focused.outlineStyle === 'solid' || focused.boxShadow !== 'none').toBe(true)
    await userEvent.keyboard('{Enter}')
    await vi.waitFor(() => expect(root.querySelector('[data-test="validation-result"]')).not.toBeNull(), { timeout: 10000 })
    const result = root.querySelector('[data-test="validation-result"]')
    expect(result.getAttribute('role')).toBe('status')
    expect(result.dataset.status).toBe('PASSED')
    expect(root.querySelector('[data-test="validation-recorded"]')).not.toBeNull()
  })

  it('an unavailable runner disables Validate and says so, in both languages', async () => {
    for (const language of LANGS) {
      const root = await open('unavailable', { theme, language })
      const button = root.querySelector('[data-test="code-exercise-validate"]')
      expect(button.disabled).toBe(true)
      const message = root.querySelector('[data-test="code-exercise-validate-unavailable"]')
      expect(message.textContent.trim().length).toBeGreaterThan(10)
      expect(contrast(getComputedStyle(message).color, backgroundBehind(message))).toBeGreaterThanOrEqual(AA_TEXT)
      wrapper.unmount()
      wrapper = null
      document.body.innerHTML = ''
    }
  })
})
