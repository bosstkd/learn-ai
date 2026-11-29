import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { fakeJwt, jsonResponse, mountAt, samplePlacement, sampleQuestionnaire } from './helpers'

function loginAs(token = fakeJwt()) {
  localStorage.setItem('learnai.session', JSON.stringify({ token, user: { id: 'u1', email: 'ada@example.com' } }))
  return token
}

describe('ProfileView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('shows the placement result and lets the learner retake the questionnaire', async () => {
    const token = loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, samplePlacement()))
    const { wrapper, router } = await mountAt('/profile')
    await flushPromises()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/placement')
    expect(fetchMock.mock.calls[0][1].headers.Authorization).toBe(`Bearer ${token}`)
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
})
