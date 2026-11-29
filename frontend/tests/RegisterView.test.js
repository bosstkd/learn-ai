import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, mountAt, sampleRoadmap } from './helpers'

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
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('at least 10 characters')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('requires a letter and a digit in the password', async () => {
    const { wrapper } = await mountAt('/register')
    await fill(wrapper, 'ada@example.com', 'abcdefghij')
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('a letter and a digit')

    await fill(wrapper, 'ada@example.com', '1234567890')
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('a letter and a digit')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('refuses a 9-character password (minimum is 10)', async () => {
    const { wrapper } = await mountAt('/register')
    await fill(wrapper, 'ada@example.com', 'secret123')
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('at least 10 characters')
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

  it('registers, opens the session and redirects to the roadmap', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(201, { token: 'jwt-token', user: { id: 'u1', email: 'ada@example.com' } }))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper, router, auth } = await mountAt('/register')

    await fill(wrapper, ' ada@example.com ', 'secret1234')

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/register')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ email: 'ada@example.com', password: 'secret1234' })

    expect(router.currentRoute.value.name).toBe('roadmap')
    expect(auth.token).toBe('jwt-token')
    expect(JSON.parse(localStorage.getItem('learnai.session')).token).toBe('jwt-token')
    expect(wrapper.get('[data-test="current-user"]').text()).toBe('ada@example.com')
    expect(fetchMock.mock.calls.filter(([u]) => u === '/api/auth/register')).toHaveLength(1)
    expect(fetchMock.mock.calls[1][0]).toBe('/api/roadmap')
    expect(fetchMock.mock.calls[1][1].headers.Authorization).toBe('Bearer jwt-token')
  })

  it('displays an explicit message when the email is already used', async () => {
    fetchMock.mockReturnValue(jsonResponse(409, {
      message: 'An account already exists with this email address.',
      errors: { email: 'An account already exists with this email address.' }
    }))
    const { wrapper, router, auth } = await mountAt('/register')

    await fill(wrapper, 'ada@example.com', 'secret1234')

    expect(wrapper.get('[data-test="email-error"]').text()).toBe('An account already exists with this email address.')
    expect(router.currentRoute.value.name).toBe('register')
    expect(auth.token).toBeNull()
  })

  it('displays a global message when the server is unreachable', async () => {
    fetchMock.mockRejectedValue(new TypeError('network'))
    const { wrapper } = await mountAt('/register')

    await fill(wrapper, 'ada@example.com', 'secret1234')

    expect(wrapper.get('[data-test="global-error"]').text()).toContain('Unable to reach the server')
  })
})
