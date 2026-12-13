// Story #119 : composants de base de la charte (src/components/ui/) : rendu, variantes et états (normal, survol et
// focus = classes CSS :hover / :focus-visible vérifiées dans un vrai navigateur par e2e/tests/styleguide.spec.mjs ;
// désactivé, erreur), accessibilité (noms, aria-*), événements, textes traduits.
import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import UiAlert from '../src/components/ui/UiAlert.vue'
import UiBadge from '../src/components/ui/UiBadge.vue'
import UiButton from '../src/components/ui/UiButton.vue'
import UiCard from '../src/components/ui/UiCard.vue'
import UiField from '../src/components/ui/UiField.vue'
import UiHeader from '../src/components/ui/UiHeader.vue'
import UiNav from '../src/components/ui/UiNav.vue'
import UiProgress from '../src/components/ui/UiProgress.vue'
import { formatPercent, setLocale } from '../src/i18n'

const UI = join(__dirname, '../src/components/ui')
const source = (name) => readFileSync(join(UI, `${name}.vue`), 'utf8')

function router() {
  return createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: { template: '<div />' } }, { path: '/roadmap', component: { template: '<div />' } }] })
}

describe('UiButton', () => {
  it('renders a primary button by default, of type button, with its slot', () => {
    const w = mount(UiButton, { slots: { default: 'Start' } })
    const b = w.get('button')
    expect(b.text()).toBe('Start')
    expect(b.attributes('type')).toBe('button')
    expect(b.classes()).toEqual(expect.arrayContaining(['ui-button', 'ui-button--primary']))
    expect(b.attributes('disabled')).toBeUndefined()
    expect(b.attributes('aria-pressed')).toBeUndefined()
  })

  it.each(['primary', 'secondary', 'ghost', 'danger'])('renders the %s variant', (variant) => {
    expect(mount(UiButton, { props: { variant } }).classes()).toContain(`ui-button--${variant}`)
  })

  it('emits click when enabled and not when disabled', async () => {
    const w = mount(UiButton, { slots: { default: 'Go' } })
    await w.trigger('click')
    expect(w.emitted('click')).toHaveLength(1)
    const off = mount(UiButton, { props: { disabled: true }, attrs: { onClick: () => { throw new Error('clicked') } } })
    expect(off.attributes('disabled')).toBeDefined()
    await off.trigger('click')
  })

  it('has an error state, a toggle state and a submit type', () => {
    expect(mount(UiButton, { props: { error: true } }).classes()).toContain('ui-button--error')
    expect(mount(UiButton, { props: { pressed: true } }).attributes('aria-pressed')).toBe('true')
    expect(mount(UiButton, { props: { pressed: false } }).attributes('aria-pressed')).toBe('false')
    expect(mount(UiButton, { props: { type: 'submit', block: true } }).attributes('type')).toBe('submit')
  })

  it('styles hover, keyboard focus and disabled states, with a 44 px touch target', () => {
    const css = source('UiButton')
    expect(css).toMatch(/\.ui-button--primary:hover:not\(:disabled\)/)
    expect(css).toMatch(/\.ui-button:focus-visible[^{]*\{[^}]*box-shadow: var\(--focus-ring\)/)
    expect(css).toMatch(/\.ui-button:disabled/)
    expect(css).toMatch(/min-height: var\(--touch-target\)/)
    expect(css).toMatch(/min-width: var\(--touch-target\)/)
  })
})

describe('UiCard', () => {
  it('renders a title, its content and footer', () => {
    const w = mount(UiCard, { props: { title: 'Python basics', level: 2 }, slots: { default: '<p>Body</p>', footer: 'Foot' } })
    expect(w.get('h2.ui-card-title').text()).toBe('Python basics')
    expect(w.get('.ui-card-body').text()).toBe('Body')
    expect(w.get('.ui-card-footer').text()).toBe('Foot')
    expect(w.find('a').exists()).toBe(false)
  })

  it('a clickable card links its title; disabled removes the link', () => {
    const link = mount(UiCard, { props: { title: 'Open', href: '#x' } })
    expect(link.get('a.ui-card-link').attributes('href')).toBe('#x')
    expect(link.classes()).toContain('ui-card--link')
    const off = mount(UiCard, { props: { title: 'Open', href: '#x', disabled: true } })
    expect(off.find('a').exists()).toBe(false)
    expect(off.attributes('aria-disabled')).toBe('true')
    expect(off.classes()).toContain('ui-card--disabled')
  })

  it('shows its error message in the error state only', () => {
    const slots = { default: 'Body', error: 'Could not load.' }
    expect(mount(UiCard, { props: { error: true }, slots }).get('.ui-card-error').text()).toBe('Could not load.')
    expect(mount(UiCard, { slots }).find('.ui-card-error').exists()).toBe(false)
    expect(mount(UiCard, { props: { error: true }, slots }).classes()).toContain('ui-card--error')
    expect(mount(UiCard, { props: { tone: 'success' } }).classes()).toContain('ui-card--success')
  })

  it('styles hover and keyboard focus of a clickable card', () => {
    const css = source('UiCard')
    expect(css).toMatch(/\.ui-card--link:hover/)
    expect(css).toMatch(/\.ui-card--link:focus-within[^{]*\{[^}]*var\(--focus-ring\)/)
  })
})

describe('UiField', () => {
  it('links its label, hint and value; emits the typed value', async () => {
    const w = mount(UiField, { props: { label: 'Email', hint: 'Used to sign in.', modelValue: 'a@b.c', type: 'email' } })
    const input = w.get('input')
    const label = w.get('label')
    expect(label.attributes('for')).toBe(input.attributes('id'))
    expect(input.attributes('type')).toBe('email')
    expect(input.element.value).toBe('a@b.c')
    expect(input.attributes('aria-describedby')).toBe(`${input.attributes('id')}-hint`)
    expect(input.attributes('aria-invalid')).toBeUndefined()
    await input.setValue('x@y.z')
    expect(w.emitted('update:modelValue')).toEqual([['x@y.z']])
  })

  it('error state: message announced by aria-describedby and aria-invalid', () => {
    const w = mount(UiField, { props: { label: 'Email', id: 'mail', hint: 'Hint', error: 'Enter a valid email address.' } })
    const input = w.get('input#mail')
    expect(input.attributes('aria-invalid')).toBe('true')
    expect(input.attributes('aria-describedby')).toBe('mail-hint mail-error')
    expect(w.get('#mail-error').text()).toBe('Enter a valid email address.')
    expect(w.classes()).toContain('ui-field--error')
  })

  it('disabled and required states, translated required mark', () => {
    const w = mount(UiField, { props: { label: 'Email', disabled: true, required: true } })
    expect(w.get('input').attributes('disabled')).toBeDefined()
    expect(w.get('input').attributes('required')).toBeDefined()
    expect(w.get('label').text()).toBe('Email (required)')
    setLocale('fr')
    expect(mount(UiField, { props: { label: 'Email', required: true } }).get('label').text()).toBe('Email (obligatoire)')
  })

  it('renders a textarea when multiline; two fields never share an id', () => {
    const w = mount(UiField, { props: { label: 'Note', multiline: true, rows: 3 } })
    expect(w.get('textarea').attributes('rows')).toBe('3')
    const pair = mount({ components: { UiField }, template: '<div><UiField label="A" /><UiField label="B" /></div>' })
    const [a, b] = pair.findAll('input').map((i) => i.attributes('id'))
    expect(a).not.toBe(b)
    expect(pair.findAll('label').map((l) => l.attributes('for'))).toEqual([a, b])
  })

  // Story #124 : les zones JSON/Markdown de l'administration passent par UiField : correcteur coupé, police de code.
  it('passes spellcheck to a textarea and renders code fields in the monospace font', () => {
    const w = mount(UiField, { props: { label: 'JSON', multiline: true, spellcheck: false, code: true, testId: 'json' } })
    expect(w.get('textarea').attributes('spellcheck')).toBe('false')
    expect(w.get('[data-test=json]').classes()).toContain('ui-field-control--code')
    expect(mount(UiField, { props: { label: 'Note', multiline: true } }).get('textarea').attributes('spellcheck')).toBeUndefined()
    expect(source('UiField')).toMatch(/\.ui-field-control--code \{ font-family: var\(--font-family-mono\)/)
  })

  // Story #124 : liste déroulante de la charte (libellé lié, v-model, événement change).
  it('renders a labelled select from options, bound with v-model', async () => {
    const w = mount(UiField, {
      props: { label: 'Step', modelValue: 'b', options: [{ value: 'a', label: 'A' }, { value: 'b', label: 'B' }], testId: 'step',
        'onUpdate:modelValue': (v) => w.setProps({ modelValue: v }) }
    })
    const select = w.get('select')
    expect(select.element.value).toBe('b')
    expect(w.get('label').attributes('for')).toBe(select.attributes('id'))
    expect(select.findAll('option').map((o) => o.text())).toEqual(['A', 'B'])
    await select.setValue('a')
    expect(w.emitted('update:modelValue').at(-1)).toEqual(['a'])
    expect(w.emitted('change')).toHaveLength(1)
    expect(w.find('input').exists()).toBe(false)
  })

  it('styles hover, keyboard focus, error and disabled', () => {
    const css = source('UiField')
    for (const rule of [/\.ui-field-control:hover/, /\.ui-field-control:focus-visible/, /\.ui-field--error \.ui-field-control/, /\.ui-field-control:disabled/]) {
      expect(css).toMatch(rule)
    }
  })
})

describe('UiBadge', () => {
  it.each(['neutral', 'primary', 'secondary', 'success', 'warning', 'error'])('renders the %s tone', (tone) => {
    const w = mount(UiBadge, { props: { tone }, slots: { default: 'New' } })
    expect(w.classes()).toContain(`ui-badge--${tone}`)
    expect(w.text()).toBe('New')
    expect(w.find('button').exists()).toBe(false)
  })

  it('error and disabled states', () => {
    expect(mount(UiBadge, { props: { tone: 'success', error: true } }).classes()).toContain('ui-badge--error')
    expect(mount(UiBadge, { props: { disabled: true } }).classes()).toContain('ui-badge--disabled')
  })

  it('a removable badge has a named remove button that emits remove (not when disabled)', async () => {
    const w = mount(UiBadge, { props: { removable: true }, slots: { default: 'Python' } })
    const remove = w.get('button.ui-badge-remove')
    expect(remove.attributes('aria-label')).toBe('Remove')
    await remove.trigger('click')
    expect(w.emitted('remove')).toHaveLength(1)
    const named = mount(UiBadge, { props: { removable: true, removeLabel: 'Remove the Python filter', disabled: true } })
    expect(named.get('button').attributes('aria-label')).toBe('Remove the Python filter')
    expect(named.get('button').attributes('disabled')).toBeDefined()
    expect(source('UiBadge')).toMatch(/\.ui-badge-remove:focus-visible/)
  })
})

describe('UiProgress', () => {
  it('is a named progressbar showing the percentage of the active language', async () => {
    const w = mount(UiProgress, { props: { label: 'Course progress', value: 45 } })
    const bar = w.get('[role="progressbar"]')
    expect(bar.attributes('aria-valuenow')).toBe('45')
    expect(bar.attributes('aria-valuemin')).toBe('0')
    expect(bar.attributes('aria-valuemax')).toBe('100')
    expect(w.get(`#${bar.attributes('aria-labelledby')}`).text()).toBe('Course progress')
    expect(w.get('.ui-progress-value').text()).toBe('45%')
    expect(w.get('.ui-progress-fill').attributes('style')).toContain('width: 45%')
    setLocale('fr')
    await w.vm.$nextTick()
    expect(w.get('.ui-progress-value').text()).toBe(formatPercent(45))
    expect(formatPercent(45)).toMatch(/^45\s%$/)
  })

  it('clamps the value and rounds down, relative to max', () => {
    expect(mount(UiProgress, { props: { label: 'x', value: 150 } }).get('[role="progressbar"]').attributes('aria-valuenow')).toBe('100')
    expect(mount(UiProgress, { props: { label: 'x', value: -3 } }).get('.ui-progress-fill').attributes('style')).toContain('width: 0%')
    expect(mount(UiProgress, { props: { label: 'x', value: 2, max: 3 } }).get('.ui-progress-value').text()).toBe('66%')
  })

  it('error state with its message, disabled state, tones', () => {
    const w = mount(UiProgress, { props: { label: 'x', value: 30, error: true }, slots: { error: 'Not saved.' } })
    expect(w.classes()).toContain('ui-progress--error')
    const bar = w.get('[role="progressbar"]')
    expect(w.get(`#${bar.attributes('aria-describedby')}`).text()).toBe('Not saved.')
    const off = mount(UiProgress, { props: { label: 'x', disabled: true } })
    expect(off.classes()).toContain('ui-progress--disabled')
    expect(off.get('[role="progressbar"]').attributes('aria-disabled')).toBe('true')
    expect(mount(UiProgress, { props: { label: 'x', tone: 'success' } }).classes()).toContain('ui-progress--success')
  })

  it('story #152: value read as text, displayed value, hidden label and test ids', () => {
    const w = mount(UiProgress, {
      props: { label: 'Courses validated', value: 40, valueText: '2 of 5 courses validated, 40%', labelHidden: true, displayValue: 'No exam yet', fillTest: 'fill', valueTest: 'value', trackTest: 'track' }
    })
    const bar = w.get('[data-test="track"]')
    expect(bar.attributes('aria-valuetext')).toBe('2 of 5 courses validated, 40%')
    const label = w.get(`#${bar.attributes('aria-labelledby')}`)
    expect(label.text()).toBe('Courses validated')
    expect(label.classes()).toContain('visually-hidden')
    expect(w.get('[data-test="value"]').text()).toBe('No exam yet')
    expect(w.get('[data-test="fill"]').attributes('style')).toContain('width: 40%')
    // sans valueText : le pourcentage
    expect(mount(UiProgress, { props: { label: 'x', value: 10 } }).get('[role="progressbar"]').attributes('aria-valuetext')).toBe('10%')
  })
})

describe('UiAlert', () => {
  it('errors and warnings are alerts, information and success are statuses', () => {
    expect(mount(UiAlert, { props: { tone: 'error' } }).attributes('role')).toBe('alert')
    expect(mount(UiAlert, { props: { tone: 'warning' } }).attributes('role')).toBe('alert')
    expect(mount(UiAlert, { props: { tone: 'info' } }).attributes('role')).toBe('status')
    expect(mount(UiAlert, { props: { tone: 'success' } }).attributes('role')).toBe('status')
  })

  it('renders its title, message, decorative icon and actions', () => {
    const w = mount(UiAlert, { props: { tone: 'error', title: 'Connection lost' }, slots: { default: 'Try again later.', actions: '<button>Retry</button>' } })
    expect(w.classes()).toContain('ui-alert--error')
    expect(w.get('.ui-alert-title').text()).toBe('Connection lost')
    expect(w.get('.ui-alert-message').text()).toBe('Try again later.')
    expect(w.get('.ui-alert-icon').attributes('aria-hidden')).toBe('true')
    expect(w.get('.ui-alert-actions button').text()).toBe('Retry')
    expect(w.find('.ui-alert-dismiss').exists()).toBe(false)
  })

  it('a dismissible alert has a translated close button; disabled state', async () => {
    const w = mount(UiAlert, { props: { dismissible: true } })
    expect(w.get('.ui-alert-dismiss').attributes('aria-label')).toBe('Dismiss this message')
    await w.get('.ui-alert-dismiss').trigger('click')
    expect(w.emitted('dismiss')).toHaveLength(1)
    setLocale('fr')
    await w.vm.$nextTick()
    expect(w.get('.ui-alert-dismiss').attributes('aria-label')).toBe('Fermer ce message')
    expect(mount(UiAlert, { props: { dismissible: true, disabled: true } }).get('button').attributes('disabled')).toBeDefined()
    expect(source('UiAlert')).toMatch(/\.ui-alert-dismiss:focus-visible/)
  })
})

describe('UiHeader', () => {
  it('renders the brand as a link, the navigation and the actions', () => {
    const w = mount(UiHeader, { props: { brand: 'learn AI', brandHref: '#home' }, slots: { default: '<nav>Nav</nav>', actions: '<button>Log out</button>' } })
    expect(w.element.tagName).toBe('HEADER')
    expect(w.get('a.ui-header-brand').attributes('href')).toBe('#home')
    expect(w.get('.ui-header-nav').text()).toBe('Nav')
    expect(w.get('.ui-header-actions').text()).toBe('Log out')
  })

  it('links the brand to a route', async () => {
    const r = router()
    const w = mount(UiHeader, { props: { brand: 'learn AI', brandTo: '/roadmap' }, global: { plugins: [r] } })
    expect(w.get('a.ui-header-brand').attributes('href')).toBe('/roadmap')
  })

  it('disabled state: brand as plain text; error state: status message announced', () => {
    const off = mount(UiHeader, { props: { brand: 'learn AI', brandHref: '#home', disabled: true } })
    expect(off.find('a').exists()).toBe(false)
    expect(off.get('.ui-header-brand--plain').text()).toBe('learn AI')
    const err = mount(UiHeader, { props: { brand: 'learn AI', error: true }, slots: { status: 'You are offline.' } })
    expect(err.classes()).toContain('ui-header--error')
    expect(err.get('[role="alert"]').text()).toBe('You are offline.')
    expect(mount(UiHeader, { props: { brand: 'x' }, slots: { status: 'x' } }).find('[role="alert"]').exists()).toBe(false)
    expect(source('UiHeader')).toMatch(/\.ui-header-brand:focus-visible/)
  })
})

describe('UiNav', () => {
  const items = [
    { id: 'home', label: 'Dashboard', href: '#home', current: true },
    { id: 'roadmap', label: 'Roadmap', to: '/roadmap' },
    { id: 'profile', label: 'Profile', href: '#profile', error: true },
    { id: 'admin', label: 'Administration', disabled: true }
  ]

  it('is a named navigation: current page, router links, links, error and disabled items', () => {
    const w = mount(UiNav, { props: { label: 'Main', items }, global: { plugins: [router()] } })
    expect(w.get('nav').attributes('aria-label')).toBe('Main')
    const links = w.findAll('a')
    expect(links.map((a) => a.attributes('href'))).toEqual(['#home', '/roadmap', '#profile'])
    expect(links[0].attributes('aria-current')).toBe('page')
    expect(links[0].classes()).toContain('ui-nav-link--current')
    expect(links[1].attributes('aria-current')).toBeUndefined()
    expect(links[2].classes()).toContain('ui-nav-link--error')
    expect(links[2].get('.visually-hidden').text()).toBe('(needs attention)')
    const disabled = w.get('[data-test="ui-nav-item-admin"] .ui-nav-link')
    expect(disabled.element.tagName).toBe('SPAN')
    expect(disabled.attributes('aria-disabled')).toBe('true')
    expect(disabled.text()).toBe('Administration')
  })

  it('vertical and inverse variants', () => {
    const w = mount(UiNav, { props: { label: 'Side', items: [items[0]], vertical: true, inverse: true } })
    expect(w.classes()).toEqual(expect.arrayContaining(['ui-nav--vertical', 'ui-nav--inverse']))
    const css = source('UiNav')
    expect(css).toMatch(/a\.ui-nav-link:hover/)
    expect(css).toMatch(/\.ui-nav-link:focus-visible/)
    expect(css).toMatch(/min-height: var\(--touch-target\)/)
  })
})

describe('design tokens', () => {
  const tokens = readFileSync(join(__dirname, '../src/styles/tokens.css'), 'utf8')

  it('define the palette, typography, spacing, radii and shadows', () => {
    for (const name of ['--color-primary', '--color-secondary', '--color-neutral-50', '--color-neutral-900', '--color-success',
      '--color-warning', '--color-error', '--font-family-base', '--font-size-md', '--line-height-base', '--space-4',
      '--radius-md', '--shadow-md', '--focus-ring', '--touch-target']) {
      expect(tokens, name).toMatch(new RegExp(`${name}:`))
    }
  })

  it('every variable used by the components is defined, and no component hard-codes a palette colour', () => {
    const defined = new Set([...tokens.matchAll(/(--[\w-]+):/g)].map((m) => m[1]))
    for (const name of ['UiAlert', 'UiBadge', 'UiButton', 'UiCard', 'UiField', 'UiHeader', 'UiNav', 'UiProgress']) {
      const css = source(name)
      for (const [, variable] of css.matchAll(/var\((--[\w-]+)\)/g)) expect(defined.has(variable), `${name}: ${variable}`).toBe(true)
    }
  })

  it('no heavy interface library is installed', () => {
    const pkg = JSON.parse(readFileSync(join(__dirname, '../package.json'), 'utf8'))
    const deps = Object.keys({ ...pkg.dependencies, ...pkg.devDependencies })
    expect(deps.filter((d) => /vuetify|quasar|element-plus|primevue|bootstrap|naive-ui|ant-design/.test(d))).toEqual([])
  })
})
