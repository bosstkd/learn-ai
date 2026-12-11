// Story #60 : termes du glossaire mis en évidence dans le texte d'un cours (première occurrence, jamais dans le
// code/titres/liens, texte inchangé), directive v-glossary (contenu rendu plus tard suivi) et infobulle partagée :
// survol/focus/tap => définition ANGLAISE + équivalent français + ajout aux flashcards en un clic ; Échap ferme.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, h, nextTick, ref } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { clearGlossary, glossaryMatcher, highlightGlossary } from '../src/glossaryHighlight'
import { vGlossary } from '../src/directives/glossary'
import GlossaryTooltip from '../src/components/GlossaryTooltip.vue'
import { CLOSE_DELAY_MS, OPEN_BUDGET_MS, resetGlossaryState, tooltip } from '../src/glossaryTooltip'
import { readFileSync } from 'node:fs'
import { jsonResponse } from './helpers'
import { setLocale } from '../src/i18n'

const TERMS = [
  { id: 'neural-network', term: 'neural network', englishForms: ['neural network', 'neural net'], frenchTerm: 'réseau de neurones', definition: 'A model made of layers.' },
  { id: 'token', term: 'token', englishForms: ['token'], frenchTerm: 'jeton', definition: 'A piece of text.' },
  { id: 'fine-tuning', term: 'fine-tuning', englishForms: ['fine-tuning'], frenchTerm: 'affinage', definition: 'Further training.' }
]

function dom(html) {
  const root = document.createElement('div')
  root.innerHTML = html
  return root
}
const marks = (root) => [...root.querySelectorAll('.glossary-mark')].map((m) => [m.dataset.glossaryTerm, m.textContent])

describe('glossaryHighlight (DOM)', () => {
  it('finds English forms as whole words, ignoring case, plurals, hyphen or space, longest form first', () => {
    const matcher = glossaryMatcher(TERMS)
    expect(matcher.match('Two Neural Networks read tokens; fine tuning helps. Tokenizers too.').map((m) => m.term.id))
      .toEqual(['neural-network', 'token', 'fine-tuning'])
    expect(glossaryMatcher([])).toBeNull()
    expect(glossaryMatcher(null)).toBeNull()
  })

  it('wraps the first occurrence of each term only, never in code, headings or links, text unchanged', () => {
    const root = dom('<h2>Token basics</h2><p>A <a href="#">token</a> or <code>token</code>.</p>'
      + '<pre><code>neural_network = token</code></pre><p>Each token feeds a neural network. Another token.</p>'
      + '<ul><li>neural networks again</li></ul>')
    const before = root.textContent
    expect(highlightGlossary(root, glossaryMatcher(TERMS))).toBe(2)
    expect(marks(root)).toEqual([['token', 'token'], ['neural-network', 'neural network']])
    expect(root.textContent).toBe(before)
    const mark = root.querySelector('[data-test="glossary-mark-token"]')
    expect(mark.closest('p').textContent).toBe('Each token feeds a neural network. Another token.')
    expect(mark.getAttribute('tabindex')).toBe('0')
    expect(mark.getAttribute('role')).toBe('button')
    expect(mark.getAttribute('lang')).toBe('en')
    expect(highlightGlossary(root, glossaryMatcher(TERMS))).toBe(0) // idempotent
    clearGlossary(root)
    expect(marks(root)).toEqual([])
    expect(root.textContent).toBe(before)
  })
})

describe('glossaryHighlight in a French lesson (story #145)', () => {
  const FRENCH = TERMS.map((t) => ({
    ...t,
    frenchForms: t.id === 'neural-network' ? ['réseau de neurones', 'réseaux de neurones'] : [t.frenchTerm]
  }))

  it('highlights the French term itself (accents and plurals tolerated) with lang="fr"', () => {
    const root = dom('<p>Un réseau de neurones (neural network) lit des jetons (tokens). Le jeton suivant.</p>')
    const before = root.textContent
    expect(highlightGlossary(root, glossaryMatcher(FRENCH))).toBe(2)
    expect(marks(root)).toEqual([['neural-network', 'réseau de neurones'], ['token', 'jetons']])
    expect(root.querySelector('[data-test="glossary-mark-neural-network"]').getAttribute('lang')).toBe('fr')
    expect(root.textContent).toBe(before)
    const unaccented = glossaryMatcher(FRENCH).match('Deux RESEAUX DE NEURONES.')
    expect(unaccented.map((m) => [m.term.id, m.lang])).toEqual([['neural-network', 'fr']])
  })

  it('keeps English forms only when the server sends no French forms (English lesson)', () => {
    const root = dom('<p>Un jeton puis a token.</p>')
    highlightGlossary(root, glossaryMatcher(TERMS))
    expect(marks(root)).toEqual([['token', 'token']])
    expect(root.querySelector('.glossary-mark').getAttribute('lang')).toBe('en')
  })
})

describe('v-glossary directive and tooltip', () => {
  let fetchMock
  let wrapper
  const html = ref('')

  async function mountHost(terms = TERMS) {
    const router = createRouter({ history: createMemoryHistory(), routes: [
      { path: '/', component: { render: () => null } },
      { path: '/glossary', name: 'glossary', component: { render: () => null } }
    ] })
    // la directive est posée sur la zone (comme dans CourseView)
    const Wrapped = defineComponent({
      directives: { glossary: vGlossary },
      setup: () => () => h('div', [
        withGlossary(h('div', { 'data-test': 'scope' }, [h('div', { innerHTML: html.value })]), terms),
        h(GlossaryTooltip)
      ])
    })
    wrapper = mount(Wrapped, { attachTo: document.body, global: { plugins: [router] } })
    await router.isReady()
    await flushPromises()
    return wrapper
  }

  function withGlossary(vnode, terms) {
    return { ...vnode, dirs: [{ dir: vGlossary, value: terms, oldValue: undefined, arg: undefined, modifiers: {}, instance: null }] }
  }

  beforeEach(() => {
    resetGlossaryState()
    html.value = '<p>Each token feeds a neural network.</p>'
    fetchMock = vi.fn((url, options = {}) => {
      if (url === '/api/glossary/flashcards' && (options.method ?? 'GET') === 'GET') return jsonResponse(200, { termIds: [] })
      if (url === '/api/glossary/flashcards') {
        const term = JSON.parse(options.body).term
        return jsonResponse(201, { termId: term, cardId: `glossary:${term}`, added: true })
      }
      return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
    })
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    wrapper?.unmount()
    wrapper = null
    vi.useRealTimers()
    vi.unstubAllGlobals()
    resetGlossaryState()
  })

  it('highlights terms of content rendered later and opens the English definition on hover', async () => {
    html.value = ''
    await mountHost()
    expect(wrapper.find('.glossary-mark').exists()).toBe(false)
    html.value = '<p>Each token feeds a neural network.</p>'
    await flushPromises()
    await nextTick()
    const mark = wrapper.get('[data-test="glossary-mark-neural-network"]')

    await mark.trigger('mouseover')
    const tip = wrapper.get('[data-test="glossary-tooltip"]')
    expect(tip.attributes('role')).toBe('dialog')
    expect(wrapper.get('[data-test="glossary-tooltip-term"]').text()).toBe('neural network')
    expect(wrapper.get('[data-test="glossary-tooltip-definition"]').text()).toBe('A model made of layers.')
    expect(wrapper.get('[data-test="glossary-tooltip-definition"]').attributes('lang')).toBe('en')
    expect(wrapper.get('[data-test="glossary-tooltip-french"]').text()).toBe('French: réseau de neurones')
    expect(wrapper.get('[data-test="glossary-tooltip-open"]').attributes('href')).toBe('/glossary?q=neural+network')
    expect(mark.attributes('aria-expanded')).toBe('true')

    vi.useFakeTimers()
    await mark.trigger('mouseout')
    vi.advanceTimersByTime(CLOSE_DELAY_MS + 1)
    await nextTick()
    expect(wrapper.find('[data-test="glossary-tooltip"]').exists()).toBe(false)
    expect(mark.attributes('aria-expanded')).toBe('false')
  })

  // Story #47 : termes soulignés ; survol ou clic => définition affichée en moins de 300 ms, sans délai ni requête.
  it('underlines the glossary terms of the lesson', async () => {
    await mountHost()
    const mark = wrapper.get('[data-test="glossary-mark-token"]')
    expect(mark.classes()).toContain('glossary-mark')
    const css = readFileSync('src/styles/screens/glossary.css', 'utf8')
    const rule = css.match(/\.glossary-mark \{([^}]*)\}/)[1]
    expect(rule).toMatch(/border-bottom:[^;]*dotted/)
  })

  for (const [gesture, event] of [['hover', 'mouseover'], ['click', 'click'], ['keyboard focus', 'focusin']]) {
    it(`shows the definition within ${OPEN_BUDGET_MS} ms on ${gesture}, with no timer and no request`, async () => {
      await mountHost()
      const requestsBefore = fetchMock.mock.calls.length
      const mark = wrapper.get('[data-test="glossary-mark-neural-network"]')
      vi.useFakeTimers() // aucun minuteur n'est avancé : l'infobulle ne doit attendre AUCUN délai
      const started = performance.now()
      mark.element.dispatchEvent(new Event(event, { bubbles: true }))
      await nextTick()
      const elapsed = performance.now() - started
      expect(wrapper.get('[data-test="glossary-tooltip-definition"]').text()).toBe('A model made of layers.')
      expect(wrapper.get('[data-test="glossary-tooltip-definition"]').isVisible()).toBe(true)
      expect(elapsed).toBeLessThan(OPEN_BUDGET_MS)
      expect(vi.getTimerCount()).toBe(0)
      // seule requête admise : l'état « déjà dans mes flashcards » du bouton, lu sans bloquer l'affichage
      const later = fetchMock.mock.calls.slice(requestsBefore).map(([url]) => url)
      expect(later.filter((url) => url !== '/api/glossary/flashcards')).toEqual([])
    })
  }

  it('a tap keeps the tooltip open, the term is added to the flashcards in one click, Escape closes', async () => {
    await mountHost()
    const mark = wrapper.get('[data-test="glossary-mark-token"]')
    await mark.trigger('click')
    await flushPromises()
    await mark.trigger('mouseout') // épinglée : reste ouverte
    expect(tooltip.pinned).toBe(true)
    await wrapper.get('[data-test="glossary-tooltip-add-token"]').trigger('click')
    await flushPromises()
    const post = fetchMock.mock.calls.find(([u, o]) => u === '/api/glossary/flashcards' && o.method === 'POST')
    expect(JSON.parse(post[1].body)).toEqual({ term: 'token' })
    expect(wrapper.get('[data-test="glossary-tooltip-added-token"]').text()).toContain('In my flashcards')

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }))
    await nextTick()
    expect(wrapper.find('[data-test="glossary-tooltip"]').exists()).toBe(false)
    expect(document.activeElement).toBe(mark.element) // focus rendu au terme, sans rouvrir

    await mark.trigger('click')
    expect(wrapper.find('[data-test="glossary-tooltip"]').exists()).toBe(true)
    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true })) // tap ailleurs
    await nextTick()
    expect(wrapper.find('[data-test="glossary-tooltip"]').exists()).toBe(false)
  })

  it('opens from the keyboard with the focus on the add button, and shows a retry on failure', async () => {
    fetchMock.mockImplementation((url, options = {}) => (options.method === 'POST'
      ? jsonResponse(500, { code: 'INTERNAL_ERROR', errors: {} })
      : jsonResponse(200, { termIds: [] })))
    await mountHost()
    const mark = wrapper.get('[data-test="glossary-mark-neural-network"]')
    await mark.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(document.activeElement?.dataset.test).toBe('glossary-tooltip-add-neural-network')
    await wrapper.get('[data-test="glossary-tooltip-add-neural-network"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="glossary-tooltip-add-error-neural-network"]').text()).toBe('The term could not be added. Try again.')
    expect(wrapper.find('[data-test="glossary-tooltip-add-neural-network"]').exists()).toBe(true)
  })

  it('shows an already added term as such and speaks the interface language around the English definition', async () => {
    fetchMock.mockImplementation(() => jsonResponse(200, { termIds: ['token'] }))
    setLocale('fr')
    await mountHost()
    await wrapper.get('[data-test="glossary-mark-token"]').trigger('focusin')
    await flushPromises()
    expect(wrapper.get('[data-test="glossary-tooltip-added-token"]').text()).toContain('Dans mes flashcards')
    expect(wrapper.get('[data-test="glossary-tooltip-french"]').text()).toBe('En français : jeton')
    expect(wrapper.get('[data-test="glossary-tooltip-definition"]').text()).toBe('A piece of text.')
  })
})
