import { beforeEach, describe, expect, it } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { tokenExpiry, useAuthStore } from '../src/stores/auth'
import { safeRedirect } from '../src/router'
import { fakeJwt } from './helpers'

describe('auth store', () => {
  beforeEach(() => {
    localStorage.clear()
    setActivePinia(createPinia())
  })

  it('restores a saved session and ignores corrupted storage', () => {
    localStorage.setItem('learnai.session', JSON.stringify({ token: fakeJwt(), user: { id: 'u1' } }))
    expect(useAuthStore().isAuthenticated).toBe(true)

    localStorage.setItem('learnai.session', '{not json')
    setActivePinia(createPinia())
    expect(useAuthStore().isAuthenticated).toBe(false)
  })

  it('reads the expiry from the token', () => {
    const exp = tokenExpiry(fakeJwt(3600))
    expect(exp).toBeGreaterThan(Date.now() + 3500 * 1000)
    expect(tokenExpiry('garbage')).toBeNull()
  })

  it('accepts only internal redirect paths', () => {
    expect(safeRedirect('/roadmap')).toBe('/roadmap')
    expect(safeRedirect('//evil.com')).toBeNull()
    expect(safeRedirect('https://evil.com')).toBeNull()
    expect(safeRedirect(undefined)).toBeNull()
  })
})
