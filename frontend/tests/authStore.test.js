import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useAuthStore } from '../src/stores/auth'
import { safeRedirect } from '../src/router'
import { expiresIn, jsonResponse, loginAs } from './helpers'

describe('auth store', () => {
  beforeEach(() => {
    localStorage.clear()
    setActivePinia(createPinia())
  })

  afterEach(() => vi.unstubAllGlobals())

  it('restores a saved session and ignores corrupted or expired storage', () => {
    loginAs()
    expect(useAuthStore().isAuthenticated).toBe(true)

    localStorage.setItem('learnai.session', '{not json')
    setActivePinia(createPinia())
    expect(useAuthStore().isAuthenticated).toBe(false)

    loginAs(undefined, -60)
    setActivePinia(createPinia())
    expect(useAuthStore().isAuthenticated).toBe(false)
  })

  it('never stores the JWT on the client (HttpOnly cookie only)', async () => {
    vi.stubGlobal('fetch', vi.fn(() => jsonResponse(200, { user: { id: 'u1', email: 'a@b.co' }, expiresAt: expiresIn() })))
    const auth = useAuthStore()
    await auth.login('a@b.co', 'secret123456')
    expect(auth.isAuthenticated).toBe(true)
    expect(Object.keys(JSON.parse(localStorage.getItem('learnai.session'))).sort()).toEqual(['expiresAt', 'user'])
    expect('token' in auth.$state).toBe(false)
  })

  it('drops any token field a response might contain (nothing readable by an XSS)', async () => {
    vi.stubGlobal('fetch', vi.fn(() => jsonResponse(200, {
      user: { id: 'u1', email: 'a@b.co' }, expiresAt: expiresIn(), token: 'eyJhbGciOiJIUzI1NiJ9.leaked.sig'
    })))
    const auth = useAuthStore()
    await auth.login('a@b.co', 'secret123456')
    expect(localStorage.getItem('learnai.session')).not.toContain('leaked')
    expect(JSON.stringify(auth.$state)).not.toContain('leaked')
  })

  it('extends the session only while logged in', () => {
    const auth = useAuthStore()
    auth.extendSession(expiresIn())
    expect(auth.isAuthenticated).toBe(false)

    auth.startSession({ user: { id: 'u1' }, expiresAt: expiresIn(60) })
    const later = expiresIn(7 * 24 * 3600)
    auth.extendSession(later)
    expect(auth.expiresAt).toBe(later)
    auth.extendSession('not a date')
    expect(auth.expiresAt).toBe(later)
  })

  it('logs out on the server, and locally even if the server is unreachable', async () => {
    const fetchMock = vi.fn(() => Promise.reject(new Error('offline')))
    vi.stubGlobal('fetch', fetchMock)
    loginAs()
    const auth = useAuthStore()
    await auth.logout()
    expect(fetchMock.mock.calls[0][0]).toBe('/api/auth/logout')
    expect(fetchMock.mock.calls[0][1].method).toBe('POST')
    expect(auth.isAuthenticated).toBe(false)
    expect(localStorage.getItem('learnai.session')).toBeNull()
  })

  it('signs out everywhere: a 401 (session already closed) also ends the local session', async () => {
    loginAs()
    vi.stubGlobal('fetch', vi.fn(() => jsonResponse(401, { message: 'Authentication required.', errors: {} })))
    const auth = useAuthStore()
    await auth.logoutEverywhere()
    expect(fetch.mock.calls[0][0]).toBe('/api/auth/logout-all')
    expect(auth.isAuthenticated).toBe(false)
  })

  it('accepts a session end brought forward by the 30-day limit', () => {
    loginAs()
    const auth = useAuthStore()
    const sooner = new Date(Date.now() + 60_000).toISOString()
    auth.extendSession(sooner)
    expect(auth.expiresAt).toBe(sooner)
    expect(JSON.parse(localStorage.getItem('learnai.session')).expiresAt).toBe(sooner)
  })

  it('accepts only internal redirect paths', () => {
    expect(safeRedirect('/roadmap')).toBe('/roadmap')
    expect(safeRedirect('//evil.com')).toBeNull()
    expect(safeRedirect('https://evil.com')).toBeNull()
    expect(safeRedirect(undefined)).toBeNull()
  })
})
