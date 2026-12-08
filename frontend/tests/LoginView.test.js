import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { authResponse, jsonResponse, loginAs, mountAt, sampleRoadmap, sampleDashboard, settle } from './helpers'

async function fill(wrapper, email, password) {
  await wrapper.get('[data-test="email"]').setValue(email)
  await wrapper.get('[data-test="password"]').setValue(password)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  await settle() // story #125 : tableau de bord (accueil) chargé à la demande
}

describe('LoginView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('requires both fields before calling the API', async () => {
    const { wrapper } = await mountAt('/login')
    await fill(wrapper, '', '')
    expect(wrapper.get('[data-test="email-error"]').text()).toBe('Email is required.')
    expect(wrapper.get('[data-test="password-error"]').text()).toBe('Password is required.')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('logs in with valid credentials, opens the session and the roadmap', async () => {
    const body = authResponse()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, body))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper, router, auth } = await mountAt('/login')

    await fill(wrapper, ' ada@example.com ', 'secret123456')

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/login')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ email: 'ada@example.com', password: 'secret123456' })
    expect(router.currentRoute.value.name).toBe('dashboard')
    expect(options.credentials).toBe('same-origin')
    expect(auth.isAuthenticated).toBe(true)
    expect(JSON.parse(localStorage.getItem('learnai.session'))).toEqual(body) // jamais de JWT côté client
    expect(wrapper.get('[data-test="current-user"]').text()).toBe('ada@example.com')
  })

  it('refuses an unconfirmed account and offers to resend the confirmation email', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(403, {
        message: 'Please confirm your email address before signing in. Check your inbox for the verification link.',
        errors: { email: 'Email address not verified.' }
      }))
      .mockReturnValueOnce(jsonResponse(202, null))
    const { wrapper, router, auth } = await mountAt('/login')

    await fill(wrapper, ' ada@example.com ', 'secret123456')

    expect(wrapper.get('[data-test="global-error"]').text()).toContain('confirm your email address')
    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.isAuthenticated).toBe(false)
    await wrapper.get('[data-test="resend-form"]').trigger('submit')
    await flushPromises()
    expect(fetchMock.mock.calls[1][0]).toBe('/api/auth/resend-verification')
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({ email: 'ada@example.com' })
    expect(wrapper.get('[data-test="resend-done"]').exists()).toBe(true)
  })

  it('shows the network limit when too many emails were requested from this address', async () => {
    const limit = 'Too many sign-up or email requests from your network. Please try again in 60 minutes.'
    fetchMock
      .mockReturnValueOnce(jsonResponse(403, { message: 'Please confirm your email address.', errors: {} }))
      .mockReturnValueOnce(jsonResponse(429, { message: limit, errors: {} }, { 'Retry-After': '3600' }))
    const { wrapper } = await mountAt('/login')
    await fill(wrapper, 'ada@example.com', 'secret123456')

    await wrapper.get('[data-test="resend-form"]').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[data-test="resend-error"]').text()).toBe(limit)
    expect(wrapper.find('[data-test="resend-done"]').exists()).toBe(false)
  })

  it('does not offer to resend the email after invalid credentials', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(401, { message: 'Invalid email or password.', errors: {} }))
    const { wrapper } = await mountAt('/login')
    await fill(wrapper, 'ada@example.com', 'wrongpass1234')
    expect(wrapper.find('[data-test="resend-form"]').exists()).toBe(false)
  })

  it('shows the dashboard less than 2 seconds after submitting', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, authResponse()))
      .mockReturnValue(jsonResponse(200, sampleDashboard()))
    const { wrapper, router } = await mountAt('/login')

    const start = performance.now()
    await fill(wrapper, 'ada@example.com', 'secret12344')
    const elapsed = performance.now() - start

    expect(router.currentRoute.value.name).toBe('dashboard')
    expect(wrapper.get('[data-test="dashboard-courses-count"]').text()).toBe('2 / 5')
    expect(fetchMock).toHaveBeenCalledTimes(2) // login puis tableau de bord, sans appel superflu
    expect(elapsed).toBeLessThan(2000)
  })

  it('shows a generic error on invalid credentials, without flagging a field', async () => {
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Invalid email or password.', errors: {} }))
    const { wrapper, router, auth } = await mountAt('/login')

    await fill(wrapper, 'ada@example.com', 'wrongpass1')

    expect(wrapper.get('[data-test="global-error"]').text()).toBe('Invalid email or password.')
    expect(wrapper.find('[data-test="email-error"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="password-error"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="password"]').element.value).toBe('')
    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.isAuthenticated).toBe(false)
    expect(localStorage.getItem('learnai.session')).toBeNull()
  })

  it('shows the lock message after too many failures, without opening a session', async () => {
    const message = 'Too many failed login attempts. Your account is locked, try again in 15 minutes.'
    fetchMock.mockReturnValue(jsonResponse(429, { message, errors: {} }, { 'Retry-After': '900' }))
    const { wrapper, router, auth } = await mountAt('/login')

    await fill(wrapper, 'ada@example.com', 'secret123456')

    expect(wrapper.get('[data-test="global-error"]').text()).toBe(message)
    expect(wrapper.find('[data-test="email-error"]').exists()).toBe(false)
    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.isAuthenticated).toBe(false)
  })

  it('returns to the originally requested page after login, ignoring external redirects', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, authResponse({ id: 'u1', email: 'a@b.co', locale: 'en' })))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    let { wrapper, router } = await mountAt('/login?redirect=//evil.example.com')
    await fill(wrapper, 'a@b.co', 'secret123456')
    expect(router.currentRoute.value.fullPath).toBe('/dashboard')
  })
})

describe('logout', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn((url) => {
      if (url.endsWith('auth/logout')) return jsonResponse(204, null)
      if (url.endsWith('/placement')) return jsonResponse(404, { message: 'No placement result yet.', errors: {} })
      return jsonResponse(200, sampleRoadmap())
    })
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('revokes the session on the server and sends the user back to the login page', async () => {
    loginAs()
    const { wrapper, router, auth } = await mountAt('/roadmap')
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('roadmap')

    await wrapper.get('[data-test="logout"]').trigger('click')
    await flushPromises()

    const logoutCall = fetchMock.mock.calls.find(([url]) => url === '/api/auth/logout')
    expect(logoutCall[1].method).toBe('POST')
    expect(logoutCall[1].credentials).toBe('same-origin')
    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.user).toBeNull()
    expect(localStorage.getItem('learnai.session')).toBeNull()
    expect(wrapper.find('[data-test="logout"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('Your AI engineer roadmap')

    await router.push('/roadmap')
    expect(router.currentRoute.value.name).toBe('login')
  })

  it('does not show protected pages again with the back button', async () => {
    loginAs()
    const { wrapper, router } = await mountAt('/roadmap')
    await router.push('/profile')
    await flushPromises()

    await wrapper.get('[data-test="logout"]').trigger('click')
    await flushPromises()
    const callsAfterLogout = fetchMock.mock.calls.length

    router.back()
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('login')
    router.back()
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('login')
    expect(wrapper.find('[data-test="profile-email"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('ada@example.com')
    expect(fetchMock.mock.calls.length).toBe(callsAfterLogout) // aucune donnée protégée redemandée
  })

  it('logs out locally even if the server cannot be reached', async () => {
    fetchMock.mockImplementation((url) => (url.endsWith('auth/logout') ? Promise.reject(new Error('offline')) : jsonResponse(200, sampleRoadmap())))
    loginAs()
    const { wrapper, router, auth } = await mountAt('/roadmap')

    await wrapper.get('[data-test="logout"]').trigger('click')
    await flushPromises()

    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.isAuthenticated).toBe(false)
  })
})

describe('router guards', () => {
  beforeEach(() => {
    localStorage.clear()
    vi.stubGlobal('fetch', vi.fn(() => jsonResponse(500, { message: 'unused' })))
  })

  afterEach(() => vi.unstubAllGlobals())

  it('redirects anonymous visitors from private routes to the login page', async () => {
    const { router } = await mountAt('/roadmap')
    expect(router.currentRoute.value.name).toBe('login')
    const root = await mountAt('/')
    expect(root.router.currentRoute.value.name).toBe('login')
  })

  it('treats an expired session as logged out and clears it', async () => {
    loginAs({ id: 'u1' }, -60)
    const { router, auth } = await mountAt('/roadmap')
    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.user).toBeNull()
    expect(localStorage.getItem('learnai.session')).toBeNull()
  })

  it('sends authenticated users away from guest-only pages', async () => {
    loginAs({ id: 'u1' })
    for (const path of ['/login', '/register', '/']) {
      const { router } = await mountAt(path)
      expect(router.currentRoute.value.name).toBe('dashboard')
    }
  })
})
