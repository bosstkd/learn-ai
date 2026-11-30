import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { expiresIn, jsonResponse, loginAs, mountAt, sampleRoadmap } from './helpers'

const DAY = 24 * 3600
const user = { id: 'u1', email: 'ada@example.com' }

describe('sliding session (expires after 7 days of inactivity)', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('extends the local session when the backend renews the cookie', async () => {
    loginAs(user, DAY)
    const renewed = expiresIn(7 * DAY)
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap(), { 'X-Session-Expires': renewed }))

    const { auth } = await mountAt('/roadmap')
    await flushPromises()

    expect(fetchMock.mock.calls[0][1].credentials).toBe('same-origin')
    expect(fetchMock.mock.calls[0][1].headers.Authorization).toBeUndefined()
    expect(auth.expiresAt).toBe(renewed)
    expect(auth.user).toEqual(user)
    expect(JSON.parse(localStorage.getItem('learnai.session')).expiresAt).toBe(renewed)
  })

  it('keeps the expiry when the session is not renewed', async () => {
    loginAs(user, 7 * DAY)
    const before = JSON.parse(localStorage.getItem('learnai.session')).expiresAt
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))

    const { auth } = await mountAt('/roadmap')
    await flushPromises()

    expect(auth.expiresAt).toBe(before)
  })

  it('ignores a renewal arriving after logout', async () => {
    loginAs(user, DAY)
    let resolve
    fetchMock
      .mockReturnValueOnce(new Promise((r) => { resolve = r }))
      .mockReturnValue(jsonResponse(204, null))
    const { wrapper, auth } = await mountAt('/roadmap')

    await wrapper.get('[data-test="logout"]').trigger('click')
    await flushPromises()
    resolve(await jsonResponse(200, sampleRoadmap(), { 'X-Session-Expires': expiresIn(7 * DAY) }))
    await flushPromises()

    expect(auth.user).toBeNull()
    expect(localStorage.getItem('learnai.session')).toBeNull()
  })

  it('sends back to the login page once the session has expired', async () => {
    loginAs(user, -60)
    const { router, auth } = await mountAt('/roadmap')

    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.user).toBeNull()
    expect(fetchMock).not.toHaveBeenCalled()
  })
})
