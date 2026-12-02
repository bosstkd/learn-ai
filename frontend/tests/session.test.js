import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { expiresIn, jsonResponse, loginAs, mountAt, sampleCourse, sampleRoadmap, sampleRoadmaps } from './helpers'
import * as api from '../src/services/api'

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

  it('closes the session when the server refuses the cookie on any request (e.g. new JWT_SECRET)', async () => {
    loginAs(user, DAY)
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleCourse()))
      .mockReturnValueOnce(jsonResponse(401, { message: 'Authentication required.' }))
    const { router, auth } = await mountAt('/courses/python-basics')
    await flushPromises()

    expect(fetchMock.mock.calls[1][0]).toBe('/api/courses/python-basics/start')
    expect(auth.user).toBeNull()
    expect(localStorage.getItem('learnai.session')).toBeNull()
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses/python-basics')
  })

  it('keeps the session when a login attempt is refused (401 on auth endpoints)', async () => {
    loginAs(user, DAY)
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmaps()))
      .mockReturnValueOnce(jsonResponse(401, { message: 'Invalid email or password.' }))
    const { router, auth } = await mountAt('/roadmap')
    await flushPromises()

    await expect(api.login('ada@example.com', 'wrong-password1')).rejects.toMatchObject({ status: 401 })
    await flushPromises()
    expect(auth.user).toEqual(user)
    expect(router.currentRoute.value.name).toBe('roadmap')
  })
})
