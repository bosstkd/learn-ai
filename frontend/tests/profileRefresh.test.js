// Story #122 : langue (et fuseau) du profil RELUS au chargement de la page par GET /api/me, au lieu de se fier
// seulement à l'utilisateur mémorisé dans le navigateur (langue changée depuis un autre appareil).
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { createPinia, setActivePinia } from 'pinia'
import { useAuthStore } from '../src/stores/auth'
import { useLocaleStore } from '../src/stores/locale'
import { currentLocale, displayTimeZone, t } from '../src/i18n'
import { jsonResponse, loginAs } from './helpers'

describe('profile refreshed on page load (story #122)', () => {
  let fetchMock

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    localStorage.clear()
  })

  function stores() {
    setActivePinia(createPinia())
    return { auth: useAuthStore(), locale: useLocaleStore() }
  }

  it('applies the language saved on the account from another device, without saving it again', async () => {
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'en' })
    const { auth, locale } = stores()
    fetchMock.mockResolvedValueOnce(jsonResponse(200, {
      id: 'u1', email: 'ada@example.com', admin: false, locale: 'fr', timeZone: 'Europe/Paris'
    }))

    const user = await auth.refreshProfile()

    expect(user.locale).toBe('fr')
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock.mock.calls[0][0]).toMatch(/api\/me$/)
    expect(currentLocale()).toBe('fr')
    expect(locale.locale).toBe('fr')
    expect(locale.notice).toBeNull()
    expect(t('nav.logout')).not.toBe('Log out')
    expect(document.documentElement.lang).toBe('fr')
    // session mémorisée mise à jour : le prochain chargement part déjà de la bonne langue
    expect(JSON.parse(localStorage.getItem('learnai.session')).user).toMatchObject({ locale: 'fr', timeZone: 'Europe/Paris' })
    expect(displayTimeZone()).toBe('Europe/Paris')
  })

  it('keeps the displayed language when the profile has the same one or none', async () => {
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'en' })
    const { auth } = stores()
    fetchMock.mockResolvedValueOnce(jsonResponse(200, { id: 'u1', email: 'ada@example.com', admin: true, locale: null }))
    await auth.refreshProfile()
    expect(currentLocale()).toBe('en')
    expect(auth.user.admin).toBe(true)
    expect(fetchMock).toHaveBeenCalledTimes(1) // aucun PATCH
  })

  it('does nothing without a session, and keeps the remembered session on a network error', async () => {
    const { auth } = stores()
    expect(await auth.refreshProfile()).toBeNull()
    expect(fetchMock).not.toHaveBeenCalled()

    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'en' })
    const second = stores()
    fetchMock.mockRejectedValueOnce(new TypeError('network down'))
    expect(await second.auth.refreshProfile()).toBeNull()
    expect(second.auth.isAuthenticated).toBe(true)
    expect(currentLocale()).toBe('en')
  })

  it('ignores an answer for a session that changed meanwhile', async () => {
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'en' })
    const { auth } = stores()
    let answer
    fetchMock.mockReturnValueOnce(new Promise((resolve) => { answer = resolve }))
    const pending = auth.refreshProfile()
    auth.endSession()
    answer(jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: 'fr' }))
    expect(await pending).toBeNull()
    expect(currentLocale()).toBe('en')
  })

  it('the application entry refreshes the profile once mounted', () => {
    const main = readFileSync(join(__dirname, '../src/main.js'), 'utf8')
    expect(main).toMatch(/\.mount\('#app'\)[\s\S]*useAuthStore\(pinia\)\.refreshProfile\(\)/)
  })
})
