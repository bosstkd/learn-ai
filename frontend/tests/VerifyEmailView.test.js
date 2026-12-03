import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { authResponse, jsonResponse, loginAs, mountAt, sampleQuestionnaire } from './helpers'

describe('VerifyEmailView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('confirms the email, opens the session and starts the initial assessment', async () => {
    const body = authResponse()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, body))
      .mockReturnValue(jsonResponse(200, sampleQuestionnaire()))
    const { wrapper, router, auth } = await mountAt('/verify-email?token=abc_DEF-123')
    await flushPromises()

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/verify-email')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ token: 'abc_DEF-123' })
    expect(auth.isAuthenticated).toBe(true)
    expect(JSON.parse(localStorage.getItem('learnai.session'))).toEqual(body)
    expect(router.currentRoute.value.name).toBe('placement')
    expect(router.currentRoute.value.query.token).toBeUndefined()
    expect(wrapper.get('[data-test="current-user"]').text()).toBe('ada@example.com')
  })

  it('replaces a previous session with the verified account', async () => {
    loginAs({ id: 'old', email: 'old@example.com' })
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, authResponse()))
      .mockReturnValue(jsonResponse(200, sampleQuestionnaire()))
    const { auth } = await mountAt('/verify-email?token=t')
    await flushPromises()

    expect(auth.user.email).toBe('ada@example.com')
  })

  it('explains an invalid or expired link and offers a new one', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(400, {
        message: 'This verification link is invalid or has expired.',
        errors: { token: 'This verification link is invalid or has expired.' }
      }))
      .mockReturnValueOnce(jsonResponse(202, null))
    const { wrapper, router, auth } = await mountAt('/verify-email?token=old')
    await flushPromises()

    expect(wrapper.get('[data-test="verify-error"]').text()).toBe('This verification link is invalid or has expired.')
    expect(router.currentRoute.value.name).toBe('verify-email')
    expect(auth.isAuthenticated).toBe(false)

    await wrapper.get('[data-test="resend-email"]').setValue('Ada@example.com ')
    await wrapper.get('[data-test="resend-form"]').trigger('submit')
    await flushPromises()
    expect(fetchMock.mock.calls[1][0]).toBe('/api/auth/resend-verification')
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({ email: 'Ada@example.com' })
    expect(wrapper.find('[data-test="resend-done"]').exists()).toBe(true)
  })

  it('validates the email before asking for a new link', async () => {
    const { wrapper } = await mountAt('/verify-email')
    await flushPromises()

    expect(wrapper.find('[data-test="verify-error"]').exists()).toBe(false)
    await wrapper.get('[data-test="resend-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.find('[data-test="resend-error"]').exists()).toBe(true)
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('confirms the email with the code pasted from the email when the link cannot be opened', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(400, {
        message: 'This verification link is invalid or has expired.',
        errors: { token: 'This verification link is invalid or has expired.' }
      }))
      .mockReturnValueOnce(jsonResponse(200, authResponse()))
      .mockReturnValue(jsonResponse(200, sampleQuestionnaire()))
    const { wrapper, router, auth } = await mountAt('/verify-email')
    await flushPromises()
    expect(fetchMock).not.toHaveBeenCalled()

    await wrapper.get('[data-test="verify-code-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="verify-code-error"]').text()).toBe('Please paste the code from the email.')
    expect(fetchMock).not.toHaveBeenCalled()

    await wrapper.get('[data-test="verify-code"]').setValue('wrong')
    await wrapper.get('[data-test="verify-code-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="verify-error"]').text()).toContain('invalid or has expired')

    await wrapper.get('[data-test="verify-code"]').setValue('  abc_DEF-123 ')
    await wrapper.get('[data-test="verify-code-form"]').trigger('submit')
    await flushPromises()
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({ token: 'abc_DEF-123' })
    expect(auth.isAuthenticated).toBe(true)
    expect(router.currentRoute.value.name).toBe('placement')
  })
})
