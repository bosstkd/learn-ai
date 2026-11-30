import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { fakeJwt, jsonResponse, mountAt, sampleRoadmap } from './helpers'

async function fill(wrapper, email, password) {
  await wrapper.get('[data-test="email"]').setValue(email)
  await wrapper.get('[data-test="password"]').setValue(password)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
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

  it('logs in with valid credentials, stores the token and opens the roadmap', async () => {
    const token = fakeJwt()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, { token, user: { id: 'u1', email: 'ada@example.com' } }))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper, router, auth } = await mountAt('/login')

    await fill(wrapper, ' ada@example.com ', 'secret123456')

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/login')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ email: 'ada@example.com', password: 'secret123456' })
    expect(router.currentRoute.value.name).toBe('roadmap')
    expect(auth.token).toBe(token)
    expect(JSON.parse(localStorage.getItem('learnai.session')).token).toBe(token)
    expect(wrapper.get('[data-test="current-user"]').text()).toBe('ada@example.com')
  })

  it('shows the dashboard (roadmap) less than 2 seconds after submitting', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, { token: fakeJwt(), user: { id: 'u1', email: 'ada@example.com' } }))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper, router } = await mountAt('/login')

    const start = performance.now()
    await fill(wrapper, 'ada@example.com', 'secret12344')
    const elapsed = performance.now() - start

    expect(router.currentRoute.value.name).toBe('roadmap')
    expect(wrapper.text()).toContain('Your AI engineer roadmap')
    expect(fetchMock).toHaveBeenCalledTimes(2) // login puis roadmap, sans appel superflu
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

  it('returns to the originally requested page after login, ignoring external redirects', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, { token: fakeJwt(), user: { id: 'u1', email: 'a@b.co' } }))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    let { wrapper, router } = await mountAt('/login?redirect=//evil.example.com')
    await fill(wrapper, 'a@b.co', 'secret123456')
    expect(router.currentRoute.value.fullPath).toBe('/roadmap')
  })
})

describe('logout', () => {
  beforeEach(() => {
    localStorage.clear()
    vi.stubGlobal('fetch', vi.fn(() => jsonResponse(500, { message: 'unused' })))
  })

  afterEach(() => vi.unstubAllGlobals())

  it('removes the token on the client and sends the user back to the login page', async () => {
    localStorage.setItem('learnai.session', JSON.stringify({ token: fakeJwt(), user: { id: 'u1', email: 'ada@example.com' } }))
    const { wrapper, router, auth } = await mountAt('/roadmap')
    expect(router.currentRoute.value.name).toBe('roadmap')

    await wrapper.get('[data-test="logout"]').trigger('click')
    await flushPromises()

    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.token).toBeNull()
    expect(auth.user).toBeNull()
    expect(localStorage.getItem('learnai.session')).toBeNull()
    expect(wrapper.find('[data-test="logout"]').exists()).toBe(false)

    await router.push('/roadmap')
    expect(router.currentRoute.value.name).toBe('login')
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

  it('treats an expired token as logged out and clears it', async () => {
    localStorage.setItem('learnai.session', JSON.stringify({ token: fakeJwt(-60), user: { id: 'u1' } }))
    const { router, auth } = await mountAt('/roadmap')
    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.token).toBeNull()
    expect(localStorage.getItem('learnai.session')).toBeNull()
  })

  it('sends authenticated users away from guest-only pages', async () => {
    localStorage.setItem('learnai.session', JSON.stringify({ token: fakeJwt(), user: { id: 'u1' } }))
    for (const path of ['/login', '/register', '/']) {
      const { router } = await mountAt(path)
      expect(router.currentRoute.value.name).toBe('roadmap')
    }
  })
})
