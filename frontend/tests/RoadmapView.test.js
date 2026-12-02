import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { loginAs, jsonResponse, mountAt, sampleRoadmap } from './helpers'
import { useRoadmapStore } from '../src/stores/roadmap'


async function openRoadmap() {
  const mounted = await mountAt('/roadmap')
  await flushPromises()
  return mounted
}

describe('RoadmapView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('loads the roadmap with the session cookie', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    await openRoadmap()

    expect(fetchMock).toHaveBeenCalledTimes(1)
    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/roadmap')
    expect(options.method).toBe('GET')
    expect(options.credentials).toBe('same-origin')
  })

  it('shows every step in order with its title, description and courses', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openRoadmap()

    const steps = wrapper.findAll('.step')
    expect(steps.map((s) => s.get('[data-test="step-title"]').text())).toEqual([
      'Step 1 · Python', 'Step 2 · Mathematics', 'Step 3 · Machine Learning'
    ])
    expect(steps[1].get('[data-test="step-description"]').text()).toBe('Learn maths.')
    expect(steps[1].findAll('[data-test="course-title"]').map((c) => c.text())).toEqual([
      'Course math-linear-algebra', 'Course math-calculus'
    ])
    expect(steps[0].get('[data-test="step-progress"]').text()).toBe('2 / 2 courses validated')
    expect(wrapper.get('[data-test="roadmap-description"]').text()).toBe('From Python to production AI.')
  })

  it('displays the status of each step and course', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openRoadmap()

    const status = (id) => wrapper.get(`[data-test="step-${id}"] [data-test="step-status"]`).text()
    expect(status('python')).toBe('Validated')
    expect(status('mathematics')).toBe('In progress')
    expect(status('machine-learning')).toBe('Locked')
    expect(wrapper.get('[data-test="step-machine-learning"]').classes()).toContain('step--locked')
    expect(wrapper.get('[data-test="course-math-calculus"] [data-test="course-status"]').text()).toBe('Available')
    expect(wrapper.get('[data-test="course-ml-fundamentals"]').attributes('data-status')).toBe('LOCKED')
  })

  it('shows the overall progress and refreshes it after a validated course', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openRoadmap()

    expect(wrapper.get('[data-test="progress-percent"]').text()).toBe('40%')
    expect(wrapper.get('[role="progressbar"]').attributes('aria-valuenow')).toBe('40')
    expect(wrapper.get('[data-test="progress-count"]').text()).toBe('2 of 5 courses validated')

    // Un cours de plus est validé : le prochain chargement de la roadmap met le pourcentage à jour.
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap({ progress: { validatedCourses: 3, totalCourses: 5, percent: 60 } })))
    await useRoadmapStore().load()
    await flushPromises()

    expect(wrapper.get('[data-test="progress-percent"]').text()).toBe('60%')
    expect(wrapper.get('.progress-bar-fill').attributes('style')).toContain('width: 60%')
  })

  it('sends the learner back to the login page when the server rejects the session', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { router, auth } = await openRoadmap()

    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.user).toBeNull()
    expect(localStorage.getItem('learnai.session')).toBeNull()
  })

  it('shows an error with a retry button when the roadmap cannot be loaded', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(Promise.reject(new TypeError('network')))
    const { wrapper } = await openRoadmap()

    expect(wrapper.get('[data-test="roadmap-error"]').text()).toContain('Unable to reach the server.')

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    await wrapper.get('[data-test="retry"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="roadmap-error"]').exists()).toBe(false)
    expect(wrapper.findAll('.step')).toHaveLength(3)
  })

  // Indicatif (jsdom, réponse simulée) : la mesure dans un vrai navigateur relié à un vrai MongoDB est faite par
  // e2e/tests/dashboard.spec.mjs (Playwright, job CI « e2e »).
  it('renders a roadmap of 100 modules in under 2 seconds', async () => {
    loginAs()
    const statuses = ['VALIDATED', 'IN_PROGRESS', 'AVAILABLE', 'LOCKED']
    // 6 étapes : 17 + 17 + 17 + 17 + 16 + 16 = 100 modules, tous statuts confondus.
    const steps = Array.from({ length: 6 }, (_, s) => {
      const count = s < 4 ? 17 : 16
      return {
        id: `step-${s + 1}`, order: s + 1, title: `Step ${s + 1}`, description: 'desc', status: s === 0 ? 'IN_PROGRESS' : 'LOCKED',
        progress: { validatedCourses: 0, totalCourses: count, percent: 0 },
        courses: Array.from({ length: count }, (_, c) => ({
          id: `c-${s + 1}-${c + 1}`, order: c + 1, title: `Course ${c + 1}`, summary: 's', durationMinutes: 30 + c,
          status: s === 0 ? statuses[c % 3] : 'LOCKED'
        })),
        missingPrerequisites: []
      }
    })
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({ steps, progress: { validatedCourses: 6, totalCourses: 100, percent: 6 } })))

    const start = performance.now()
    const { wrapper } = await openRoadmap()
    const elapsed = performance.now() - start

    expect(wrapper.findAll('.course')).toHaveLength(100)
    expect(wrapper.findAll('[data-test="course-duration"]')).toHaveLength(100)
    expect(elapsed).toBeLessThan(2000)
  })

  it('shows the estimated duration of each module and of each step', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openRoadmap()

    expect(wrapper.get('[data-test="course-math-calculus"] [data-test="course-duration"]').text()).toBe('30 min')
    expect(wrapper.get('[data-test="step-python"] [data-test="step-duration"]').text()).toBe('Estimated duration: 1 h')
    expect(wrapper.get('[data-test="step-mathematics"] [data-test="step-duration"]').text()).toBe('Estimated duration: 1 h')
  })

  it('clears the previous learner roadmap on logout', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openRoadmap()
    await wrapper.get('[data-test="logout"]').trigger('click')
    await flushPromises()
    expect(useRoadmapStore().roadmap).toBeNull()
  })
})

describe('RoadmapView — placement', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('invites a learner without placement to take the questionnaire', async () => {
    localStorage.clear()
    loginAs()
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(jsonResponse(200, sampleRoadmap({ placement: null }))))
    const { wrapper } = await openRoadmap()
    expect(wrapper.get('[data-test="placement-link"]').attributes('href')).toBe('/placement')
  })

  it('no longer invites a learner who chose to skip the questionnaire', async () => {
    localStorage.clear()
    loginAs()
    const roadmap = sampleRoadmap({ placement: null, placementSkippedAt: '2026-12-01T10:00:00Z' })
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(jsonResponse(200, roadmap)))
    const { wrapper } = await openRoadmap()
    expect(wrapper.find('[data-test="placement-invite"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="placement-summary"]').exists()).toBe(false)
    expect(wrapper.findAll('.step')).toHaveLength(3)
  })

  it('shows the starting level of a learner who took the questionnaire after skipping it', async () => {
    localStorage.clear()
    loginAs()
    const placement = { levelId: 'PROGRAMMER', levelTitle: 'Python programmer', completedAt: '2026-12-02T10:00:00Z' }
    const roadmap = sampleRoadmap({ placement, placementSkippedAt: '2026-12-01T10:00:00Z' })
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(jsonResponse(200, roadmap)))
    const { wrapper } = await openRoadmap()
    expect(wrapper.get('[data-test="placement-summary"]').text()).toContain('Python programmer')
  })

  it('shows the starting level and the courses validated by placement', async () => {
    localStorage.clear()
    loginAs()
    const roadmap = sampleRoadmap({ placement: { levelId: 'PROGRAMMER', levelTitle: 'Python programmer', completedAt: '2026-11-29T10:00:00Z' } })
    roadmap.steps[0].courses[0].validatedByPlacement = true
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(jsonResponse(200, roadmap)))
    const { wrapper } = await openRoadmap()
    expect(wrapper.get('[data-test="placement-summary"]').text()).toContain('Python programmer')
    expect(wrapper.find('[data-test="placement-invite"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="course-python-basics"] [data-test="course-status"]').text()).toBe('Validated by placement')
    expect(wrapper.get('[data-test="course-python-data"] [data-test="course-status"]').text()).toBe('Validated')
    // Toujours accessible : le titre reste un lien vers le cours.
    expect(wrapper.get('[data-test="course-python-basics"] a').attributes('href')).toBe('/courses/python-basics')
  })
})

describe('RoadmapView — locked steps', () => {
  beforeEach(() => {
    localStorage.clear()
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(jsonResponse(200, sampleRoadmap())))
  })

  afterEach(() => vi.unstubAllGlobals())

  it('shows the missing prerequisites of a locked step on click', async () => {
    loginAs()
    const { wrapper } = await openRoadmap()
    await wrapper.get('[data-test="step-machine-learning"] .step-body').trigger('click')
    const items = wrapper.findAll('[data-test="step-machine-learning"] [data-test="prerequisites"] li')
    expect(items).toHaveLength(2)
    expect(wrapper.findAll('[data-test="prerequisites"]')).toHaveLength(1)
  })
})
