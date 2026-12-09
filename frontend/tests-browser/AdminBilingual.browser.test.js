// Story #131 : saisie BILINGUE de l'administration du contenu dans un VRAI navigateur, sur ordinateur (1280 px) :
// pour chaque texte, l'anglais et le français sont côte à côte (même ligne, français à droite, mêmes largeurs) ;
// identifiant, bonne réponse et section d'une question ne sont saisis qu'une fois ; l'indicateur de traductions
// manquantes est visible pour chaque cours ; rien ne déborde. Avec CAPTURES : admin-bilingual-1280.png.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { page } from '@vitest/browser/context'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import App from '../src/App.vue'
import { createAppRouter } from '../src/router'
import '../src/style.css'
import { jsonResponse, loginAs } from '../tests/helpers'

const WIDTH = 1280
const CAPTURES = import.meta.env.VITE_CAPTURES || ''
const ADMIN = { id: 'a1', email: 'admin@example.com', admin: true, locale: 'en' }
const MARKDOWN = '### Lesson summary\n\n- A.\n- B.\n- C.\n\n## Intro\n\nText.\n\n```python\nprint("same code")\n```\n\n### Key takeaways\n\n- One.\n- Two.\n- Three.\n'

const QUESTIONS = [
  {
    id: 'cosine', prompt: 'Which metric compares the direction of two embeddings?', section: 1, correctOptionId: 'a',
    options: [{ id: 'a', label: 'Cosine similarity' }, { id: 'b', label: 'Euclidean distance between raw counts' }],
    explanation: 'Cosine similarity ignores the length of the vectors.',
    fr: { prompt: 'Quelle mesure compare la direction de deux plongements ?', options: [{ id: 'a', label: 'La similarité cosinus' }, { id: 'b', label: '' }], explanation: null, acceptedAnswers: [] }
  },
  { id: 'word', type: 'SHORT_ANSWER', prompt: 'Which word names a vector that represents a text?', acceptedAnswers: ['embedding'], explanation: 'An embedding.', section: 1 }
]

function structure() {
  return {
    roadmapId: 'ai-engineer', roadmapTitle: 'AI Engineer Roadmap', roadmaps: [{ id: 'ai-engineer', title: 'AI Engineer Roadmap' }],
    steps: [{
      id: 'llm', order: 1, title: 'Large language models', description: 'Use LLMs.', titleFr: 'Grands modèles de langage', descriptionFr: '',
      prerequisites: null, createdOnline: false, editedOnline: false, hiddenFromLearners: false,
      courses: [
        { id: 'rag', order: 1, title: 'Embeddings and RAG', summary: '', published: true, hasExam: true, missingTranslations: 0 },
        { id: 'draft', order: 2, title: 'A draft course written online', summary: '', published: false, hasExam: true, missingTranslations: 4 }
      ]
    }]
  }
}

function api(url, options = {}) {
  const path = String(url)
  const method = options.method || 'GET'
  if (/\/admin\/courses(\?|$)/.test(path)) return jsonResponse(200, structure())
  if (path.endsWith('/admin/courses/draft') && method === 'GET') {
    return jsonResponse(200, {
      id: 'draft', roadmapId: 'ai-engineer', stepId: 'llm', order: 2, title: 'A draft course written online', summary: 'English summary.',
      titleFr: 'Un cours en préparation', summaryFr: '', markdown: MARKDOWN, markdownFr: MARKDOWN.replace('Text.', 'Texte.'),
      published: false, createdOnline: true, editedOnline: true, hasContent: true, hasExam: true, publicationBlockers: [], blockers: [],
      missingTranslations: ['course:draft.summary', 'exam:draft/cosine.explanation', 'exam:draft/cosine.options.b', 'exam:draft/word']
    })
  }
  if (path.includes('/admin/exams/courses/')) {
    return jsonResponse(200, { courseId: 'draft', fingerprint: 'f', valid: true, published: false, questionsPerAttempt: 5, questions: QUESTIONS, minBankSize: 15 })
  }
  if (path.includes('/admin/flashcards')) return jsonResponse(200, { courseId: 'draft', served: true, cards: [] })
  return jsonResponse(404, { message: `unexpected ${method} ${path}` })
}

let wrapper = null

beforeEach(() => {
  localStorage.clear()
  vi.stubGlobal('fetch', vi.fn(api))
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  vi.unstubAllGlobals()
  localStorage.clear()
  document.body.innerHTML = ''
})

async function open(path) {
  await page.viewport(WIDTH, 900)
  loginAs(ADMIN)
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push(path)
  await router.isReady()
  const holder = document.createElement('div')
  document.body.appendChild(holder)
  wrapper = mount(App, { global: { plugins: [pinia, router] }, attachTo: holder })
  await flushPromises()
  return holder
}

const rect = (root, test) => {
  const el = root.querySelector(`[data-test="${test}"]`)
  expect(el, test).not.toBeNull()
  return el.getBoundingClientRect()
}

/** Champ anglais et champ français sur la même ligne, le français à droite, de même largeur. */
function expectSideBySide(root, test) {
  const en = rect(root, test)
  const fr = rect(root, `${test}-fr`)
  expect(Math.abs(en.top - fr.top), `${test}: same row`).toBeLessThanOrEqual(1)
  expect(fr.left, `${test}: French on the right`).toBeGreaterThanOrEqual(en.right)
  expect(Math.abs(en.width - fr.width), `${test}: same width`).toBeLessThanOrEqual(2)
  expect(en.width, `${test}: wide enough`).toBeGreaterThan(200)
}

describe('bilingual content administration on a desktop screen', () => {
  it('shows English and French side by side, common fields once, and the translation indicator', async () => {
    const root = await open('/admin/content')
    await vi.waitFor(() => expect(root.querySelector('[data-test="content-structure"]')).not.toBeNull(), { timeout: 10000 })
    expect(root.querySelector('[data-test="course-translations-rag"]').textContent.trim()).toBe('Fully translated into French')
    expect(root.querySelector('[data-test="course-translations-draft"]').textContent.trim()).toBe('4 French texts missing')

    root.querySelector('[data-test="content-edit-draft"]').click()
    await vi.waitFor(() => expect(root.querySelector('[data-test="exam-questions"]')).not.toBeNull(), { timeout: 10000 })
    await flushPromises()

    for (const test of ['course-title', 'course-summary', 'course-markdown', 'exam-q0-prompt', 'exam-q0-option-a', 'exam-q0-explanation', 'exam-q1-accepted']) {
      expectSideBySide(root, test)
    }
    for (const test of ['exam-q0-id', 'exam-q0-correct', 'exam-q0-section']) {
      expect(root.querySelectorAll(`[data-test="${test}"]`), test).toHaveLength(1)
      expect(root.querySelector(`[data-test="${test}-fr"]`), test).toBeNull()
    }
    expect(root.querySelector('[data-test="course-summary-fr-missing"]')).not.toBeNull()
    expect(root.querySelector('[data-test="course-translation-count"]').dataset.count).toBe('4')

    // le français saisi efface la mention « French missing » de ce champ
    const summaryFr = root.querySelector('[data-test="course-summary-fr"]')
    summaryFr.value = 'Résumé français.'
    summaryFr.dispatchEvent(new Event('input'))
    await flushPromises()
    expect(root.querySelector('[data-test="course-summary-fr-missing"]')).toBeNull()

    expect(document.documentElement.scrollWidth, 'document wider than the screen').toBeLessThanOrEqual(window.innerWidth)
    for (const el of root.querySelectorAll('.localized-field *')) {
      const r = el.getBoundingClientRect()
      if (r.width === 0) continue
      expect(r.right, `${el.tagName} ${el.dataset.test || ''} off screen`).toBeLessThanOrEqual(window.innerWidth + 1)
    }
    if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/admin-bilingual-${WIDTH}.png` })
  })
})
