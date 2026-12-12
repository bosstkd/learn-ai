import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { setLocale } from '../src/i18n'
import { jsonResponse, loginAs, mountAt, sampleRoadmap, sampleRoadmaps } from './helpers'
import { WARM_UP_TIMEOUT_MS, warmUp } from './warmUp'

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

const emptyBank = { courseId: 'vector-db', fingerprint: 'fp0', valid: false, published: false, questionsPerAttempt: 0, questions: [], minBankSize: 15 }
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
  // story #159 : écrans d'administration et aperçu Markdown chargés à froid UNE fois, hors du délai du premier test
  beforeAll(() => warmUp({ routes: ['/admin', '/admin/content'], markdown: [MARKDOWN] }), WARM_UP_TIMEOUT_MS)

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

  it('withdraws a module, then refuses to publish one without a published course (story #153)', async () => {
    const withdrawn = sampleStructure()
    withdrawn.steps[0] = { ...withdrawn.steps[0], published: false, publication: 'UNPUBLISHED', hiddenFromLearners: true }
    let current = sampleStructure()
    const { wrapper } = await mountContent({
      'GET admin/courses?roadmapId=ai-engineer': () => jsonResponse(200, current),
      'POST admin/steps/python/unpublish': () => {
        current = withdrawn
        return jsonResponse(200, withdrawn.steps[0])
      },
      'POST admin/steps/python/publish': () => jsonResponse(200, sampleStructure().steps[0]),
      'POST admin/steps/vectors/publish': () => jsonResponse(409, {
        code: 'CONTENT_STEP_NOT_PUBLISHABLE', message: 'Publish at least one course of this module first.', errors: {}
      })
    })
    const badge = () => wrapper.get('[data-test="step-publication-python"]')
    expect(badge().attributes('data-state')).toBe('PUBLISHED')
    expect(badge().text()).toBe('Module published')
    expect(wrapper.get('[data-test="step-publication-vectors"]').attributes('data-state')).toBe('NO_PUBLISHED_COURSE')

    await wrapper.get('[data-test="content-step-unpublish-python"]').trigger('click')
    await flushPromises()
    expect(calls(fetchMock)).toContain('POST admin/steps/python/unpublish')
    expect(badge().attributes('data-state')).toBe('UNPUBLISHED')
    expect(badge().text()).toBe('Module withdrawn')
    expect(wrapper.get('[data-test="content-step-python"]').get('[data-test="step-hidden"]').text())
      .toBe('Hidden from learners with all its courses')
    expect(wrapper.find('[data-test="content-step-unpublish-python"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="content-step-publish-python"]').exists()).toBe(true)

    const vectors = { ...sampleStructure().steps[1], published: false, publication: 'UNPUBLISHED' }
    current = { ...withdrawn, steps: [withdrawn.steps[0], vectors] }
    await wrapper.get('[data-test="content-step-publish-python"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="content-step-publish-vectors"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="content-error"]').text()).toBe('Publish at least one course of this module first.')

    setLocale('fr')
    await flushPromises()
    expect(badge().text()).toBe('Module retiré')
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
      id: 'vector-db', stepId: 'vectors', title: 'Vector databases', summary: '', markdown: MARKDOWN,
      titleFr: '', summaryFr: '', markdownFr: ''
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
    // Story #57 : banque publiable d'au moins 15 questions, les trois types représentés.
    expect(template).toHaveLength(15)
    expect(template.map((q) => q.type || 'CHOICE')).toEqual([...Array(13).fill('CHOICE'), 'TRUE_FALSE', 'SHORT_ANSWER'])
    expect(new Set(template.map((q) => q.id)).size).toBe(15)
    await wrapper.get('[data-test="exam-save"]').trigger('click')
    await flushPromises()
    expect(bodyOf(fetchMock, 'PUT admin/exams/courses/vector-db')).toEqual({ fingerprint: 'fp0', questions: template })
    expect(wrapper.get('[data-test="exam-saved"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="exam-valid"]').text()).toBe('Exam ready: 15 questions.')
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

  // Story #127 : motifs de blocage traduits par code, modèle d'examen à la taille donnée par le serveur.
  it('shows the publication blockers in the interface language and sizes the exam template from the server', async () => {
    const { wrapper } = await mountContent({
      'GET admin/courses/vector-db': () => jsonResponse(200, sampleDetail({
        hasExam: true,
        publicationBlockers: ['A course cannot be published until its exam bank has at least 17 questions.'],
        blockers: [{ code: 'CONTENT_EXAM_TOO_SMALL', message: 'A course cannot be published until its exam bank has at least 17 questions.', params: { min: 17 } }]
      })),
      'GET admin/exams/courses/vector-db': () => jsonResponse(200, { ...emptyBank, minBankSize: 17 })
    })
    await wrapper.get('[data-test="content-edit-vector-db"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="course-blockers"]').text()).toBe('A course cannot be published until its exam bank has at least 17 questions.')
    setLocale('fr')
    await flushPromises()
    expect(wrapper.get('[data-test="course-blockers"]').text())
      .toBe('Un cours ne peut pas être publié tant que la banque de son examen compte moins de 17 questions.')
    await wrapper.get('[data-test="exam-template"]').trigger('click')
    expect(JSON.parse(wrapper.get('[data-test="exam-json"]').element.value)).toHaveLength(17)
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
    expect(bodyOf(fetchMock, 'POST admin/flashcards')).toEqual({
      courseId: 'vector-db', front: 'Front?', back: 'Back.', explanation: '', frontFr: '', backFr: '', explanationFr: ''
    })
    expect(wrapper.get('[data-test="card-abc"]').text()).toContain('written here')

    await wrapper.get('[data-test="card-edit-abc"]').trigger('click')
    expect(wrapper.get('[data-test="card-front"]').element.value).toBe('Front?')
    await wrapper.get('[data-test="card-back"]').setValue('Better back.')
    await wrapper.get('[data-test="card-form"]').trigger('submit')
    await flushPromises()
    expect(bodyOf(fetchMock, 'PUT admin/flashcards/vector-db/abc')).toEqual({
      front: 'Front?', back: 'Better back.', explanation: '', frontFr: '', backFr: '', explanationFr: ''
    })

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
    expect(bodies[1]).toEqual({
      id: 'agents', roadmapId: 'ai-engineer', title: 'Agents', description: '', titleFr: '', descriptionFr: '', prerequisites: ['python']
    })
    expect(wrapper.find('[data-test="step-form"]').exists()).toBe(false)
    expect(calls(fetchMock).filter((c) => c.startsWith('GET admin/courses?roadmapId=ai-engineer'))).toHaveLength(1)
    expect(wrapper.find('[data-test="content-error"]').exists()).toBe(false)
  })

  // Story #114 : version plus récente du fichier livré signalée, reprise du fichier depuis l'écran, relecture en ligne.
  describe('delivered files and online review (story #114)', () => {
    const fileCourse = (overrides = {}) => sampleDetail({
      id: 'python-basics', stepId: 'python', title: 'Python basics (edited)', published: true, createdOnline: false,
      editedOnline: true, hasExam: true, publicationBlockers: [], fileUpdatePending: true, revertible: true,
      contentSha256: 'sha-py', review: { source: 'ONLINE', kind: 'NOT_REVIEWED' }, reviewRequired: false, ...overrides
    })
    const withNewerFiles = () => {
      const structure = sampleStructure()
      Object.assign(structure.steps[0], { editedOnline: true, fileUpdatePending: true, revertible: true })
      Object.assign(structure.steps[0].courses[0], { editedOnline: true, fileUpdatePending: true, revertible: true })
      return structure
    }
    const fileRoutes = (extra = {}) => ({
      'GET admin/courses': () => jsonResponse(200, withNewerFiles()),
      'GET admin/courses/python-basics': () => jsonResponse(200, fileCourse()),
      'GET admin/exams/courses/python-basics': () => jsonResponse(200, { ...emptyBank, courseId: 'python-basics' }),
      'GET admin/flashcards?courseId=python-basics': () => jsonResponse(200, { ...emptyDeck, courseId: 'python-basics' }),
      ...extra
    })

    it('flags a newer delivered file and takes the course back to its file on request', async () => {
      const { wrapper } = await mountContent(fileRoutes({
        'POST admin/courses/python-basics/revert': () => jsonResponse(200, fileCourse({
          title: 'Python basics', editedOnline: false, fileUpdatePending: false, revertible: false,
          review: { source: 'FILES', kind: 'AI_ASSISTED' }
        }))
      }))
      expect(wrapper.get('[data-test="course-file-update-python-basics"]').text()).toBe('Newer file')
      expect(wrapper.find('[data-test="step-file-update-python"]').exists()).toBe(true)
      expect(wrapper.find('[data-test="course-file-update-vector-db"]').exists()).toBe(false)

      await wrapper.get('[data-test="content-edit-python-basics"]').trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-test="course-file-update"]').text()).toContain('newer version of this course')
      await wrapper.get('[data-test="course-revert"]').trigger('click')
      expect(calls(fetchMock)).not.toContain('POST admin/courses/python-basics/revert')
      await wrapper.get('[data-test="course-revert-cancel"]').trigger('click')
      await wrapper.get('[data-test="course-revert"]').trigger('click')
      await wrapper.get('[data-test="course-revert-confirm"]').trigger('click')
      await flushPromises()
      expect(calls(fetchMock)).toContain('POST admin/courses/python-basics/revert')
      expect(wrapper.get('[data-test="course-saved"]').text()).toBe('The course now follows its delivered file again.')
      expect(wrapper.find('[data-test="course-files"]').exists()).toBe(false)
      expect(wrapper.get('[data-test="course-review-state"]').text()).toContain('AI-assisted review only')
      expect(wrapper.find('[data-test="course-review-form"]').exists()).toBe(false)
    })

    it('takes a step back to its delivered file', async () => {
      const { wrapper } = await mountContent(fileRoutes({
        'POST admin/steps/python/revert': () => jsonResponse(200, { ...sampleStructure().steps[0], fileUpdatePending: false, revertible: false })
      }))
      await wrapper.get('[data-test="content-step-edit-python"]').trigger('click')
      expect(wrapper.get('[data-test="step-file-update"]').text()).toContain('newer version of this step')
      await wrapper.get('[data-test="step-revert"]').trigger('click')
      await wrapper.get('[data-test="step-revert-confirm"]').trigger('click')
      await flushPromises()
      expect(calls(fetchMock)).toContain('POST admin/steps/python/revert')
      expect(wrapper.find('[data-test="step-form"]').exists()).toBe(false)
    })

    it('records the review of a course managed online once every point is checked, and exports it for LanguageTool', async () => {
      const reviewed = fileCourse({
        id: 'vector-db', stepId: 'vectors', createdOnline: true, fileUpdatePending: false, revertible: false,
        review: { source: 'ONLINE', kind: 'HUMAN', reviewer: 'admin@example.com', reviewedAt: '2026-12-06T10:00:00Z' }
      })
      const { wrapper } = await mountContent({
        'GET admin/courses/vector-db': () => jsonResponse(200, fileCourse({
          id: 'vector-db', stepId: 'vectors', createdOnline: true, fileUpdatePending: false, revertible: false,
          contentSha256: 'sha-v1', reviewRequired: true
        })),
        'POST admin/courses/vector-db/review': () => jsonResponse(200, reviewed),
        'GET admin/courses/vector-db/export': () => jsonResponse(200, { courseId: 'vector-db', markdown: MARKDOWN, exam: { courseId: 'vector-db', questions: [] } })
      })
      await wrapper.get('[data-test="content-edit-vector-db"]').trigger('click')
      await flushPromises()
      expect(wrapper.find('[data-test="course-files"]').exists()).toBe(false)
      expect(wrapper.get('[data-test="course-review-state"]').text()).toContain('Not reviewed')
      expect(wrapper.find('[data-test="course-review-required"]').exists()).toBe(true)
      expect(wrapper.get('[data-test="course-review-hint"]').text())
        .toContain('python3 scripts/online-content-check.py vector-db.export.json')

      const submit = wrapper.get('[data-test="course-review-submit"]')
      expect(submit.attributes('disabled')).toBeDefined()
      for (const point of ['english', 'technical-accuracy', 'fit-with-summary', 'anchoring', 'exam', 'originality']) {
        await wrapper.get(`[data-test="review-check-${point}"]`).setValue(true)
      }
      expect(submit.attributes('disabled')).toBeUndefined()
      await wrapper.get('[data-test="course-review-form"]').trigger('submit')
      await flushPromises()
      expect(bodyOf(fetchMock, 'POST admin/courses/vector-db/review')).toEqual({
        contentSha256: 'sha-v1',
        checked: ['english', 'technical-accuracy', 'fit-with-summary', 'anchoring', 'exam', 'originality']
      })
      expect(wrapper.get('[data-test="course-review-state"]').text()).toContain('Reviewed by an expert')
      expect(wrapper.get('[data-test="course-review-state"]').text()).toContain('admin@example.com')
      expect(wrapper.get('[data-test="course-saved"]').text()).toBe('Review recorded for this version.')

      const createObjectURL = vi.fn(() => 'blob:x')
      vi.stubGlobal('URL', { ...URL, createObjectURL, revokeObjectURL: vi.fn() })
      await wrapper.get('[data-test="course-export"]').trigger('click')
      await flushPromises()
      expect(calls(fetchMock)).toContain('GET admin/courses/vector-db/export')
      expect(createObjectURL).toHaveBeenCalledTimes(1)
    })
  })

  // Story #115 : le contrôle d'anglais des fichiers livrés s'applique au contenu géré en ligne.
  it('shows the English check of the course, of its preview, and refreshes it when a card changes', async () => {
    const issue = 'course: foreign function words: [les, une]'
    let detailCalls = 0
    const { wrapper } = await mountContent({
      'GET admin/courses/vector-db': () => {
        detailCalls++
        return jsonResponse(200, sampleDetail({
          publicationBlockers: ['A course cannot be published until its texts pass the English check.'],
          languageIssues: detailCalls > 1 ? [] : [issue]
        }))
      },
      'POST admin/courses/preview': () => jsonResponse(200, {
        sections: [{ order: 1, title: 'Intro', markdown: 'Text.', keyTakeaways: ['One.', 'Two.', 'Three.'] }],
        readingMinutes: 1, practiceMinutes: 0, languageIssues: [issue]
      }),
      'POST admin/flashcards': () => jsonResponse(201, { id: 'c1' })
    })
    await wrapper.get('[data-test="content-edit-vector-db"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="course-language-issues"]').text()).toContain(issue)
    expect(wrapper.get('[data-test="course-blockers"]').text()).toContain('English check')

    await wrapper.get('[data-test="course-preview"]').trigger('click')
    await flushPromises()
    expect(bodyOf(fetchMock, 'POST admin/courses/preview')).toEqual({ markdown: MARKDOWN, courseId: 'vector-db' })
    expect(wrapper.get('[data-test="course-preview-language"]').text()).toContain(issue)

    await wrapper.get('[data-test="card-front"]').setValue('What is a vector?')
    await wrapper.get('[data-test="card-back"]').setValue('A list of numbers.')
    await wrapper.get('[data-test="card-form"]').trigger('submit')
    await flushPromises()
    expect(detailCalls).toBe(2)
    expect(wrapper.find('[data-test="course-language-issues"]').exists()).toBe(false)
  })

  // Story #111 : banque de rappel éditable en ligne, chargée au clic, journal des versions.
  describe('recall questions', () => {
    const recallBank = (overrides = {}) => ({
      courseId: 'vector-db', fingerprint: 'r0', editedOnline: false, fromFiles: true, fileUpdatePending: false,
      published: false, sections: [{ order: 1, title: 'Intro' }],
      questions: [{ id: 's1-q', section: 1, type: 'TRUE_FALSE', prompt: 'Vectors have a length.', correctOptionId: 'true', explanation: 'They do.' }],
      languageIssues: [], ...overrides
    })

    async function openEditor(routes) {
      const mounted = await mountContent(routes)
      await mounted.wrapper.get('[data-test="content-edit-vector-db"]').trigger('click')
      await flushPromises()
      return mounted
    }

    it('loads on demand, saves with the displayed fingerprint and shows the history', async () => {
      const edited = recallBank({ fingerprint: 'r1', editedOnline: true, questions: [{ ...recallBank().questions[0], prompt: 'Vectors have a norm.' }] })
      const { wrapper } = await openEditor({
        'GET admin/recall/courses/vector-db': () => jsonResponse(200, recallBank()),
        'PUT admin/recall/courses/vector-db': () => jsonResponse(200, edited),
        'GET admin/recall/courses/vector-db/revisions': () => jsonResponse(200, [
          { fingerprint: 'r1', origin: 'DATABASE', recordedAt: '2026-12-06T10:00:00Z', recordedBy: 'admin@example.com', current: true, questions: edited.questions },
          { fingerprint: 'r0', origin: 'FILE', recordedAt: '2026-12-05T10:00:00Z', recordedBy: null, current: false, questions: recallBank().questions }
        ])
      })
      expect(calls(fetchMock)).not.toContain('GET admin/recall/courses/vector-db')
      await wrapper.get('[data-test="recall-load"]').trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-test="recall-state"]').text()).toContain('Delivered file version. 1 question.')
      expect(wrapper.get('[data-test="recall-sections"]').text()).toContain('1. Intro')
      expect(wrapper.find('[data-test="recall-revert"]').exists()).toBe(false)

      const questions = [{ ...recallBank().questions[0], prompt: 'Vectors have a norm.' }]
      await wrapper.get('[data-test="recall-json"]').setValue(JSON.stringify(questions))
      await wrapper.get('[data-test="recall-save"]').trigger('click')
      await flushPromises()
      expect(bodyOf(fetchMock, 'PUT admin/recall/courses/vector-db')).toEqual({ fingerprint: 'r0', questions })
      expect(wrapper.get('[data-test="recall-saved"]').exists()).toBe(true)
      expect(wrapper.get('[data-test="recall-state"]').text()).toContain('Edited online')
      expect(wrapper.find('[data-test="recall-revert"]').exists()).toBe(true)

      await wrapper.get('[data-test="recall-history"]').trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-test="recall-revision-0"]').text()).toContain('online edit by admin@example.com')
      expect(wrapper.get('[data-test="recall-revision-1"]').text()).toContain('delivered file by the import')
      await wrapper.get('[data-test="recall-revision-1"]').get('[data-test="recall-revision-use"]').trigger('click')
      expect(JSON.parse(wrapper.get('[data-test="recall-json"]').element.value)).toEqual(recallBank().questions)
    })

    it('reports a refused bank and reverts to the delivered file', async () => {
      const { wrapper } = await openEditor({
        'GET admin/recall/courses/vector-db': () => jsonResponse(200, recallBank({ editedOnline: true, fileUpdatePending: true })),
        'PUT admin/recall/courses/vector-db': () => jsonResponse(400, { message: 'Invalid recall questions.', errors: { questions: 'question s1-q: section 9 does not exist in the course' } }),
        'POST admin/recall/courses/vector-db/revert': () => jsonResponse(200, recallBank())
      })
      await wrapper.get('[data-test="recall-load"]').trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-test="recall-file-update"]').text()).toContain('newer delivered file')
      await wrapper.get('[data-test="recall-json"]').setValue('not json')
      await wrapper.get('[data-test="recall-save"]').trigger('click')
      expect(wrapper.get('[data-test="recall-error"]').text()).toBe('The questions are not valid JSON.')
      await wrapper.get('[data-test="recall-json"]').setValue('[]')
      await wrapper.get('[data-test="recall-save"]').trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-test="recall-error"]').text()).toContain('section 9 does not exist')
      await wrapper.get('[data-test="recall-revert"]').trigger('click')
      await flushPromises()
      expect(calls(fetchMock)).toContain('POST admin/recall/courses/vector-db/revert')
      expect(wrapper.find('[data-test="recall-file-update"]').exists()).toBe(false)
      expect(wrapper.get('[data-test="recall-state"]').text()).toContain('Delivered file version.')
    })
  })
})
