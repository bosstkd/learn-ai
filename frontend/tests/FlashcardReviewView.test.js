import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleFlashcards, sampleRoadmap } from './helpers'
import { SELECTED_ROADMAP_KEY } from '../src/stores/roadmap'

// Story #40 : la vue écoute le clavier sur window => chaque montage est démonté après le test.
const mountedWrappers = []

async function openReviews() {
  const mounted = await mountAt('/reviews')
  mountedWrappers.push(mounted.wrapper)
  await flushPromises()
  return mounted
}

async function press(key) {
  window.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }))
  await flushPromises()
}

/** `count` cartes dues, toutes différentes (séance type de la story #40). */
function manyCards(count) {
  const [template] = sampleFlashcards().cards
  return Array.from({ length: count }, (_, i) => ({ ...template, id: `python-basics:q${i + 1}`, front: `Question ${i + 1}?` }))
}

async function reveal(wrapper) {
  await wrapper.get('[data-test="show-answer"]').trigger('click')
}

describe('FlashcardReviewView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    loginAs()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    mountedWrappers.splice(0).forEach((w) => w.unmount())
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('story #59: a card generated from a key takeaway is labelled and shows the blank, then the full point', async () => {
    const takeaway = {
      id: 'python-basics:takeaway-s3-2', courseId: 'python-basics', courseTitle: 'Python Basics',
      front: 'Control flow — A _____ loop walks any sequence.', back: 'A `for` loop walks any sequence.',
      explanation: 'Key takeaway 2 of 4 from section 3, "Control flow".',
      isNew: true, state: null, keyTakeaway: true, nextIntervals: { AGAIN: 1, HARD: 1, GOOD: 1, EASY: 1 }
    }
    fetchMock.mockReturnValue(jsonResponse(200, sampleFlashcards({ cards: [takeaway, ...sampleFlashcards().cards] })))
    const { wrapper } = await openReviews()

    expect(wrapper.get('[data-test="card-key-takeaway"]').text()).toBe('Key takeaway')
    expect(wrapper.get('[data-test="card-front"]').text()).toContain('_____')
    await reveal(wrapper)
    expect(wrapper.get('[data-test="card-back"] code').text()).toBe('for')
    expect(wrapper.get('[data-test="card-explanation"]').text()).toContain('section 3')
    for (const rating of ['again', 'hard', 'good', 'easy']) {
      expect(wrapper.find(`[data-test="rate-${rating}"]`).exists()).toBe(true)
    }
  })

  it('story #60: a card added from the glossary is labelled as a glossary term, even without a validated course', async () => {
    const term = {
      id: 'glossary:token', courseId: 'glossary', courseTitle: null, front: 'token', back: 'A piece of text.',
      explanation: 'French equivalent: jeton.', isNew: true, state: null, nextIntervals: { AGAIN: 1, HARD: 1, GOOD: 1, EASY: 1 }
    }
    fetchMock.mockReturnValue(jsonResponse(200, sampleFlashcards({ validatedCourses: 0, dueCount: 1, cards: [term] })))
    const { wrapper } = await openReviews()
    expect(wrapper.get('[data-test="card-course"]').text()).toBe('Glossary term')
    expect(wrapper.get('[data-test="card-front"]').text()).toBe('token')
    expect(wrapper.find('[data-test="reviews-no-deck"]').exists()).toBe(false)
  })

  it('story #59: an exam card carries no key takeaway label', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleFlashcards()))
    const { wrapper } = await openReviews()
    expect(wrapper.find('[data-test="card-key-takeaway"]').exists()).toBe(false)
  })

  it('shows the front of the first due card, then its back and the rating buttons', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleFlashcards()))
    const { wrapper } = await openReviews()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/reviews/due')
    expect(wrapper.get('[data-test="reviews-progress"]').text()).toContain('Card 1 of 2')
    expect(wrapper.get('[data-test="card-course"]').text()).toBe('Python Basics')
    expect(wrapper.get('[data-test="card-front"]').text()).toBe('What is the type of 3.0?')
    expect(wrapper.get('[data-test="card-front"] code').text()).toBe('3.0')
    // Recto seul : la réponse et les boutons apparaissent après « Show answer ».
    expect(wrapper.find('[data-test="card-back"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="rate-good"]').exists()).toBe(false)

    await reveal(wrapper)
    expect(wrapper.get('[data-test="card-back"]').text()).toBe('float')
    expect(wrapper.get('[data-test="card-explanation"]').text()).toBe('A decimal point makes a float.')
    expect(['again', 'hard', 'good', 'easy'].map((k) => wrapper.get(`[data-test="rate-${k}"] span`).text()))
      .toEqual(['Again', 'Hard', 'Good', 'Easy'])
    expect(['again', 'hard', 'good', 'easy'].map((k) => wrapper.get(`[data-test="interval-${k}"]`).text()))
      .toEqual(['in 1 day', 'in 15 days', 'in 15 days', 'in 15 days'])
  })

  // Story #101 : un nouveau fuseau de l'appareil n'entre en vigueur qu'au minuit suivant du fuseau actuel.
  it('tells the learner that a new device time zone only applies from the next day of the current one', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleFlashcards({
      timeZone: { zone: 'Europe/Paris', pendingZone: 'America/New_York', pendingFrom: '2026-12-04T12:00:00Z' }
    })))
    const { wrapper } = await openReviews()
    const notice = wrapper.get('[data-test="reviews-time-zone-pending"]').text()
    expect(notice).toContain('America/New_York')
    expect(notice).toContain('still follows Europe/Paris until 4 December 2026')
    expect(notice).toContain('the new time zone applies from then')
  })

  it('shows no time zone notice without a pending change', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleFlashcards({
      timeZone: { zone: 'Europe/Paris', pendingZone: null, pendingFrom: null }
    })))
    const { wrapper } = await openReviews()
    expect(wrapper.find('[data-test="reviews-time-zone-pending"]').exists()).toBe(false)
  })

  it('sends the rating, then moves to the next card and finally refreshes the dashboard', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleFlashcards()))
      .mockReturnValueOnce(jsonResponse(200, { cardId: 'python-basics:types', rating: 'GOOD', intervalDays: 15 }))
      .mockReturnValueOnce(jsonResponse(200, { cardId: 'python-basics:range', rating: 'AGAIN', intervalDays: 1 }))
      .mockReturnValue(jsonResponse(200, sampleRoadmap({ flashcardsDue: 0 })))
    const { wrapper } = await openReviews()

    await reveal(wrapper)
    await wrapper.get('[data-test="rate-good"]').trigger('click')
    await flushPromises()
    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/reviews/python-basics%3Atypes')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ rating: 'GOOD' })

    expect(wrapper.get('[data-test="reviews-progress"]').text()).toContain('Card 2 of 2')
    expect(wrapper.get('[data-test="card-new"]').text()).toBe('New')
    expect(wrapper.find('[data-test="card-back"]').exists()).toBe(false)
    await reveal(wrapper)
    await wrapper.get('[data-test="rate-again"]').trigger('click')
    await flushPromises()
    expect(JSON.parse(fetchMock.mock.calls[2][1].body)).toEqual({ rating: 'AGAIN' })

    expect(wrapper.get('[data-test="reviews-summary"]').text()).toBe('Well done: you reviewed 2 cards today.')
    expect(fetchMock.mock.calls[3][0]).toBe('/api/roadmap')
  })

  // Story #94 : SM-2 d'origine, une carte notée Again ou Hard revient en fin de séance (le jour même).
  it('brings a card rated Again back at the end of the session until it is rated Good', async () => {
    const [known, fresh] = sampleFlashcards().cards
    const repeat = { ...fresh, isNew: false, repeat: true, nextIntervals: { AGAIN: 0, HARD: 0, GOOD: 1, EASY: 1 } }
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleFlashcards()))
      .mockReturnValueOnce(jsonResponse(200, { cardId: known.id, rating: 'GOOD', repeatToday: false, card: null }))
      .mockReturnValueOnce(jsonResponse(200, { cardId: fresh.id, rating: 'AGAIN', repeatToday: true, card: repeat }))
      .mockReturnValueOnce(jsonResponse(200, { cardId: fresh.id, rating: 'GOOD', repeatToday: false, card: null }))
      .mockReturnValue(jsonResponse(200, sampleRoadmap({ flashcardsDue: 0 })))
    const { wrapper } = await openReviews()

    await reveal(wrapper)
    expect(wrapper.get('[data-test="reviews-repeat-hint"]').text()).toContain('end of this session')
    await wrapper.get('[data-test="rate-good"]').trigger('click')
    await flushPromises()
    await reveal(wrapper)
    await wrapper.get('[data-test="rate-again"]').trigger('click')
    await flushPromises()

    // La carte revient : 3e carte de la séance, marquée « Again today », intervalles « today » pour Again/Hard.
    expect(wrapper.get('[data-test="reviews-progress"]').text()).toContain('Card 3 of 3')
    expect(wrapper.get('[data-test="card-front"]').text()).toBe('Which values does range(3) produce?')
    expect(wrapper.get('[data-test="card-repeat"]').text()).toBe('Again today')
    expect(wrapper.find('[data-test="card-new"]').exists()).toBe(false)
    await reveal(wrapper)
    expect(wrapper.get('[data-test="interval-again"]').text()).toBe('today')
    expect(wrapper.get('[data-test="interval-good"]').text()).toBe('in 1 day')
    await wrapper.get('[data-test="rate-good"]').trigger('click')
    await flushPromises()

    expect(wrapper.get('[data-test="reviews-summary"]').text()).toBe('Well done: you reviewed 3 cards today.')
    expect(fetchMock.mock.calls[4][0]).toBe('/api/roadmap')
  })

  it('skips a card that is no longer due (reviewed in another tab)', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleFlashcards()))
      .mockReturnValueOnce(jsonResponse(409, { message: 'This flashcard is not due yet.', errors: {} }))
    const { wrapper } = await openReviews()

    await reveal(wrapper)
    await wrapper.get('[data-test="rate-easy"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="reviews-progress"]').text()).toContain('Card 2 of 2')
    expect(wrapper.find('[data-test="rate-error"]').exists()).toBe(false)
  })

  it('keeps the card and shows the error when the rating cannot be saved', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleFlashcards()))
      .mockReturnValueOnce(jsonResponse(500, { message: 'Server error.', errors: {} }))
    const { wrapper } = await openReviews()

    await reveal(wrapper)
    await wrapper.get('[data-test="rate-hard"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="rate-error"]').text()).toBe('Server error.')
    expect(wrapper.get('[data-test="reviews-progress"]').text()).toContain('Card 1 of 2')
  })

  it('says when nothing is due today, or when the deck is still empty', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleFlashcards({ dueCount: 0, newCount: 0, cards: [] })))
    let { wrapper } = await openReviews()
    expect(wrapper.get('[data-test="reviews-empty"]').text()).toBe('No card to review today: come back tomorrow.')
    expect(wrapper.find('[data-test="card-front"]').exists()).toBe(false)

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleFlashcards({ dueCount: 0, newCount: 0, validatedCourses: 0, cards: [] })));
    ({ wrapper } = await openReviews())
    expect(wrapper.get('[data-test="reviews-no-deck"]').exists()).toBe(true)
  })

  // Plafond journalier de nouvelles cartes : celles qui attendent sont annoncées, jamais présentées d'un coup.
  it('announces the new cards held back by the daily limit', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleFlashcards({ newLaterCount: 16, newPerDay: 20 })))
    let { wrapper } = await openReviews()
    expect(wrapper.get('[data-test="reviews-new-later"]').text())
      .toBe('16 more new cards will join your reviews in the next days (at most 20 new cards a day).')
    expect(wrapper.findAll('[data-test^="card-python"]')).toHaveLength(1)

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleFlashcards()));
    ({ wrapper } = await openReviews())
    expect(wrapper.find('[data-test="reviews-new-later"]').exists()).toBe(false)
  })

  it('reviews the cards of the chosen roadmap', async () => {
    localStorage.setItem(SELECTED_ROADMAP_KEY, 'data-roadmap')
    fetchMock.mockReturnValue(jsonResponse(200, sampleFlashcards({ roadmapId: 'data-roadmap' })))
    await openReviews()
    expect(fetchMock.mock.calls[0][0]).toBe('/api/reviews/due?roadmapId=data-roadmap')
  })

  it('shows a load error with a retry button', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(500, { message: 'Server error.', errors: {} }))
      .mockReturnValueOnce(jsonResponse(200, sampleFlashcards()))
    const { wrapper } = await openReviews()
    expect(wrapper.get('[data-test="reviews-error"]').text()).toContain('Server error.')
    await wrapper.get('[data-test="retry"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="card-front"]').exists()).toBe(true)
  })

  // Story #40 : retournement de carte.
  it('turns the card over: the front stays readable on the back with the answer, and a click on the front also turns it', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleFlashcards()))
    const { wrapper } = await openReviews()
    const flipper = wrapper.get('[data-test="card-flip"]')
    expect(flipper.attributes('data-flipped')).toBe('false')
    expect(flipper.classes()).not.toContain('is-flipped')
    expect(wrapper.find('[data-test="card-back-face"]').exists()).toBe(false)

    await wrapper.get('.flashcard-face--front').trigger('click')
    expect(flipper.attributes('data-flipped')).toBe('true')
    expect(flipper.classes()).toContain('is-flipped')
    expect(wrapper.get('.flashcard-face--front').attributes('aria-hidden')).toBe('true')
    expect(wrapper.get('[data-test="card-question"]').text()).toBe('What is the type of 3.0?')
    expect(wrapper.get('[data-test="card-back"]').text()).toBe('float')
    expect(wrapper.find('[data-test="show-answer"]').exists()).toBe(false)

    // Carte suivante : de nouveau côté recto.
    fetchMock.mockReturnValueOnce(jsonResponse(200, { cardId: 'python-basics:types', rating: 'GOOD', repeatToday: false, card: null }))
    await wrapper.get('[data-test="rate-good"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="card-flip"]').attributes('data-flipped')).toBe('false')
  })

  it('turns the card with Space or Enter and rates it with the keys 1 to 4', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleFlashcards()))
      .mockReturnValueOnce(jsonResponse(200, { cardId: 'python-basics:types', rating: 'HARD', repeatToday: false, card: null }))
      .mockReturnValueOnce(jsonResponse(200, { cardId: 'python-basics:range', rating: 'EASY', repeatToday: false, card: null }))
      .mockReturnValue(jsonResponse(200, sampleRoadmap({ flashcardsDue: 0 })))
    const { wrapper } = await openReviews()
    expect(wrapper.get('[data-test="reviews-shortcuts"]').text()).toContain('1 Again, 2 Hard, 3 Good, 4 Easy')

    // Une note avant d'avoir retourné la carte est ignorée.
    await press('3')
    expect(fetchMock).toHaveBeenCalledTimes(1)
    await press(' ')
    expect(wrapper.get('[data-test="card-back"]').text()).toBe('float')
    await press('2')
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({ rating: 'HARD' })
    expect(wrapper.get('[data-test="reviews-progress"]').text()).toContain('Card 2 of 2')

    await press('Enter')
    await press('4')
    expect(JSON.parse(fetchMock.mock.calls[2][1].body)).toEqual({ rating: 'EASY' })
    expect(wrapper.get('[data-test="reviews-summary"]').text()).toBe('Well done: you reviewed 2 cards today.')
  })

  // Story #40 : une séance de 20 cartes tient en moins de 10 minutes (estimation affichée, durée mesurée).
  it('estimates a 20-card session under 10 minutes and shows the measured session time', async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-12-07T09:00:00Z'))
    const cards = manyCards(20)
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleFlashcards({ dueCount: 20, newCount: 0, cards })))
    cards.forEach((c) => fetchMock.mockReturnValueOnce(jsonResponse(200, { cardId: c.id, rating: 'GOOD', repeatToday: false, card: null })))
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({ flashcardsDue: 0 })))
    const { wrapper } = await openReviews()
    expect(wrapper.get('[data-test="reviews-estimate"]').text()).toBe('20 cards to review: about 9 min.')

    // Deux touches par carte ; 24 s par carte en moyenne.
    for (let i = 0; i < 20; i += 1) {
      expect(wrapper.get('[data-test="card-front"]').text()).toBe(`Question ${i + 1}?`)
      vi.setSystemTime(Date.now() + 24_000)
      await press(' ')
      await press('3')
    }
    const posts = fetchMock.mock.calls.filter(([, o]) => o?.method === 'POST')
    expect(posts.filter(([url]) => url.startsWith('/api/reviews/') && !url.endsWith('/sessions'))).toHaveLength(20)
    expect(wrapper.get('[data-test="reviews-summary"]').text()).toBe('Well done: you reviewed 20 cards today.')
    expect(wrapper.get('[data-test="reviews-duration"]').text()).toBe('Session time: 8 min 00 s.')
    expect(wrapper.find('[data-test="reviews-estimate"]').exists()).toBe(false)
    // Story #125/#126 : la séance ouverte par le serveur est enregistrée une fois, à la fin ; le navigateur ne
    // déclare ni durée ni nombre de cartes (mesurés par le serveur).
    const sessions = posts.filter(([url]) => url === '/api/reviews/sessions')
    expect(sessions).toHaveLength(1)
    expect(JSON.parse(sessions[0][1].body)).toEqual({ sessionId: 'session-1' })
  })

  it('estimates the session with the budget per card measured by the server (story #125)', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleFlashcards({
      dueCount: 20, newCount: 0, cards: manyCards(20), secondsPerCard: 40, secondsPerCardMeasured: true
    })))
    const { wrapper } = await openReviews()
    expect(wrapper.get('[data-test="reviews-estimate"]').text()).toBe('20 cards to review: about 14 min.')
  })

  it('records nothing when the server opened no session', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleFlashcards({ sessionId: null })))
      .mockReturnValueOnce(jsonResponse(200, { cardId: 'python-basics:types', rating: 'GOOD', repeatToday: false, card: null }))
      .mockReturnValueOnce(jsonResponse(200, { cardId: 'python-basics:range', rating: 'GOOD', repeatToday: false, card: null }))
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({ flashcardsDue: 0 })))
    const { wrapper } = await openReviews()
    for (let i = 0; i < 2; i += 1) {
      await wrapper.get('[data-test="show-answer"]').trigger('click')
      await wrapper.get('[data-test="rate-good"]').trigger('click')
      await flushPromises()
    }
    expect(wrapper.find('[data-test="reviews-summary"]').exists()).toBe(true)
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/reviews/sessions')).toHaveLength(0)
  })

  it('does not record a session in which no card was rated', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleFlashcards({ dueCount: 0, newCount: 0, cards: [] })))
    await openReviews()
    expect(fetchMock.mock.calls.filter(([url]) => url === '/api/reviews/sessions')).toHaveLength(0)
  })
})
