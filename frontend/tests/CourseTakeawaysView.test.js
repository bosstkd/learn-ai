import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import KeyTakeaways from '../src/components/KeyTakeaways.vue'
import LessonSummary from '../src/components/LessonSummary.vue'
import { sectionsWithTakeaways, takeawaysMarkdown } from '../src/components/statuses'
import { jsonResponse, loginAs, mountAt, sampleCourse, sampleCourseTakeaways } from './helpers'

async function openSummary(path = '/courses/python-basics/takeaways') {
  const mounted = await mountAt(path)
  await flushPromises()
  return mounted
}

describe('takeawaysMarkdown', () => {
  it('builds one list item per point and keeps points as plain text', () => {
    expect(takeawaysMarkdown(['Use `def`.', ' Two\n lines. ', '', '3. Not a list.', '- Not nested.']))
      .toBe('- Use `def`.\n- Two lines.\n- 3\\. Not a list.\n- \\- Not nested.')
    expect(takeawaysMarkdown(null)).toBe('')
  })

  it('keeps only the sections that have takeaways, in course order', () => {
    const course = sampleCourse()
    course.sections[1] = { ...course.sections[1], keyTakeaways: [] }
    expect(sectionsWithTakeaways(course).map((s) => s.order)).toEqual([1, 3])
    expect(sectionsWithTakeaways(null)).toEqual([])
  })
})

describe('KeyTakeaways', () => {
  it('renders the points as a list with inline code, emphasis and formulas', async () => {
    const wrapper = mount(KeyTakeaways, { props: { points: ['Use `def`.', 'The **norm** is $x^2$.', 'Escaped 3. point.'], headingId: 't-2' } })
    await vi.waitFor(() => expect(wrapper.find('.katex').exists()).toBe(true))

    expect(wrapper.get('h3').attributes('id')).toBe('t-2')
    expect(wrapper.get('h3').text()).toBe('Key takeaways')
    expect(wrapper.findAll('li')).toHaveLength(3)
    expect(wrapper.get('li code').text()).toBe('def')
    expect(wrapper.get('li strong').text()).toBe('norm')
  })

  it('renders nothing without points', () => {
    expect(mount(KeyTakeaways, { props: { points: [] } }).find('[data-test="key-takeaways"]').exists()).toBe(false)
  })
})

describe('LessonSummary (story #41)', () => {
  it('renders the 3 to 5 essential points of the lesson as an English list', async () => {
    const wrapper = mount(LessonSummary, { props: { points: ['First `idea`.', 'Second idea.', 'Third idea.'], headingId: 's-1', intro: true } })
    await vi.waitFor(() => expect(wrapper.findAll('li')).toHaveLength(3))

    expect(wrapper.get('h3').text()).toBe('Lesson summary')
    expect(wrapper.get('aside').attributes('aria-labelledby')).toBe('s-1')
    expect(wrapper.get('li code').text()).toBe('idea')
    expect(wrapper.get('[data-test="lesson-summary-intro"]').text()).toContain('before the exam')
    expect(wrapper.get('[data-test="markdown"]').attributes('lang')).toBe('en')
  })

  it('renders nothing without points, and no intro unless asked', async () => {
    expect(mount(LessonSummary, { props: { points: [] } }).find('[data-test="lesson-summary"]').exists()).toBe(false)
    expect(mount(LessonSummary, { props: { points: ['A.'] } }).find('[data-test="lesson-summary-intro"]').exists()).toBe(false)
  })
})

describe('CourseTakeawaysView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('gathers the key takeaways of every section on one page', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourseTakeaways()))
    const { wrapper } = await openSummary()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/courses/python-basics/takeaways')
    expect(wrapper.get('[data-test="takeaways-heading"]').text()).toBe('Key takeaways: Python Basics')
    for (const [order, count] of [[1, 3], [2, 3], [3, 4]]) {
      const section = wrapper.get(`[data-test="takeaways-section-${order}"]`)
      expect(section.findAll('[data-test="key-takeaways"] li')).toHaveLength(count)
    }
    expect(wrapper.get('[data-test="takeaways-section-3"]').text()).toContain('Write a docstring.')
    expect(wrapper.get('[data-test="takeaways-open-2"]').text()).toBe('2. Variables')
    expect(wrapper.get('[data-test="takeaways-open-2"]').attributes('href')).toBe('/courses/python-basics?section=2')
    // Story #41 : résumé de la leçon en tête du récapitulatif.
    await vi.waitFor(() => expect(wrapper.findAll('[data-test="lesson-summary"] li')).toHaveLength(3))
    // Story #94 : route dédiée, sans le Markdown du cours.
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/courses/python-basics')).toHaveLength(0)
    // Consulter le récapitulatif n'enregistre aucune lecture.
    expect(fetchMock.mock.calls.filter(([url]) => url.includes('/api/progress/'))).toHaveLength(0)
  })

  it('opens a section of the course from the summary', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourseTakeaways()))
    const { wrapper, router } = await openSummary()

    await wrapper.get('[data-test="takeaways-open-3"]').trigger('click')
    await flushPromises()
    await vi.waitFor(() => expect(router.currentRoute.value.name).toBe('course'))
    expect(router.currentRoute.value.query.section).toBe('3')
  })

  it('offers the exam once every section is read, and says what remains otherwise', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourseTakeaways({ readSections: [1, 2, 3] })))
    let { wrapper } = await openSummary()
    expect(wrapper.get('[data-test="take-exam"]').attributes('href')).toBe('/courses/python-basics/exam')
    wrapper.unmount()

    fetchMock.mockReturnValue(jsonResponse(200, sampleCourseTakeaways()))
    ;({ wrapper } = await openSummary())
    expect(wrapper.find('[data-test="take-exam"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="exam-locked"]').text()).toContain('1/3')
  })

  it('tells the learner when the course has no takeaways yet', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourseTakeaways({ sections: [] })))
    const { wrapper } = await openSummary()

    expect(wrapper.get('[data-test="takeaways-empty"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="take-exam"]').exists()).toBe(false)
  })

  it('lists the missing prerequisites of a locked course', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(403, {
      message: 'This course is locked.', errors: {},
      missingPrerequisites: [{ stepId: 'python', stepTitle: 'Python', courseId: 'python-basics', courseTitle: 'Python Basics' }]
    }))
    const { wrapper } = await openSummary('/courses/math-linear-algebra/takeaways')

    expect(wrapper.get('[data-test="takeaways-error"]').text()).toContain('This course is locked.')
    expect(wrapper.find('[data-test="missing-python-basics"]').exists()).toBe(true)
  })

  it('shows a retry button on a server error and reloads', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(500, { message: 'Boom', errors: {} }))
    const { wrapper } = await openSummary()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourseTakeaways()))
    await wrapper.get('[data-test="retry"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="takeaways-section-1"]').exists()).toBe(true)
  })

  it('requires authentication', async () => {
    const { router } = await openSummary()
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses/python-basics/takeaways')
  })
})
