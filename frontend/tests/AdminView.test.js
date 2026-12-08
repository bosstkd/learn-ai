import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleRoadmap, sampleRoadmaps } from './helpers'

const ADMIN = { id: 'a1', email: 'admin@example.com', admin: true }

function sampleEdits() {
  return {
    count: 1,
    edits: [{
      courseId: 'python-basics', questionId: 'q1', kind: 'edited',
      base: { id: 'q1', prompt: 'Old?' }, edited: { id: 'q1', prompt: 'New?' },
      changedFields: ['prompt'], fingerprint: 'f1', firstSeenAt: '2026-12-01T10:00:00Z'
    }]
  }
}

function sampleConflicts(current = true) {
  return [{
    courseId: 'python-basics', questionId: 'q2', detectedAt: '2026-12-02T10:00:00Z', current,
    fields: [
      { name: 'prompt', file: 'File prompt?', database: 'Database prompt?' },
      { name: 'explanation', file: 'File explanation.', database: 'Database explanation.' }
    ]
  }]
}

function sampleDetail(explanation = 'Because.') {
  return {
    courseId: 'python-basics', questionId: 'q1',
    question: { id: 'q1', prompt: 'New?', options: [{ id: 'a', label: 'A' }, { id: 'b', label: 'B' }], correctOptionId: 'a', explanation },
    fingerprint: 'fp-' + explanation, sourceSha256: 's', editedInDatabase: true,
    revisions: [
      { fingerprint: 'fp-' + explanation, origin: 'DATABASE', recordedAt: '2026-12-03T10:00:00Z', question: { id: 'q1', explanation } },
      { fingerprint: 'old', origin: 'FILE', recordedAt: '2026-11-01T10:00:00Z', question: { id: 'q1', explanation: 'Original.' } }
    ]
  }
}

describe('AdminView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  async function mountAdmin(conflicts = sampleConflicts()) {
    loginAs(ADMIN)
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleEdits()))
    fetchMock.mockReturnValueOnce(jsonResponse(200, conflicts))
    const mounted = await mountAt('/admin')
    await flushPromises()
    return mounted
  }

  it('is reachable from the top bar by administrators only', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmaps()))
    const learner = await mountAt('/admin')
    await flushPromises()
    expect(learner.router.currentRoute.value.name).toBe('roadmap')
    expect(learner.wrapper.find('[data-test="nav-admin"]').exists()).toBe(false)

    fetchMock.mockReset()
    const { wrapper, router } = await mountAdmin()
    expect(router.currentRoute.value.name).toBe('admin')
    expect(wrapper.get('[data-test="nav-admin"]').attributes('href')).toBe('/admin')
    expect(fetchMock.mock.calls.map((c) => c[0])).toEqual(['/api/admin/exams/edits', '/api/admin/exams/conflicts'])
  })

  it('lists the database edits and downloads the export for course-review.py adopt', async () => {
    const created = []
    vi.stubGlobal('URL', { ...URL, createObjectURL: vi.fn((blob) => { created.push(blob); return 'blob:x' }), revokeObjectURL: vi.fn() })
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    const { wrapper } = await mountAdmin()
    expect(wrapper.get('[data-test="admin-edits-count"]').text()).toBe('1 question differs from its reviewed exam file.')
    expect(wrapper.get('[data-test="edit-python-basics-q1"]').text()).toContain('Changed: prompt')
    expect(wrapper.get('[data-test="admin-edits-hint"]').text()).toContain('course-review.py adopt --edits exam-edits.json')

    await wrapper.get('[data-test="admin-edits-download"]').trigger('click')
    expect(click).toHaveBeenCalled()
    expect(created).toHaveLength(1)
    expect(JSON.parse(await created[0].text())).toEqual(sampleEdits())
    click.mockRestore()
  })

  it('settles a merge conflict field by field', async () => {
    const { wrapper } = await mountAdmin()
    const conflict = wrapper.get('[data-test="conflict-python-basics-q2"]')
    expect(conflict.get('[data-test="field-prompt"]').text()).toContain('File prompt?')
    expect(conflict.get('[data-test="field-prompt"]').text()).toContain('Database prompt?')
    await conflict.get('[data-test="choice-explanation-database"]').setValue(true)

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleDetail()))
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleEdits()))
    fetchMock.mockReturnValueOnce(jsonResponse(200, []))
    await conflict.get('[data-test="conflict-resolve"]').trigger('click')
    await flushPromises()

    const [url, options] = fetchMock.mock.calls[2]
    expect(url).toBe('/api/admin/exams/conflicts/python-basics/q2')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ keepDatabase: ['explanation'] })
    expect(wrapper.get('[data-test="conflict-resolved"]').text()).toContain('python-basics:q2')
    expect(wrapper.find('[data-test="admin-conflicts-none"]').exists()).toBe(true)
  })

  it('only lets a conflict overtaken by another change be dismissed', async () => {
    const { wrapper } = await mountAdmin(sampleConflicts(false))
    const conflict = wrapper.get('[data-test="conflict-python-basics-q2"]')
    expect(conflict.find('[data-test="conflict-stale"]').exists()).toBe(true)
    expect(conflict.get('[data-test="conflict-resolve"]').attributes('disabled')).toBeDefined()

    fetchMock.mockReturnValueOnce(jsonResponse(204, null))
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleEdits()))
    fetchMock.mockReturnValueOnce(jsonResponse(200, []))
    await conflict.get('[data-test="conflict-dismiss"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[2][1].method).toBe('DELETE')
    expect(wrapper.find('[data-test="admin-conflicts-none"]').exists()).toBe(true)
  })

  it('edits a question, shows its journaled versions and reports a stale version', async () => {
    const { wrapper } = await mountAdmin([])
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleDetail()))
    await wrapper.get('[data-test="edit-open"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[2][0]).toBe('/api/admin/exams/questions/python-basics/q1')
    expect(wrapper.get('[data-test="question-state"]').text()).toContain('Edited in the database')
    expect(wrapper.findAll('[data-test^="revision-"][data-test$="0"], [data-test="revision-1"]')).toHaveLength(2)
    expect(wrapper.get('[data-test="revision-0"]').find('[data-test="revision-current"]').exists()).toBe(true)

    // une version journalisée peut être rechargée dans l'éditeur
    await wrapper.get('[data-test="revision-1"]').get('[data-test="revision-use"]').trigger('click')
    expect(JSON.parse(wrapper.get('[data-test="question-json"]').element.value).explanation).toBe('Original.')

    const textarea = wrapper.get('[data-test="question-json"]')
    await textarea.setValue('{ not json')
    await wrapper.get('[data-test="question-save"]').trigger('click')
    expect(wrapper.get('[data-test="question-error"]').text()).toBe('The question is not valid JSON.')

    const edited = { ...sampleDetail().question, explanation: 'Fixed.' }
    await textarea.setValue(JSON.stringify(edited))
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleDetail('Fixed.')))
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleEdits()))
    fetchMock.mockReturnValueOnce(jsonResponse(200, []))
    await wrapper.get('[data-test="question-save"]').trigger('click')
    await flushPromises()
    const [url, options] = fetchMock.mock.calls[3]
    expect(url).toBe('/api/admin/exams/questions/python-basics/q1')
    expect(options.method).toBe('PUT')
    expect(JSON.parse(options.body)).toEqual({ fingerprint: 'fp-Because.', question: edited })
    expect(wrapper.find('[data-test="question-saved"]').exists()).toBe(true)

    fetchMock.mockReturnValueOnce(jsonResponse(409, { message: 'This question changed meanwhile, please reload it.', errors: {} }))
    await wrapper.get('[data-test="question-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="question-error"]').text()).toBe('This question changed meanwhile, please reload it.')
  })

  it('loads any question by its course and question ids, and explains a refusal', async () => {
    const { wrapper } = await mountAdmin([])
    await wrapper.get('[data-test="question-course"]').setValue('python-basics')
    await wrapper.get('[data-test="question-id"]').setValue('q1')
    fetchMock.mockReturnValueOnce(jsonResponse(403, { message: 'Access denied.', errors: {} }))
    await wrapper.get('[data-test="question-load-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="admin-error"]').text()).toBe('This page is reserved for administrators.')
    expect(wrapper.find('[data-test="question-editor"]').exists()).toBe(false)
  })

  // --- Story #103 : gestion des administrateurs en ligne ---

  it('shows the administrators, grants the role to an account and takes it back', async () => {
    const { wrapper } = await mountAdmin([])
    const owner = { email: 'admin@example.com', owner: true, grantedBy: null, grantedAt: null }
    const granted = { email: 'expert@example.com', owner: false, grantedBy: 'admin@example.com', grantedAt: '2026-12-04T10:00:00Z' }
    fetchMock.mockReturnValueOnce(jsonResponse(200, [owner]))
    await wrapper.get('[data-test="admin-roles-load"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[2][0]).toBe('/api/admin/admins')
    expect(wrapper.get('[data-test="admin-role-admin@example.com"]').find('[data-test="admin-role-owner"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="admin-role-admin@example.com"]').find('[data-test="admin-role-remove"]').exists()).toBe(false)

    await wrapper.get('[data-test="admin-grant-email"]').setValue('expert@example.com')
    fetchMock.mockReturnValueOnce(jsonResponse(200, granted))
    fetchMock.mockReturnValueOnce(jsonResponse(200, [owner, granted]))
    await wrapper.get('[data-test="admin-grant-form"]').trigger('submit')
    await flushPromises()
    expect(fetchMock.mock.calls[3][0]).toBe('/api/admin/admins')
    expect(fetchMock.mock.calls[3][1].method).toBe('POST')
    expect(JSON.parse(fetchMock.mock.calls[3][1].body)).toEqual({ email: 'expert@example.com' })
    expect(wrapper.get('[data-test="admin-role-expert@example.com"]').text()).toContain('granted by admin@example.com')

    fetchMock.mockReturnValueOnce(jsonResponse(204, null))
    fetchMock.mockReturnValueOnce(jsonResponse(200, [owner]))
    await wrapper.get('[data-test="admin-role-expert@example.com"]').get('[data-test="admin-role-remove"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[5][0]).toBe('/api/admin/admins/expert%40example.com')
    expect(fetchMock.mock.calls[5][1].method).toBe('DELETE')
    expect(wrapper.find('[data-test="admin-role-expert@example.com"]').exists()).toBe(false)

    await wrapper.get('[data-test="admin-grant-email"]').setValue('nobody@example.com')
    fetchMock.mockReturnValueOnce(jsonResponse(404, { message: 'No account with this email.', errors: {} }))
    await wrapper.get('[data-test="admin-grant-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="admin-roles-error"]').text()).toBe('No account with this email.')
  })

  // --- Story #96 : adresse publique des liens des emails ---

  it('lets an administrator make the email links use the address of this page', async () => {
    const { wrapper } = await mountAdmin([])
    const here = `${window.location.origin}/`
    const local = { configured: 'http://localhost:8080/test/learn-ai/', configuredLocalOnly: true, stored: null, effective: 'http://localhost:8080/test/learn-ai/', effectiveLocalOnly: true }
    fetchMock.mockReturnValueOnce(jsonResponse(200, local))
    await wrapper.get('[data-test="public-address-load"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[2][0]).toBe('/api/admin/public-url')
    expect(wrapper.get('[data-test="public-address-local-only"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="public-address-current"]').text()).toContain(here)
    expect(wrapper.find('[data-test="public-address-reset"]').exists()).toBe(false)

    const stored = { ...local, stored: { url: here, setBy: 'admin@example.com', setAt: '2026-12-04T10:00:00Z' }, effective: here, effectiveLocalOnly: false }
    fetchMock.mockReturnValueOnce(jsonResponse(200, stored))
    await wrapper.get('[data-test="public-address-use-current"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[3][1].method).toBe('PUT')
    expect(JSON.parse(fetchMock.mock.calls[3][1].body)).toEqual({ url: here })
    expect(wrapper.get('[data-test="public-address-saved"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="public-address-local-only"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="public-address-stored"]').text()).toContain('admin@example.com')
    expect(wrapper.find('[data-test="public-address-use-current"]').exists()).toBe(false)

    fetchMock.mockReturnValueOnce(jsonResponse(400, { message: 'Invalid public address.', errors: { url: 'Enter an absolute http(s):// address without query string.' } }))
    await wrapper.get('[data-test="public-address-reset"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[4][1].method).toBe('DELETE')
    expect(wrapper.get('[data-test="public-address-error"]').text()).toContain('absolute http(s)://')
  })

  // --- Story #125 : durées des séances de révision mesurées ---

  it('shows the measured flashcard session times and the calibrated budget per card', async () => {
    const { wrapper } = await mountAdmin([])
    fetchMock.mockReturnValueOnce(jsonResponse(200, {
      secondsPerCard: 18, measured: true, sessions: 21, learners: 5, cards: 410, medianSecondsPerCard: 17.5,
      p90SecondsPerCard: 31, targetSessions: 20, targetSessionsWithinTarget: 15, ignoredSessions: 2,
      since: '2026-11-08T10:00:00Z', thresholds: { minSessions: 20, minLearners: 5, maxSecondsPerCard: 300 },
      suggestedMaxSecondsPerCard: 86.5
    }))
    await wrapper.get('[data-test="review-timing-load"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[2][0]).toBe('/api/admin/review-timing')
    // Story #126 : seuils configurés et plafond suggéré par les mesures.
    expect(wrapper.get('[data-test="review-timing-thresholds"]').text())
      .toContain('at least 20 proven sessions from 5 learners; sessions slower than 300 s per card are ignored.')
    expect(wrapper.get('[data-test="review-timing-suggested-max"]').text()).toContain('86.5 s per card')
    expect(wrapper.get('[data-test="review-timing-budget"]').text()).toBe('Time budget per card shown to learners: 18 s.')
    expect(wrapper.get('[data-test="review-timing-source"]').text()).toBe('Measured on real sessions.')
    expect(wrapper.get('[data-test="review-timing-sample"]').text()).toContain('21 sessions by 5 learners, 410 cards rated')
    expect(wrapper.get('[data-test="review-timing-median"]').text()).toBe('Median: 17.5 s per card. 90th percentile: 31 s per card.')
    expect(wrapper.get('[data-test="review-timing-target"]').text())
      .toBe('Sessions of at least 20 cards finished in under 10 minutes: 15 of 20 (75%).')
  })

  it('says when the budget per card is still the default hypothesis', async () => {
    const { wrapper } = await mountAdmin([])
    fetchMock.mockReturnValueOnce(jsonResponse(200, {
      secondsPerCard: 25, measured: false, sessions: 0, learners: 0, cards: 0, medianSecondsPerCard: null,
      p90SecondsPerCard: null, targetSessions: 0, targetSessionsWithinTarget: 0, ignoredSessions: 0,
      since: '2026-11-08T10:00:00Z'
    }))
    await wrapper.get('[data-test="review-timing-load"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="review-timing-source"]').text()).toBe('Default hypothesis: not enough measured sessions yet.')
    expect(wrapper.find('[data-test="review-timing-median"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="review-timing-suggested-max"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="review-timing-no-target"]').text()).toBe('No measured session of at least 20 cards yet.')

    const again = await mountAdmin([])
    fetchMock.mockReturnValueOnce(jsonResponse(500, { message: 'Server error.', errors: {} }))
    await again.wrapper.get('[data-test="review-timing-load"]').trigger('click')
    await flushPromises()
    expect(again.wrapper.find('[data-test="review-timing-error"]').exists()).toBe(true)
  })

  // --- Story #138 : seuils du calibrage confrontés aux mesures et revus en ligne ---

  it('lets an administrator review the calibration rules against the measures, then go back to the configuration', async () => {
    const configured = { minSessions: 20, minLearners: 5, maxSecondsPerCard: 300 }
    const measures = {
      secondsPerCard: 25, measured: false, sessions: 6, learners: 3, cards: 120, medianSecondsPerCard: 12,
      p90SecondsPerCard: 20, targetSessions: 6, targetSessionsWithinTarget: 6, ignoredSessions: 1,
      since: '2026-11-08T10:00:00Z', thresholds: configured, suggestedMaxSecondsPerCard: 86.5,
      configuredThresholds: configured, thresholdsReview: null
    }
    const { wrapper } = await mountAdmin([])
    fetchMock.mockReturnValueOnce(jsonResponse(200, measures))
    await wrapper.get('[data-test="review-timing-load"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="review-timing-not-reviewed"]').text()).toContain('nobody has reviewed them yet')
    expect(wrapper.find('[data-test="review-timing-reset"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="review-timing-min-sessions"]').element.value).toBe('20')
    expect(wrapper.get('[data-test="review-timing-max-seconds"]').element.value).toBe('300')

    await wrapper.get('[data-test="review-timing-min-sessions"]').setValue('6')
    await wrapper.get('[data-test="review-timing-min-learners"]').setValue('3')
    await wrapper.get('[data-test="review-timing-use-suggested"]').trigger('click')
    expect(wrapper.get('[data-test="review-timing-max-seconds"]').element.value).toBe('87')
    const revised = { minSessions: 6, minLearners: 3, maxSecondsPerCard: 87 }
    fetchMock.mockReturnValueOnce(jsonResponse(200, {
      ...measures, measured: true, secondsPerCard: 12, thresholds: revised,
      thresholdsReview: { reviewedBy: 'owner@example.com', reviewedAt: '2026-12-08T10:00:00Z', sessionsAtReview: 6, learnersAtReview: 3, suggestedMaxAtReview: 86.5 }
    }))
    await wrapper.get('[data-test="review-timing-form"]').trigger('submit')
    await flushPromises()
    const [url, options] = fetchMock.mock.calls[3]
    expect(url).toBe('/api/admin/review-timing/thresholds')
    expect(options.method).toBe('PUT')
    expect(JSON.parse(options.body)).toEqual(revised)
    expect(wrapper.get('[data-test="review-timing-saved"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="review-timing-reviewed"]').text())
      .toContain('Rules reviewed by owner@example.com')
    expect(wrapper.get('[data-test="review-timing-reviewed"]').text()).toContain('6 sessions from 3 learners')
    expect(wrapper.find('[data-test="review-timing-not-reviewed"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="review-timing-budget"]').text()).toBe('Time budget per card shown to learners: 12 s.')
    expect(wrapper.get('[data-test="review-timing-reset"]').text()).toContain('20 sessions, 5 learners, 300 s')

    // Valeur refusée : message du champ.
    fetchMock.mockReturnValueOnce(jsonResponse(400, {
      code: 'FIELD_INVALID', message: 'Invalid request.', errors: { minSessions: 'Minimum sessions must be at least 1.' }
    }))
    await wrapper.get('[data-test="review-timing-min-sessions"]').setValue('0')
    await wrapper.get('[data-test="review-timing-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="review-timing-min-sessions-error"]').text()).toContain('at least 1')
    expect(wrapper.find('[data-test="review-timing-error"]').exists()).toBe(true)

    fetchMock.mockReturnValueOnce(jsonResponse(200, measures))
    await wrapper.get('[data-test="review-timing-reset"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[5][1].method).toBe('DELETE')
    expect(wrapper.get('[data-test="review-timing-not-reviewed"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="review-timing-min-sessions"]').element.value).toBe('20')
  })

  // --- Story #103 : relecture experte en ligne ---

  function sampleReviewItems(confirmed = false) {
    return {
      pending: 2,
      confirmedOnline: confirmed ? 1 : 0,
      items: [
        { kind: 'link', courseId: 'python-basics', questionId: 'q1', sha256: 'a'.repeat(64), prompt: 'What is a list?', answer: null, explanation: null, section: 2, sectionTitle: 'Lists', confirmation: confirmed ? { reviewer: 'admin@example.com', confirmedAt: '2026-12-04T10:00:00Z' } : null },
        { kind: 'tf', courseId: 'python-basics', questionId: 't1', sha256: 'b'.repeat(64), prompt: 'Lists keep order.', answer: 'true', explanation: 'They do.', section: null, sectionTitle: null, confirmation: null }
      ]
    }
  }

  // Story #111 : les questions de rappel se confirment une par une, comme les vrai/faux et les liens.
  it('shows recall questions to confirm one by one', async () => {
    const { wrapper } = await mountAdmin([])
    const recall = { kind: 'recall', courseId: 'python-basics', questionId: 's1-why', sha256: 'c'.repeat(64), prompt: 'Why use a notebook?', answer: 'To explore data', explanation: 'Fast feedback.', section: 1, sectionTitle: 'Running Python', confirmation: null, options: ['a) To explore data', 'b) To compile code'] }
    fetchMock.mockReturnValueOnce(jsonResponse(200, { pending: 1, confirmedOnline: 0, items: [recall] }))
    await wrapper.get('[data-test="expert-review-form"]').trigger('submit')
    await flushPromises()
    const item = wrapper.get('[data-test="review-item-recall-python-basics-s1-why"]')
    expect(item.text()).toContain('Recall question (section 1. Running Python): Why use a notebook?')
    expect(item.get('[data-test="review-item-options"]').text()).toContain('b) To compile code')
    expect(item.text()).toContain('Answer marked correct: To explore data')
    expect(item.text()).toContain('distinct from the exam')

    fetchMock.mockReturnValueOnce(jsonResponse(200, { ...recall, confirmation: { reviewer: 'admin@example.com', confirmedAt: '2026-12-06T10:00:00Z' } }))
    await item.get('[data-test="review-item-confirm"]').setValue(true)
    await flushPromises()
    const [url, options] = fetchMock.mock.calls.at(-1)
    expect(url).toBe('/api/admin/reviews/items/recall/python-basics/s1-why')
    expect(JSON.parse(options.body)).toEqual({ sha256: 'c'.repeat(64), confirmed: true })
    expect(item.get('[data-test="review-item-confirmed"]').text()).toContain('Confirmed by admin@example.com')
  })

  // Story #121 : rappel créé ou modifié en ligne proposé à la relecture, export pour adopt-recall.
  it('flags recall questions edited online and downloads the online recall edits for the files', async () => {
    const { wrapper } = await mountAdmin([])
    const recall = { kind: 'recall', courseId: 'python-basics', questionId: 's1-new', sha256: 'd'.repeat(64), prompt: 'Created online.', answer: 'true', explanation: 'Online.', section: 1, sectionTitle: 'Running Python', confirmation: null, options: null, online: true }
    const shipped = { ...recall, questionId: 's1-old', online: false }
    fetchMock.mockReturnValueOnce(jsonResponse(200, { pending: 2, confirmedOnline: 0, items: [recall, shipped], onlineRecall: 1 }))
    await wrapper.get('[data-test="expert-review-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="review-item-recall-python-basics-s1-new"]').get('[data-test="review-item-online"]').text())
      .toContain('not in the delivered recall file yet')
    expect(wrapper.get('[data-test="review-item-recall-python-basics-s1-old"]').find('[data-test="review-item-online"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="expert-review-adopt-hint"]').text()).toContain('course-review.py adopt-recall --edits recall-edits.json')

    const created = []
    vi.stubGlobal('URL', { ...URL, createObjectURL: vi.fn((blob) => { created.push(blob); return 'blob:x' }), revokeObjectURL: vi.fn() })
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    const edits = { fileName: 'recall-edits.json', format: 'learnai-recall-edits/1', edits: [{ courseId: 'python-basics', fingerprint: 'f'.repeat(64), fileFingerprint: 'e'.repeat(64), updatedAt: '2026-12-08T10:00:00Z', base: [], edited: [] }] }
    fetchMock.mockReturnValueOnce(jsonResponse(200, edits))
    await wrapper.get('[data-test="expert-review-recall-edits"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls.at(-1)[0]).toBe('/api/admin/recall/edits')
    expect(click).toHaveBeenCalledTimes(1)
    expect(JSON.parse(await created[0].text())).toEqual(edits)
    expect(wrapper.get('[data-test="expert-review-recall-edits-count"]').text()).toBe('1 course has online recall edits to report into its file.')

    // rien à reporter : aucun fichier téléchargé
    fetchMock.mockReturnValueOnce(jsonResponse(200, { ...edits, edits: [] }))
    await wrapper.get('[data-test="expert-review-recall-edits"]').trigger('click')
    await flushPromises()
    expect(click).toHaveBeenCalledTimes(1)
    expect(wrapper.get('[data-test="expert-review-recall-edits-count"]').text()).toBe('0 courses have online recall edits to report into their files.')
    click.mockRestore()
  })

  it('lets the expert confirm items one by one and download the ticked sheet', async () => {
    const { wrapper } = await mountAdmin([])
    await wrapper.get('[data-test="expert-review-course"]').setValue('python-basics')
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleReviewItems()))
    await wrapper.get('[data-test="expert-review-form"]').trigger('submit')
    await flushPromises()
    expect(fetchMock.mock.calls[2][0]).toBe('/api/admin/reviews/items?courseId=python-basics')
    expect(wrapper.get('[data-test="expert-review-summary"]').text()).toContain('2 item(s) await')
    const link = wrapper.get('[data-test="review-item-link-python-basics-q1"]')
    expect(link.text()).toContain('Linked course section: 2. Lists')
    expect(wrapper.get('[data-test="review-item-tf-python-basics-t1"]').text()).toContain('Answer marked correct: True')
    expect(wrapper.get('[data-test="expert-review-download"]').attributes('disabled')).toBeDefined()

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleReviewItems(true).items[0]))
    await link.get('[data-test="review-item-confirm"]').setValue(true)
    await flushPromises()
    const [url, options] = fetchMock.mock.calls[3]
    expect(url).toBe('/api/admin/reviews/items/link/python-basics/q1')
    expect(options.method).toBe('PUT')
    expect(JSON.parse(options.body)).toEqual({ sha256: 'a'.repeat(64), confirmed: true })
    expect(link.get('[data-test="review-item-confirmed"]').text()).toContain('Confirmed by admin@example.com')

    const created = []
    vi.stubGlobal('URL', { ...URL, createObjectURL: vi.fn((blob) => { created.push(blob); return 'blob:x' }), revokeObjectURL: vi.fn() })
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    fetchMock.mockReturnValueOnce(jsonResponse(200, { fileName: 'expert-confirmations.md', content: '- [x] Link {link:python-basics:q1:' + 'a'.repeat(64) + '}\n' }))
    await wrapper.get('[data-test="expert-review-download"]').trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[4][0]).toBe('/api/admin/reviews/sheet')
    expect(click).toHaveBeenCalled()
    expect(await created[0].text()).toContain('{link:python-basics:q1:')
    expect(wrapper.get('[data-test="expert-review-hint"]').text()).toContain('course-review.py confirm --sheet expert-confirmations.md')
    click.mockRestore()
  })

  it('reloads the items when one changed meanwhile', async () => {
    const { wrapper } = await mountAdmin([])
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleReviewItems()))
    await wrapper.get('[data-test="expert-review-form"]').trigger('submit')
    await flushPromises()
    fetchMock.mockReturnValueOnce(jsonResponse(409, { message: 'This review item changed meanwhile, please reload it.', errors: {} }))
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleReviewItems()))
    await wrapper.get('[data-test="review-item-tf-python-basics-t1"]').get('[data-test="review-item-confirm"]').setValue(true)
    await flushPromises()
    expect(fetchMock.mock.calls[4][0]).toBe('/api/admin/reviews/items')
    expect(wrapper.get('[data-test="expert-review-error"]').text()).toBe('This review item changed meanwhile, please reload it.')
  })
})
