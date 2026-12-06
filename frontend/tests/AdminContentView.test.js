import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleRoadmap, sampleRoadmaps } from './helpers'

const ADMIN = { id: 'a1', email: 'admin@example.com', admin: true }
const NO_EXAM = 'A course cannot be published without an exam.'
const MARKDOWN = '## Intro\n\nText.\n\n### Key takeaways\n\n- One.\n- Two.\n- Three.\n'

function sampleStructure() {
  return {
    roadmapId: 'ai-engineer', roadmapTitle: 'AI Engineer Roadmap',
    roadmaps: [{ id: 'ai-engineer', title: 'AI Engineer Roadmap' }],
    steps: [
      {
        id: 'python', order: 1, title: 'Python', description: 'Learn Python.', prerequisites: null,
        createdOnline: false, editedOnline: false, hiddenFromLearners: false,
        courses: [{ id: 'python-basics', order: 1, title: 'Python basics', summary: 'S', published: true, createdOnline: false, editedOnline: false, hasExam: true }]
      },
      {
        id: 'vectors', order: 2, title: 'Vectors', description: '', prerequisites: [],
        createdOnline: true, editedOnline: true, hiddenFromLearners: true,
        courses: [{ id: 'vector-db', order: 1, title: 'Vector databases', summary: '', published: false, createdOnline: true, editedOnline: true, hasExam: false }]
      }
    ]
  }
}

function sampleDetail(overrides = {}) {
  return {
    id: 'vector-db', roadmapId: 'ai-engineer', stepId: 'vectors', order: 1, title: 'Vector databases', summary: '',
    published: false, createdOnline: true, editedOnline: true, markdown: MARKDOWN, hasContent: true, hasExam: false,
    publicationBlockers: [NO_EXAM], ...overrides
  }
}

const emptyBank = { courseId: 'vector-db', fingerprint: 'fp0', valid: false, published: false, questionsPerAttempt: 0, questions: [] }
const emptyDeck = { courseId: 'vector-db', served: false, cards: [] }

/** Répond selon méthode + chemin ; `routes` = {'GET admin/courses': () => réponse}. */
function serve(fetchMock, routes) {
  fetchMock.mockImplementation((url, options = {}) => {
    const path = String(url).replace(/^\/api\//, '')
    const key = `${options.method || 'GET'} ${path}`
    const handler = routes[key]
    if (!handler) return jsonResponse(404, { message: `unexpected ${key}` })
    return handler(options.body ? JSON.parse(options.body) : null)
  })
}

const calls = (fetchMock) => fetchMock.mock.calls.map(([url, options = {}]) => `${options.method || 'GET'} ${String(url).replace(/^\/api\//, '')}`)
const bodyOf = (fetchMock, key) => {
  const call = fetchMock.mock.calls.find(([url, options = {}]) => `${options.method || 'GET'} ${String(url).replace(/^\/api\//, '')}` === key)
  return call ? JSON.parse(call[1].body) : undefined
}

describe('AdminContentView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  async function mountContent(routes = {}) {
    loginAs(ADMIN)
    serve(fetchMock, {
      'GET admin/courses': () => jsonResponse(200, sampleStructure()),
      'GET admin/courses?roadmapId=ai-engineer': () => jsonResponse(200, sampleStructure()),
      'GET admin/courses/vector-db': () => jsonResponse(200, sampleDetail()),
      'GET admin/exams/courses/vector-db': () => jsonResponse(200, emptyBank),
      'GET admin/flashcards?courseId=vector-db': () => jsonResponse(200, emptyDeck),
      ...routes
    })
    const mounted = await mountAt('/admin/content')
    await flushPromises()
    return mounted
  }

  it('is reserved to administrators and lists every step and course, published or not', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmaps()))
    const learner = await mountAt('/admin/content')
    await flushPromises()
    expect(learner.router.currentRoute.value.name).toBe('roadmap')

    fetchMock.mockReset()
    const { wrapper, router } = await mountContent()
    expect(router.currentRoute.value.name).toBe('admin-content')
    expect(wrapper.get('[data-test="course-state-python-basics"]').text()).toBe('Published')
    expect(wrapper.get('[data-test="course-state-vector-db"]').text()).toBe('Not published')
    expect(wrapper.find('[data-test="course-no-exam-vector-db"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="content-step-vectors"]').find('[data-test="step-hidden"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="content-step-python"]').find('[data-test="step-hidden"]').exists()).toBe(false)
  })

  it('is linked from the administration page', async () => {
    loginAs(ADMIN)
    fetchMock.mockReturnValueOnce(jsonResponse(200, { count: 0, edits: [] }))
    fetchMock.mockReturnValueOnce(jsonResponse(200, []))
    const { wrapper } = await mountAt('/admin')
    await flushPromises()
    expect(wrapper.get('[data-test="admin-content-link"]').attributes('href')).toBe('/admin/content')
  })

  it('creates a course after previewing its Markdown, and cannot publish it without an exam', async () => {
    const { wrapper } = await mountContent({
      'POST admin/courses/preview': () => jsonResponse(200, {
        sections: [{ order: 1, title: 'Intro', markdown: 'Text.', wordCount: 4, readingMinutes: 1, keyTakeaways: ['One.', 'Two.', 'Three.'] }],
        readingMinutes: 1, practiceMinutes: 0
      }),
      'POST admin/courses': (body) => jsonResponse(201, sampleDetail({ id: body.id, title: body.title, markdown: body.markdown }))
    })
    await wrapper.get('[data-test="content-new-course-vectors"]').trigger('click')
    await wrapper.get('[data-test="course-id"]').setValue('vector-db')
    await wrapper.get('[data-test="course-title"]').setValue('Vector databases')
    await wrapper.get('[data-test="course-markdown"]').setValue(MARKDOWN)
    expect(wrapper.find('[data-test="exam-editor"]').exists()).toBe(false)

    await wrapper.get('[data-test="course-preview"]').trigger('click')
    await flushPromises()
    expect(bodyOf(fetchMock, 'POST admin/courses/preview')).toEqual({ markdown: MARKDOWN })
    const section = wrapper.get('[data-test="course-preview-section-1"]')
    expect(section.text()).toContain('Intro')
    await vi.waitFor(() => expect(section.get('[data-test="key-takeaways"]').text()).toContain('Two.'))
    expect(wrapper.get('[data-test="course-preview-duration"]').text()).toContain('1 min')

    await wrapper.get('[data-test="course-editor"] form').trigger('submit')
    await flushPromises()
    expect(bodyOf(fetchMock, 'POST admin/courses')).toEqual({
      id: 'vector-db', stepId: 'vectors', title: 'Vector databases', summary: '', markdown: MARKDOWN
    })
    expect(wrapper.get('[data-test="course-saved"]').text()).toBe('Saved.')
    expect(wrapper.find('[data-test="content-error"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="course-publish"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-test="course-blockers"]').text()).toContain(NO_EXAM)
    expect(wrapper.get('[data-test="exam-valid"]').text()).toContain('cannot be published')
    expect(wrapper.find('[data-test="cards-not-served"]').exists()).toBe(true)
  })

  it('shows the Markdown errors of the preview', async () => {
    const { wrapper } = await mountContent({
      'POST admin/courses/preview': () => jsonResponse(400, { message: 'Invalid course.', errors: { markdown: "Course has no '## ' section." } })
    })
    await wrapper.get('[data-test="content-new-course-vectors"]').trigger('click')
    await wrapper.get('[data-test="course-preview"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="course-error"]').text()).toBe("Invalid course. Course has no '## ' section.")
    expect(wrapper.find('[data-test="course-preview-panel"]').exists()).toBe(false)
  })

  it('saves the exam of a course, then publishes and unpublishes it', async () => {
    let detail = sampleDetail()
    const { wrapper } = await mountContent({
      'GET admin/courses/vector-db': () => jsonResponse(200, detail),
      'PUT admin/exams/courses/vector-db': (body) => {
        detail = sampleDetail({ hasExam: true, publicationBlockers: [] })
        return jsonResponse(200, { ...emptyBank, fingerprint: 'fp1', valid: true, questions: body.questions })
      },
      'POST admin/courses/vector-db/publish': () => jsonResponse(200, sampleDetail({ published: true, hasExam: true, publicationBlockers: [] })),
      'POST admin/courses/vector-db/unpublish': () => jsonResponse(200, sampleDetail({ published: false, hasExam: true, publicationBlockers: [] }))
    })
    await wrapper.get('[data-test="content-edit-vector-db"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="course-markdown"]').element.value).toBe(MARKDOWN)

    await wrapper.get('[data-test="exam-template"]').trigger('click')
    const template = JSON.parse(wrapper.get('[data-test="exam-json"]').element.value)
    expect(template).toHaveLength(5)
    expect(template.map((q) => q.type || 'CHOICE')).toEqual(['CHOICE', 'CHOICE', 'CHOICE', 'TRUE_FALSE', 'SHORT_ANSWER'])
    await wrapper.get('[data-test="exam-save"]').trigger('click')
    await flushPromises()
    expect(bodyOf(fetchMock, 'PUT admin/exams/courses/vector-db')).toEqual({ fingerprint: 'fp0', questions: template })
    expect(wrapper.get('[data-test="exam-saved"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="exam-valid"]').text()).toBe('Exam ready: 5 questions.')
    expect(wrapper.get('[data-test="course-publish"]').attributes('disabled')).toBeUndefined()

    await wrapper.get('[data-test="course-publish"]').trigger('click')
    await flushPromises()
    expect(calls(fetchMock)).toContain('POST admin/courses/vector-db/publish')
    expect(wrapper.get('[data-test="course-status"]').text()).toContain('Learners can see this course.')
    expect(wrapper.find('[data-test="course-delete"]').exists()).toBe(false)

    await wrapper.get('[data-test="course-unpublish"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="course-status"]').text()).toContain('Learners cannot see this course.')
  })

  it('refuses an exam that is not a JSON list without calling the server', async () => {
    const { wrapper } = await mountContent()
    await wrapper.get('[data-test="content-edit-vector-db"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="exam-json"]').setValue('{ not json')
    await wrapper.get('[data-test="exam-save"]').trigger('click')
    expect(wrapper.get('[data-test="exam-error"]').text()).toBe('The questions are not valid JSON.')
    await wrapper.get('[data-test="exam-json"]').setValue('{}')
    await wrapper.get('[data-test="exam-save"]').trigger('click')
    expect(wrapper.get('[data-test="exam-error"]').text()).toBe('The questions must be a JSON list.')
    expect(calls(fetchMock)).not.toContain('PUT admin/exams/courses/vector-db')
  })

  it('adds, edits and deletes flashcards written online', async () => {
    let deck = { courseId: 'vector-db', served: true, cards: [{ id: 'vector-db:q1', flashcardId: 'vector-db:q1', source: 'EXAM', editable: false, front: 'Exam?', back: 'Yes', explanation: null }] }
    const card = { id: 'abc', flashcardId: 'vector-db:online-abc', source: 'ONLINE', editable: true, front: 'Front?', back: 'Back.', explanation: null }
    const { wrapper } = await mountContent({
      'GET admin/flashcards?courseId=vector-db': () => jsonResponse(200, deck),
      'POST admin/flashcards': () => { deck = { ...deck, cards: [card, ...deck.cards] }; return jsonResponse(201, card) },
      'PUT admin/flashcards/vector-db/abc': () => jsonResponse(200, card),
      'DELETE admin/flashcards/vector-db/abc': () => { deck = { ...deck, cards: deck.cards.slice(1) }; return jsonResponse(204, null) }
    })
    await wrapper.get('[data-test="content-edit-vector-db"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="card-vector-db:q1"]').text()).toContain('from the exam')
    expect(wrapper.find('[data-test="card-edit-vector-db:q1"]').exists()).toBe(false)

    await wrapper.get('[data-test="card-front"]').setValue('Front?')
    await wrapper.get('[data-test="card-back"]').setValue('Back.')
    await wrapper.get('[data-test="card-form"]').trigger('submit')
    await flushPromises()
    expect(bodyOf(fetchMock, 'POST admin/flashcards')).toEqual({ courseId: 'vector-db', front: 'Front?', back: 'Back.', explanation: '' })
    expect(wrapper.get('[data-test="card-abc"]').text()).toContain('written here')

    await wrapper.get('[data-test="card-edit-abc"]').trigger('click')
    expect(wrapper.get('[data-test="card-front"]').element.value).toBe('Front?')
    await wrapper.get('[data-test="card-back"]').setValue('Better back.')
    await wrapper.get('[data-test="card-form"]').trigger('submit')
    await flushPromises()
    expect(bodyOf(fetchMock, 'PUT admin/flashcards/vector-db/abc')).toEqual({ front: 'Front?', back: 'Better back.', explanation: '' })

    await wrapper.get('[data-test="card-delete-abc"]').trigger('click')
    await flushPromises()
    expect(calls(fetchMock)).toContain('DELETE admin/flashcards/vector-db/abc')
    expect(wrapper.find('[data-test="card-abc"]').exists()).toBe(false)
  })

  it('creates a step with explicit prerequisites and shows the server errors', async () => {
    const { wrapper } = await mountContent({
      'POST admin/steps': (body) => body.id === 'bad'
        ? jsonResponse(400, { message: 'Invalid step.', errors: { id: 'This id is already used.' } })
        : jsonResponse(201, { ...body, order: 3 })
    })
    await wrapper.get('[data-test="content-new-step"]').trigger('click')
    await wrapper.get('[data-test="step-id"]').setValue('bad')
    await wrapper.get('[data-test="step-title"]').setValue('Agents')
    await wrapper.get('[data-test="step-form"] form').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="step-error"]').text()).toBe('Invalid step. This id is already used.')

    await wrapper.get('[data-test="step-id"]').setValue('agents')
    await wrapper.get('[data-test="step-prereq-previous"]').setValue(false)
    await wrapper.get('[data-test="step-prereq-python"]').setValue(true)
    await wrapper.get('[data-test="step-form"] form').trigger('submit')
    await flushPromises()
    const bodies = fetchMock.mock.calls.filter(([url, o = {}]) => o.method === 'POST' && String(url).endsWith('admin/steps')).map(([, o]) => JSON.parse(o.body))
    expect(bodies[1]).toEqual({ id: 'agents', roadmapId: 'ai-engineer', title: 'Agents', description: '', prerequisites: ['python'] })
    expect(wrapper.find('[data-test="step-form"]').exists()).toBe(false)
    expect(calls(fetchMock).filter((c) => c.startsWith('GET admin/courses?roadmapId=ai-engineer'))).toHaveLength(1)
    expect(wrapper.find('[data-test="content-error"]').exists()).toBe(false)
  })
})
