import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { jsonResponse, mountAt, settle } from './helpers'

// Story #146 : désinscription des rappels de révision par le lien signé de l'email, sans connexion.
describe('Unsubscribe from review reminders', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('never unsubscribes on opening the page, only after the confirmation', async () => {
    const { wrapper } = await mountAt('/unsubscribe?token=uid.sig')
    await settle()
    expect(fetchMock).not.toHaveBeenCalled()
    expect(wrapper.get('h1').text()).toBe('Stop review reminders')

    fetchMock.mockReturnValueOnce(jsonResponse(200, { code: 'REVIEW_REMINDERS_UNSUBSCRIBED', message: 'x' }))
    await wrapper.get('[data-test="unsubscribe-confirm"]').trigger('click')
    await settle()

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/reminders/unsubscribe?token=uid.sig')
    expect(options.method).toBe('POST')
    expect(wrapper.get('[data-test="unsubscribe-done"]').text()).toBe('You will no longer receive review reminders.')
    expect(wrapper.find('[data-test="unsubscribe-confirm"]').exists()).toBe(false)
  })

  it('explains an invalid link and points to the profile', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(400, {
      code: 'REVIEW_REMINDER_UNSUBSCRIBE_INVALID',
      message: 'This unsubscribe link is invalid.',
      errors: { token: 'This unsubscribe link is invalid.' },
      fieldCodes: { token: 'REVIEW_REMINDER_UNSUBSCRIBE_INVALID' }
    }))
    const { wrapper } = await mountAt('/unsubscribe?token=forged')
    await settle()
    await wrapper.get('[data-test="unsubscribe-confirm"]').trigger('click')
    await settle()
    expect(wrapper.get('[data-test="unsubscribe-error"]').text())
      .toBe('This unsubscribe link is invalid. Turn reminders off from your profile.')
    expect(wrapper.get('[data-test="unsubscribe-profile"]').attributes('href')).toBe('/profile')
  })

  it('says when the link has no token', async () => {
    const { wrapper } = await mountAt('/unsubscribe')
    await settle()
    expect(wrapper.find('[data-test="unsubscribe-missing"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="unsubscribe-confirm"]').exists()).toBe(false)
  })

  it('keeps the token when the link carries the language of the account', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, { code: 'REVIEW_REMINDERS_UNSUBSCRIBED' }))
    const { wrapper, router } = await mountAt('/unsubscribe?token=uid.sig&lang=fr')
    await settle()
    expect(router.currentRoute.value.query).toEqual({ token: 'uid.sig' })
    expect(wrapper.get('h1').text()).toBe('Arrêter les rappels de révision')
    await wrapper.get('[data-test="unsubscribe-confirm"]').trigger('click')
    await settle()
    expect(wrapper.get('[data-test="unsubscribe-done"]').text()).toBe('Vous ne recevrez plus de rappels de révision.')
  })
})
