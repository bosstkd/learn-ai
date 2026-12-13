// Story #132 : révision des flashcards dans la langue affichée (même identifiant, textes par langue, repli anglais
// signalé), changement de langue en pleine séance sans perte d'état ni nouvelle séance, et liens d'email `?lang=`.
// Serveur simulé : textes selon l'en-tête X-Content-Language.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleRoadmap, settle } from './helpers'
import { CONTENT_LANGUAGE_HEADER } from '../src/services/api'
import { cardIds, mergeLocalization, withCardTexts } from '../src/reviewLanguage'
import { currentLocale, setLocale } from '../src/i18n'

const ENGLISH_ONLY = 'Contenu disponible en anglais uniquement'
const TEXTS = {
  en: { course: 'Python Basics', types: ['What is the type of `3.0`?', 'float', 'A decimal point makes a float.'] },
  fr: { course: 'Les bases de Python', types: ['Quel est le type de `3.0` ?', 'float', 'Un point décimal donne un float.'] }
}
// la carte « range » n'a pas de variante française : anglais servi, signalé
const RANGE = ['Which values does `range(3)` produce?', '0, 1, 2', 'range(n) stops before n.']
const INTERVALS = { AGAIN: 1, HARD: 15, GOOD: 15, EASY: 15 }

const languageOf = (options = {}) => options.headers?.[CONTENT_LANGUAGE_HEADER] ?? 'en'
const report = (language) => ({
  language, fields: 6,
  fallbackFields: language === 'fr' ? ['card:python-basics:range.front', 'card:python-basics:range.back', 'card:python-basics:range.explanation'] : [],
  fallback: language === 'fr'
})

function textsIn(lang) {
  const t = TEXTS[lang]
  return [
    { id: 'python-basics:types', courseId: 'python-basics', courseTitle: t.course, front: t.types[0], back: t.types[1], explanation: t.types[2] },
    { id: 'python-basics:range', courseId: 'python-basics', courseTitle: t.course, front: RANGE[0], back: RANGE[1], explanation: RANGE[2] }
  ]
}

function dueIn(lang) {
  return {
    roadmapId: 'ai-engineer', dueCount: 2, newCount: 1, validatedCourses: 1, secondsPerCard: 25, sessionId: 'session-1',
    newLaterCount: 0, newPerDay: 20, localization: report(lang),
    cards: textsIn(lang).map((c, i) => ({
      ...c, isNew: i === 1, state: null, nextIntervals: INTERVALS, repeat: false
    }))
  }
}

function serve(fetchMock) {
  fetchMock.mockImplementation((url, options = {}) => {
    const lang = languageOf(options)
    if (url === '/api/me/locale') return jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: JSON.parse(options.body).locale })
    if (url === '/api/reviews/due') return jsonResponse(200, dueIn(lang))
    if (url.startsWith('/api/reviews/cards?')) {
      const ids = decodeURIComponent(url.split('ids=')[1]).split(',')
      return jsonResponse(200, { roadmapId: 'ai-engineer', cards: textsIn(lang).filter((c) => ids.includes(c.id)), localization: report(lang) })
    }
    if (url.startsWith('/api/reviews/') && options.method === 'POST') {
      return jsonResponse(200, { cardId: url.split('/').pop(), rating: 'GOOD', repetitions: 1, intervalDays: 1, repeatToday: false, card: null })
    }
    if (url.startsWith('/api/roadmap')) return jsonResponse(200, sampleRoadmap())
    return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
  })
}

const calls = (fetchMock, prefix) => fetchMock.mock.calls.filter(([u]) => u.startsWith(prefix))
const mounted = []

async function open(path = '/reviews') {
  const m = await mountAt(path)
  mounted.push(m.wrapper)
  await flushPromises()
  await settle()
  return m
}

describe('reviewLanguage (pure)', () => {
  it('replaces only the texts of the cards, keeping ids, order, state and intervals', () => {
    const cards = [
      { id: 'a', courseTitle: 'A', front: 'f', back: 'b', explanation: 'e', state: { dueAt: 'x' }, nextIntervals: INTERVALS, isNew: false },
      { id: 'b', front: 'g', back: 'h', isNew: true },
      { id: 'a', front: 'f', back: 'b', repeat: true }
    ]
    const next = withCardTexts(cards, [{ id: 'a', courseTitle: 'AA', front: 'F', back: 'B', explanation: 'E' }])
    expect(next.map((c) => c.id)).toEqual(['a', 'b', 'a'])
    expect(next[0]).toEqual({ ...cards[0], courseTitle: 'AA', front: 'F', back: 'B', explanation: 'E' })
    expect(next[1]).toBe(cards[1])
    expect(next[2].repeat).toBe(true)
    expect(next[2].front).toBe('F')
    expect(cardIds(cards)).toEqual(['a', 'b'])
  })

  it('merges the fallback report of a repeated card', () => {
    expect(mergeLocalization({ language: 'fr', fallbackFields: ['card:a.front'] }, { language: 'fr', fallbackFields: ['card:b.back', 'card:a.front'] }))
      .toEqual({ language: 'fr', fallbackFields: ['card:a.front', 'card:b.back'], fallback: true })
    expect(mergeLocalization(null, { language: 'en', fallbackFields: [] }).language).toBe('en')
    expect(mergeLocalization({ language: 'fr' }, undefined)).toEqual({ language: 'fr' })
  })
})

describe('bilingual flashcard review', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    loginAs()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    serve(fetchMock)
  })

  afterEach(() => {
    mounted.splice(0).forEach((w) => w.unmount())
    vi.unstubAllGlobals()
  })

  it('shows the French texts with French selected and the English ones with English selected', async () => {
    setLocale('fr')
    const { wrapper } = await open()
    expect(languageOf(calls(fetchMock, '/api/reviews/due')[0][1])).toBe('fr')
    expect(wrapper.get('[data-test="card-front"]').text()).toContain('Quel est le type de')
    expect(wrapper.get('[data-test="card-front"] [lang]').attributes('lang')).toBe('fr')
    expect(wrapper.get('[data-test="card-course"]').attributes('lang')).toBe('fr')
    expect(wrapper.find('[data-test="content-fallback"]').exists()).toBe(false)
    wrapper.unmount()
    mounted.splice(0)

    setLocale('en')
    const en = await open()
    expect(languageOf(calls(fetchMock, '/api/reviews/due')[1][1])).toBe('en')
    expect(en.wrapper.get('[data-test="card-front"]').text()).toContain('What is the type of')
    expect(en.wrapper.get('[data-test="card-front"] [lang]').attributes('lang')).toBe('en')
  })

  it('marks a card without French variant as available in English only', async () => {
    setLocale('fr')
    const { wrapper } = await open()
    await wrapper.get('[data-test="show-answer"]').trigger('click')
    await wrapper.get('[data-test="rate-good"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="card-front"]').text()).toContain('range(3)')
    expect(wrapper.get('[data-test="content-fallback"]').text()).toBe(ENGLISH_ONLY)
    expect(wrapper.get('[data-test="card-front"] [lang]').attributes('lang')).toBe('en')
  })

  it('switching language mid-session only reloads the texts: same card, same face, same intervals, no new session', async () => {
    setLocale('fr')
    const { wrapper } = await open()
    await wrapper.get('[data-test="show-answer"]').trigger('click')
    const intervals = wrapper.get('[data-test="interval-good"]').text()

    await wrapper.get('[data-test="language-en"]').trigger('click')
    await flushPromises()
    await settle()

    expect(calls(fetchMock, '/api/reviews/due')).toHaveLength(1)
    const textCalls = calls(fetchMock, '/api/reviews/cards?')
    expect(textCalls).toHaveLength(1)
    expect(textCalls[0][1].method).toBe('GET')
    expect(languageOf(textCalls[0][1])).toBe('en')
    expect(calls(fetchMock, '/api/reviews/').filter(([, o]) => o.method === 'POST')).toHaveLength(0)
    expect(wrapper.get('[data-test="card-flip"]').attributes('data-flipped')).toBe('true')
    expect(wrapper.get('[data-test="card-question"]').text()).toContain('What is the type of')
    expect(wrapper.get('[data-test="card-explanation"]').text()).toContain('A decimal point')
    expect(wrapper.get('[data-test="reviews-progress"]').text()).toContain('1')
    expect(wrapper.get('[data-test="interval-good"]').text()).not.toBe('')
    expect(wrapper.get('[data-test="interval-good"]').text()).not.toBe(intervals) // même valeur, libellé anglais
    expect(wrapper.get('[data-test="interval-good"]').text()).toContain('15')

    // la note suivante vise la même carte
    await wrapper.get('[data-test="rate-good"]').trigger('click')
    await flushPromises()
    const posts = calls(fetchMock, '/api/reviews/').filter(([, o]) => o.method === 'POST')
    expect(posts.map(([u]) => u)).toEqual([`/api/reviews/${encodeURIComponent('python-basics:types')}`])
  })
})

describe('email links carrying the language of the account', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    serve(fetchMock)
  })

  afterEach(() => {
    mounted.splice(0).forEach((w) => w.unmount())
    vi.unstubAllGlobals()
  })

  it('a French account link opens the content in French and drops the parameter', async () => {
    loginAs({ id: 'u1', email: 'ada@example.com', locale: null })
    const { router, wrapper } = await open('/reviews?lang=fr')
    expect(currentLocale()).toBe('fr')
    expect(router.currentRoute.value.fullPath).toBe('/reviews')
    expect(languageOf(calls(fetchMock, '/api/reviews/due')[0][1])).toBe('fr')
    expect(wrapper.get('[data-test="card-front"]').text()).toContain('Quel est le type de')
    expect(calls(fetchMock, '/api/me/locale')).toHaveLength(0) // pas un choix : rien enregistré
  })

  it('an English account link opens the content in English even if the browser was left in French', async () => {
    setLocale('fr')
    localStorage.setItem('learnai.locale', 'fr')
    loginAs({ id: 'u1', email: 'bob@example.com', locale: null })
    const { wrapper } = await open('/reviews?lang=en')
    expect(currentLocale()).toBe('en')
    expect(languageOf(calls(fetchMock, '/api/reviews/due')[0][1])).toBe('en')
    expect(wrapper.get('[data-test="card-front"]').text()).toContain('What is the type of')
  })

  it('a visitor lands on the login page in the language of the link, the token and target kept', async () => {
    const { router } = await open('/reviews?lang=fr')
    expect(currentLocale()).toBe('fr')
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/reviews')

    const reset = await open('/reset-password?token=abc&lang=en')
    expect(currentLocale()).toBe('en')
    expect(reset.router.currentRoute.value.query).toEqual({ token: 'abc' })
  })

  it('the profile language of a signed-in account wins over the link', async () => {
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'en' })
    await open('/reviews?lang=fr')
    expect(currentLocale()).toBe('en')
  })
})
