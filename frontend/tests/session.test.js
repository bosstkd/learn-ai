import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { fakeJwt, jsonResponse, mountAt, sampleRoadmap } from './helpers'

const DAY = 24 * 3600
const user = { id: 'u1', email: 'ada@example.com' }
const saveSession = (token) => localStorage.setItem('learnai.session', JSON.stringify({ token, user }))

describe('sliding session (expires after 7 days of inactivity)', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('replaces the token when the backend sends a renewed one', async () => {
    const old = fakeJwt(DAY)
    const renewed = fakeJwt(7 * DAY)
    saveSession(old)
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap(), { 'X-Auth-Token': renewed }))

    const { auth } = await mountAt('/roadmap')
    await flushPromises()

    expect(fetchMock.mock.calls[0][1].headers.Authorization).toBe(`Bearer ${old}`)
    expect(auth.token).toBe(renewed)
    expect(auth.user).toEqual(user)
    expect(JSON.parse(localStorage.getItem('learnai.session')).token).toBe(renewed)
  })

  it('keeps the token when no renewed token is sent', async () => {
    const token = fakeJwt(7 * DAY)
    saveSession(token)
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))

    const { auth } = await mountAt('/roadmap')
    await flushPromises()

    expect(auth.token).toBe(token)
  })

  it('ignores a renewed token arriving after logout', async () => {
    saveSession(fakeJwt(DAY))
    let resolve
    fetchMock.mockReturnValue(new Promise((r) => { resolve = r }))
    const { wrapper, auth } = await mountAt('/roadmap')

    await wrapper.get('[data-test="logout"]').trigger('click')
    await flushPromises()
    resolve(await jsonResponse(200, sampleRoadmap(), { 'X-Auth-Token': fakeJwt(7 * DAY) }))
    await flushPromises()

    expect(auth.token).toBeNull()
    expect(localStorage.getItem('learnai.session')).toBeNull()
  })

  it('sends back to the login page once the session has expired', async () => {
    saveSession(fakeJwt(-60))
    const { router, auth } = await mountAt('/roadmap')

    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.token).toBeNull()
    expect(fetchMock).not.toHaveBeenCalled()
  })
})
