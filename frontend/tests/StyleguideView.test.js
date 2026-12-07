// Story #119 : page de référence de la charte /styleguide (environnements de test seulement) : les huit composants
// de base avec leurs états, dans les deux langues et en pseudo-langue allongée ; accessible sans connexion.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mountAt, settle } from './helpers'
import { routes, STYLEGUIDE_ENABLED } from '../src/router'
import { styleguideEnabled } from '../styleguideFlag.mjs'
import { catalog, currentLocale } from '../src/i18n'
import { PSEUDO_LOCALE, pseudoText } from '../src/pseudoLocale'

const COMPONENTS = ['button', 'card', 'field', 'badge', 'progress', 'alert', 'header', 'nav']

describe('style guide page', () => {
  beforeEach(() => {
    vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new Error('no network call expected'))))
  })
  afterEach(() => vi.unstubAllGlobals())

  it('exists in test environments only (dev, Vitest, build with STYLEGUIDE=true)', () => {
    expect(STYLEGUIDE_ENABLED).toBe(true)
    expect(routes.find((r) => r.name === 'styleguide')).toMatchObject({ path: '/styleguide' })
    expect(routes.find((r) => r.name === 'styleguide').meta?.requiresAuth).toBeUndefined()
    expect(styleguideEnabled('serve', {})).toBe(true)
    expect(styleguideEnabled('build', {})).toBe(false)
    expect(styleguideEnabled('build', { STYLEGUIDE: 'false' })).toBe(false)
    expect(styleguideEnabled('build', { STYLEGUIDE: 'true' })).toBe(true)
  })

  it('shows every base component with its states, without signing in', async () => {
    const { wrapper } = await mountAt('/styleguide')
    await settle()
    expect(wrapper.find('[data-test="styleguide"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="styleguide-title"]').text()).toBe('Style guide')
    for (const id of COMPONENTS) expect(wrapper.find(`[data-test="sg-section-${id}"]`).exists(), id).toBe(true)
    for (const id of ['colors', 'typography', 'spacing']) expect(wrapper.find(`[data-test="sg-section-${id}"]`).exists(), id).toBe(true)
    // états : normal, survol et focus forcés, désactivé, erreur
    const buttons = wrapper.get('[data-test="sg-section-button"]')
    expect(buttons.find('.ui-button.is-hover').exists()).toBe(true)
    expect(buttons.find('.ui-button.is-focus').exists()).toBe(true)
    expect(wrapper.get('[data-test="sg-button-disabled"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-test="sg-button-error"]').classes()).toContain('ui-button--error')
    expect(wrapper.get('[data-test="sg-field-error"] input').attributes('aria-invalid')).toBe('true')
    expect(wrapper.get('[data-test="sg-field-disabled"] input').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-test="sg-card-disabled"]').attributes('aria-disabled')).toBe('true')
    expect(wrapper.get('[data-test="sg-card-error"] .ui-card-error').exists()).toBe(true)
    expect(wrapper.get('[data-test="sg-progress-error"]').classes()).toContain('ui-progress--error')
    expect(wrapper.get('[data-test="sg-progress-disabled"]').classes()).toContain('ui-progress--disabled')
    expect(wrapper.get('[data-test="sg-alert-error"]').attributes('role')).toBe('alert')
    expect(wrapper.get('[data-test="sg-header-disabled"] .ui-header-brand--plain').exists()).toBe(true)
    expect(wrapper.get('[data-test="sg-header-error"] [role="alert"]').exists()).toBe(true)
    const nav = wrapper.get('[data-test="sg-nav-horizontal"]')
    expect(nav.find('[aria-current="page"]').exists()).toBe(true)
    expect(nav.find('.ui-nav-link.is-hover').exists()).toBe(true)
    expect(nav.find('.ui-nav-link.is-focus').exists()).toBe(true)
    expect(nav.find('[aria-disabled="true"]').exists()).toBe(true)
    expect(nav.find('.ui-nav-link--error').exists()).toBe(true)
    // chaque navigation d'exemple a un nom distinct
    const names = wrapper.findAll('nav.ui-nav').map((n) => n.attributes('aria-label'))
    expect(new Set(names).size).toBe(names.length)
    wrapper.unmount()
  })

  it('switches between French and English', async () => {
    const { wrapper } = await mountAt('/styleguide')
    await settle()
    await wrapper.get('[data-test="styleguide-lang-fr"]').trigger('click')
    await settle()
    expect(currentLocale()).toBe('fr')
    expect(wrapper.get('[data-test="styleguide-title"]').text()).toBe('Charte graphique')
    expect(wrapper.get('[data-test="styleguide-lang-fr"]').attributes('aria-pressed')).toBe('true')
    expect(wrapper.get('[data-test="sg-section-field"]').text()).toContain('(obligatoire)')
    await wrapper.get('[data-test="styleguide-lang-en"]').trigger('click')
    await settle()
    expect(wrapper.get('[data-test="styleguide-title"]').text()).toBe('Style guide')
    wrapper.unmount()
  })

  it('opens in the language of ?lang=, including the lengthened pseudo-language, left when leaving the page', async () => {
    const { wrapper, router } = await mountAt('/styleguide?lang=pseudo')
    await settle()
    expect(currentLocale()).toBe(PSEUDO_LOCALE)
    expect(wrapper.get('[data-test="styleguide-title"]').text()).toBe(pseudoText(catalog('en')['styleguide.title']))
    expect(wrapper.get('[data-test="styleguide-lang-pseudo"]').attributes('aria-pressed')).toBe('true')
    // la barre du haut de l'application (marque, langue) est allongée elle aussi
    expect(wrapper.text()).toContain(pseudoText(catalog('en')['app.brand']))
    await wrapper.get('[data-test="styleguide-lang-fr"]').trigger('click')
    await settle()
    expect(currentLocale()).toBe('fr')
    await wrapper.get('[data-test="styleguide-lang-pseudo"]').trigger('click')
    await settle()
    expect(currentLocale()).toBe(PSEUDO_LOCALE)
    await router.push('/login')
    await settle()
    expect(currentLocale()).toBe('fr')
    wrapper.unmount()
  })
})
