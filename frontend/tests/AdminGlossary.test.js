// Story #145 : glossaire modifiable en ligne (administration) : chargé au clic, provenance de chaque terme,
// recherche anglais/français, ajout, modification, erreurs par champ, retrait d'un terme ajouté et retour au fichier.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import AdminGlossary from '../src/components/AdminGlossary.vue'
import { glossaryForms } from '../src/components/adminContent'
import { jsonResponse } from './helpers'

const TOKEN = { id: 'token', term: 'token', englishForms: ['token'], frenchForms: ['jeton'], definitionEn: 'A piece of text.', definitionFr: 'Morceau de texte.', origin: 'FILE', shipped: true }
const EDITED = { id: 'epoch', term: 'epoch', englishForms: ['epoch'], frenchForms: ['époque'], definitionEn: 'One pass.', definitionFr: null, origin: 'EDITED', shipped: true }
const ONLINE = { id: 'perplexity', term: 'perplexity', englishForms: ['perplexity'], frenchForms: ['perplexité'], definitionEn: 'A measure.', definitionFr: 'Une mesure.', origin: 'ONLINE', shipped: false }

describe('AdminGlossary', () => {
  let fetchMock
  let terms
  let wrapper

  beforeEach(() => {
    terms = [EDITED, ONLINE, TOKEN]
    fetchMock = vi.fn((url, options = {}) => {
      const method = options.method ?? 'GET'
      if (url === '/api/admin/glossary' && method === 'GET') return jsonResponse(200, { total: terms.length, terms })
      if (url === '/api/admin/glossary' && method === 'POST') {
        const body = JSON.parse(options.body)
        if (body.englishForms[0] === 'token') {
          return jsonResponse(400, { code: 'GLOSSARY_INVALID_TERM', message: 'Invalid glossary term.', errors: { englishForms: 'x' }, fieldCodes: { englishForms: 'GLOSSARY_TERM_EXISTS' } })
        }
        const created = { ...ONLINE, id: 'tensor-core', term: body.englishForms[0], englishForms: body.englishForms, frenchForms: body.frenchForms }
        terms = [...terms, created]
        return jsonResponse(201, created)
      }
      if (url === '/api/admin/glossary/token' && method === 'PUT') {
        const body = JSON.parse(options.body)
        terms = terms.map((x) => (x.id === 'token' ? { ...x, ...body, origin: 'EDITED' } : x))
        return jsonResponse(200, { ...TOKEN, ...body, origin: 'EDITED' })
      }
      if (url === '/api/admin/glossary/perplexity' && method === 'DELETE') {
        terms = terms.filter((x) => x.id !== 'perplexity')
        return Promise.resolve(new Response(null, { status: 204 }))
      }
      if (url === '/api/admin/glossary/epoch' && method === 'DELETE') {
        terms = terms.map((x) => (x.id === 'epoch' ? { ...x, origin: 'FILE' } : x))
        return jsonResponse(200, { ...EDITED, origin: 'FILE' })
      }
      return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
    })
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.unstubAllGlobals()
  })

  async function open() {
    wrapper = mount(AdminGlossary)
    expect(fetchMock).not.toHaveBeenCalled() // chargé au clic seulement
    await wrapper.get('[data-test="glossary-admin-load"]').trigger('click')
    await flushPromises()
  }

  const calls = (method) => fetchMock.mock.calls.filter(([, o]) => (o?.method ?? 'GET') === method)

  it('splits forms one per line (pure)', () => {
    expect(glossaryForms(' token \n\n tokens\n')).toEqual(['token', 'tokens'])
    expect(glossaryForms(null)).toEqual([])
  })

  it('lists every served term with its origin, only removable when added or edited online, and filters them', async () => {
    await open()
    expect(wrapper.get('[data-test="glossary-admin-count"]').text()).toBe('3 terms')
    expect(wrapper.get('[data-test="glossary-admin-origin-token"]').text()).toBe('Shipped')
    expect(wrapper.get('[data-test="glossary-admin-origin-epoch"]').text()).toBe('Edited online')
    expect(wrapper.get('[data-test="glossary-admin-origin-perplexity"]').text()).toBe('Added online')
    expect(wrapper.find('[data-test="glossary-admin-remove-token"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="glossary-admin-remove-epoch"]').text()).toBe('Back to the file')
    expect(wrapper.get('[data-test="glossary-admin-remove-perplexity"]').text()).toBe('Remove')
    expect(wrapper.find('[data-test="glossary-admin-fr-missing-epoch"]').exists()).toBe(true)
    await wrapper.get('[data-test="glossary-admin-search"]').setValue('jeton')
    expect(wrapper.findAll('[data-test^="glossary-admin-term-"]').map((w) => w.attributes('data-test'))).toEqual(['glossary-admin-term-token'])
  })

  it('adds a term, shows field errors from the server, and edits a shipped term', async () => {
    await open()
    await wrapper.get('[data-test="glossary-admin-new"]').trigger('click')
    await wrapper.get('[data-test="glossary-admin-english"]').setValue('token')
    await wrapper.get('[data-test="glossary-admin-french"]').setValue('jeton')
    await wrapper.get('[data-test="glossary-admin-definition-en"]').setValue('Again.')
    await wrapper.get('[data-test="glossary-admin-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="glossary-admin-english-error"]').text()).toBe('This term is already in the glossary.')
    await wrapper.get('[data-test="glossary-admin-english"]').setValue('tensor core\ntensor cores')
    await wrapper.get('[data-test="glossary-admin-form"]').trigger('submit')
    await flushPromises()
    expect(JSON.parse(calls('POST').at(-1)[1].body)).toEqual({ englishForms: ['tensor core', 'tensor cores'], frenchForms: ['jeton'], definitionEn: 'Again.', definitionFr: '' })
    expect(wrapper.get('[data-test="glossary-admin-saved"]').text()).toContain('tensor core')
    expect(wrapper.find('[data-test="glossary-admin-form"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="glossary-admin-count"]').text()).toBe('4 terms')

    await wrapper.get('[data-test="glossary-admin-edit-token"]').trigger('click')
    expect(wrapper.get('[data-test="glossary-admin-english"]').element.value).toBe('token')
    await wrapper.get('[data-test="glossary-admin-definition-en"]').setValue('A unit of text.')
    await wrapper.get('[data-test="glossary-admin-form"]').trigger('submit')
    await flushPromises()
    expect(calls('PUT').map(([u]) => u)).toEqual(['/api/admin/glossary/token'])
    expect(wrapper.get('[data-test="glossary-admin-origin-token"]').text()).toBe('Edited online')
  })

  it('removes a term added online and reverts an edited shipped term to its file', async () => {
    await open()
    await wrapper.get('[data-test="glossary-admin-remove-perplexity"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="glossary-admin-term-perplexity"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="glossary-admin-saved"]').text()).toContain('removed')
    await wrapper.get('[data-test="glossary-admin-remove-epoch"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="glossary-admin-origin-epoch"]').text()).toBe('Shipped')
    expect(calls('DELETE').map(([u]) => u)).toEqual(['/api/admin/glossary/perplexity', '/api/admin/glossary/epoch'])
  })

  it('story #148: an online entry awaiting review is reviewed with the full checklist, and English issues are shown', async () => {
    const PENDING = { ...ONLINE, fingerprint: 'abc123', reviewPending: true, served: false, languageIssues: ['definition of perplexity: mixed British/American spelling: [color]'] }
    terms = [EDITED, PENDING, TOKEN]
    const base = fetchMock.getMockImplementation()
    fetchMock.mockImplementation((url, options = {}) => {
      if (url === '/api/admin/glossary' && (options.method ?? 'GET') === 'GET') {
        return jsonResponse(200, { total: terms.length, terms, pendingReviews: terms.filter((x) => x.reviewPending).length, reviewRequired: true, checklist: ['french', 'meaning', 'technical-terms', 'english'] })
      }
      if (url === '/api/admin/glossary/perplexity/review' && options.method === 'PUT') {
        terms = terms.map((x) => (x.id === 'perplexity' ? { ...x, reviewPending: false, served: true, reviewedBy: 'admin@example.com' } : x))
        return jsonResponse(200, terms[1])
      }
      return base(url, options)
    })
    await open()
    expect(wrapper.get('[data-test="glossary-admin-pending"]').text()).toContain('1 online entry awaits a human review.')
    expect(wrapper.get('[data-test="glossary-admin-pending"]').text()).toContain('CONTENT_REQUIRE_HUMAN_REVIEW')
    expect(wrapper.find('[data-test="glossary-admin-review-pending-perplexity"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="glossary-admin-not-served-perplexity"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="glossary-admin-language-perplexity"]').text()).toContain('[color]')
    expect(wrapper.find('[data-test="glossary-admin-review-token"]').exists()).toBe(false)
    await wrapper.get('[data-test="glossary-admin-review-perplexity"]').trigger('click')
    const submit = wrapper.get('[data-test="glossary-admin-review-submit"]')
    expect(submit.attributes('disabled')).toBeDefined()
    for (const point of ['french', 'meaning', 'technical-terms', 'english']) {
      await wrapper.get(`[data-test="glossary-admin-check-${point}"]`).setValue(true)
    }
    expect(submit.attributes('disabled')).toBeUndefined()
    await wrapper.get('[data-test="glossary-admin-review-form"]').trigger('submit')
    await flushPromises()
    const put = calls('PUT').find(([url]) => url === '/api/admin/glossary/perplexity/review')
    expect(JSON.parse(put[1].body)).toEqual({ fingerprint: 'abc123', checked: ['french', 'meaning', 'technical-terms', 'english'] })
    expect(wrapper.get('[data-test="glossary-admin-saved"]').text()).toBe('Review of “perplexity” recorded.')
    expect(wrapper.get('[data-test="glossary-admin-reviewed-perplexity"]').text()).toBe('Reviewed by admin@example.com')
    expect(wrapper.find('[data-test="glossary-admin-pending"]').exists()).toBe(false)
  })
})
