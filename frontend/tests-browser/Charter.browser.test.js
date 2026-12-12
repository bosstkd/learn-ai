// Story #149 : charte v2 dans un VRAI navigateur (Chromium) :
// - page de référence /styleguide : ZÉRO violation axe-core (WCAG 2.0/2.1 A et AA) en thème clair ET sombre, en
//   français ET en anglais, à 375 et à 1280 px ;
// - contraste AA du texte posé sur un DÉGRADÉ, mesuré à chacune de ses extrémités sur les couleurs CALCULÉES ;
// - mouvement réduit (prefers-reduced-motion: reduce émulé) : animations et transitions <= 10 ms ; sinon <= 300 ms ;
// - focus clavier visible sur TOUS les éléments interactifs, dans les deux thèmes ;
// - aucune requête externe, polices auto-hébergées chargées ;
// - aucun flash : le script en ligne d'index.html pose le thème avant le premier rendu.
import { afterEach, describe, expect, it, vi } from 'vitest'
import { cdp, page, userEvent } from '@vitest/browser/context'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory } from 'vue-router'
import axe from 'axe-core'
import '../src/style.css'
import App from '../src/App.vue'
import { createAppRouter } from '../src/router'
import { setLocale } from '../src/i18n'
import { AA_TEXT, contrast, gradientStops } from '../src/contrast.js'
import indexHtml from '../index.html?raw'
import tokensCss from '../src/styles/tokens.css?raw'
import baseCss from '../src/styles/base.css?raw'

const THEMES = ['light', 'dark']
const LANGS = ['en', 'fr']
const WIDTHS = [375, 1280]
const AXE_TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']
const CAPTURES = import.meta.env.VITE_CAPTURES || ''

let wrapper = null
afterEach(async () => {
  wrapper?.unmount()
  wrapper = null
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
  document.documentElement.removeAttribute('data-theme')
  localStorage.clear()
  setLocale('en')
  await cdp().send('Emulation.setEmulatedMedia', { features: [] })
})

/** Monte l'application sur /styleguide (?theme=&lang=) à la largeur demandée, animations terminées. */
async function openStyleguide({ width = 1280, theme = 'light', lang = 'en' } = {}) {
  await page.viewport(width, 900)
  vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new Error('no network in this test'))))
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push({ name: 'styleguide', query: { theme, lang } })
  await router.isReady()
  const holder = document.createElement('div')
  document.body.appendChild(holder)
  wrapper = mount(App, { global: { plugins: [pinia, router] }, attachTo: holder })
  await flushPromises()
  await vi.waitFor(() => expect(holder.querySelector('[data-test="sg-section-themes"]')).not.toBeNull())
  await vi.waitFor(() => expect(document.documentElement.getAttribute('data-theme')).toBe(theme))
  await vi.waitFor(() => expect(document.documentElement.lang).toBe(lang))
  await settleAnimations()
  return holder
}

async function settleAnimations() {
  await Promise.all(document.getAnimations().map((a) => a.finished.catch(() => null)))
  await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
}

/** Plus longue durée (s) d'une liste CSS « 0.12s, 1e-05s ». */
function longest(value) {
  return Math.max(0, ...String(value).split(',').map((v) => (v.trim().endsWith('ms') ? parseFloat(v) / 1000 : parseFloat(v)) || 0))
}

describe('axe-core harness', () => {
  it('reports a real contrast violation (the matrix below would catch a regression)', async () => {
    const holder = document.createElement('div')
    holder.innerHTML = '<p style="color: #777; background: #888">low contrast</p>'
    document.body.appendChild(holder)
    const results = await axe.run(holder, { runOnly: { type: 'tag', values: AXE_TAGS }, resultTypes: ['violations'] })
    expect(results.violations.map((v) => v.id)).toContain('color-contrast')
  })
})

describe.each(THEMES)('reference page in the %s theme (story #149)', (theme) => {
  describe.each(LANGS)('in %s', (lang) => {
    it.each(WIDTHS)('has zero axe-core violation (WCAG 2.1 A/AA) at %i px', async (width) => {
      const holder = await openStyleguide({ width, theme, lang })
      expect(getComputedStyle(document.body).backgroundColor).toBe(theme === 'dark' ? 'rgb(11, 17, 32)' : 'rgb(245, 247, 251)')
      const results = await axe.run(holder, { runOnly: { type: 'tag', values: AXE_TAGS }, resultTypes: ['violations'] })
      const summary = results.violations.map((v) => `${v.id}: ${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(' | ')} — ${v.nodes[0]?.failureSummary ?? ''}`)
      expect(summary).toEqual([])
      // aucun débordement horizontal de la page
      expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth)
      if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/styleguide-${theme}-${lang}-${width}.png` })
    })
  })

  it('keeps AA contrast for the text placed on each gradient, at both ends (computed colours)', async () => {
    const holder = await openStyleguide({ theme })
    // bouton principal : libellé sur --gradient-primary
    const button = holder.querySelector('[data-test="sg-gradient-button"]')
    const buttonStyle = getComputedStyle(button)
    const buttonStops = gradientStops(buttonStyle.backgroundImage)
    expect(buttonStops.length).toBeGreaterThanOrEqual(2)
    for (const stop of [buttonStops[0], buttonStops.at(-1)]) {
      expect(contrast(buttonStyle.color, stop), `${buttonStyle.color} / ${stop}`).toBeGreaterThanOrEqual(AA_TEXT)
    }
    // en-tête de l'application et en-tête de la charte : texte sur --gradient-header
    for (const header of [holder.querySelector('.topbar'), holder.querySelector('.ui-header')]) {
      const style = getComputedStyle(header)
      const stops = gradientStops(style.backgroundImage)
      expect(stops.length).toBeGreaterThanOrEqual(2)
      for (const stop of [stops[0], stops.at(-1)]) expect(contrast(style.color, stop)).toBeGreaterThanOrEqual(AA_TEXT)
      const link = header.querySelector('a, .topbar-link, .ui-header-brand')
      if (link) for (const stop of [stops[0], stops.at(-1)]) expect(contrast(getComputedStyle(link).color, stop)).toBeGreaterThanOrEqual(AA_TEXT)
    }
    // titre détouré : chaque extrémité du dégradé sur le fond de sa section
    const title = holder.querySelector('[data-test="sg-gradient-title"]')
    const titleStops = gradientStops(getComputedStyle(title).backgroundImage)
    const surface = getComputedStyle(title.closest('.styleguide-section')).backgroundColor
    expect(titleStops).toHaveLength(2)
    for (const stop of titleStops) expect(contrast(stop, surface), `${stop} / ${surface}`).toBeGreaterThanOrEqual(AA_TEXT)
  })

  it('shows a visible keyboard focus on every interactive component', async () => {
    const holder = await openStyleguide({ theme })
    document.body.focus()
    const seen = new Set()
    const invisible = []
    for (let i = 0; i < 400; i++) {
      await userEvent.tab()
      const el = document.activeElement
      if (!el || el === document.body || seen.has(el)) break
      seen.add(el)
      if (!holder.contains(el)) continue
      const style = getComputedStyle(el)
      const outline = style.outlineStyle !== 'none' && parseFloat(style.outlineWidth) > 0
      const ring = style.boxShadow && style.boxShadow !== 'none'
      // carte cliquable : l'anneau est porté par la carte (focus-within)
      const card = el.closest('.ui-card--link')
      const cardRing = card && getComputedStyle(card).boxShadow !== 'none'
      if (!el.matches(':focus-visible') || !(outline || ring || cardRing)) invisible.push(el.outerHTML.slice(0, 120))
    }
    expect(seen.size).toBeGreaterThan(40)
    expect(invisible).toEqual([])
  })
})

describe('motion (story #149)', () => {
  it('every animation and transition lasts at most 300 ms', async () => {
    const holder = await openStyleguide()
    const tooLong = []
    for (const el of [holder, ...holder.querySelectorAll('*')]) {
      const style = getComputedStyle(el)
      const duration = Math.max(longest(style.transitionDuration), longest(style.animationDuration))
      if (duration > 0.3) tooLong.push(`${el.className}: ${duration}s`)
    }
    expect(tooLong).toEqual([])
    const success = holder.querySelector('[data-test="sg-motion-success"]')
    expect(longest(getComputedStyle(success).animationDuration)).toBeGreaterThan(0)
  })

  it('with prefers-reduced-motion: reduce, computed animations and transitions are almost nil (<= 10 ms)', async () => {
    await cdp().send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'reduce' }] })
    expect(window.matchMedia('(prefers-reduced-motion: reduce)').matches).toBe(true)
    const holder = await openStyleguide({ theme: 'dark' })
    const checked = [...holder.querySelectorAll('.ui-button, .ui-card, .ui-field-control, .theme-option, .ui-appear, .ui-success, .ui-progress-fill, .ui-nav-link')]
    expect(checked.length).toBeGreaterThan(20)
    for (const el of [holder, ...holder.querySelectorAll('*')]) {
      const style = getComputedStyle(el)
      expect(longest(style.transitionDuration) * 1000, el.className).toBeLessThanOrEqual(10)
      expect(longest(style.animationDuration) * 1000, el.className).toBeLessThanOrEqual(10)
    }
  })
})

describe('fonts and requests (story #149)', () => {
  it('loads the self-hosted heading and code fonts and never requests another origin', async () => {
    performance.clearResourceTimings()
    await openStyleguide()
    await document.fonts.load('700 32px "Space Grotesk Variable"')
    await document.fonts.load('16px "JetBrains Mono"')
    await document.fonts.ready
    const families = [...document.fonts].filter((f) => f.status === 'loaded').map((f) => f.family.replace(/["']/g, ''))
    expect(families).toEqual(expect.arrayContaining(['Space Grotesk Variable', 'JetBrains Mono']))
    for (const face of [...document.fonts].filter((f) => /Space Grotesk|JetBrains/.test(f.family))) expect(face.display).toBe('swap')
    const external = performance.getEntriesByType('resource').map((e) => e.name).filter((url) => new URL(url).origin !== location.origin)
    expect(external).toEqual([])
    // texte courant : pile système (aucune police téléchargée pour lui)
    expect(getComputedStyle(document.body).fontFamily).toMatch(/^system-ui/)
  })
})

describe('no theme flash on reload (story #149)', () => {
  /** Charge index.html (script en ligne + styles de la charte) dans un cadre et lit le thème au tout premier rendu. */
  async function firstPaint() {
    const head = indexHtml.split('</head>')[0].replace(/<script type="module"[\s\S]*?<\/script>/g, '')
    const probe = `<script>window.parent.__firstPaint = { theme: document.documentElement.getAttribute('data-theme'),
      background: getComputedStyle(document.body).backgroundColor }</script>`
    const html = `${head}<style>${tokensCss.replace(/@font-face\s*\{[^}]*\}/g, '')}${baseCss}</style></head><body>${probe}</body></html>`
    window.__firstPaint = null
    const frame = document.createElement('iframe')
    document.body.appendChild(frame)
    frame.srcdoc = html
    await vi.waitFor(() => expect(window.__firstPaint).not.toBeNull())
    frame.remove()
    return window.__firstPaint
  }

  it('applies the stored preference before the first render, whatever the system says', async () => {
    await cdp().send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] })
    localStorage.setItem('learnai.theme', 'dark')
    expect(await firstPaint()).toEqual({ theme: 'dark', background: 'rgb(11, 17, 32)' })
    localStorage.setItem('learnai.theme', 'light')
    await cdp().send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] })
    expect(await firstPaint()).toEqual({ theme: 'light', background: 'rgb(245, 247, 251)' })
  })

  it('without a preference (visitor), follows prefers-color-scheme from the first render', async () => {
    localStorage.removeItem('learnai.theme')
    await cdp().send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] })
    expect((await firstPaint()).theme).toBe('dark')
    await cdp().send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] })
    expect((await firstPaint()).theme).toBe('light')
  })
})
