import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory } from 'vue-router'
import App from '../src/App.vue'
import { createAppRouter } from '../src/router'
import { endSession, session } from '../src/services/session'

function jsonResponse(status, body) {
  return Promise.resolve({ ok: status >= 200 && status < 300, status, json: () => Promise.resolve(body) })
}

async function mountAt(path) {
  const router = createAppRouter(createMemoryHistory())
  router.push(path)
  await router.isReady()
  const wrapper = mount(App, { global: { plugins: [router] } })
  return { wrapper, router }
}

async function fill(wrapper, email, password) {
  await wrapper.get('[data-test="email"]').setValue(email)
  await wrapper.get('[data-test="password"]').setValue(password)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('RegisterView', () => {
  let fetchMock

  beforeEach(() => {
    endSession()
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
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('at least 8 characters')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('requires a letter and a digit in the password', async () => {
    const { wrapper } = await mountAt('/register')
    await fill(wrapper, 'ada@example.com', 'abcdefgh')
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('a letter and a digit')

    await fill(wrapper, 'ada@example.com', '12345678')
    expect(wrapper.get('[data-test="password-error"]').text()).toContain('a letter and a digit')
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
    fetchMock.mockReturnValue(jsonResponse(201, { token: 'jwt-token', user: { id: 'u1', email: 'ada@example.com' } }))
    const { wrapper, router } = await mountAt('/register')

    await fill(wrapper, ' ada@example.com ', 'secret123')

    expect(fetchMock).toHaveBeenCalledTimes(1)
    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/register')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ email: 'ada@example.com', password: 'secret123' })

    expect(router.currentRoute.value.name).toBe('roadmap')
    expect(session.token).toBe('jwt-token')
    expect(JSON.parse(localStorage.getItem('learnai.session')).token).toBe('jwt-token')
    expect(wrapper.get('[data-test="welcome"]').text()).toContain('ada@example.com')
  })

  it('displays an explicit message when the email is already used', async () => {
    fetchMock.mockReturnValue(jsonResponse(409, {
      message: 'An account already exists with this email address.',
      errors: { email: 'An account already exists with this email address.' }
    }))
    const { wrapper, router } = await mountAt('/register')

    await fill(wrapper, 'ada@example.com', 'secret123')

    expect(wrapper.get('[data-test="email-error"]').text()).toBe('An account already exists with this email address.')
    expect(router.currentRoute.value.name).toBe('register')
    expect(session.token).toBeNull()
  })

  it('displays a global message when the server is unreachable', async () => {
    fetchMock.mockRejectedValue(new TypeError('network'))
    const { wrapper } = await mountAt('/register')

    await fill(wrapper, 'ada@example.com', 'secret123')

    expect(wrapper.get('[data-test="global-error"]').text()).toContain('Unable to reach the server')
  })
})

describe('router guards', () => {
  beforeEach(() => endSession())

  it('redirects anonymous visitors from the roadmap to registration', async () => {
    const { router } = await mountAt('/roadmap')
    expect(router.currentRoute.value.name).toBe('register')
  })
})
