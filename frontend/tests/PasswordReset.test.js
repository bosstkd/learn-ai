import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { authResponse, jsonResponse, loginAs, mountAt, sampleRoadmap } from './helpers'

describe('Forgotten password', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('is reachable from the login page with the email already typed', async () => {
    const { wrapper, router } = await mountAt('/login')
    await wrapper.get('[data-test="email"]').setValue(' ada@example.com ')
    await wrapper.get('[data-test="to-forgot"]').trigger('click')
    await flushPromises()

    expect(router.currentRoute.value.name).toBe('forgot-password')
    expect(wrapper.get('[data-test="email"]').element.value).toBe('ada@example.com')
  })

  it('asks for a link and shows the same message whether the account exists or not', async () => {
    fetchMock.mockReturnValueOnce(Promise.resolve(new Response(null, { status: 202 })))
    const { wrapper } = await mountAt('/forgot-password')
    await wrapper.get('[data-test="email"]').setValue('ada@example.com')
    await wrapper.get('[data-test="forgot-form"]').trigger('submit')
    await flushPromises()

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/forgot-password')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ email: 'ada@example.com' })
    expect(wrapper.get('[data-test="forgot-sent"]').text()).toBe('If an account exists for ada@example.com, a link to choose a new password is on its way.')
    expect(wrapper.get('[data-test="enter-code"]').attributes('href')).toBe('/reset-password')
  })

  it('checks the email before calling the server and shows server errors', async () => {
    const { wrapper } = await mountAt('/forgot-password')
    await wrapper.get('[data-test="forgot-form"]').trigger('submit')
    await flushPromises()
    expect(fetchMock).not.toHaveBeenCalled()
    expect(wrapper.get('[data-test="email-error"]').text()).toBe('Email is required.')

    fetchMock.mockReturnValueOnce(jsonResponse(429, { message: 'Too many sign-up or email requests.', errors: {} }))
    await wrapper.get('[data-test="email"]').setValue('ada@example.com')
    await wrapper.get('[data-test="forgot-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="global-error"]').text()).toContain('Too many')
    expect(wrapper.find('[data-test="forgot-sent"]').exists()).toBe(false)
  })

  it('is for guests only', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { router } = await mountAt('/forgot-password')
    expect(router.currentRoute.value.name).toBe('dashboard')
  })
})

describe('Password reset link', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  async function choose(wrapper, next, confirm = next) {
    await wrapper.get('[data-test="new-password"]').setValue(next)
    await wrapper.get('[data-test="confirm-password"]').setValue(confirm)
    await wrapper.get('[data-test="reset-form"]').trigger('submit')
    await flushPromises()
  }

  it('sets the new password, opens the session and goes to the roadmap', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, authResponse()))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    const { wrapper, router, auth } = await mountAt('/reset-password?token=abc123')
    await choose(wrapper, 'brand new password 2')

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/reset-password')
    expect(JSON.parse(options.body)).toEqual({ token: 'abc123', newPassword: 'brand new password 2' })
    expect(auth.isAuthenticated).toBe(true)
    expect(router.currentRoute.value.name).toBe('dashboard')
  })

  it('checks the password locally first', async () => {
    const { wrapper } = await mountAt('/reset-password?token=abc123')
    await choose(wrapper, 'short', 'other')
    expect(fetchMock).not.toHaveBeenCalled()
    expect(wrapper.get('[data-test="new-password-error"]').text()).toContain('at least 12 characters')
    expect(wrapper.get('[data-test="confirm-password-error"]').text()).toBe('The two passwords do not match.')
  })

  it('offers a new link when the link is refused', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(400, {
      message: 'This password reset link is invalid or has expired.',
      errors: { token: 'This password reset link is invalid or has expired.' }
    }))
    const { wrapper, router, auth } = await mountAt('/reset-password?token=used')
    await choose(wrapper, 'brand new password 2')

    expect(wrapper.get('[data-test="global-error"]').text()).toContain('invalid or has expired')
    expect(auth.isAuthenticated).toBe(false)
    await wrapper.get('[data-test="global-error"] [data-test="to-forgot"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('forgot-password')
  })

  it('shows the password rule returned by the server next to the field', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(400, {
      message: 'Validation failed.', errors: { newPassword: 'Password must contain a letter and a digit.' }
    }))
    const { wrapper } = await mountAt('/reset-password?token=abc123')
    await choose(wrapper, 'brand new password 2')
    expect(wrapper.get('[data-test="new-password-error"]').text()).toBe('Password must contain a letter and a digit.')
  })

  it('accepts the code pasted from the email when the link cannot be opened', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, authResponse()))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    const { wrapper, router } = await mountAt('/reset-password')
    expect(wrapper.find('[data-test="reset-code-intro"]').exists()).toBe(true)

    await choose(wrapper, 'brand new password 2')
    expect(fetchMock).not.toHaveBeenCalled()
    expect(wrapper.get('[data-test="reset-code-error"]').text()).toBe('Please paste the code from the email.')

    await wrapper.get('[data-test="reset-code"]').setValue('  code_FROM-mail \n')
    await choose(wrapper, 'brand new password 2')
    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ token: 'code_FROM-mail', newPassword: 'brand new password 2' })
    expect(router.currentRoute.value.name).toBe('dashboard')
  })

  it('does not ask for a code when the link carries it', async () => {
    const { wrapper } = await mountAt('/reset-password?token=abc123')
    expect(wrapper.find('[data-test="reset-code"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="reset-code-intro"]').exists()).toBe(false)
  })
})
