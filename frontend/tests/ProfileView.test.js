import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { loginAs, jsonResponse, mountAt, samplePlacement, samplePlacements, sampleQuestionnaire , settle } from './helpers'


function sampleReminders(overrides = {}) {
  return { enabled: false, hour: 18, timeZone: 'Europe/Paris', lastSentDay: null, ...overrides }
}

describe('ProfileView', () => {
  let fetchMock

  let remindersMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    // Story #32 : les préférences de rappel (carte du profil) ont leur propre faux serveur, routé par URL : les
    // appels de fetchMock restent ceux des positionnements et de la sécurité.
    remindersMock = vi.fn((url, options) => jsonResponse(200, options?.method === 'PUT'
      ? { ...JSON.parse(options.body), timeZone: 'Europe/Paris', lastSentDay: null }
      : sampleReminders()))
    vi.stubGlobal('fetch', (url, options) => String(url).includes('me/review-reminders')
      ? remindersMock(url, options)
      : fetchMock(url, options))
  })

  afterEach(() => vi.unstubAllGlobals())

  it('shows the placement result and lets the learner retake the questionnaire', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements()))
    const { wrapper, router } = await mountAt('/profile')
    await settle()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/placement/all')
    expect(fetchMock.mock.calls[0][1].credentials).toBe('same-origin')
    expect(wrapper.get('[data-test="profile-email"]').text()).toBe('ada@example.com')
    const card = wrapper.get('[data-test="placement-ai-engineer"]')
    expect(card.get('[data-test="placement-roadmap-title"]').text()).toBe('AI Engineer')
    expect(card.get('[data-test="placement-level"]').text()).toBe('Python programmer')
    expect(card.get('[data-test="placement-date"]').text()).toContain('2026')

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
    await card.get('[data-test="retake"]').trigger('click')
    await settle()
    expect(router.currentRoute.value.name).toBe('placement')
    expect(wrapper.find('[data-test="placement-intro"]').exists()).toBe(true)
  })

  it('invites the learner to take the questionnaire when there is no result yet', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements({ withResult: false })))
    const { wrapper } = await mountAt('/profile')
    await settle()
    const card = wrapper.get('[data-test="placement-ai-engineer"]')
    expect(card.find('[data-test="no-placement"]').exists()).toBe(true)
    expect(card.find('[data-test="placement-skipped"]').exists()).toBe(false)
    expect(card.get('[data-test="take"]').attributes('href')).toBe('/placement')
  })

  it('shows the placement of every roadmap that has a questionnaire, not only the default one', async () => {
    loginAs()
    const placements = samplePlacements()
    placements[1].result = samplePlacement({ level: { id: 'BEGINNER', title: 'Beginner', description: 'Start here.' } })
    placements.push({ roadmapId: 'mlops', roadmapTitle: 'MLOps', defaultRoadmap: false, result: null, skippedAt: '2026-11-20T10:00:00Z' })
    fetchMock.mockReturnValueOnce(jsonResponse(200, placements))
    const { wrapper, router } = await mountAt('/profile')
    await settle()

    expect(wrapper.findAll('[data-test="placement-roadmap-title"]').map(h => h.text()))
      .toEqual(['AI Engineer', 'Data Engineer', 'MLOps'])
    const data = wrapper.get('[data-test="placement-data"]')
    expect(data.get('[data-test="placement-level"]').text()).toBe('Beginner')
    expect(data.get('[data-test="retake"]').attributes('href')).toBe('/placement?roadmap=data')
    const mlops = wrapper.get('[data-test="placement-mlops"]')
    expect(mlops.find('[data-test="no-placement"]').exists()).toBe(true)
    expect(mlops.get('[data-test="placement-skipped"]').text()).toContain('2026')
    expect(mlops.get('[data-test="take"]').attributes('href')).toBe('/placement?roadmap=mlops')

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
    await mlops.get('[data-test="take"]').trigger('click')
    await settle()
    expect(router.currentRoute.value.name).toBe('placement')
    expect(router.currentRoute.value.query.roadmap).toBe('mlops')
    expect(fetchMock.mock.calls[1][0]).toBe('/api/placement/questionnaire?roadmapId=mlops')
  })

  it('says so when no roadmap has a questionnaire', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, []))
    const { wrapper } = await mountAt('/profile')
    await settle()
    expect(wrapper.find('[data-test="no-questionnaire"]').exists()).toBe(true)
  })

  it('offers to retry when the placements cannot be loaded', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(500, { message: 'Server error.', errors: {} }))
    const { wrapper } = await mountAt('/profile')
    await settle()
    expect(wrapper.get('[data-test="profile-error"]').text()).toContain('Server error.')

    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements()))
    await wrapper.get('[data-test="retry"]').trigger('click')
    await settle()
    expect(wrapper.find('[data-test="placement-ai-engineer"]').exists()).toBe(true)
  })

  it('is reachable from the top bar', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, samplePlacements({ withResult: false })))
    const { wrapper } = await mountAt('/profile')
    expect(wrapper.get('[data-test="nav-profile"]').attributes('href')).toBe('/profile')
  })

  it('signs the learner out on all devices', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements({ withResult: false })))
    const { wrapper, router } = await mountAt('/profile')
    await settle()

    fetchMock.mockReturnValueOnce(Promise.resolve(new Response(null, { status: 204 })))
    await wrapper.get('[data-test="logout-all"]').trigger('click')
    await settle()

    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/auth/logout-all')
    expect(options.method).toBe('POST')
    expect(options.credentials).toBe('same-origin')
    expect(localStorage.getItem('learnai.session')).toBeNull()
    expect(router.currentRoute.value.name).toBe('login')
  })

  it('keeps the session and explains the failure when signing out everywhere fails', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements({ withResult: false })))
    const { wrapper, router } = await mountAt('/profile')
    await settle()

    fetchMock.mockReturnValueOnce(jsonResponse(500, { message: 'Server error.', errors: {} }))
    await wrapper.get('[data-test="logout-all"]').trigger('click')
    await settle()

    expect(wrapper.get('[data-test="logout-all-error"]').text()).toContain('Server error.')
    expect(localStorage.getItem('learnai.session')).not.toBeNull()
    expect(router.currentRoute.value.name).toBe('profile')
  })

  it('leaves a refused session to the global handler: back to the login page', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { wrapper, router, auth } = await mountAt('/profile')
    await settle()

    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/profile')
    expect(auth.user).toBeNull()
    expect(wrapper.find('[data-test="profile-error"]').exists()).toBe(false)
  })
  async function fillPasswordForm(wrapper, current, next, confirm = next) {
    await wrapper.get('[data-test="current-password"]').setValue(current)
    await wrapper.get('[data-test="new-password"]').setValue(next)
    await wrapper.get('[data-test="confirm-password"]').setValue(confirm)
    await wrapper.get('[data-test="password-form"]').trigger('submit')
    await settle()
  }

  it('lets the learner change their password from the profile', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements({ withResult: false })))
    const { wrapper, router, auth } = await mountAt('/profile')
    await settle()
    const before = auth.expiresAt

    const renewed = { user: { id: 'u1', email: 'ada@example.com' }, expiresAt: new Date(Date.now() + 7 * 86400000).toISOString() }
    fetchMock.mockReturnValueOnce(jsonResponse(200, renewed))
    await fillPasswordForm(wrapper, 'old password 1', 'brand new password 2')

    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/auth/change-password')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({
      email: 'ada@example.com', currentPassword: 'old password 1', newPassword: 'brand new password 2'
    })
    expect(wrapper.get('[data-test="password-changed"]').text()).toBe('Your password has been changed.')
    expect(wrapper.get('[data-test="current-password"]').element.value).toBe('')
    expect(auth.expiresAt).toBe(renewed.expiresAt)
    expect(auth.expiresAt).not.toBe(before)
    expect(router.currentRoute.value.name).toBe('profile')
  })

  it('checks the new password before calling the server', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements({ withResult: false })))
    const { wrapper } = await mountAt('/profile')
    await settle()

    await fillPasswordForm(wrapper, '', 'short', 'other')
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(wrapper.get('[data-test="current-password-error"]').text()).toBe('Current password is required.')
    expect(wrapper.get('[data-test="new-password-error"]').text()).toContain('at least 12 characters')
    expect(wrapper.get('[data-test="confirm-password-error"]').text()).toBe('The two passwords do not match.')
  })

  it('keeps the session when the current password is wrong', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements({ withResult: false })))
    const { wrapper, router, auth } = await mountAt('/profile')
    await settle()

    fetchMock.mockReturnValueOnce(jsonResponse(401, { message: 'Invalid email or password.', errors: {} }))
    await fillPasswordForm(wrapper, 'wrong password 1', 'brand new password 2')

    expect(wrapper.get('[data-test="password-error"]').text()).toBe('Invalid email or password.')
    expect(wrapper.find('[data-test="password-changed"]').exists()).toBe(false)
    expect(auth.user).not.toBeNull()
    expect(router.currentRoute.value.name).toBe('profile')
  })

  it('shows the review reminder preferences of the account, with the local time zone (story #32)', async () => {
    loginAs()
    remindersMock.mockImplementationOnce(() => jsonResponse(200, sampleReminders({ enabled: true, hour: 7, lastSentDay: '2026-12-09' })))
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements()))
    const { wrapper } = await mountAt('/profile')
    await settle()

    const section = wrapper.get('[data-test="reminders-section"]')
    expect(section.get('[data-test="reminders-enabled"]').element.checked).toBe(true)
    expect(section.get('[data-test="reminders-hour"]').element.value).toBe('7')
    expect(section.get('[data-test="reminders-hour"]').findAll('option')).toHaveLength(24)
    expect(section.text()).toContain('Europe/Paris')
    expect(section.get('[data-test="reminders-last-sent"]').text()).toContain('2026')
    expect(remindersMock.mock.calls[0][0]).toBe('/api/me/review-reminders')
    // Story #62 : rappel QUOTIDIEN de la série, pas envoyé un jour déjà actif.
    expect(wrapper.get('[data-test="reminders-title"]').text()).toBe('Daily reminder')
    expect(wrapper.get('[data-test="reminders-title"]').attributes('id')).toBe('reminders')
    expect(section.text()).toContain('or finished a section')
    expect(section.text()).toContain('Send me a daily reminder by email')
  })

  it('turns reminders on and chooses their hour', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements()))
    const { wrapper } = await mountAt('/profile')
    await settle()

    const hour = wrapper.get('[data-test="reminders-hour"]')
    expect(hour.attributes('disabled')).toBeDefined() // désactivés : l'heure ne compte pas
    await wrapper.get('[data-test="reminders-enabled"]').setValue(true)
    await hour.setValue('20')
    await wrapper.get('[data-test="reminders-form"]').trigger('submit')
    await flushPromises()

    const [url, options] = remindersMock.mock.calls[1]
    expect(url).toBe('/api/me/review-reminders')
    expect(options.method).toBe('PUT')
    expect(JSON.parse(options.body)).toEqual({ enabled: true, hour: 20 })
    expect(wrapper.find('[data-test="reminders-saved"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="reminders-hour"]').element.value).toBe('20')
  })

  it('turns reminders off and explains a failed save', async () => {
    loginAs()
    remindersMock.mockImplementationOnce(() => jsonResponse(200, sampleReminders({ enabled: true })))
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements()))
    const { wrapper } = await mountAt('/profile')
    await settle()

    remindersMock.mockImplementationOnce(() => jsonResponse(500, { message: 'Boom' }))
    await wrapper.get('[data-test="reminders-enabled"]').setValue(false)
    await wrapper.get('[data-test="reminders-form"]').trigger('submit')
    await flushPromises()
    expect(JSON.parse(remindersMock.mock.calls[1][1].body)).toEqual({ enabled: false, hour: 18 })
    expect(wrapper.find('[data-test="reminders-saved"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="reminders-save-error"]').text()).toContain('Boom')
  })

  it('offers to retry when the reminder preferences cannot be loaded', async () => {
    loginAs()
    remindersMock.mockImplementationOnce(() => jsonResponse(500, { message: 'Down' }))
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements()))
    const { wrapper } = await mountAt('/profile')
    await settle()
    expect(wrapper.find('[data-test="reminders-form"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="reminders-error"]').text()).toContain('Down')
    await wrapper.get('[data-test="reminders-retry"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="reminders-form"]').exists()).toBe(true)
  })
})
