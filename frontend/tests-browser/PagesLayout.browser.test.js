// Mise en page MOBILE des autres pages (story #110) dans un VRAI navigateur : tableau de bord (page d'accueil, story
// #113), profil, examen (questions puis correction), révision des flashcards, administration et gestion du contenu
// (story #30), à 375 px (téléphone) et 1280 px (ordinateur). Page
// complète (App + vue, API bouchonnée, textes longs réalistes) : aucun débordement horizontal du document, aucun
// élément visible hors de l'écran (sauf à l'intérieur d'une zone qui défile horizontalement, comme un bloc de
// code), aucun bouton dont le libellé est coupé, texte lisible. Même méthode que RoadmapLayout.browser.test.js.
// Avec CAPTURES (scripts/browser-tests.sh --captures), enregistre <page>-<largeur>.png.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { page } from '@vitest/browser/context'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import App from '../src/App.vue'
import { createAppRouter } from '../src/router'
import '../src/style.css'
import {
  jsonResponse, loginAs, sampleDashboard, sampleExamResult, sampleFlashcards, samplePlacements, sampleRoadmap, sampleRoadmaps,
  sampleShortAnswerQuestion, sampleTrueFalseQuestion
} from '../tests/helpers'

const WIDTHS = [375, 1280]
const CAPTURES = import.meta.env.VITE_CAPTURES || ''
const ADMIN = { id: 'a1', email: 'an.administrator.with.a.long.address@example.com', admin: true }
const LONG_CODE = '`np.linalg.norm(embeddings_matrix_with_a_long_name, axis=1, keepdims=True)`'

function longExam() {
  const choice = (id, prompt) => ({
    id, type: 'CHOICE', prompt,
    options: [
      { id: 'a', label: `Normalise every row with ${LONG_CODE} before computing the similarity` },
      { id: 'b', label: 'Supercalifragilisticexpialidocious_identifier_without_any_space_in_it' },
      { id: 'c', label: 'Short' },
      { id: 'd', label: 'A plausible distractor that wraps over several lines on a narrow phone screen' }
    ]
  })
  return {
    courseId: 'llm-embeddings-rag', courseTitle: 'Embeddings and Retrieval-Augmented Generation (RAG) in practice',
    passThresholdPercent: 80, questionBankSize: 12, retryDelaySeconds: 600,
    history: { attempts: 0, recent: [] },
    questions: [
      choice('q1', `Which call gives unit-length rows, as needed by ${LONG_CODE} in a cosine similarity search?`),
      choice('q2', 'Which statement about chunking long documents for retrieval is accurate?'),
      sampleTrueFalseQuestion('t1', `The expression ${LONG_CODE} returns one norm per embedding.`),
      sampleShortAnswerQuestion('s1', 'Which metric compares the direction of two embedding vectors, whatever their length?'),
      choice('q3', 'Which retrieval setting is most likely to return irrelevant passages?')
    ]
  }
}

function longExamResult() {
  const result = sampleExamResult(false)
  result.courseId = 'llm-embeddings-rag'
  result.corrections = result.corrections.map((c) => ({
    ...c, explanation: `Because ${LONG_CODE} divides each row by its own length, so every vector ends up on the unit sphere.`
  }))
  return result
}

function longFlashcards() {
  const cards = sampleFlashcards()
  cards.cards = cards.cards.map((c) => ({
    ...c, courseTitle: 'Embeddings and Retrieval-Augmented Generation (RAG) in practice',
    front: `What does ${LONG_CODE} return for a matrix of embeddings?`,
    back: 'One Euclidean norm per row, kept as a column so that the division broadcasts',
    explanation: `Supercalifragilisticexpialidocious_identifier: ${LONG_CODE}.`
  }))
  return cards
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

// Gestion du contenu (story #30) : titres, identifiants et Markdown longs.
const LONG_MARKDOWN = `## Choosing an approximate nearest neighbour index for ${LONG_CODE}\n\nText.\n\n### Key takeaways\n\n- One.\n- Two.\n- Three.\n`
function contentStructure() {
  const course = (id, published) => ({ id, order: 1, title: `A course with a rather long title about ${id}`, summary: '', published, createdOnline: !published, editedOnline: true, hasExam: published })
  return {
    roadmapId: 'ai-engineer', roadmapTitle: 'AI Engineer Roadmap',
    roadmaps: [{ id: 'ai-engineer', title: 'AI Engineer Roadmap' }, { id: 'data', title: 'Data Engineer Roadmap' }],
    steps: [
      { id: 'python', order: 1, title: 'Python', description: '', prerequisites: null, createdOnline: false, editedOnline: false, hiddenFromLearners: false, courses: [course('python-basics', true)] },
      { id: 'vector-search-and-retrieval-augmented-generation', order: 2, title: 'Vector search and retrieval-augmented generation in production', description: '', prerequisites: [], createdOnline: true, editedOnline: true, hiddenFromLearners: true, courses: [course('vector-databases-and-approximate-nearest-neighbours', false)] }
    ]
  }
}
function contentCourse() {
  return {
    id: 'vector-databases-and-approximate-nearest-neighbours', roadmapId: 'ai-engineer', stepId: 'vector-search-and-retrieval-augmented-generation', order: 1,
    title: 'A course with a rather long title about vector databases', summary: 'Summary.', published: false, createdOnline: true, editedOnline: true,
    markdown: LONG_MARKDOWN, hasContent: true, hasExam: false, publicationBlockers: ['A course cannot be published without an exam.']
  }
}

// Tableau de bord (story #113) : titre de roadmap long, grands nombres, toutes les tuiles et tous les messages.
function longDashboard() {
  const dashboard = sampleDashboard({
    roadmapTitle: 'AI Engineer Roadmap: from Python foundations to production-grade retrieval-augmented generation',
    courses: { validatedCourses: 123, totalCourses: 456, percent: 26 },
    exams: { attempts: 1234, passedAttempts: 987, coursesAttempted: 99, averageScorePercent: 73, averageBestScorePercent: 90 },
    flashcardsDue: 1234,
    examReviewsDue: 56
  })
  dashboard.streak = { ...dashboard.streak, current: 365, longest: 1000, activeToday: false, rebuiltUntil: '2026-11-28' }
  // Story #63 : titre de module long, grandes durées
  dashboard.moduleScores = [
    ...dashboard.moduleScores,
    { stepId: 'llm', title: 'Large language models, retrieval-augmented generation and agents in production', status: 'AVAILABLE', validatedCourses: 12, totalCourses: 25, attempts: 1234, passedAttempts: 1000, averageScorePercent: 100 }
  ]
  dashboard.studyTime = { ...dashboard.studyTime, totalSeconds: 360000, bySource: { READING: 200000, EXAM: 100000, REVIEW: 60000 } }
  return dashboard
}

/** Réponses de l'API selon l'URL (GET) ou la méthode (POST). */
function api(url, options = {}) {
  const path = String(url)
  if (path.includes('/api/dashboard')) return jsonResponse(200, longDashboard())
  if (path.includes('/admin/courses/preview')) {
    return jsonResponse(200, { sections: [{ order: 1, title: `Choosing an approximate nearest neighbour index for ${LONG_CODE}`, markdown: `Text with \`${LONG_CODE}\`.`, wordCount: 3, readingMinutes: 1, keyTakeaways: ['One.', 'Two.', 'Three.'] }], readingMinutes: 1, practiceMinutes: 0 })
  }
  if (/\/admin\/courses(\?|$)/.test(path)) return jsonResponse(200, contentStructure())
  if (path.includes('/admin/courses/')) return jsonResponse(200, contentCourse())
  if (path.includes('/admin/exams/courses/')) return jsonResponse(200, { courseId: 'x', fingerprint: 'f', valid: false, published: false, questionsPerAttempt: 0, questions: [] })
  if (path.includes('/admin/flashcards')) {
    return jsonResponse(200, { courseId: 'x', served: true, cards: [{ id: 'x:q1', flashcardId: 'x:q1', source: 'EXAM', editable: false, front: `What does ${LONG_CODE} return?`, back: 'A very long answer that goes on and on.', explanation: null }] })
  }
  if (options.method === 'POST' && path.includes('/attempts')) return jsonResponse(200, longExamResult())
  if (path.endsWith('/roadmaps')) return jsonResponse(200, sampleRoadmaps())
  if (path.includes('/roadmap')) return jsonResponse(200, sampleRoadmap())
  if (path.endsWith('/placement/all')) return jsonResponse(200, samplePlacements())
  if (path.endsWith('/me/review-reminders')) {
    return jsonResponse(200, { enabled: true, hour: 18, timeZone: 'America/Argentina/ComodRivadavia', lastSentDay: '2026-12-09' })
  }
  if (path.includes('/exams/')) return jsonResponse(200, longExam())
  if (path.includes('/reviews/due')) return jsonResponse(200, longFlashcards())
  if (path.endsWith('/admin/exams/edits')) return jsonResponse(200, adminEdits())
  if (path.endsWith('/admin/exams/conflicts')) return jsonResponse(200, adminConflicts())
  return jsonResponse(404, { message: 'Not found.', errors: {} })
}

let wrapper
beforeEach(() => {
  localStorage.clear()
  vi.stubGlobal('fetch', vi.fn(api))
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
})

async function open(path, width, user) {
  await page.viewport(width, 900)
  loginAs(user)
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push(path)
  await router.isReady()
  const holder = document.createElement('div')
  document.body.appendChild(holder)
  wrapper = mount(App, { global: { plugins: [pinia, router] }, attachTo: holder })
  await flushPromises()
  await vi.waitFor(() => expect(holder.querySelector('[aria-busy="true"]')).toBeNull())
  return holder
}

/** L'élément est dans une zone qui défile horizontalement (bloc de code, tableau) : il peut dépasser. */
function insideHorizontalScroller(el, root) {
  for (let p = el.parentElement; p && p !== root; p = p.parentElement) {
    const overflow = getComputedStyle(p).overflowX
    if (overflow === 'auto' || overflow === 'scroll') return true
  }
  return false
}

/** Éléments visibles qui sortent de l'écran (description lisible, pour un message d'échec utile). */
function offscreen(root) {
  const out = []
  for (const el of root.querySelectorAll('*')) {
    const r = el.getBoundingClientRect()
    if (r.width === 0 || r.height === 0 || insideHorizontalScroller(el, root)) continue
    if (r.right > window.innerWidth + 1 || r.left < -1) {
      out.push(`${el.tagName.toLowerCase()}${el.dataset.test ? `[data-test=${el.dataset.test}]` : ''}.${el.className} ${Math.round(r.left)}..${Math.round(r.right)}`)
    }
  }
  return out
}

/** Contrôles communs à toutes les pages. */
async function expectReadableLayout(root, name, width) {
  expect(offscreen(root)).toEqual([])
  expect(document.documentElement.scrollWidth, 'document wider than the screen').toBeLessThanOrEqual(window.innerWidth)
  for (const button of root.querySelectorAll('button, a.button')) {
    if (button.getBoundingClientRect().width === 0) continue
    expect(button.scrollWidth, `clipped label: ${button.textContent.trim()}`).toBeLessThanOrEqual(button.clientWidth + 1)
  }
  for (const text of root.querySelectorAll('p, li, label, legend, h1, h2, h3')) {
    if (text.getBoundingClientRect().width === 0) continue
    expect(parseFloat(getComputedStyle(text).fontSize)).toBeGreaterThanOrEqual(12)
  }
  if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/${name}-${width}.png` })
}

describe.each(WIDTHS)('pages layout at %i px', (width) => {
  it('dashboard (story #113)', async () => {
    const root = await open('/dashboard', width)
    await vi.waitFor(() => expect(root.querySelector('[data-test="dashboard-courses-count"]')).not.toBeNull(), { timeout: 10000 })
    for (const tile of ['dashboard-courses', 'dashboard-streak', 'dashboard-flashcards', 'dashboard-streak-rebuilt', 'dashboard-exam-reviews', 'dashboard-start-flashcards']) {
      const el = root.querySelector(`[data-test="${tile}"]`)
      expect(el, tile).not.toBeNull()
      expect(el.getBoundingClientRect().width, tile).toBeGreaterThan(0)
    }
    // Les 7 jours de la semaine sont visibles, dans l'ordre, sur une seule ligne et sans se recouvrir.
    const days = [...root.querySelectorAll('[data-test^="streak-day-"]')].map((d) => d.getBoundingClientRect())
    expect(days).toHaveLength(7)
    for (let i = 1; i < days.length; i++) {
      expect(days[i].left, `day ${i}`).toBeGreaterThanOrEqual(days[i - 1].right - 1)
      expect(Math.abs(days[i].top - days[0].top), `day ${i} wrapped`).toBeLessThanOrEqual(1)
    }
    // Barre de progression proportionnelle au pourcentage.
    const bar = root.querySelector('[data-test="dashboard-courses"] [role="progressbar"]')
    expect(bar.getAttribute('aria-valuenow')).toBe('26')
    const fill = bar.querySelector('.progress-bar-fill').getBoundingClientRect().width / bar.getBoundingClientRect().width
    expect(fill).toBeCloseTo(0.26, 1)
    await expectReadableLayout(root, 'dashboard', width)
  })

  it('dashboard charts: weekly learning time and average score per module (story #63)', async () => {
    const root = await open('/dashboard', width)
    await vi.waitFor(() => expect(root.querySelector('[data-test="dashboard-study-chart"]')).not.toBeNull(), { timeout: 10000 })
    // 7 barres sur une ligne, hauteur proportionnelle au jour le plus chargé (3600 s = 100 %, 1200 s = 33 %).
    const days = [...root.querySelectorAll('[data-test^="study-day-"]')].map((d) => d.getBoundingClientRect())
    expect(days).toHaveLength(7)
    for (let i = 1; i < days.length; i++) {
      expect(days[i].left, `day ${i}`).toBeGreaterThanOrEqual(days[i - 1].right - 1)
      expect(Math.abs(days[i].top - days[0].top), `day ${i} wrapped`).toBeLessThanOrEqual(1)
    }
    const height = (i) => root.querySelector(`[data-test="study-bar-${i}"]`).getBoundingClientRect().height
    const track = root.querySelector('[data-test="study-bar-6"]').parentElement.getBoundingClientRect().height
    expect(Math.abs(height(6) - track)).toBeLessThanOrEqual(2) // piste = barre + bordure du bas
    expect(height(4) / height(6)).toBeCloseTo(0.33, 1)
    expect(height(0)).toBe(0)
    // Barre de score proportionnelle au score moyen du module.
    const scoreBar = root.querySelector('[data-test="module-score-bar-python"]')
    const ratio = scoreBar.getBoundingClientRect().width / scoreBar.parentElement.getBoundingClientRect().width
    expect(ratio).toBeCloseTo(0.73, 1)
    for (const id of ['module-score-value-llm', 'module-courses-llm', 'dashboard-study-total']) {
      expect(root.querySelector(`[data-test="${id}"]`).getBoundingClientRect().width, id).toBeGreaterThan(0)
    }
    await expectReadableLayout(root, 'dashboard-charts', width)
  })

  it('profile', async () => {
    const root = await open('/profile', width)
    await vi.waitFor(() => expect(root.querySelector('[data-test="placement-ai-engineer"]')).not.toBeNull(), { timeout: 10000 })
    expect(root.querySelector('[data-test="logout-all"]')).not.toBeNull()
    // Story #32 : préférences de rappel (fuseau long) lisibles aussi à 375 px.
    await vi.waitFor(() => expect(root.querySelector('[data-test="reminders-form"]')).not.toBeNull(), { timeout: 10000 })
    await expectReadableLayout(root, 'profile', width)
  })

  it('exam: questions, then the corrections', async () => {
    const root = await open('/courses/llm-embeddings-rag/exam', width)
    await vi.waitFor(() => expect(root.querySelector('[data-test="exam-slide-1"]')).not.toBeNull(), { timeout: 10000 })
    await expectReadableLayout(root, 'exam', width)
    // Chaque question (une à la fois) tient dans l'écran.
    const slides = [...root.querySelectorAll('[data-test^="exam-slide-"]')]
    for (const slide of slides) {
      slide.style.display = ''
      expect(offscreen(slide)).toEqual([])
    }
    // Réponses puis correction.
    for (const q of ['q1', 'q2', 'q3']) root.querySelector(`[data-test="option-${q}-a"]`).click()
    root.querySelector('[data-test="true-false-t1"] input, [data-test="option-t1-true"]')?.click()
    const short = root.querySelector('[data-test="answer-s1"]')
    short.value = 'cosine similarity'
    short.dispatchEvent(new Event('input'))
    await flushPromises()
    root.querySelector('[data-test="exam-submit"]').click()
    await vi.waitFor(() => expect(root.querySelector('[data-test="exam-result"]')).not.toBeNull(), { timeout: 10000 })
    await flushPromises()
    await expectReadableLayout(root, 'exam-result', width)
  })

  it('flashcard review', async () => {
    const root = await open('/reviews', width)
    await vi.waitFor(() => expect(root.querySelector('[data-test="card-front"]')).not.toBeNull(), { timeout: 10000 })
    await expectReadableLayout(root, 'flashcards', width)
    root.querySelector('[data-test="show-answer"]').click()
    await vi.waitFor(() => expect(root.querySelector('[data-test="card-back"]')).not.toBeNull(), { timeout: 10000 })
    // Story #40 : la carte tourne d'un demi-tour (rotation terminée), le verso est à l'endroit, le recto caché.
    const inner = root.querySelector('[data-test="card-flip"]')
    await vi.waitFor(() => expect(new DOMMatrix(getComputedStyle(inner).transform).m11).toBeCloseTo(-1, 3), { timeout: 3000 })
    const back = root.querySelector('[data-test="card-back-face"]')
    expect(back.getBoundingClientRect().width).toBeGreaterThan(0)
    expect(getComputedStyle(back).backfaceVisibility).toBe('hidden')
    expect(document.activeElement).toBe(back)
    await expectReadableLayout(root, 'flashcards-answer', width)
  })

  it('admin', async () => {
    const root = await open('/admin', width, ADMIN)
    await vi.waitFor(() => expect(root.querySelector('[data-test^="conflict-"]')).not.toBeNull(), { timeout: 10000 })
    expect(root.querySelector('[data-test="nav-admin"]')).not.toBeNull()
    await expectReadableLayout(root, 'admin', width)
  })

  it('content administration (story #30)', async () => {
    const root = await open('/admin/content', width, ADMIN)
    await vi.waitFor(() => expect(root.querySelector('[data-test="content-structure"]')).not.toBeNull(), { timeout: 10000 })
    await expectReadableLayout(root, 'admin-content', width)
    root.querySelector('[data-test="content-edit-vector-databases-and-approximate-nearest-neighbours"]').click()
    await vi.waitFor(() => expect(root.querySelector('[data-test="exam-editor"]')).not.toBeNull(), { timeout: 10000 })
    root.querySelector('[data-test="course-preview"]').click()
    await vi.waitFor(() => expect(root.querySelector('[data-test="course-preview-section-1"]')).not.toBeNull(), { timeout: 10000 })
    await flushPromises()
    await vi.waitFor(() => expect(root.querySelector('[aria-busy="true"]')).toBeNull())
    await expectReadableLayout(root, 'admin-content-editor', width)
  })
})
