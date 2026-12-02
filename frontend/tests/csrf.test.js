import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { jsonResponse } from './helpers'
import * as api from '../src/services/api'

const EXPIRED = 'expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/'

describe('CSRF token (double submit cookie)', () => {
  let fetchMock

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    document.cookie = 'XSRF-TOKEN=test-csrf-token; path=/'
  })

  it('copies the XSRF-TOKEN cookie into the X-XSRF-TOKEN header of state-changing requests', async () => {
    document.cookie = 'XSRF-TOKEN=abc%2D123; path=/'
    fetchMock.mockReturnValue(jsonResponse(204, null))

    await api.logout()

    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock.mock.calls[0][0]).toBe('/api/auth/logout')
    expect(fetchMock.mock.calls[0][1].headers['X-XSRF-TOKEN']).toBe('abc-123')
  })

  it('does not send the token with reads', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, {}))
    await api.getRoadmaps()
    expect(fetchMock.mock.calls[0][1].headers['X-XSRF-TOKEN']).toBeUndefined()
  })

  it('asks the server for a token when the cookie is missing', async () => {
    document.cookie = `XSRF-TOKEN=; ${EXPIRED}`
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, { headerName: 'X-XSRF-TOKEN', token: 'fresh' }))
      .mockReturnValueOnce(jsonResponse(200, { user: { id: 'u1' }, expiresAt: 'x' }))

    await api.login('ada@example.com', 'secret123456')

    expect(fetchMock.mock.calls.map((c) => c[0])).toEqual(['/api/auth/csrf', '/api/auth/login'])
    expect(fetchMock.mock.calls[0][1].method).toBe('GET')
    expect(fetchMock.mock.calls[1][1].headers['X-XSRF-TOKEN']).toBe('fresh')
  })

  it('gets a new token and retries once when the server rejects it', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(403, { message: 'Invalid or missing CSRF token.', errors: {} }, { 'X-CSRF-Rejected': 'true' }))
      .mockReturnValueOnce(jsonResponse(200, { token: 'renewed' }))
      .mockReturnValueOnce(jsonResponse(200, { courseId: 'c1', status: 'IN_PROGRESS', started: true }))

    const result = await api.startCourse('c1')

    expect(result.started).toBe(true)
    expect(fetchMock.mock.calls.map((c) => c[0])).toEqual(['/api/courses/c1/start', '/api/auth/csrf', '/api/courses/c1/start'])
    expect(fetchMock.mock.calls[2][1].headers['X-XSRF-TOKEN']).toBe('renewed')
  })

  it('does not retry other 403 errors (e.g. locked course)', async () => {
    fetchMock.mockReturnValue(jsonResponse(403, { message: 'Locked', errors: {}, missingPrerequisites: [] }))
    await expect(api.startCourse('c1')).rejects.toMatchObject({ status: 403 })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('reports a second CSRF rejection instead of looping', async () => {
    const rejected = () => jsonResponse(403, { message: 'Invalid or missing CSRF token.' }, { 'X-CSRF-Rejected': 'true' })
    fetchMock
      .mockReturnValueOnce(rejected())
      .mockReturnValueOnce(jsonResponse(200, { token: 'renewed' }))
      .mockReturnValueOnce(rejected())
    await expect(api.logoutAll()).rejects.toMatchObject({ status: 403, message: 'Invalid or missing CSRF token.' })
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })
})
