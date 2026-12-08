// Story #116 : sélecteur de langue « FR | EN », détection, stockage local, enregistrement sur le compte et règle de
// résolution à la connexion.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, h } from 'vue'
import { authResponse, jsonResponse, loginAs, mountAt, sampleDashboard } from './helpers'
import { LOCALE_STORAGE_KEY, initialLocale, missingKeys, t } from '../src/i18n'
import { useLocaleStore } from '../src/stores/locale'

async function login(wrapper) {
  await wrapper.get('[data-test="email"]').setValue('ada@example.com')
  await wrapper.get('[data-test="password"]').setValue('secret123456')
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

const patchCalls = (fetchMock) => fetchMock.mock.calls.filter(([url, options]) => url === '/api/me/locale' && options.method === 'PATCH')

describe('LanguageSwitcher', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn(() => jsonResponse(200, sampleDashboard()))
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
    document.body.innerHTML = ''
  })

  it('is shown at the top of the login screen, as text, and is announced with the active language', async () => {
    const { wrapper } = await mountAt('/login')
    const switcher = wrapper.get('[data-test="language-switcher"]')
    expect(wrapper.get('header').find('[data-test="language-switcher"]').exists()).toBe(true)
    expect(switcher.attributes('role')).toBe('group')
    expect(switcher.attributes('aria-label')).toBe('Language: English')
    expect(switcher.text()).toBe('FR|EN') // « FR | EN » : espaces donnés par la mise en page (gap)
    expect(switcher.find('img').exists()).toBe(false)
    const fr = wrapper.get('[data-test="language-fr"]')
    expect(fr.element.tagName).toBe('BUTTON') // Tab, Entrée et Espace : bouton natif
    expect(fr.attributes('aria-pressed')).toBe('false')
    // story #119 : le nom accessible contient le texte visible (WCAG 2.5.3)
    expect(fr.attributes('aria-label')).toBe('FR (Français)')
    expect(wrapper.get('[data-test="language-en"]').attributes('aria-pressed')).toBe('true')
  })

  it('is also shown on the register screen and once logged in', async () => {
    let { wrapper } = await mountAt('/register')
    expect(wrapper.find('[data-test="language-switcher"]').exists()).toBe(true)
    wrapper.unmount()
    loginAs()
    ;({ wrapper } = await mountAt('/dashboard'))
    await flushPromises()
    expect(wrapper.get('header').find('[data-test="language-switcher"]').exists()).toBe(true)
  })

  it('switches a visitor to French without reloading: texts, lang attribute, local choice and focus', async () => {
    const attached = (await mountAt('/login', { attachTo: document.body })).wrapper
    await attached.get('[data-test="email"]').setValue('typed@example.com')
    const fr = attached.get('[data-test="language-fr"]')
    fr.element.focus()
    await fr.trigger('click')

    expect(attached.get('h1').text()).toBe('Connexion')
    expect(attached.get('[data-test="language-switcher"]').attributes('aria-label')).toBe('Langue : Français')
    expect(fr.attributes('aria-pressed')).toBe('true')
    expect(document.documentElement.lang).toBe('fr')
    expect(localStorage.getItem(LOCALE_STORAGE_KEY)).toBe('fr')
    // rien rechargé : saisie conservée, focus resté sur le sélecteur, aucun appel réseau pour un visiteur
    expect(attached.get('[data-test="email"]').element.value).toBe('typed@example.com')
    expect(document.activeElement).toBe(fr.element)
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('first visit: French if the browser language starts with fr, otherwise English; the local choice wins', () => {
    const language = vi.spyOn(navigator, 'language', 'get')
    language.mockReturnValue('fr-CA')
    expect(initialLocale()).toBe('fr')
    language.mockReturnValue('de-DE')
    expect(initialLocale()).toBe('en')
    localStorage.setItem(LOCALE_STORAGE_KEY, 'fr')
    expect(initialLocale()).toBe('fr')
    // la langue du profil (session mémorisée) passe avant le choix local
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'en' })
    expect(initialLocale()).toBe('en')
  })

  it('saves the choice of a logged-in user on the account (PATCH /api/me/locale)', async () => {
    loginAs()
    const { wrapper, auth } = await mountAt('/dashboard')
    await flushPromises()
    fetchMock.mockReturnValueOnce(jsonResponse(200, { locale: 'fr' }))
    await wrapper.get('[data-test="language-fr"]').trigger('click')
    await flushPromises()

    const [[, options]] = patchCalls(fetchMock)
    expect(JSON.parse(options.body)).toEqual({ locale: 'fr' })
    expect(options.headers['X-XSRF-TOKEN']).toBe('test-csrf-token')
    expect(auth.user.locale).toBe('fr')
    expect(JSON.parse(localStorage.getItem('learnai.session')).user.locale).toBe('fr')
    expect(wrapper.find('[data-test="language-save-failed"]').exists()).toBe(false)
  })

  it('keeps the local choice when saving fails, shows the banner, and Retry calls the API again', async () => {
    loginAs()
    const { wrapper } = await mountAt('/dashboard')
    await flushPromises()
    fetchMock.mockReturnValueOnce(jsonResponse(503, { message: 'Unavailable', errors: {} }))
    await wrapper.get('[data-test="language-fr"]').trigger('click')
    await flushPromises()

    const banner = wrapper.get('[data-test="language-save-failed"]')
    expect(banner.text()).toBe('Langue non enregistrée sur votre compte. Réessayer')
    expect(banner.attributes('role')).toBe('alert')
    expect(localStorage.getItem(LOCALE_STORAGE_KEY)).toBe('fr')
    expect(document.documentElement.lang).toBe('fr')

    fetchMock.mockReturnValueOnce(jsonResponse(200, { locale: 'fr' }))
    await wrapper.get('[data-test="language-save-retry"]').trigger('click')
    await flushPromises()
    expect(patchCalls(fetchMock)).toHaveLength(2)
    expect(wrapper.find('[data-test="language-save-failed"]').exists()).toBe(false)
  })

  it('at login, applies the language of the profile and says so in the previous language, with Change', async () => {
    localStorage.setItem(LOCALE_STORAGE_KEY, 'fr')
    const { wrapper } = await mountAt('/login')
    // choix local antérieur (aucun clic sur cet écran) : la langue du profil s'applique
    useLocaleStore().apply('fr')
    fetchMock.mockReturnValueOnce(jsonResponse(200, authResponse({ id: 'u1', email: 'ada@example.com', locale: 'en' })))
    await login(wrapper)

    expect(document.documentElement.lang).toBe('en')
    const notice = wrapper.get('[data-test="language-account-applied"]')
    expect(notice.text()).toBe('Langue de votre compte appliquée : English. Changer')
    expect(notice.attributes('lang')).toBe('fr')
    expect(patchCalls(fetchMock)).toHaveLength(0)

    fetchMock.mockReturnValueOnce(jsonResponse(200, { locale: 'fr' }))
    await wrapper.get('[data-test="language-account-change"]').trigger('click')
    await flushPromises()
    expect(document.documentElement.lang).toBe('fr')
    expect(JSON.parse(patchCalls(fetchMock)[0][1].body)).toEqual({ locale: 'fr' })
    expect(wrapper.find('[data-test="language-account-applied"]').exists()).toBe(false)
  })

  it('at login, a choice made on the login screen updates the profile', async () => {
    const { wrapper } = await mountAt('/login')
    await wrapper.get('[data-test="language-fr"]').trigger('click')
    fetchMock.mockReturnValueOnce(jsonResponse(200, authResponse({ id: 'u1', email: 'ada@example.com', locale: 'en' })))
    fetchMock.mockReturnValueOnce(jsonResponse(200, { locale: 'fr' }))
    await login(wrapper)

    expect(document.documentElement.lang).toBe('fr')
    expect(JSON.parse(patchCalls(fetchMock)[0][1].body)).toEqual({ locale: 'fr' })
    expect(wrapper.find('[data-test="language-account-applied"]').exists()).toBe(false)
  })

  it('at login, an empty profile takes the local language', async () => {
    localStorage.setItem(LOCALE_STORAGE_KEY, 'en')
    const { wrapper } = await mountAt('/login')
    fetchMock.mockReturnValueOnce(jsonResponse(200, authResponse({ id: 'u1', email: 'ada@example.com', locale: null })))
    fetchMock.mockReturnValueOnce(jsonResponse(200, { locale: 'en' }))
    await login(wrapper)

    expect(JSON.parse(patchCalls(fetchMock)[0][1].body)).toEqual({ locale: 'en' })
    expect(wrapper.find('[data-test="language-account-applied"]').exists()).toBe(false)
  })

  it('a missing translation key fails instead of showing the key', () => {
    const Broken = defineComponent({ render: () => h('p', t('does.not.exist')) })
    expect(() => mount(Broken)).toThrow('Missing translation: does.not.exist')
    expect(missingKeys.splice(0)).toEqual(['en:does.not.exist'])
  })
})
