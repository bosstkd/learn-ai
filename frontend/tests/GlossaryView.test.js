// Story #142 : écran Glossaire : liste complète de l'API, recherche en anglais ou en français (casse, accents,
// tirets), définitions dans la langue affichée (attribut lang, mention de repli), rechargement au changement de
// langue sans perdre la recherche, erreur + réessayer. Serveur simulé : textes selon l'en-tête X-Content-Language.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, settle } from './helpers'
import { CONTENT_LANGUAGE_HEADER } from '../src/services/api'
import { filterGlossary, foldTerm } from '../src/glossarySearch'
import { setLocale } from '../src/i18n'
import { resetGlossaryState } from '../src/glossaryTooltip'

const DEFINITIONS = {
  'gradient-descent': { en: 'An optimisation method.', fr: "Méthode d'optimisation." },
  'neural-network': { en: 'A model made of layers.', fr: 'Modèle composé de couches.' },
  token: { en: 'A piece of text.', fr: null }
}
const TERMS = [
  { id: 'gradient-descent', term: 'gradient descent', englishForms: ['gradient descent'], frenchTerm: 'descente de gradient' },
  { id: 'neural-network', term: 'neural network', englishForms: ['neural network', 'neural net'], frenchTerm: 'réseau de neurones' },
  { id: 'token', term: 'token', englishForms: ['token'], frenchTerm: 'jeton' }
]
const languageOf = (options = {}) => options.headers?.[CONTENT_LANGUAGE_HEADER] ?? 'en'

function glossaryIn(lang) {
  const fallbackFields = lang === 'fr' ? ['glossary:token.definition'] : []
  return {
    query: '', total: TERMS.length,
    terms: TERMS.map((t) => ({ ...t, definition: DEFINITIONS[t.id][lang] ?? DEFINITIONS[t.id].en })),
    localization: { language: lang, fields: 3, fallbackFields, fallback: fallbackFields.length > 0 }
  }
}

let removeFails = false
const mounted = []
async function open(path = '/glossary') {
  const m = await mountAt(path)
  mounted.push(m.wrapper)
  await flushPromises()
  await settle()
  return m
}
const glossaryCalls = (fetchMock) => fetchMock.mock.calls.filter(([u]) => u === '/api/glossary')
const shownIds = (wrapper) => wrapper.findAll('[data-test^="glossary-term-"]').map((w) => w.attributes('data-test').slice('glossary-term-'.length))

describe('glossarySearch (pure)', () => {
  it('matches English and French forms ignoring case, accents and hyphens, exact matches first', () => {
    expect(foldTerm('  Réseau-de   Neurones ')).toBe('reseau de neurones')
    expect(filterGlossary(TERMS, '').map((t) => t.id)).toEqual(['gradient-descent', 'neural-network', 'token'])
    expect(filterGlossary(TERMS, 'RESEAU').map((t) => t.id)).toEqual(['neural-network'])
    expect(filterGlossary(TERMS, 'neural nets').map((t) => t.id)).toEqual(['neural-network'])
    expect(filterGlossary(TERMS, 'jeton').map((t) => t.id)).toEqual(['token'])
    expect(filterGlossary(TERMS, 'gradient').map((t) => t.id)).toEqual(['gradient-descent'])
    expect(filterGlossary(TERMS, 'zzz')).toEqual([])
    const ranked = [{ id: 'b', term: 'test set' }, { id: 'c', term: 'attest' }, { id: 'a', term: 'test' }]
    expect(filterGlossary(ranked, 'test').map((t) => t.id)).toEqual(['a', 'b', 'c'])
  })
})

describe('GlossaryView', () => {
  let fetchMock

  beforeEach(() => {
    removeFails = false
    localStorage.clear()
    loginAs()
    fetchMock = vi.fn((url, options = {}) => {
      if (url === '/api/me/locale') return jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: JSON.parse(options.body).locale })
      if (url === '/api/glossary') return jsonResponse(200, glossaryIn(languageOf(options)))
      if (url === '/api/glossary/flashcards' && options.method === 'POST') {
        const term = JSON.parse(options.body).term
        return jsonResponse(201, { termId: term, cardId: `glossary:${term}`, added: true })
      }
      if (url.startsWith('/api/glossary/flashcards/') && options.method === 'DELETE') {
        if (removeFails) return jsonResponse(500, {})
        const term = url.slice('/api/glossary/flashcards/'.length)
        return jsonResponse(200, { termId: term, cardId: `glossary:${term}`, removed: true })
      }
      if (url === '/api/glossary/flashcards') return jsonResponse(200, { termIds: ['token'] })
      return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
    })
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    mounted.splice(0).forEach((w) => w.unmount())
    resetGlossaryState()
    vi.unstubAllGlobals()
  })

  it('lists every term with its English reference, French equivalent and definition, and filters them', async () => {
    const { wrapper } = await open()
    expect(wrapper.get('[data-test="glossary-heading"]').text()).toBe('Glossary')
    expect(shownIds(wrapper)).toEqual(['gradient-descent', 'neural-network', 'token'])
    expect(wrapper.get('[data-test="glossary-count"]').text()).toBe('3 terms')
    expect(wrapper.get('[data-test="glossary-english-neural-network"]').attributes('lang')).toBe('en')
    expect(wrapper.get('[data-test="glossary-french-neural-network"]').text()).toBe('réseau de neurones')
    expect(wrapper.get('[data-test="glossary-definition-neural-network"]').text()).toBe('A model made of layers.')
    expect(wrapper.get('[data-test="glossary-definition-neural-network"]').attributes('lang')).toBe('en')
    expect(wrapper.find('[data-test="content-fallback"]').exists()).toBe(false)

    await wrapper.get('[data-test="glossary-search"]').setValue('Réseau')
    expect(shownIds(wrapper)).toEqual(['neural-network'])
    expect(wrapper.get('[data-test="glossary-count"]').text()).toBe('1 term')
    await wrapper.get('[data-test="glossary-search"]').setValue('quantum banana')
    expect(wrapper.get('[data-test="glossary-empty"]').text()).toBe('No term matches your search.')
    expect(glossaryCalls(fetchMock)).toHaveLength(1) // filtré dans le navigateur
  })

  it('pre-fills the search from ?q=', async () => {
    const { wrapper } = await open('/glossary?q=token')
    expect(wrapper.get('[data-test="glossary-search"]').element.value).toBe('token')
    expect(shownIds(wrapper)).toEqual(['token'])
  })

  it('serves the definitions in the displayed language, marks English fallbacks and reloads them on a switch', async () => {
    setLocale('fr')
    const { wrapper } = await open()
    expect(languageOf(glossaryCalls(fetchMock)[0][1])).toBe('fr')
    expect(wrapper.get('[data-test="glossary-heading"]').text()).toBe('Glossaire')
    expect(wrapper.get('[data-test="glossary-definition-neural-network"]').text()).toBe('Modèle composé de couches.')
    expect(wrapper.get('[data-test="glossary-definition-neural-network"]').attributes('lang')).toBe('fr')
    // définition absente en français : servie en anglais, marquée
    expect(wrapper.get('[data-test="glossary-definition-token"]').attributes('lang')).toBe('en')
    expect(wrapper.get('[data-test="glossary-term-token"] [data-test="content-fallback"]').exists()).toBe(true)
    expect(wrapper.findAll('[data-test="content-fallback"]')).toHaveLength(1)

    await wrapper.get('[data-test="glossary-search"]').setValue('neural')
    await wrapper.get('[data-test="language-en"]').trigger('click')
    await flushPromises()
    await settle()
    expect(glossaryCalls(fetchMock)).toHaveLength(2)
    expect(languageOf(glossaryCalls(fetchMock)[1][1])).toBe('en')
    expect(wrapper.get('[data-test="glossary-search"]').element.value).toBe('neural')
    expect(shownIds(wrapper)).toEqual(['neural-network'])
    expect(wrapper.get('[data-test="glossary-definition-neural-network"]').text()).toBe('A model made of layers.')
  })

  it('shows an error with a retry when the glossary cannot be loaded', async () => {
    fetchMock.mockImplementationOnce(() => jsonResponse(500, { code: 'INTERNAL_ERROR', message: 'Boom', errors: {} }))
    const { wrapper } = await open()
    expect(wrapper.get('[data-test="glossary-error"]').exists()).toBe(true)
    await wrapper.get('[data-test="glossary-retry"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="glossary-error"]').exists()).toBe(false)
    expect(shownIds(wrapper)).toHaveLength(3)
  })

  // Story #60 : liste alphabétique (ordre du serveur gardé) et ajout d'un terme aux flashcards en un clic.
  it('keeps the alphabetical order and adds a term to my flashcards in one click', async () => {
    const { wrapper } = await open()
    expect(shownIds(wrapper)).toEqual([...shownIds(wrapper)].sort())
    expect(wrapper.get('[data-test="glossary-added-token"]').text()).toContain('In my flashcards')
    expect(wrapper.find('[data-test="glossary-add-token"]').exists()).toBe(false)
    const add = wrapper.get('[data-test="glossary-add-neural-network"]')
    expect(add.attributes('aria-label')).toBe('Add to my flashcards: neural network')
    await add.trigger('click')
    await flushPromises()
    const posts = fetchMock.mock.calls.filter(([u, o]) => u === '/api/glossary/flashcards' && o.method === 'POST')
    expect(posts.map(([, o]) => JSON.parse(o.body))).toEqual([{ term: 'neural-network' }])
    expect(wrapper.get('[data-test="glossary-added-neural-network"]').text()).toContain('In my flashcards')
  })

  // Story #145 : un terme ajouté se retire en un clic (échec : message, terme gardé), puis peut être rajouté.
  it('removes a term from my flashcards in one click and offers to add it again', async () => {
    removeFails = true
    const { wrapper } = await open()
    const remove = wrapper.get('[data-test="glossary-add-remove-token"]')
    expect(remove.attributes('aria-label')).toBe('Remove from my flashcards: token')
    await remove.trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="glossary-add-remove-error-token"]').text()).toContain('could not be removed')
    expect(wrapper.find('[data-test="glossary-added-token"]').exists()).toBe(true)
    removeFails = false
    await wrapper.get('[data-test="glossary-add-remove-token"]').trigger('click')
    await flushPromises()
    const deletes = fetchMock.mock.calls.filter(([, o]) => o?.method === 'DELETE').map(([u]) => u)
    expect(deletes).toEqual(['/api/glossary/flashcards/token', '/api/glossary/flashcards/token'])
    expect(wrapper.find('[data-test="glossary-added-token"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="glossary-add-remove-error-token"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="glossary-add-token"]').text()).toContain('Add to my flashcards')
  })
})
