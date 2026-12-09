// Story #131 : saisie bilingue de l'administration du contenu (EN et FR côte à côte), indicateur de traductions
// manquantes par cours, champs communs (identifiants, options, bonnes réponses) saisis une seule fois, publication
// refusée sur divergence avec l'identifiant fautif.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt } from './helpers'
import LocalizedTextField from '../src/components/LocalizedTextField.vue'
import {
  acceptedAnswersText, missingFrenchCount, optionLabel, parsedQuestions, questionText, withAcceptedAnswers, withCommonField,
  withOptionLabel, withText
} from '../src/components/adminQuestions'

const ADMIN = { id: 'a1', email: 'admin@example.com', admin: true }
const MARKDOWN = '### Lesson summary\n\n- A.\n- B.\n- C.\n\n## Intro\n\nText.\n\n### Key takeaways\n\n- One.\n- Two.\n- Three.\n'
const MARKDOWN_FR = '### Lesson summary\n\n- A.\n- B.\n- C.\n\n## Intro\n\nTexte.\n\n### Key takeaways\n\n- Un.\n- Deux.\n- Trois.\n'

const CHOICE = {
  id: 'why', prompt: 'Why?', options: [{ id: 'a', label: 'Because' }, { id: 'b', label: 'No reason' }],
  correctOptionId: 'a', explanation: 'It is so.', section: 1,
  fr: { prompt: 'Pourquoi ?', options: [{ id: 'a', label: 'Parce que' }, { id: 'b', label: '' }], explanation: null, acceptedAnswers: [] }
}
const TRUE_FALSE = { id: 'tf', type: 'TRUE_FALSE', prompt: 'Python is a language.', correctOptionId: 'true', explanation: 'Yes.', section: 1 }
const SHORT = { id: 'word', type: 'SHORT_ANSWER', prompt: 'Which word?', acceptedAnswers: ['model', 'a model'], explanation: 'A model.', section: 1 }

function structure(missing) {
  return {
    roadmapId: 'ai-engineer', roadmapTitle: 'AI Engineer Roadmap', roadmaps: [{ id: 'ai-engineer', title: 'AI Engineer Roadmap' }],
    steps: [{
      id: 'python', order: 1, title: 'Python', description: 'Learn Python.', titleFr: 'Python', descriptionFr: 'Apprenez Python.',
      prerequisites: null, createdOnline: false, editedOnline: false, hiddenFromLearners: false,
      courses: [
        { id: 'python-basics', order: 1, title: 'Python basics', summary: 'S', published: true, hasExam: true, missingTranslations: 0 },
        { id: 'draft', order: 2, title: 'Draft', summary: '', published: false, hasExam: true, missingTranslations: missing }
      ]
    }]
  }
}

function detail(overrides = {}) {
  return {
    id: 'draft', roadmapId: 'ai-engineer', stepId: 'python', order: 2, title: 'Draft', summary: 'English summary',
    titleFr: 'Brouillon', summaryFr: '', markdown: MARKDOWN, markdownFr: MARKDOWN_FR, published: false, createdOnline: true,
    editedOnline: true, hasContent: true, hasExam: true, publicationBlockers: [], blockers: [],
    missingTranslations: ['course:draft.summary', 'exam:draft/why.options.b'], ...overrides
  }
}

const bank = (questions) => ({ courseId: 'draft', fingerprint: 'fp1', valid: true, published: false, questionsPerAttempt: 5, questions, minBankSize: 15 })
const deck = { courseId: 'draft', served: true, cards: [] }

function serve(fetchMock, routes) {
  fetchMock.mockImplementation((url, options = {}) => {
    const key = `${options.method || 'GET'} ${String(url).replace(/^\/api\//, '')}`
    const handler = routes[key]
    if (!handler) return jsonResponse(404, { message: `unexpected ${key}` })
    return handler(options.body ? JSON.parse(options.body) : null)
  })
}

const bodyOf = (fetchMock, key) => {
  const call = fetchMock.mock.calls.find(([url, o = {}]) => `${o.method || 'GET'} ${String(url).replace(/^\/api\//, '')}` === key)
  return call ? JSON.parse(call[1].body) : undefined
}

describe('LocalizedTextField', () => {
  it('shows English and French side by side and flags a missing French text', async () => {
    const wrapper = mount(LocalizedTextField, { props: { label: 'Title', en: 'Hello', fr: '', testId: 'x' } })
    const pair = wrapper.get('[data-test="x-localized"]')
    expect(pair.find('[data-test="x"]').element.value).toBe('Hello')
    expect(pair.find('[data-test="x-fr"]').element.value).toBe('')
    expect(pair.find('[data-test="x"]').element.closest('[lang]').getAttribute('lang')).toBe('en')
    expect(pair.find('[data-test="x-fr"]').element.closest('[lang]').getAttribute('lang')).toBe('fr')
    expect(wrapper.get('[data-test="x-fr-missing"]').text()).toBe('French missing')
    await wrapper.get('[data-test="x-fr"]').setValue('Bonjour')
    await wrapper.get('[data-test="x"]').setValue('Hi')
    expect(wrapper.emitted('update:fr')).toEqual([['Bonjour']])
    expect(wrapper.emitted('update:en')).toEqual([['Hi']])
    await wrapper.setProps({ fr: 'Bonjour' })
    expect(wrapper.find('[data-test="x-fr-missing"]').exists()).toBe(false)
  })
})

describe('adminQuestions (pure)', () => {
  it('reads and writes each language separately, common fields once', () => {
    const questions = [CHOICE, TRUE_FALSE, SHORT]
    expect(questionText(CHOICE, 'prompt', 'fr')).toBe('Pourquoi ?')
    expect(optionLabel(CHOICE, 'a', 'en')).toBe('Because')
    let next = withText(questions, 1, 'prompt', 'fr', 'Python est un langage.')
    expect(next[1].fr).toEqual({ prompt: 'Python est un langage.', options: [], explanation: null, acceptedAnswers: [] })
    expect(next[1].prompt).toBe('Python is a language.')
    expect(questions[1].fr).toBeUndefined() // rien n'est modifié en place
    next = withOptionLabel(next, 0, 'b', 'fr', 'Sans raison')
    expect(next[0].fr.options).toEqual([{ id: 'a', label: 'Parce que' }, { id: 'b', label: 'Sans raison' }])
    expect(next[0].options[1].label).toBe('No reason')
    next = withAcceptedAnswers(next, 2, 'fr', ' modèle \n\n un modèle ')
    expect(next[2].fr.acceptedAnswers).toEqual(['modèle', 'un modèle'])
    expect(acceptedAnswersText(next[2], 'en')).toBe('model\na model')
    next = withCommonField(next, 0, 'correctOptionId', 'b')
    expect(next[0].correctOptionId).toBe('b')
    expect(next[0].fr.correctOptionId).toBeUndefined()
    expect(withCommonField(next, 0, 'section', '2')[0].section).toBe(2)
    expect(() => withCommonField(next, 0, 'prompt', 'x')).toThrow()
    // une variante entièrement vidée disparaît
    expect(withText([TRUE_FALSE], 0, 'prompt', 'fr', '')[0].fr).toBeUndefined()
  })

  it('counts the missing French texts and parses the JSON draft', () => {
    expect(missingFrenchCount([CHOICE, TRUE_FALSE, SHORT])).toBe(2 + 2 + 3)
    expect(parsedQuestions('[{"id":"a"}]')).toEqual([{ id: 'a' }])
    expect(parsedQuestions('{ not json')).toBeNull()
    expect(parsedQuestions('{}')).toBeNull()
  })
})

describe('bilingual content administration', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  async function openDraft(routes = {}, missing = 2) {
    loginAs(ADMIN)
    serve(fetchMock, {
      'GET admin/courses?roadmapId=ai-engineer': () => jsonResponse(200, structure(missing)),
      'GET admin/courses': () => jsonResponse(200, structure(missing)),
      'GET admin/courses/draft': () => jsonResponse(200, detail()),
      'GET admin/exams/courses/draft': () => jsonResponse(200, bank([CHOICE, TRUE_FALSE, SHORT])),
      'GET admin/flashcards?courseId=draft': () => jsonResponse(200, deck),
      ...routes
    })
    const mounted = await mountAt('/admin/content')
    await flushPromises()
    await mounted.wrapper.get('[data-test="content-edit-draft"]').trigger('click')
    await flushPromises()
    return mounted
  }

  it('shows, for every course, how many French texts are missing', async () => {
    const { wrapper } = await openDraft()
    expect(wrapper.get('[data-test="course-translations-python-basics"]').text()).toBe('Fully translated into French')
    expect(wrapper.get('[data-test="course-translations-python-basics"]').attributes('data-count')).toBe('0')
    expect(wrapper.get('[data-test="course-translations-draft"]').text()).toBe('2 French texts missing')
    expect(wrapper.get('[data-test="course-translation-count"]').attributes('data-count')).toBe('2')
    expect(wrapper.get('[data-test="course-missing-translations"]').text()).toContain('course:draft.summary')
  })

  it('edits the English and French texts of a course side by side and saves both', async () => {
    const { wrapper } = await openDraft({
      'PUT admin/courses/draft': (body) => jsonResponse(200, detail({ ...body, missingTranslations: [] }))
    })
    expect(wrapper.get('[data-test="course-title"]').element.value).toBe('Draft')
    expect(wrapper.get('[data-test="course-title-fr"]').element.value).toBe('Brouillon')
    expect(wrapper.get('[data-test="course-markdown-fr"]').element.value).toBe(MARKDOWN_FR)
    expect(wrapper.find('[data-test="course-summary-fr-missing"]').exists()).toBe(true)
    await wrapper.get('[data-test="course-summary-fr"]').setValue('Résumé français')
    expect(wrapper.find('[data-test="course-summary-fr-missing"]').exists()).toBe(false)
    await wrapper.get('[data-test="course-editor"] form').trigger('submit')
    await flushPromises()
    expect(bodyOf(fetchMock, 'PUT admin/courses/draft')).toEqual({
      stepId: 'python', title: 'Draft', summary: 'English summary', markdown: MARKDOWN,
      titleFr: 'Brouillon', summaryFr: 'Résumé français', markdownFr: MARKDOWN_FR
    })
    expect(wrapper.get('[data-test="course-translation-count"]').text()).toBe('Fully translated into French')
    expect(wrapper.find('[data-test="course-missing-translations"]').exists()).toBe(false)
  })

  it('edits exam questions in both languages with ids, options and right answers entered once', async () => {
    const { wrapper } = await openDraft({
      'PUT admin/exams/courses/draft': (body) => jsonResponse(200, bank(body.questions))
    })
    const exam = wrapper.get('[data-test="exam-editor"]')
    expect(exam.findAll('[data-test="exam-q0-id"]')).toHaveLength(1)
    expect(exam.findAll('[data-test="exam-q0-correct"]')).toHaveLength(1)
    expect(exam.find('[data-test="exam-q0-id-fr"]').exists()).toBe(false)
    expect(exam.find('[data-test="exam-q0-correct-fr"]').exists()).toBe(false)
    expect(exam.get('[data-test="exam-q0-prompt"]').element.value).toBe('Why?')
    expect(exam.get('[data-test="exam-q0-prompt-fr"]').element.value).toBe('Pourquoi ?')
    expect(exam.get('[data-test="exam-q0-option-b-fr-missing"]').exists()).toBe(true)
    expect(exam.find('[data-test="exam-q1-option-a"]').exists()).toBe(false) // vrai/faux : pas d'options
    expect(exam.get('[data-test="exam-questions-missing"]').attributes('data-count')).toBe('7')

    await exam.get('[data-test="exam-q0-option-b-fr"]').setValue('Sans raison')
    await exam.get('[data-test="exam-q1-prompt-fr"]').setValue('Python est un langage.')
    await exam.get('[data-test="exam-q2-accepted-fr"]').setValue('modèle\nun modèle')
    expect(exam.get('[data-test="exam-questions-missing"]').attributes('data-count')).toBe('4')
    await exam.get('[data-test="exam-save"]').trigger('click')
    await flushPromises()
    const saved = bodyOf(fetchMock, 'PUT admin/exams/courses/draft')
    expect(saved.fingerprint).toBe('fp1')
    expect(saved.questions[0]).toEqual({ ...CHOICE, fr: { ...CHOICE.fr, options: [{ id: 'a', label: 'Parce que' }, { id: 'b', label: 'Sans raison' }] } })
    expect(saved.questions[1].fr.prompt).toBe('Python est un langage.')
    expect(saved.questions[1].correctOptionId).toBe('true')
    expect(saved.questions[2].fr.acceptedAnswers).toEqual(['modèle', 'un modèle'])
    expect(saved.questions[2].acceptedAnswers).toEqual(['model', 'a model'])
    expect(wrapper.get('[data-test="exam-saved"]').exists()).toBe(true)
  })

  it('keeps the JSON editor for the structure: an invalid draft hides the bilingual form', async () => {
    const { wrapper } = await openDraft()
    await wrapper.get('[data-test="exam-json"]').setValue('{ not json')
    expect(wrapper.find('[data-test="exam-questions"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="exam-json-details"]').attributes('open')).toBeDefined()
    await wrapper.get('[data-test="exam-json"]').setValue(JSON.stringify([TRUE_FALSE]))
    expect(wrapper.findAll('[data-test^="exam-question-"]')).toHaveLength(1)
  })

  it('publishes with English only, and shows the faulty id when the translation diverges', async () => {
    const { wrapper } = await openDraft({
      'POST admin/courses/draft/publish': () => jsonResponse(409, {
        code: 'CONTENT_TRANSLATION_INCONSISTENT',
        message: 'The French translation does not match the English content: exam:draft/why: 2 choices in English, 3 in French',
        params: { detail: 'exam:draft/why: 2 choices in English, 3 in French' },
        errors: {}
      })
    })
    expect(wrapper.get('[data-test="course-publish"]').attributes('disabled')).toBeUndefined()
    await wrapper.get('[data-test="course-publish"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="course-error"]').text()).toContain('exam:draft/why')
  })

  it('edits a flashcard in both languages', async () => {
    const card = { id: 'c1', flashcardId: 'draft:online-c1', source: 'ONLINE', editable: true, front: 'Front?', back: 'Back.', explanation: '', frontFr: null, backFr: null }
    const { wrapper } = await openDraft({
      'GET admin/flashcards?courseId=draft': () => jsonResponse(200, { ...deck, cards: [card] }),
      'PUT admin/flashcards/draft/c1': (body) => jsonResponse(200, { ...card, ...body })
    })
    expect(wrapper.get('[data-test="card-fr-missing-c1"]').exists()).toBe(true)
    await wrapper.get('[data-test="card-edit-c1"]').trigger('click')
    await wrapper.get('[data-test="card-front-fr"]').setValue('Recto ?')
    await wrapper.get('[data-test="card-back-fr"]').setValue('Verso.')
    await wrapper.get('[data-test="card-form"]').trigger('submit')
    await flushPromises()
    expect(bodyOf(fetchMock, 'PUT admin/flashcards/draft/c1')).toEqual({
      front: 'Front?', back: 'Back.', explanation: '', frontFr: 'Recto ?', backFr: 'Verso.', explanationFr: ''
    })
  })

  it('edits the French title and description of a step', async () => {
    const { wrapper } = await openDraft({
      'PUT admin/steps/python': (body) => jsonResponse(200, { ...structure(0).steps[0], ...body })
    })
    await wrapper.get('[data-test="content-step-edit-python"]').trigger('click')
    expect(wrapper.get('[data-test="step-description-fr"]').element.value).toBe('Apprenez Python.')
    await wrapper.get('[data-test="step-title-fr"]').setValue('Le langage Python')
    await wrapper.get('[data-test="step-form"] form').trigger('submit')
    await flushPromises()
    expect(bodyOf(fetchMock, 'PUT admin/steps/python')).toEqual({
      title: 'Python', description: 'Learn Python.', titleFr: 'Le langage Python', descriptionFr: 'Apprenez Python.', prerequisites: null
    })
  })
})
