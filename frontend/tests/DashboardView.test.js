import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleDashboard, settle } from './helpers'
import { SELECTED_ROADMAP_KEY } from '../src/stores/roadmap'
import { weekdayLabel } from '../src/components/statuses'

async function openDashboard(path = '/dashboard') {
  const mounted = await mountAt(path)
  await flushPromises()
  return mounted
}

describe('DashboardView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('is the home page of a logged-in learner', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleDashboard()))
    const { router, wrapper } = await openDashboard('/')
    expect(router.currentRoute.value.name).toBe('dashboard')
    expect(wrapper.get('[data-test="nav-dashboard"]').attributes('href')).toBe('/dashboard')
  })

  it('loads the dashboard with the browser time zone', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleDashboard()))
    await openDashboard()
    expect(fetchMock).toHaveBeenCalledTimes(1)
    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/dashboard')
    expect(options.method).toBe('GET')
    expect(options.headers['X-Time-Zone']).toBe(Intl.DateTimeFormat().resolvedOptions().timeZone)
  })

  it('asks for the roadmap chosen on the roadmap page', async () => {
    localStorage.setItem(SELECTED_ROADMAP_KEY, 'data-roadmap')
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleDashboard({ roadmapId: 'data-roadmap' })))
    await openDashboard()
    expect(fetchMock.mock.calls[0][0]).toBe('/api/dashboard?roadmapId=data-roadmap')
  })

  it('shows validated courses, the average exam score, the streak and the cards to review', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleDashboard()))
    const { wrapper } = await openDashboard()

    expect(wrapper.get('[data-test="dashboard-roadmap"]').text()).toContain('AI Engineer Roadmap')
    expect(wrapper.get('[data-test="dashboard-courses-count"]').text()).toBe('2 / 5')
    expect(wrapper.get('[data-test="dashboard-courses-percent"]').text()).toBe('40% of the roadmap')
    expect(wrapper.get('[data-test="dashboard-courses"] [role="progressbar"]').attributes('aria-valuenow')).toBe('40')
    expect(wrapper.get('[data-test="dashboard-average-score"]').text()).toBe('73%')
    expect(wrapper.get('[data-test="dashboard-exam-attempts"]').text()).toBe('3 attempts, 2 passed')
    expect(wrapper.get('[data-test="dashboard-best-score"]').text()).toBe('Average of your best scores: 90%')
    expect(wrapper.get('[data-test="dashboard-streak-current"]').text()).toBe('3 days')
    expect(wrapper.get('[data-test="dashboard-streak-longest"]').text()).toBe('Longest streak: 5 days')
    expect(wrapper.get('[data-test="dashboard-streak-hint"]').text()).toBe('You have learnt today. Well done!')
    const days = wrapper.findAll('[data-test^="streak-day-"]')
    expect(days).toHaveLength(7)
    expect(days.map((d) => d.attributes('data-active'))).toEqual(['false', 'false', 'false', 'false', 'true', 'true', 'true'])
    expect(days[6].text()).toBe(weekdayLabel('2026-12-06'))
    expect(wrapper.get('[data-test="dashboard-flashcards-due"]').text()).toBe('4 cards due today')
    expect(wrapper.get('[data-test="dashboard-start-flashcards"]').attributes('href')).toBe('/reviews')
    expect(wrapper.get('[data-test="dashboard-exam-reviews"]').text()).toBe('1 exam is due for review on the roadmap.')
    expect(wrapper.get('[data-test="dashboard-open-roadmap"]').attributes('href')).toBe('/roadmap')
  })

  it('shows an empty state to a new learner', async () => {
    loginAs()
    const week = sampleDashboard().streak.week.map((d) => ({ ...d, active: false }))
    fetchMock.mockReturnValue(jsonResponse(200, sampleDashboard({
      courses: { validatedCourses: 0, totalCourses: 25, percent: 0 },
      exams: { attempts: 0, passedAttempts: 0, coursesAttempted: 0, averageScorePercent: null, averageBestScorePercent: null },
      streak: { current: 0, longest: 0, activeToday: false, totalActiveDays: 0, lastActiveDay: null, week },
      flashcardsDue: 0,
      examReviewsDue: 0
    })))
    const { wrapper } = await openDashboard()

    expect(wrapper.get('[data-test="dashboard-courses-count"]').text()).toBe('0 / 25')
    expect(wrapper.find('[data-test="dashboard-average-score"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="dashboard-no-exam"]').text()).toBe('No exam taken yet.')
    expect(wrapper.get('[data-test="dashboard-streak-current"]').text()).toBe('0 days')
    expect(wrapper.get('[data-test="dashboard-streak-hint"]').text()).toContain('start a streak')
    expect(wrapper.get('[data-test="dashboard-flashcards-due"]').text()).toBe('0 cards due today')
    expect(wrapper.find('[data-test="dashboard-start-flashcards"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="dashboard-exam-reviews"]').exists()).toBe(false)
  })

  it('reminds the learner to keep a streak that ended yesterday going', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleDashboard({
      streak: { ...sampleDashboard().streak, current: 1, activeToday: false }
    })))
    const { wrapper } = await openDashboard()
    expect(wrapper.get('[data-test="dashboard-streak-current"]').text()).toBe('1 day')
    expect(wrapper.get('[data-test="dashboard-streak-hint"]').text()).toBe('Learn something today to keep your streak going.')
  })

  // Story #113 : jours reconstitués depuis des traces partielles : la série peut être sous-estimée, c'est dit.
  it('says when the activity history was rebuilt from incomplete records', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleDashboard()))
    const plain = await openDashboard()
    expect(plain.wrapper.find('[data-test="dashboard-streak-rebuilt"]').exists()).toBe(false)
    plain.wrapper.unmount()

    fetchMock.mockReturnValue(jsonResponse(200, sampleDashboard({
      streak: { ...sampleDashboard().streak, rebuiltUntil: '2026-12-03' }
    })))
    const { wrapper } = await openDashboard()
    expect(wrapper.get('[data-test="dashboard-streak-rebuilt"]').text())
      .toBe('Your activity up to 3 December 2026 was rebuilt from incomplete records: some earlier days may be missing.')
  })

  it('shows the error and retries', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(500, { message: 'Server down.', errors: {} }))
      .mockReturnValue(jsonResponse(200, sampleDashboard()))
    const { wrapper } = await openDashboard()
    expect(wrapper.get('[data-test="dashboard-error"]').text()).toContain('Server down.')

    await wrapper.get('[data-test="dashboard-retry"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="dashboard-error"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="dashboard-courses-count"]').text()).toBe('2 / 5')
  })

  it('falls back to the default roadmap when the chosen one has disappeared', async () => {
    localStorage.setItem(SELECTED_ROADMAP_KEY, 'gone')
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(404, { message: 'Roadmap not found.', errors: {} }))
      .mockReturnValue(jsonResponse(200, sampleDashboard()))
    const { wrapper } = await openDashboard()
    expect(fetchMock.mock.calls[1][0]).toBe('/api/dashboard')
    expect(localStorage.getItem(SELECTED_ROADMAP_KEY)).toBeNull()
    expect(wrapper.get('[data-test="dashboard-courses-count"]').text()).toBe('2 / 5')
  })

  it('sends an expired session back to the login page', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { router, wrapper } = await openDashboard()
    await settle() // page de connexion chargée à la demande (story #120)
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBeUndefined()
    expect(wrapper.find('[data-test="dashboard-error"]').exists()).toBe(false)
  })
})
