import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, mountAt } from './helpers'
import { leadingZeroBits, sha256Words } from '../src/proofOfWork'

const challenge = (difficulty = 0) =>
  jsonResponse(200, { challenge: 'abc.1700000000.' + difficulty + '.sig', difficulty, expiresAt: '2030-01-01T00:00:00Z' })

const registered = (email = 'ada@example.com', sent = true) =>
  ({ email, verificationRequired: true, verificationEmailSent: sent })

async function fill(wrapper, email, password) {
  await wrapper.get('[data-test="email"]').setValue(email)
  await wrapper.get('[data-test="password"]').setValue(password)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('RegisterView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('shows client-side errors and does not call the API when fields are invalid', async () => {
    const { wrapper } = await mountAt('/register')
    await fill(wrapper, 'not-an-email', 'short')

    expect(wrapper.get('[data-test="email-error"]').text()).toBe('Please enter a valid email address.')
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('at least 12 characters')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('requires a letter and a digit in the password', async () => {
    const { wrapper } = await mountAt('/register')
    await fill(wrapper, 'ada@example.com', 'abcdefghijkl')
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('a letter and a digit')

    await fill(wrapper, 'ada@example.com', '123456789012')
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('a letter and a digit')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('refuses an 11-character password (minimum is 12)', async () => {
    const { wrapper } = await mountAt('/register')
    await fill(wrapper, 'ada@example.com', 'secret12345')
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('at least 12 characters')
    expect(wrapper.get('[data-test="password"]').attributes('aria-invalid')).toBe('true')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('validates a field on blur and clears the error once fixed', async () => {
    const { wrapper } = await mountAt('/register')
    const input = wrapper.get('[data-test="email"]')
    await input.setValue('ada')
    await input.trigger('blur')
    expect(wrapper.find('[data-test="email-error"]').exists()).toBe(true)

    await input.setValue('ada@example.com')
    expect(wrapper.find('[data-test="email-error"]').exists()).toBe(false)
  })

  it('accepts a 12-character password', async () => {
    fetchMock.mockReturnValueOnce(challenge()).mockReturnValueOnce(jsonResponse(201, registered()))
    const { wrapper } = await mountAt('/register')
    await fill(wrapper, 'ada@example.com', 'abcdefghijk1')
    expect(wrapper.find('[data-test="password-error"]').exists()).toBe(false)
    expect(fetchMock).toHaveBeenCalled()
  })

  it('solves the sign-up challenge, registers without opening a session and asks to confirm the email', async () => {
    fetchMock.mockReturnValueOnce(challenge(6)).mockReturnValueOnce(jsonResponse(201, registered()))
    const { wrapper, router, auth } = await mountAt('/register')

    await fill(wrapper, ' ada@example.com ', 'secret123456')
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2))
    await flushPromises()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/auth/register-challenge')
    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/auth/register')
    expect(options.method).toBe('POST')
    const body = JSON.parse(options.body)
    expect(body).toMatchObject({ email: 'ada@example.com', password: 'secret123456' })
    expect(body.proof.challenge).toBe('abc.1700000000.6.sig')
    expect(leadingZeroBits(sha256Words(`${body.proof.challenge}:${body.proof.nonce}`))).toBeGreaterThanOrEqual(6)

    expect(router.currentRoute.value.name).toBe('register')
    expect(auth.isAuthenticated).toBe(false)
    expect(localStorage.getItem('learnai.session')).toBeNull()
    expect(wrapper.get('[data-test="check-inbox"]').text()).toContain('Check your inbox')
    expect(wrapper.get('[data-test="enter-code"]').attributes('href')).toBe('/verify-email')
    expect(wrapper.get('[data-test="registered-email"]').text()).toBe('ada@example.com')
    expect(wrapper.find('[data-test="email-sent"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="password"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="current-user"]').exists()).toBe(false)
  })

  it('warns when the confirmation email could not be sent and lets the user resend it', async () => {
    fetchMock
      .mockReturnValueOnce(challenge())
      .mockReturnValueOnce(jsonResponse(201, registered('ada@example.com', false)))
      .mockReturnValueOnce(jsonResponse(202, null))
    const { wrapper } = await mountAt('/register')
    await fill(wrapper, 'ada@example.com', 'secret123456')

    expect(wrapper.get('[data-test="email-not-sent"]').text()).toContain('could not send')
    await wrapper.get('[data-test="resend-form"]').trigger('submit')
    await flushPromises()

    expect(JSON.parse(fetchMock.mock.calls[1][1].body).proof).toBeNull()
    const [url, options] = fetchMock.mock.calls[2]
    expect(url).toBe('/api/auth/resend-verification')
    expect(JSON.parse(options.body)).toEqual({ email: 'ada@example.com' })
    expect(wrapper.get('[data-test="resend-done"]').text()).toContain('a new link is on its way')
  })

  it('shows the same "check your inbox" screen whether or not the email already has an account', async () => {
    // Le serveur répond 201 dans les deux cas (pas d'énumération) : l'écran ne peut pas les distinguer.
    fetchMock.mockReturnValueOnce(challenge()).mockReturnValueOnce(jsonResponse(201, {
      email: 'ada@example.com', verificationRequired: true, verificationEmailSent: true
    }))
    const { wrapper, router, auth } = await mountAt('/register')

    await fill(wrapper, 'ada@example.com', 'secret123456')

    expect(wrapper.get('[data-test="email-sent"]').text()).toContain('ada@example.com')
    expect(wrapper.get('[data-test="existing-account-hint"]').text()).toContain('already has an account')
    expect(wrapper.find('[data-test="email-error"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('already associated')
    expect(router.currentRoute.value.name).toBe('register')
    expect(auth.user).toBeNull()
  })

  it('displays the rate-limit message when too many sign-ups come from the same network', async () => {
    const message = 'Too many sign-up or email requests from your network. Please try again in 60 minutes.'
    fetchMock.mockReturnValueOnce(challenge())
      .mockReturnValue(jsonResponse(429, { message, errors: {} }, { 'Retry-After': '3600' }))
    const { wrapper, router, auth } = await mountAt('/register')

    await fill(wrapper, 'ada@example.com', 'secret123456')

    expect(wrapper.get('[data-test="global-error"]').text()).toBe(message)
    expect(wrapper.find('[data-test="email-error"]').exists()).toBe(false)
    expect(router.currentRoute.value.name).toBe('register')
    expect(auth.user).toBeNull()
  })

  it('displays a global message when the server is unreachable', async () => {
    fetchMock.mockRejectedValue(new TypeError('network'))
    const { wrapper } = await mountAt('/register')

    await fill(wrapper, 'ada@example.com', 'secret123456')

    expect(wrapper.get('[data-test="global-error"]').text()).toContain('Unable to reach the server')
  })

  it('shows the message of a failed sign-up check', async () => {
    const message = 'The sign-up check failed or expired. Please try again.'
    fetchMock.mockReturnValueOnce(challenge()).mockReturnValueOnce(jsonResponse(400, { message, errors: {} }))
    const { wrapper } = await mountAt('/register')
    await fill(wrapper, 'ada@example.com', 'secret123456')
    expect(wrapper.get('[data-test="global-error"]').text()).toBe(message)
  })
})
