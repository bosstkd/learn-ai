import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { loginAs, jsonResponse, mountAt, sampleCourse, sampleRoadmap, sampleRoadmaps } from './helpers'


/**
 * Serveur simulé : le cours (sections déjà lues = course.readSections) et l'enregistrement des lectures
 * (POST .../sections/{n}/read), qui renvoie les sections lues cumulées.
 */
function serveCourse(fetchMock, course = sampleCourse()) {
  const read = new Set(course.readSections ?? [])
  fetchMock.mockImplementation((url) => {
    const match = /\/sections\/(\d+)\/read$/.exec(url)
    if (match) {
      read.add(Number(match[1]))
      return jsonResponse(200, { courseId: course.id, readSections: [...read].sort(), totalSections: course.sections.length, allSectionsRead: read.size === course.sections.length })
    }
    return jsonResponse(200, course)
  })
}

async function openCourse(path = '/courses/python-basics') {
  const mounted = await mountAt(path)
  await flushPromises()
  return mounted
}

describe('CourseView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('loads the course with the session cookie', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse()))
    await openCourse()

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/courses/python-basics')
    expect(options.credentials).toBe('same-origin')
  })

  it('shows the estimated duration in the header', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse({ durationMinutes: 75 })))
    const { wrapper } = await openCourse()

    const header = wrapper.get('[data-test="course-header"]')
    expect(header.get('[data-test="course-heading"]').text()).toBe('Python Basics')
    expect(header.get('[data-test="course-duration"]').text()).toContain('Estimated duration: 1 h 15 min')
    // Durée détaillée : lecture, pratique des exemples et examen.
    expect(header.get('[data-test="course-duration-breakdown"]').text()).toBe('(6 min reading · 2 min practice · 4 min exam)')
    expect(header.get('[data-test="course-reading"]').text()).toBe('3 sections')
    expect(header.text()).toContain('Python')
  })

  it('renders the first section as Markdown with highlighted code', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse()))
    const { wrapper } = await openCourse()

    const section = wrapper.get('[data-test="course-section"]')
    expect(section.get('[data-test="section-title"]').text()).toBe('Why Python')
    expect(section.get('[data-test="section-position"]').text()).toBe('Section 1 of 3 · 2 min read')
    expect(section.get('[data-test="markdown"] strong').text()).toBe('the')
    await vi.waitFor(() => expect(section.find('pre.hljs code.language-python .hljs-built_in').exists()).toBe(true))
  })

  it('navigates between sections with next, previous and the table of contents', async () => {
    loginAs()
    serveCourse(fetchMock)
    const { wrapper, router } = await openCourse()
    const title = () => wrapper.get('[data-test="section-title"]').text()

    expect(wrapper.get('[data-test="previous-section"]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-test="next-section"]').trigger('click')
    await flushPromises()
    expect(title()).toBe('Variables')
    expect(router.currentRoute.value.query.section).toBe('2')
    // Formule KaTeX (chargé à la demande) et image de la section 2.
    await vi.waitFor(() => expect(wrapper.find('[data-test="markdown"] .katex').exists()).toBe(true))
    expect(wrapper.get('[data-test="markdown"] img').attributes('src')).toBe('/api/courses/assets/vars.svg')

    await wrapper.get('[data-test="toc-3"]').trigger('click')
    await flushPromises()
    expect(title()).toBe('Functions')
    expect(wrapper.get('[data-test="toc-3"]').attributes('aria-current')).toBe('step')
    expect(wrapper.get('[data-test="next-section"]').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-test="course-end"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="take-exam"]').text()).toContain('Take the exam')
    expect(wrapper.get('[data-test="take-exam"]').attributes('href')).toBe('/courses/python-basics/exam')

    await wrapper.get('[data-test="previous-section"]').trigger('click')
    await flushPromises()
    expect(title()).toBe('Variables')
    expect(wrapper.find('[data-test="course-end"]').exists()).toBe(false)
  })

  it('records every displayed section as read, once', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ readSections: [] }))
    const { wrapper } = await openCourse()
    const reads = () => fetchMock.mock.calls.filter(([url]) => url.endsWith('/read'))

    expect(reads().map(([url, options]) => [url, options.method])).toEqual([['/api/courses/python-basics/sections/1/read', 'POST']])
    expect(wrapper.find('[data-test="toc-read-1"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="toc-read-2"]').exists()).toBe(false)

    await wrapper.get('[data-test="next-section"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="previous-section"]').trigger('click')
    await flushPromises()
    expect(reads().map(([url]) => url)).toEqual(['/api/courses/python-basics/sections/1/read', '/api/courses/python-basics/sections/2/read'])
    expect(wrapper.find('[data-test="toc-read-2"]').exists()).toBe(true)
  })

  it('unlocks the exam link only once every section has been read', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ readSections: [3] }))
    const { wrapper } = await openCourse('/courses/python-basics?section=3')

    // Section 1 et 2 jamais affichées : l'examen reste fermé.
    expect(wrapper.find('[data-test="take-exam"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="exam-locked"]').text()).toBe('The exam unlocks once every section has been read (1/3 read so far).')

    await wrapper.get('[data-test="toc-1"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="toc-2"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="toc-3"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="take-exam"]').text()).toContain('Take the exam')
  })

  it('keeps the exam open for a validated course (spaced reviews)', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'VALIDATED', readSections: [] }))
    const { wrapper } = await openCourse('/courses/python-basics?section=3')
    expect(wrapper.get('[data-test="take-exam"]').text()).toContain('Retake the exam')
  })

  it('opens the section given in the URL and falls back to the first one when invalid', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse()))
    let { wrapper } = await openCourse('/courses/python-basics?section=3')
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Functions')
    wrapper.unmount()

    ;({ wrapper } = await openCourse('/courses/python-basics?section=99'))
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Why Python')
  })

  it('tells the learner when the course content is not written yet', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse({ sections: [], durationMinutes: 0, duration: null })))
    const { wrapper } = await openCourse()

    expect(wrapper.find('[data-test="course-empty"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="course-reading"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="course-duration"]').exists()).toBe(false) // durée = contenu : aucune
  })

  it('lists the missing prerequisites of a locked course', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(403, {
      message: 'This course is locked. Validate its prerequisite modules first.',
      errors: {},
      missingPrerequisites: [
        { stepId: 'python', stepTitle: 'Python', courseId: 'python-oop-and-modules', courseTitle: 'Modules, Packages and OOP' },
        { stepId: 'python', stepTitle: 'Python', courseId: 'python-numpy-pandas', courseTitle: 'NumPy and pandas' }
      ]
    }))
    const { wrapper } = await openCourse('/courses/math-linear-algebra')

    const error = wrapper.get('[data-test="course-error"]')
    expect(error.text()).toContain('This course is locked.')
    const items = error.findAll('[data-test="course-prerequisites"] li').map((li) => li.text())
    expect(items).toEqual(['Modules, Packages and OOP (Python)', 'NumPy and pandas (Python)'])
    expect(wrapper.find('[data-test="course-section"]').exists()).toBe(false)
  })

  it('names a required step that has no course yet', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(403, {
      message: 'This course is locked. Validate its prerequisite modules first.',
      errors: {},
      missingPrerequisites: [{ stepId: 'math', stepTitle: 'Mathematics', courseId: null, courseTitle: null, emptyStep: true }]
    }))
    const { wrapper } = await openCourse('/courses/ml-fundamentals')

    const item = wrapper.get('[data-test="missing-step:math"]')
    expect(item.text()).toBe('Mathematics has no course yet')
  })

  it('shows a not found message for an unknown course', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(404, { message: 'Course not found.', errors: {} }))
    const { wrapper } = await openCourse('/courses/nope')
    expect(wrapper.get('[data-test="course-error"]').text()).toContain('Course not found.')
    expect(wrapper.find('[data-test="retry"]').exists()).toBe(false)
  })

  it('returns to the login page, keeping the course as redirect, when the session is rejected', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { router, auth } = await openCourse('/courses/python-basics?section=2')
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses/python-basics?section=2')
    expect(auth.user).toBeNull()
  })

  it('requires authentication', async () => {
    const { router } = await openCourse()
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses/python-basics')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('is reachable from the roadmap for unlocked courses only', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap())).mockReturnValueOnce(jsonResponse(200, sampleRoadmaps()))
      .mockReturnValueOnce(jsonResponse(200, sampleCourse({ id: 'math-calculus' })))
    const { wrapper, router } = await openCourse('/roadmap')

    expect(wrapper.find('[data-test="course-ml-fundamentals"] a').exists()).toBe(false)
    await wrapper.get('[data-test="course-math-calculus"] a[data-test="course-title"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/courses/math-calculus')
    expect(fetchMock.mock.calls[2][0]).toBe('/api/courses/math-calculus')
    expect(wrapper.find('[data-test="course-heading"]').exists()).toBe(true)

    await wrapper.get('[data-test="back-to-roadmap"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('roadmap')
  })

  it('records an available course as started and reloads the roadmap', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleCourse()))
      .mockReturnValueOnce(jsonResponse(200, { courseId: 'python-basics', status: 'IN_PROGRESS', started: true }))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openCourse()

    expect(fetchMock.mock.calls.map((c) => [c[0], c[1].method])).toEqual([
      ['/api/courses/python-basics', 'GET'],
      ['/api/courses/python-basics/start', 'POST'],
      ['/api/roadmap', 'GET']
    ])
    expect(wrapper.find('[data-test="course-heading"]').exists()).toBe(true)
  })

  it('does not start again a course already in progress or validated', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleCourse({ status: 'IN_PROGRESS' })))
    await openCourse()
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('keeps showing the course when recording the start fails', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleCourse()))
      .mockReturnValueOnce(jsonResponse(500, { message: 'Boom' }))
    const { wrapper, auth } = await openCourse()

    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(wrapper.find('[data-test="course-heading"]').exists()).toBe(true)
    expect(auth.user).not.toBeNull()
  })
})

