// Story #152 : charte v2 sur le TABLEAU DE BORD et l'ADMINISTRATION, dans un VRAI navigateur (Chromium) : tableau de
// bord d'un apprenant avancé (série, jauges, badges de compétence, temps de la semaine), d'un nouvel apprenant (tout à
// zéro), administration (modifications en base, conflit avec son tableau) et gestion du contenu (structure + éditeur
// de cours ouvert avec aperçu).
// Matrice : thème clair/sombre x français/anglais x 375/1280 px :
// - ZÉRO violation axe-core (WCAG 2.0/2.1 A et AA) ;
// - aucun texte tronqué ni débordant, document jamais plus large que l'écran, rien hors écran ;
// puis : chaque jauge expose sa valeur en TEXTE dans l'arbre d'accessibilité (FR et EN), jours de la série et badges
// distingués sans la couleur (icône + forme), tableau de l'administration empilé à 375 px (libellés de colonne
// repris) et tableau classique à 1280 px, contraste des titres en dégradé.
// Avec CAPTURES : charter-<écran>-<thème>-<langue>-<largeur>.png.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cdp, page } from '@vitest/browser/context'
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
import { jsonResponse, loginAs, sampleDashboard, sampleRoadmap, sampleRoadmaps, settle } from '../tests/helpers'
import { backgroundBehind, clippedTexts, offscreen } from './screenChecks.js'

const THEMES = ['light', 'dark']
const LANGS = ['en', 'fr']
const WIDTHS = [375, 1280]
const AXE_TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']
const CAPTURES = import.meta.env.VITE_CAPTURES || ''
const LONG_CODE = '`np.linalg.norm(embeddings_matrix_with_a_long_name, axis=1, keepdims=True)`'

// --- Contenu réaliste (le français est plus long) --------------------------------------------------------------
const TEXT = {
  en: {
    roadmap: 'AI Engineer Roadmap: from Python foundations to production-grade retrieval-augmented generation',
    python: 'Python foundations', maths: 'Mathematics for machine learning',
    llm: 'Large language models, retrieval-augmented generation and agents in production', course: 'Python data structures'
  },
  fr: {
    roadmap: 'Parcours AI engineer : des bases de Python à la génération augmentée par la recherche en production',
    python: 'Fondamentaux de Python', maths: 'Mathématiques pour l’apprentissage automatique',
    llm: 'Grands modèles de langage, génération augmentée par la recherche et agents en production', course: 'Structures de données en Python'
  }
}

let lang = 'en'
let scenario = {}

function dashboard() {
  const x = TEXT[lang]
  if (scenario.newLearner) {
    const d = sampleDashboard({
      roadmapTitle: x.roadmap, courses: { validatedCourses: 0, totalCourses: 25, percent: 0 },
      modules: { validatedModules: 0, totalModules: 6, percent: 0 },
      exams: { attempts: 0, passedAttempts: 0, coursesAttempted: 0, averageScorePercent: null, averageBestScorePercent: null },
      flashcardsDue: 0, examReviewsDue: 0,
      primaryAction: { kind: 'START_COURSE', courseId: 'python-basics', courseTitle: x.course, stepId: 'python', section: null, count: 0 },
      nextLesson: { kind: 'START_COURSE', courseId: 'python-basics', courseTitle: x.course, stepId: 'python', section: null, count: 0 }
    })
    d.streak = { ...d.streak, current: 0, longest: 0, activeToday: false, week: d.streak.week.map((w) => ({ ...w, active: false })) }
    d.moduleScores = [
      { stepId: 'python', title: x.python, status: 'AVAILABLE', validatedCourses: 0, totalCourses: 4, attempts: 0, passedAttempts: 0, averageScorePercent: null },
      { stepId: 'mathematics', title: x.maths, status: 'LOCKED', validatedCourses: 0, totalCourses: 4, attempts: 0, passedAttempts: 0, averageScorePercent: null }
    ]
    d.studyTime = { ...d.studyTime, totalSeconds: 0, days: d.studyTime.days.map((s) => ({ ...s, seconds: 0 })), bySource: { READING: 0, EXAM: 0, REVIEW: 0 } }
    return d
  }
  const d = sampleDashboard({
    roadmapTitle: x.roadmap,
    courses: { validatedCourses: 123, totalCourses: 456, percent: 26 },
    modules: { validatedModules: 2, totalModules: 6, percent: 33 },
    exams: { attempts: 1234, passedAttempts: 987, coursesAttempted: 99, averageScorePercent: 73, averageBestScorePercent: 90 },
    flashcardsDue: 1234, examReviewsDue: 56,
    nextLesson: { kind: 'CONTINUE_COURSE', courseId: 'python-data-structures', courseTitle: x.course, stepId: 'python', section: 2, count: 0 },
    weeklyQuiz: { state: 'COMPLETED', weekStart: '2026-11-30', nextWeekStart: '2026-12-07', validatedModules: 2, minModules: 2, answered: 5, total: 5, scorePercent: 60, modulesToReview: 1 }
  })
  d.streak = { ...d.streak, current: 365, longest: 1000, activeToday: true }
  d.moduleScores = [
    { stepId: 'python', title: x.python, status: 'VALIDATED', validatedCourses: 4, totalCourses: 4, attempts: 9, passedAttempts: 8, averageScorePercent: 92 },
    { stepId: 'mathematics', title: x.maths, status: 'IN_PROGRESS', validatedCourses: 2, totalCourses: 4, attempts: 3, passedAttempts: 2, averageScorePercent: 73 },
    { stepId: 'llm', title: x.llm, status: 'AVAILABLE', validatedCourses: 0, totalCourses: 25, attempts: 0, passedAttempts: 0, averageScorePercent: null },
    { stepId: 'mlops', title: 'MLOps', status: 'LOCKED', validatedCourses: 0, totalCourses: 3, attempts: 0, passedAttempts: 0, averageScorePercent: null }
  ]
  d.studyTime = { ...d.studyTime, totalSeconds: 360000, bySource: { READING: 200000, EXAM: 100000, REVIEW: 60000 } }
  return d
}

function adminEdits() {
  return {
    count: 1,
    edits: [{
      courseId: 'llm-embeddings-rag', questionId: 'a-question-identifier-that-is-quite-long', kind: 'edited',
      base: { id: 'q1', prompt: 'Old?' }, edited: { id: 'q1', prompt: `New prompt mentioning ${LONG_CODE}?` },
      changedFields: ['prompt', 'explanation', 'options'], fingerprint: 'f1', firstSeenAt: '2026-12-01T10:00:00Z'
    }]
  }
}

function adminConflicts() {
  return [{
    courseId: 'llm-embeddings-rag', questionId: 'a-question-identifier-that-is-quite-long', detectedAt: '2026-12-02T10:00:00Z', current: true,
    fields: [
      { name: 'prompt', file: `File prompt with ${LONG_CODE}?`, database: 'Database prompt, edited online by an administrator?' },
      { name: 'explanation', file: 'File explanation.', database: `Database explanation: ${LONG_CODE}.` }
    ]
  }]
}

const LONG_MARKDOWN = `## Choosing an approximate nearest neighbour index for ${LONG_CODE}\n\nText.\n\n### Key takeaways\n\n- One.\n- Two.\n- Three.\n`
function contentStructure() {
  const course = (id, published) => ({ id, order: 1, title: `A course with a rather long title about ${id}`, summary: '', published, createdOnline: !published, editedOnline: true, hasExam: published, missingTranslations: published ? 0 : 3 })
  return {
    roadmapId: 'ai-engineer', roadmapTitle: TEXT[lang].roadmap,
    roadmaps: [{ id: 'ai-engineer', title: 'AI Engineer Roadmap' }, { id: 'data', title: 'Data Engineer Roadmap' }],
    steps: [
      { id: 'python', order: 1, title: 'Python', description: '', prerequisites: null, createdOnline: false, editedOnline: false, hiddenFromLearners: false, published: true, publication: 'PUBLISHED', courses: [course('python-basics', true)] },
      { id: 'vector-search-and-retrieval-augmented-generation', order: 2, title: 'Vector search and retrieval-augmented generation in production', description: '', prerequisites: [], createdOnline: true, editedOnline: true, hiddenFromLearners: true, published: true, publication: 'NO_PUBLISHED_COURSE', courses: [course('vector-databases-and-approximate-nearest-neighbours', false)] }
    ]
  }
}
function contentCourse() {
  return {
    id: 'vector-databases-and-approximate-nearest-neighbours', roadmapId: 'ai-engineer', stepId: 'vector-search-and-retrieval-augmented-generation', order: 1,
    title: 'A course with a rather long title about vector databases', summary: 'Summary.', published: false, createdOnline: true, editedOnline: true,
    markdown: LONG_MARKDOWN, hasContent: true, hasExam: false, publicationBlockers: ['A course cannot be published without an exam.'],
    blockers: [{ code: 'CONTENT_NO_EXAM', message: 'A course cannot be published without an exam.', params: {} }]
  }
}

// Story #249 : tests cachés de l'exercice (le second test n'a pas de libellé français : mention « sans français »).
function hiddenTests() {
  return {
    courseId: 'vector-databases-and-approximate-nearest-neighbours', exerciseId: 'nearest-neighbours', title: 'Find the nearest neighbours',
    tests: ['returns the closest vector', 'handles an empty index'],
    hiddenTests: [
      { name: 'ties_are_broken_by_insertion_order_for_identical_distances', labelEn: 'Ties are broken by insertion order', labelFr: 'Les égalités sont départagées par ordre d’insertion', code: `def test_ties_are_broken_by_insertion_order_for_identical_distances():\n    assert nearest([[0, 0], [0, 0]], [0, 0]) == 0, ${JSON.stringify(LONG_CODE)}\n` },
      { name: 'empty', labelEn: 'An empty index returns None', labelFr: null, code: 'def test_empty():\n    assert nearest([], [1]) is None\n' }
    ],
    fingerprint: 'f', maxHiddenTests: 30, maxCodeLength: 20000, updatedAt: null, updatedBy: null
  }
}

function api(url, options = {}) {
  const path = String(url)
  if (path.includes('/admin/exercises/')) return jsonResponse(200, hiddenTests())
  if (path.includes('/api/dashboard')) return jsonResponse(200, dashboard())
  if (path.includes('/admin/courses/preview')) {
    return jsonResponse(200, { sections: [{ order: 1, title: `Choosing an approximate nearest neighbour index for ${LONG_CODE}`, markdown: `Text with \`${LONG_CODE}\`.`, wordCount: 3, readingMinutes: 1, keyTakeaways: ['One.', 'Two.', 'Three.'] }], readingMinutes: 1, practiceMinutes: 0, lessonSummary: [] })
  }
  if (/\/admin\/courses(\?|$)/.test(path)) return jsonResponse(200, contentStructure())
  if (path.includes('/admin/courses/')) return jsonResponse(200, contentCourse())
  if (path.includes('/admin/exams/courses/')) return jsonResponse(200, { courseId: 'x', fingerprint: 'f', valid: false, published: false, questionsPerAttempt: 0, minBankSize: 15, questions: [] })
  if (path.includes('/admin/flashcards')) {
    return jsonResponse(200, { courseId: 'x', served: true, cards: [{ id: 'x:q1', flashcardId: 'x:q1', source: 'EXAM', editable: false, front: `What does ${LONG_CODE} return?`, back: 'A very long answer that goes on and on.', explanation: null }] })
  }
  if (path.endsWith('/admin/exams/edits')) return jsonResponse(200, adminEdits())
  if (path.endsWith('/admin/exams/conflicts')) return jsonResponse(200, adminConflicts())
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

/** Écrans du périmètre : chemin, scénario du faux serveur, élément attendu, compte administrateur, préparation. */
const SCREENS = {
  dashboard: { path: '/dashboard', ready: '[data-test="module-badge-python"]' },
  dashboardNew: { path: '/dashboard', scenario: { newLearner: true }, ready: '[data-test="dashboard-no-exam"]' },
  admin: { path: '/admin', admin: true, ready: '[data-test="field-prompt"]' },
  adminContent: {
    path: '/admin/content', admin: true, ready: '[data-test="content-structure"]',
    prepare: async (root) => {
      await click(root, 'content-edit-vector-databases-and-approximate-nearest-neighbours')
      await vi.waitFor(() => expect(root.querySelector('[data-test="course-preview"]')).not.toBeNull(), { timeout: 10000 })
      await click(root, 'course-preview')
      await vi.waitFor(() => expect(root.querySelector('[data-test="course-preview-section-1"]')).not.toBeNull(), { timeout: 10000 })
    }
  },
  // Story #249 : section « Tests cachés » de l'éditeur de cours, ouverte avec deux tests.
  adminHiddenTests: {
    path: '/admin/content', admin: true, ready: '[data-test="content-structure"]',
    prepare: async (root) => {
      await click(root, 'content-edit-vector-databases-and-approximate-nearest-neighbours')
      await vi.waitFor(() => expect(root.querySelector('[data-test="hidden-tests-load"]')).not.toBeNull(), { timeout: 10000 })
      await click(root, 'hidden-tests-load')
      await vi.waitFor(() => expect(root.querySelector('[data-test="hidden-test-1-code"]')).not.toBeNull(), { timeout: 10000 })
    }
  }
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
}

async function open(name, { width = 1280, theme = 'light', language = 'en' } = {}) {
  const screen = SCREENS[name]
  lang = language
  scenario = screen.scenario ?? {}
  await page.viewport(width, 900)
  await changeLocale(language)
  localStorage.clear()
  localStorage.setItem('learnai.locale', language)
  localStorage.setItem('learnai.theme', theme)
  loginAs({ id: 'u1', email: 'an.administrator.with.a.long.address@example.com', locale: language, theme, admin: !!screen.admin })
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
  await settle()
  await vi.waitFor(() => expect(holder.querySelector('[aria-busy="true"]')).toBeNull(), { timeout: 10000 })
  expect(document.documentElement.getAttribute('data-theme')).toBe(theme)
  expect(document.documentElement.lang).toBe(language)
  await Promise.all(document.getAnimations().map((a) => a.finished.catch(() => null)))
  await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
  return holder
}

/** Les chaînes du pont CDP de Vitest arrivent parfois décodées en Latin-1 (« validÃ©s ») : on les redécode. */
function utf8(text) {
  try {
    return decodeURIComponent(escape(text))
  } catch {
    return text
  }
}

/** Nœuds de l'arbre d'accessibilité de Chromium (toutes les frames). */
async function axNodes() {
  const { frameTree } = await cdp().send('Page.getFrameTree')
  const frames = [frameTree.frame.id, ...(frameTree.childFrames ?? []).map((f) => f.frame.id)]
  const nodes = []
  for (const frameId of frames) nodes.push(...(await cdp().send('Accessibility.getFullAXTree', { frameId })).nodes)
  return nodes
}

describe.each(THEMES)('screens of story #152 in the %s theme', (theme) => {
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
        if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/charter-${name}-${theme}-${language}-${width}.png` })
      })
    })
  })

  it('every screen title drawn with a gradient keeps AA contrast at both ends of the gradient', async () => {
    for (const name of ['dashboard', 'admin', 'adminContent']) {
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

  it('the competence badges and the streak days stay readable (AA text, 3:1 shapes)', async () => {
    const root = await open('dashboard', { theme })
    for (const badge of root.querySelectorAll('[data-test^="module-badge-"]')) {
      expect(contrast(getComputedStyle(badge).color, backgroundBehind(badge)), badge.dataset.test).toBeGreaterThanOrEqual(AA_TEXT)
    }
    const active = root.querySelector('[data-test="streak-day-6"] .streak-dot')
    const idle = root.querySelector('[data-test="streak-day-0"] .streak-dot')
    const card = backgroundBehind(active.parentElement)
    expect(contrast(getComputedStyle(active).backgroundColor, card)).toBeGreaterThanOrEqual(3)
    expect(contrast(getComputedStyle(active.querySelector('svg')).color, getComputedStyle(active).backgroundColor)).toBeGreaterThanOrEqual(3)
    expect(contrast(getComputedStyle(idle).borderTopColor, card)).toBeGreaterThanOrEqual(3)
  })
})

describe.each(THEMES)('hidden tests of an exercise in the %s theme (story #249)', (theme) => {
  it('the code field uses the monospaced font of the charter and stays readable', async () => {
    const root = await open('adminHiddenTests', { theme })
    const code = root.querySelector('[data-test="hidden-test-0-code"]')
    const mono = getComputedStyle(document.documentElement).getPropertyValue('--font-family-mono').trim()
    expect(mono).not.toBe('')
    expect(getComputedStyle(code).fontFamily.replace(/[\s'"]/g, '')).toBe(mono.replace(/[\s'"]/g, ''))
    expect(getComputedStyle(root.querySelector('[data-test="hidden-test-0-name"]')).fontFamily.replace(/[\s'"]/g, '')).toBe(mono.replace(/[\s'"]/g, ''))
    expect(contrast(getComputedStyle(code).color, backgroundBehind(code))).toBeGreaterThanOrEqual(AA_TEXT)
    expect(root.querySelector('[data-test="hidden-test-1-label-fr-missing"]')).not.toBeNull()
  })
})

describe('gauges and badges do not depend on colour (story #152)', () => {
  it.each(LANGS)('every gauge exposes its value as text in the accessibility tree (%s)', async (language) => {
    const root = await open('dashboard', { language })
    const expected = {
      en: { courses: '123 of 456 courses validated, 26%', modules: '2 of 6 modules validated, 33%', python: '92%', llm: 'No exam yet', badge: 'Mastered', locked: 'Locked' },
      fr: { courses: '123 cours validés sur 456, 26 %', modules: '2 modules validés sur 6, 33 %', python: '92 %', llm: 'Aucun examen', badge: 'Maîtrisé', locked: 'Verrouillé' }
    }[language]
    const norm = (s) => utf8(String(s ?? '')).replace(/\s/g, ' ')
    const bars = [...root.querySelectorAll('[role="progressbar"]')]
    expect(bars.length).toBeGreaterThanOrEqual(6)
    for (const bar of bars) expect(norm(bar.getAttribute('aria-valuetext')), bar.dataset.test).not.toBe('')
    const nodes = await axNodes()
    const gauges = nodes.filter((n) => n.role?.value === 'progressbar' && !n.ignored)
    const values = gauges.map((n) => norm(n.properties?.find((p) => p.name === 'valuetext')?.value?.value))
    for (const text of [expected.courses, expected.modules, expected.python, expected.llm]) expect(values.join(' / '), text).toContain(text)
    // chaque jauge est nommée (libellé lu par les aides techniques)
    for (const g of gauges) expect(norm(g.name?.value), JSON.stringify(g.value)).not.toBe('')
    // valeurs aussi écrites à l'écran (pas seulement la longueur colorée de la barre)
    expect(norm(root.querySelector('[data-test="module-score-value-python"]').textContent).trim()).toBe(expected.python)
    expect(norm(root.querySelector('[data-test="module-score-value-llm"]').textContent).trim()).toBe(expected.llm)
    expect(root.querySelector('[data-test="module-badge-python"]').textContent.trim()).toBe(expected.badge)
    expect(root.querySelector('[data-test="module-badge-mlops"]').textContent.trim()).toBe(expected.locked)
    const names = nodes.map((n) => norm(n.name?.value))
    expect(names.some((x) => x.includes(expected.badge))).toBe(true)
  })

  it('badges carry icons of different shapes, active and idle days differ by shape and icon', async () => {
    const root = await open('dashboard')
    const icons = ['python', 'mathematics', 'llm', 'mlops'].map((id) => root.querySelector(`[data-test="module-badge-${id}"] svg`).dataset.icon)
    expect(new Set(icons).size).toBe(4)
    for (const svg of root.querySelectorAll('[data-test^="module-badge-"] svg')) expect(svg.getBoundingClientRect().width).toBeGreaterThanOrEqual(12)
    const active = root.querySelector('[data-test="streak-day-6"] .streak-dot')
    const idle = root.querySelector('[data-test="streak-day-0"] .streak-dot')
    expect(getComputedStyle(active).borderTopStyle).toBe('solid')
    expect(getComputedStyle(idle).borderTopStyle).toBe('dashed')
    expect(active.querySelector('[data-icon="check"]')).not.toBeNull()
    expect(idle.querySelector('svg')).toBeNull()
    expect(root.querySelector('[data-test="streak-text-6"]').textContent).toMatch(/: active$/)
    // les 7 jours sur une ligne
    const days = [...root.querySelectorAll('[data-test^="streak-day-"]')].map((d) => d.getBoundingClientRect())
    for (let i = 1; i < days.length; i++) expect(Math.abs(days[i].top - days[0].top)).toBeLessThanOrEqual(1)
  })
})

describe('administration tables stay readable on a phone (story #152)', () => {
  it.each(LANGS)('at 375 px each row of the conflict table is a card repeating its column labels (%s)', async (language) => {
    const root = await open('admin', { width: 375, language })
    const table = root.querySelector('.admin-fields')
    expect(getComputedStyle(table.querySelector('thead')).display).toBe('none')
    const row = root.querySelector('[data-test="field-prompt"]')
    expect(getComputedStyle(row).display).toBe('block')
    const labels = [...row.querySelectorAll('td')].map((td) => getComputedStyle(td, '::before').content.replace(/^"|"$/g, ''))
    expect(labels).toEqual(language === 'fr'
      ? ['Champ', 'Fichier relu (actuel)', 'Modification en base']
      : ['Field', 'Reviewed file (current)', 'Database edit'])
    expect(table.getBoundingClientRect().right).toBeLessThanOrEqual(window.innerWidth)
    expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth)
    // choix au doigt : chaque option du conflit offre une zone >= 44 px de haut
    for (const label of row.querySelectorAll('label')) expect(label.getBoundingClientRect().height).toBeGreaterThanOrEqual(44)
  })

  it('at 1280 px it is a real table with its header', async () => {
    const root = await open('admin', { width: 1280 })
    const table = root.querySelector('.admin-fields')
    expect(getComputedStyle(table).display).toBe('table')
    expect(getComputedStyle(table.querySelector('thead')).display).toBe('table-header-group')
    const cells = [...root.querySelector('[data-test="field-prompt"]').querySelectorAll('td')].map((c) => c.getBoundingClientRect())
    expect(Math.abs(cells[1].top - cells[0].top)).toBeLessThanOrEqual(1)
  })
})
