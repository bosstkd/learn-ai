import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, mountAt, sampleQuestionnaire } from './helpers'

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
    fetchMock
      .mockReturnValueOnce(jsonResponse(201, { user: { id: 'u1', email: 'ada@example.com' }, expiresAt: '2999-01-01T00:00:00Z' }))
      .mockReturnValue(jsonResponse(200, sampleQuestionnaire()))
    const { wrapper } = await mountAt('/register')
    await fill(wrapper, 'ada@example.com', 'abcdefghijk1')
    expect(wrapper.find('[data-test="password-error"]').exists()).toBe(false)
    expect(fetchMock).toHaveBeenCalled()
  })

  it('registers, opens the session and redirects to the initial assessment', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(201, { user: { id: 'u1', email: 'ada@example.com' }, expiresAt: '2999-01-01T00:00:00Z' }))
      .mockReturnValue(jsonResponse(200, sampleQuestionnaire()))
    const { wrapper, router, auth } = await mountAt('/register')

    await fill(wrapper, ' ada@example.com ', 'secret123456')

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/register')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ email: 'ada@example.com', password: 'secret123456' })

    expect(router.currentRoute.value.name).toBe('placement')
    expect(router.currentRoute.value.path).toBe('/placement')
    expect(auth.isAuthenticated).toBe(true)
    expect(JSON.parse(localStorage.getItem('learnai.session'))).toEqual({ user: { id: 'u1', email: 'ada@example.com' }, expiresAt: '2999-01-01T00:00:00Z' })
    expect(wrapper.get('[data-test="current-user"]').text()).toBe('ada@example.com')
    expect(fetchMock.mock.calls.filter(([u]) => u === '/api/auth/register')).toHaveLength(1)
    expect(fetchMock.mock.calls[1][0]).toBe('/api/placement/questionnaire')
    expect(fetchMock.mock.calls[1][1].credentials).toBe('same-origin')
  })

  it('displays an explicit message when the email is already used', async () => {
    fetchMock.mockReturnValue(jsonResponse(409, {
      message: 'An account already exists with this email address.',
      errors: { email: 'An account already exists with this email address.' }
    }))
    const { wrapper, router, auth } = await mountAt('/register')

    await fill(wrapper, 'ada@example.com', 'secret123456')

    expect(wrapper.get('[data-test="email-error"]').text()).toBe('Cet email est déjà associé à un compte')
    expect(wrapper.find('[data-test="global-error"]').exists()).toBe(false)
    expect(router.currentRoute.value.name).toBe('register')
    expect(auth.user).toBeNull()
  })

  it('displays a global message when the server is unreachable', async () => {
    fetchMock.mockRejectedValue(new TypeError('network'))
    const { wrapper } = await mountAt('/register')

    await fill(wrapper, 'ada@example.com', 'secret123456')

    expect(wrapper.get('[data-test="global-error"]').text()).toContain('Unable to reach the server')
  })
})
