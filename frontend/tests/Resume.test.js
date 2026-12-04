import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import RoadmapStep from '../src/components/RoadmapStep.vue'
import { canContinueCourse, resumeRoute, sectionsRead } from '../src/components/statuses'
import { loginAs, jsonResponse, mountAt, sampleCourse, sampleRoadmap, sampleRoadmaps } from './helpers'

// Story #25 : reprendre un cours à la dernière section ouverte.

/** Roadmap où « Course math-linear-algebra » (en cours) a été lu jusqu'à la section 2 sur 3. */
function roadmapWithResume() {
  const roadmap = sampleRoadmap({
    resume: { courseId: 'math-linear-algebra', courseTitle: 'Course math-linear-algebra', stepId: 'mathematics', section: 2, sectionsRead: 2, totalSections: 3 }
  })
  Object.assign(roadmap.steps[1].courses[0], { lastSection: 2, sectionsRead: 2, totalSections: 3 })
  Object.assign(roadmap.steps[0].courses[0], { lastSection: 4, sectionsRead: 4, totalSections: 4 })
  return roadmap
}

describe('resume helpers', () => {
  it('offers to continue only a started course with an opened section', () => {
    expect(canContinueCourse({ status: 'IN_PROGRESS', lastSection: 2 })).toBe(true)
    expect(canContinueCourse({ status: 'IN_PROGRESS', lastSection: null })).toBe(false)
    expect(canContinueCourse({ status: 'IN_PROGRESS' })).toBe(false)
    expect(canContinueCourse({ status: 'VALIDATED', lastSection: 3 })).toBe(false)
    expect(canContinueCourse({ status: 'LOCKED', lastSection: 1 })).toBe(false)
  })

  it('builds the route of a course section', () => {
    expect(resumeRoute('c1', 3)).toEqual({ name: 'course', params: { courseId: 'c1' }, query: { section: '3' } })
  })

  it('counts the read sections of an opened course', () => {
    expect(sectionsRead({ lastSection: 2, sectionsRead: 2, totalSections: 5 })).toEqual({ read: 2, total: 5 })
    expect(sectionsRead({ lastSection: 2, sectionsRead: 9, totalSections: 5 })).toEqual({ read: 5, total: 5 })
    expect(sectionsRead({ lastSection: null, sectionsRead: 0, totalSections: 0 })).toBeNull()
    expect(sectionsRead({})).toBeNull()
  })
})

describe('RoadmapStep — continue and read sections', () => {
  const mountStep = (step) => mount(RoadmapStep, { props: { step }, global: { stubs: { RouterLink: RouterLinkStub } } })

  it('shows a Continue button opening the last section of a started course', () => {
    const wrapper = mountStep(roadmapWithResume().steps[1])
    const link = wrapper.get('[data-test="continue-math-linear-algebra"]')
    expect(link.text()).toBe('Continue')
    expect(link.attributes('aria-label')).toBe('Continue Course math-linear-algebra at section 2')
    expect(link.findComponent(RouterLinkStub).props('to')).toEqual(resumeRoute('math-linear-algebra', 2))
    expect(wrapper.get('[data-test="sections-read-math-linear-algebra"]').text()).toBe('2/3 sections read')
    // jamais ouvert : ni bouton, ni indicateur
    expect(wrapper.find('[data-test="continue-math-calculus"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="sections-read-math-calculus"]').exists()).toBe(false)
  })

  it('shows the read sections of a validated course without a Continue button', () => {
    const wrapper = mountStep(roadmapWithResume().steps[0])
    expect(wrapper.get('[data-test="sections-read-python-basics"]').text()).toBe('4/4 sections read')
    expect(wrapper.find('[data-test="continue-python-basics"]').exists()).toBe(false)
  })
})

describe('RoadmapView — pick up where you left off', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('has no Continue banner before any section is opened', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap())).mockReturnValueOnce(jsonResponse(200, sampleRoadmaps()))
    const { wrapper } = await mountAt('/roadmap')
    await flushPromises()
    expect(wrapper.find('[data-test="resume"]').exists()).toBe(false)
  })

  it('opens the last opened section directly with the Continue button', async () => {
    loginAs()
    const course = sampleCourse({ id: 'math-linear-algebra', title: 'Course math-linear-algebra', status: 'IN_PROGRESS', readSections: [1, 2] })
    fetchMock.mockImplementation((url, options = {}) => {
      if (url.startsWith('/api/roadmaps')) return jsonResponse(200, sampleRoadmaps())
      if (url.startsWith('/api/roadmap')) return jsonResponse(200, roadmapWithResume())
      if (url.startsWith('/api/progress/')) {
        const { section } = JSON.parse(options.body)
        return jsonResponse(200, { courseId: course.id, status: 'IN_PROGRESS', started: false, lastSection: section, readSections: [1, 2], totalSections: 3, allSectionsRead: false })
      }
      return jsonResponse(200, course)
    })
    const { wrapper, router } = await mountAt('/roadmap')
    await flushPromises()

    const banner = wrapper.get('[data-test="resume"]')
    expect(banner.get('[data-test="resume-course"]').text()).toBe('Course math-linear-algebra')
    expect(banner.get('[data-test="resume-section"]').text()).toBe('Section 2 of 3')
    expect(banner.get('[data-test="continue"]').attributes('href')).toBe('/courses/math-linear-algebra?section=2')
    await banner.get('[data-test="continue"]').trigger('click')
    // route chargée à la demande (CourseView)
    await vi.waitFor(() => expect(router.currentRoute.value.fullPath).toBe('/courses/math-linear-algebra?section=2'))
    await vi.waitFor(() => expect(wrapper.find('[data-test="section-title"]').exists()).toBe(true))
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Variables')
    const put = fetchMock.mock.calls.find(([url]) => url.startsWith('/api/progress/'))
    expect(put[0]).toBe('/api/progress/math-linear-algebra')
    expect(put[1].method).toBe('PUT')
    expect(JSON.parse(put[1].body)).toEqual({ section: 2 })
  })

  it('shows the section alone when the number of sections is unknown', async () => {
    loginAs()
    const roadmap = roadmapWithResume()
    roadmap.resume.totalSections = 0
    fetchMock.mockReturnValueOnce(jsonResponse(200, roadmap)).mockReturnValueOnce(jsonResponse(200, sampleRoadmaps()))
    const { wrapper } = await mountAt('/roadmap')
    await flushPromises()
    expect(wrapper.get('[data-test="resume-section"]').text()).toBe('Section 2')
  })
})
