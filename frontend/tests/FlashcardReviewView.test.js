import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleFlashcards, sampleRoadmap } from './helpers'
import { SELECTED_ROADMAP_KEY } from '../src/stores/roadmap'

async function openReviews() {
  const mounted = await mountAt('/reviews')
  await flushPromises()
  return mounted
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

  afterEach(() => vi.unstubAllGlobals())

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
})
