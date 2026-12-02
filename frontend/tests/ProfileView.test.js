import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { loginAs, jsonResponse, mountAt, samplePlacement, sampleQuestionnaire } from './helpers'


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
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacement()))
    const { wrapper, router } = await mountAt('/profile')
    await flushPromises()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/placement')
    expect(fetchMock.mock.calls[0][1].credentials).toBe('same-origin')
    expect(wrapper.get('[data-test="profile-email"]').text()).toBe('ada@example.com')
    expect(wrapper.get('[data-test="placement-level"]').text()).toBe('Python programmer')
    expect(wrapper.get('[data-test="placement-date"]').text()).toContain('2026')

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
    await wrapper.get('[data-test="retake"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('placement')
    expect(wrapper.find('[data-test="placement-intro"]').exists()).toBe(true)
  })

  it('invites the learner to take the questionnaire when there is no result yet', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(404, { message: 'No placement result yet.', errors: {} }))
    const { wrapper } = await mountAt('/profile')
    await flushPromises()
    expect(wrapper.find('[data-test="no-placement"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="take"]').attributes('href')).toBe('/placement')
  })

  it('is reachable from the top bar', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(404, { message: 'No placement result yet.', errors: {} }))
    const { wrapper } = await mountAt('/profile')
    expect(wrapper.get('[data-test="nav-profile"]').attributes('href')).toBe('/profile')
  })

  it('signs the learner out on all devices', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(404, { message: 'No placement result yet.', errors: {} }))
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
    fetchMock.mockReturnValueOnce(jsonResponse(404, { message: 'No placement result yet.', errors: {} }))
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
})
