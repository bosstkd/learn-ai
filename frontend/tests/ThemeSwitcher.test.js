// Story #149 : bascule de thème (système | clair | sombre) : clavier, libellés FR/EN, préférence locale du visiteur,
// préférence du COMPTE prioritaire une fois connecté (recopiée en localStorage), enregistrement PATCH /api/me/theme.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { authResponse, jsonResponse, loginAs, mountAt, sampleDashboard } from './helpers'
import { THEME_STORAGE_KEY, accountValueOf, preferenceOfAccount, resolveTheme } from '../src/theme'
import { useThemeStore } from '../src/stores/theme'
import { useAuthStore } from '../src/stores/auth'

const themePatches = (fetchMock) => fetchMock.mock.calls
  .filter(([url, options]) => url === '/api/me/theme' && options.method === 'PATCH')
  .map(([, options]) => JSON.parse(options.body))
const theme = () => document.documentElement.getAttribute('data-theme')

function stubSystem(dark) {
  const listeners = []
  vi.stubGlobal('matchMedia', vi.fn((query) => ({
    get matches() { return query === '(prefers-color-scheme: dark)' && stubSystem.dark },
    addEventListener: (_, fn) => listeners.push(fn),
    removeEventListener: () => {}
  })))
  stubSystem.dark = dark
  stubSystem.change = (value) => {
    stubSystem.dark = value
    listeners.forEach((fn) => fn({ matches: value }))
  }
}

describe('ThemeSwitcher (story #149)', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    stubSystem(false)
    fetchMock = vi.fn((url) => (String(url).includes('me/theme') ? jsonResponse(200, { theme: null }) : jsonResponse(200, sampleDashboard())))
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
    document.body.innerHTML = ''
  })

  it('is a keyboard-operable group of three native buttons, labelled in English and in French', async () => {
    const { wrapper } = await mountAt('/login')
    const group = wrapper.get('header [data-test="theme-switcher"]')
    expect(group.attributes('role')).toBe('group')
    expect(group.attributes('aria-label')).toBe('Theme: System theme')
    const buttons = group.findAll('button')
    expect(buttons.map((b) => b.attributes('data-test'))).toEqual(['theme-system', 'theme-light', 'theme-dark'])
    for (const button of buttons) {
      expect(button.attributes('type')).toBe('button') // Tab, Entrée, Espace : bouton natif
      expect(button.find('svg.ui-icon[aria-hidden="true"]').exists()).toBe(true) // icône SVG locale
    }
    expect(buttons.map((b) => b.attributes('aria-label'))).toEqual(['System theme', 'Light theme', 'Dark theme'])
    expect(wrapper.get('[data-test="theme-system"]').attributes('aria-pressed')).toBe('true')

    await wrapper.get('[data-test="language-fr"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="theme-switcher"]').attributes('aria-label')).toBe('Thème : Thème du système')
    expect(wrapper.findAll('[data-test="theme-switcher"] button').map((b) => b.attributes('aria-label')))
      .toEqual(['Thème du système', 'Thème clair', 'Thème sombre'])
  })

  it('a visitor follows prefers-color-scheme, then a choice is applied at once and kept in localStorage only', async () => {
    stubSystem(true)
    const { wrapper } = await mountAt('/login')
    expect(theme()).toBe('dark') // système sombre
    stubSystem.change(false)
    expect(theme()).toBe('light') // le système change : suivi en direct

    await wrapper.get('[data-test="theme-dark"]').trigger('click')
    await flushPromises()
    expect(theme()).toBe('dark')
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark')
    expect(wrapper.get('[data-test="theme-dark"]').attributes('aria-pressed')).toBe('true')
    expect(themePatches(fetchMock)).toEqual([]) // visiteur : rien envoyé
    stubSystem.change(false)
    expect(theme()).toBe('dark') // choix explicite : le système n'y touche plus

    await wrapper.get('[data-test="theme-system"]').trigger('click')
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBeNull()
    expect(theme()).toBe('light')
  })

  it('once logged in, the account preference wins over localStorage and is copied there', async () => {
    localStorage.setItem(THEME_STORAGE_KEY, 'light')
    const { pinia } = await mountAt('/login')
    useAuthStore(pinia).openSession(authResponse({ id: 'u1', email: 'ada@example.com', locale: 'en', theme: 'dark' }))
    await flushPromises()
    expect(theme()).toBe('dark')
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark')
    expect(themePatches(fetchMock)).toEqual([])

    // compte sans préférence (null = système) : le choix local est remplacé par le système
    useAuthStore(pinia).openSession(authResponse({ id: 'u2', email: 'bob@example.com', locale: 'en', theme: null }))
    await flushPromises()
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBeNull()
    expect(useThemeStore(pinia).preference).toBe('system')
    expect(theme()).toBe('light')
  })

  it('a choice made just before logging in is saved to an account without preference', async () => {
    const { wrapper, pinia } = await mountAt('/login')
    await wrapper.get('[data-test="theme-dark"]').trigger('click')
    fetchMock.mockImplementation(() => jsonResponse(200, { theme: 'dark' }))
    useAuthStore(pinia).openSession(authResponse({ id: 'u3', email: 'eve@example.com', locale: 'en', theme: null }))
    await flushPromises()
    expect(themePatches(fetchMock)).toEqual([{ theme: 'dark' }])
    expect(useAuthStore(pinia).user.theme).toBe('dark')
    expect(theme()).toBe('dark')
  })

  it('a logged-in learner saves the choice with PATCH /api/me/theme (null = system); a failure keeps the local choice', async () => {
    loginAs({ id: 'u4', email: 'ada@example.com', locale: 'en', theme: null })
    const { wrapper } = await mountAt('/dashboard')
    await flushPromises()
    await wrapper.get('[data-test="theme-light"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="theme-system"]').trigger('click')
    await flushPromises()
    expect(themePatches(fetchMock)).toEqual([{ theme: 'light' }, { theme: null }])

    fetchMock.mockImplementation((url) => (String(url).includes('me/theme') ? jsonResponse(503, { message: 'down' }) : jsonResponse(200, sampleDashboard())))
    await wrapper.get('[data-test="theme-dark"]').trigger('click')
    await flushPromises()
    expect(theme()).toBe('dark')
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark')
    expect(wrapper.get('[data-test="theme-save-failed"]').text()).toContain('Theme not saved to your account.')
    fetchMock.mockImplementation(() => jsonResponse(200, { theme: 'dark' }))
    await wrapper.get('[data-test="theme-save-retry"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="theme-save-failed"]').exists()).toBe(false)
  })

  it('the profile read again at load applies the theme changed on another device', async () => {
    loginAs({ id: 'u5', email: 'ada@example.com', locale: 'en', theme: null })
    const { pinia } = await mountAt('/dashboard')
    await flushPromises()
    fetchMock.mockImplementation(() => jsonResponse(200, { id: 'u5', email: 'ada@example.com', locale: 'en', theme: 'dark' }))
    await useAuthStore(pinia).refreshProfile()
    expect(theme()).toBe('dark')
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('dark')
  })
})

describe('règles pures du thème', () => {
  it('maps account values and preferences', () => {
    expect(preferenceOfAccount(null)).toBe('system')
    expect(preferenceOfAccount('dark')).toBe('dark')
    expect(preferenceOfAccount('sepia')).toBe('system')
    expect(accountValueOf('system')).toBeNull()
    expect(accountValueOf('light')).toBe('light')
    expect(resolveTheme('system', true)).toBe('dark')
    expect(resolveTheme('light', true)).toBe('light')
  })
})
