// Story #122 : langue (et fuseau) du profil RELUS au chargement de la page par GET /api/me, au lieu de se fier
// seulement à l'utilisateur mémorisé dans le navigateur (langue changée depuis un autre appareil).
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { createPinia, setActivePinia } from 'pinia'
import { useAuthStore } from '../src/stores/auth'
import { useLocaleStore } from '../src/stores/locale'
import { PENDING_LOCALE_STORAGE_KEY, currentLocale, displayTimeZone, initialLocale, setLocale, t } from '../src/i18n'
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

  // Story #124 : choix fait connecté dont l'enregistrement a échoué, puis rechargement de la page : il l'emporte sur
  // la langue (plus ancienne) du profil, le bandeau d'échec revient et l'enregistrement est retenté.
  describe('language chosen while signed in but not saved (story #124)', () => {
    async function chooseFrenchAndFailToSave() {
      setLocale('en')
      localStorage.removeItem('learnai.locale')
      loginAs({ id: 'u1', email: 'ada@example.com', locale: 'en' })
      const { locale } = stores()
      fetchMock.mockResolvedValueOnce(jsonResponse(503, { code: 'SERVICE_STARTING', message: 'The service is starting…' }))
      await locale.choose('fr')
      expect(locale.saveFailed).toBe(true)
      expect(JSON.parse(localStorage.getItem(PENDING_LOCALE_STORAGE_KEY))).toEqual({ userId: 'u1', locale: 'fr' })
      fetchMock.mockReset()
    }

    it('wins over the profile on reload and saving it is tried again', async () => {
      await chooseFrenchAndFailToSave()
      // rechargement : le profil mémorisé dit toujours « en »
      expect(initialLocale()).toBe('fr')
      setLocale('en')
      const { auth, locale } = stores()
      expect(locale.saveFailed).toBe(true) // bandeau « Réessayer » réaffiché
      fetchMock
        .mockResolvedValueOnce(jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: 'en' }))
        .mockResolvedValueOnce(jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: 'fr' }))
      await auth.refreshProfile()
      expect(currentLocale()).toBe('fr')
      expect(fetchMock).toHaveBeenCalledTimes(2)
      expect(fetchMock.mock.calls[1][1]).toMatchObject({ method: 'PATCH', body: JSON.stringify({ locale: 'fr' }) })
      expect(locale.saveFailed).toBe(false)
      expect(localStorage.getItem(PENDING_LOCALE_STORAGE_KEY)).toBeNull()
      expect(auth.user.locale).toBe('fr')
      expect(initialLocale()).toBe('fr')
    })

    it('stays pending (banner shown) when saving fails again, and the profile does not override it', async () => {
      await chooseFrenchAndFailToSave()
      const { auth, locale } = stores()
      fetchMock
        .mockResolvedValueOnce(jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: 'en' }))
        .mockRejectedValueOnce(new TypeError('network down'))
      await auth.refreshProfile()
      expect(currentLocale()).toBe('fr')
      expect(locale.saveFailed).toBe(true)
      expect(initialLocale()).toBe('fr')
    })

    it('is forgotten when the profile already has it, at sign-out, and never applies to another account', async () => {
      await chooseFrenchAndFailToSave()
      const first = stores()
      fetchMock.mockResolvedValueOnce(jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: 'fr' }))
      await first.auth.refreshProfile()
      expect(fetchMock).toHaveBeenCalledTimes(1) // déjà enregistré (autre onglet) : pas de PATCH
      expect(first.locale.saveFailed).toBe(false)
      expect(localStorage.getItem(PENDING_LOCALE_STORAGE_KEY)).toBeNull()

      fetchMock.mockReset()
      await chooseFrenchAndFailToSave()
      const second = stores()
      second.auth.endSession()
      expect(localStorage.getItem(PENDING_LOCALE_STORAGE_KEY)).toBeNull()

      localStorage.setItem(PENDING_LOCALE_STORAGE_KEY, JSON.stringify({ userId: 'someone-else', locale: 'fr' }))
      loginAs({ id: 'u1', email: 'ada@example.com', locale: 'en' })
      localStorage.setItem('learnai.locale', 'en')
      expect(initialLocale()).toBe('en')
      expect(stores().locale.saveFailed).toBe(false)
    })
  })

  it('the application entry refreshes the profile once mounted', () => {
    const main = readFileSync(join(__dirname, '../src/main.js'), 'utf8')
    expect(main).toMatch(/\.mount\('#app'\)[\s\S]*useAuthStore\(pinia\)\.refreshProfile\(\)/)
  })
})
