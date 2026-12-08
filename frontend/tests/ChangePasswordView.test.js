import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { authResponse, jsonResponse, mountAt, sampleRoadmap , settle } from './helpers'

async function fill(wrapper, { current = 'abcdef1234', next = 'a-longer-passw0rd', confirm = next } = {}) {
  await wrapper.get('[data-test="current-password"]').setValue(current)
  await wrapper.get('[data-test="new-password"]').setValue(next)
  await wrapper.get('[data-test="confirm-password"]').setValue(confirm)
  await wrapper.get('form').trigger('submit')
  await settle()
}

describe('Legacy password change', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('a login refused for an outdated password leads to the change password page', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(403, {
      message: 'Your password no longer meets our security rules. Please choose a new one to continue.',
      errors: { password: 'Password change required.' }
    }))
    const { wrapper, router, auth } = await mountAt('/login?redirect=/profile')

    await wrapper.get('[data-test="email"]').setValue(' old@example.com ')
    await wrapper.get('[data-test="password"]').setValue('abcdef1234')
    await wrapper.get('form').trigger('submit')
    await settle()

    expect(router.currentRoute.value.name).toBe('change-password')
    expect(router.currentRoute.value.query).toEqual({ email: 'old@example.com', redirect: '/profile' })
    expect(auth.isAuthenticated).toBe(false)
    expect(wrapper.get('[data-test="email"]').element.value).toBe('old@example.com')
    expect(wrapper.find('[data-test="resend-form"]').exists()).toBe(false)
  })

  it('validates the new password locally', async () => {
    const { wrapper } = await mountAt('/change-password?email=old@example.com')

    await fill(wrapper, { next: 'short1' })
    expect(wrapper.get('[data-test="new-password-error"]').text()).toMatch(/at least 12 characters/)

    await fill(wrapper, { next: 'a-longer-passw0rd', confirm: 'something-else-1' })
    expect(wrapper.get('[data-test="confirm-password-error"]').text()).toBe('The two passwords do not match.')

    await fill(wrapper, { current: 'same-passw0rd-12', next: 'same-passw0rd-12' })
    expect(wrapper.get('[data-test="new-password-error"]').text()).toBe('The new password must be different from the current one.')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('changes the password, opens the session and follows the redirect', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, authResponse({ id: 'u1', email: 'old@example.com', locale: 'en' })))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper, router, auth } = await mountAt('/change-password?email=old@example.com')

    await fill(wrapper)

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/auth/change-password')
    expect(JSON.parse(options.body)).toEqual({
      email: 'old@example.com', currentPassword: 'abcdef1234', newPassword: 'a-longer-passw0rd'
    })
    expect(auth.isAuthenticated).toBe(true)
    expect(router.currentRoute.value.name).toBe('dashboard')
  })

  it('shows the server errors', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(401, { message: 'Invalid email or password.', errors: {} }))
    const { wrapper, auth } = await mountAt('/change-password?email=old@example.com')

    await fill(wrapper)
    expect(wrapper.get('[data-test="global-error"]').text()).toBe('Invalid email or password.')
    expect(wrapper.get('[data-test="current-password"]').element.value).toBe('')
    expect(auth.isAuthenticated).toBe(false)
  })
})
