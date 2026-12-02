import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { loginAs, jsonResponse, mountAt, samplePlacement, samplePlacements, sampleQuestionnaire } from './helpers'


describe('ProfileView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('shows the placement result and lets the learner retake the questionnaire', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements()))
    const { wrapper, router } = await mountAt('/profile')
    await flushPromises()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/placement/all')
    expect(fetchMock.mock.calls[0][1].credentials).toBe('same-origin')
    expect(wrapper.get('[data-test="profile-email"]').text()).toBe('ada@example.com')
    const card = wrapper.get('[data-test="placement-ai-engineer"]')
    expect(card.get('[data-test="placement-roadmap-title"]').text()).toBe('AI Engineer')
    expect(card.get('[data-test="placement-level"]').text()).toBe('Python programmer')
    expect(card.get('[data-test="placement-date"]').text()).toContain('2026')

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
    await card.get('[data-test="retake"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('placement')
    expect(wrapper.find('[data-test="placement-intro"]').exists()).toBe(true)
  })

  it('invites the learner to take the questionnaire when there is no result yet', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements({ withResult: false })))
    const { wrapper } = await mountAt('/profile')
    await flushPromises()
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
    await flushPromises()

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
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('placement')
    expect(router.currentRoute.value.query.roadmap).toBe('mlops')
    expect(fetchMock.mock.calls[1][0]).toBe('/api/placement/questionnaire?roadmapId=mlops')
  })

  it('says so when no roadmap has a questionnaire', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, []))
    const { wrapper } = await mountAt('/profile')
    await flushPromises()
    expect(wrapper.find('[data-test="no-questionnaire"]').exists()).toBe(true)
  })

  it('offers to retry when the placements cannot be loaded', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(500, { message: 'Server error.', errors: {} }))
    const { wrapper } = await mountAt('/profile')
    await flushPromises()
    expect(wrapper.get('[data-test="profile-error"]').text()).toContain('Server error.')

    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements()))
    await wrapper.get('[data-test="retry"]').trigger('click')
    await flushPromises()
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
    await flushPromises()

    fetchMock.mockReturnValueOnce(Promise.resolve(new Response(null, { status: 204 })))
    await wrapper.get('[data-test="logout-all"]').trigger('click')
    await flushPromises()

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
    await flushPromises()

    fetchMock.mockReturnValueOnce(jsonResponse(500, { message: 'Server error.', errors: {} }))
    await wrapper.get('[data-test="logout-all"]').trigger('click')
    await flushPromises()

    expect(wrapper.get('[data-test="logout-all-error"]').text()).toContain('Server error.')
    expect(localStorage.getItem('learnai.session')).not.toBeNull()
    expect(router.currentRoute.value.name).toBe('profile')
  })

  it('leaves a refused session to the global handler: back to the login page', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { wrapper, router, auth } = await mountAt('/profile')
    await flushPromises()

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
    await flushPromises()
  }

  it('lets the learner change their password from the profile', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacements({ withResult: false })))
    const { wrapper, router, auth } = await mountAt('/profile')
    await flushPromises()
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
    await flushPromises()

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
    await flushPromises()

    fetchMock.mockReturnValueOnce(jsonResponse(401, { message: 'Invalid email or password.', errors: {} }))
    await fillPasswordForm(wrapper, 'wrong password 1', 'brand new password 2')

    expect(wrapper.get('[data-test="password-error"]').text()).toBe('Invalid email or password.')
    expect(wrapper.find('[data-test="password-changed"]').exists()).toBe(false)
    expect(auth.user).not.toBeNull()
    expect(router.currentRoute.value.name).toBe('profile')
  })
})
