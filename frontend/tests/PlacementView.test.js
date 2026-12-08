import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { loginAs, jsonResponse, mountAt, samplePlacement, sampleQuestionnaire, sampleRoadmap, settle } from './helpers'
import { useRoadmapStore } from '../src/stores/roadmap'


async function openPlacement() {
  const mounted = await mountAt('/placement')
  await flushPromises()
  return mounted
}

async function answer(wrapper, optionId) {
  await wrapper.get(`[data-test="option-${optionId}"]`).setValue(true)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('PlacementView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('requires authentication', async () => {
    const { router } = await mountAt('/placement')
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/placement')
  })

  it('introduces the questionnaire with its number of questions and duration', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
    const { wrapper } = await openPlacement()

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/placement/questionnaire')
    expect(options.credentials).toBe('same-origin')
    expect(wrapper.get('[data-test="placement-intro"]').text()).toContain('Answer 4 short questions')
    expect(wrapper.get('[data-test="placement-intro"]').text()).toContain('about 2 minutes')
    expect(wrapper.get('[data-test="placement-intro"]').text()).toContain('deep learning')
    expect(wrapper.get('[data-test="placement-rule"]').text()).toContain('Score 80% or more on a theme')
  })

  it('can be skipped from the introduction to start with the first module', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(200, { skippedAt: '2026-12-01T10:00:00Z' }))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap({ placementSkippedAt: '2026-12-01T10:00:00Z' })))
    const { wrapper, router } = await openPlacement()
    await wrapper.get('[data-test="skip"]').trigger('click')
    await settle() // story #122 : page roadmap chargée à la demande

    expect(router.currentRoute.value.name).toBe('roadmap')
    // Seul le choix d'ignorer est enregistré, avant le chargement de la roadmap ; aucune réponse n'est envoyée.
    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual(['/api/placement/questionnaire', '/api/placement/skip', '/api/roadmap', '/api/roadmaps'])
    expect(fetchMock.mock.calls[1][1].method).toBe('POST')
    expect(fetchMock.mock.calls[1][1].credentials).toBe('same-origin')
    expect(fetchMock.mock.calls[1][1].body).toBeUndefined()
  })

  it('still goes to the roadmap when the skip cannot be recorded', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockImplementationOnce(() => Promise.reject(new TypeError('network')))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    const { wrapper, router } = await openPlacement()
    await wrapper.get('[data-test="skip"]').trigger('click')
    await settle() // story #122 : page roadmap chargée à la demande

    expect(router.currentRoute.value.name).toBe('roadmap')
  })

  it('sends the learner to the login page when the session expired while skipping', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { wrapper, router, auth } = await openPlacement()
    await wrapper.get('[data-test="skip"]').trigger('click')
    await settle() // story #122 : page roadmap chargée à la demande

    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/placement')
    expect(auth.user).toBeNull()
  })

  it('can be skipped in the middle of the questionnaire', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(200, { skippedAt: '2026-12-01T10:00:00Z' }))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    const { wrapper, router } = await openPlacement()
    await wrapper.get('[data-test="start"]').trigger('click')
    await answer(wrapper, 'llm-apps')
    await wrapper.get('[data-test="skip"]').trigger('click')
    await settle() // story #122 : page roadmap chargée à la demande

    expect(router.currentRoute.value.name).toBe('roadmap')
    // Les réponses déjà données ne sont pas envoyées : seul le choix d'ignorer est enregistré.
    const posts = fetchMock.mock.calls.filter(([, o]) => o?.method === 'POST').map(([url]) => url)
    expect(posts).toEqual(['/api/placement/skip'])
  })

  it('walks through the questions with a progress bar and back navigation', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
    const { wrapper } = await openPlacement()
    await wrapper.get('[data-test="start"]').trigger('click')

    expect(wrapper.get('[data-test="question-position"]').text()).toBe('Question 1 of 4')
    expect(wrapper.get('[data-test="question-prompt"]').text()).toBe('What is your main goal?')
    expect(wrapper.get('[data-test="placement-progress"]').attributes('aria-valuenow')).toBe('0')
    expect(wrapper.get('[data-test="next"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-test="previous"]').attributes('disabled')).toBeDefined()

    await answer(wrapper, 'llm-apps')
    expect(wrapper.get('[data-test="question-position"]').text()).toBe('Question 2 of 4')
    expect(wrapper.get('[data-test="placement-progress"]').attributes('aria-valuenow')).toBe('1')
    expect(wrapper.get('.ui-progress-fill').attributes('style')).toContain('width: 25%')

    await wrapper.get('[data-test="previous"]').trigger('click')
    expect(wrapper.get('[data-test="question-position"]').text()).toBe('Question 1 of 4')
    expect(wrapper.get('[data-test="option-llm-apps"]').element.checked).toBe(true)
  })

  it('submits the answers and shows the starting level and the courses validated by placement', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(200, samplePlacement()))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openPlacement()
    await wrapper.get('[data-test="start"]').trigger('click')

    await answer(wrapper, 'llm-apps')
    await answer(wrapper, 'three')
    await answer(wrapper, 'two-x')
    expect(wrapper.get('[data-test="next"]').text()).toBe('See my level')
    await answer(wrapper, 'idk')

    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/placement')
    expect(options.method).toBe('POST')
    expect(options.credentials).toBe('same-origin')
    expect(JSON.parse(options.body)).toEqual({
      answers: { goal: 'llm-apps', 'programming-len': 'three', 'math-derivative': 'two-x', 'dl-backprop': 'idk' }
    })
    // La roadmap est rechargée : les statuts tiennent compte des cours validés par positionnement.
    expect(fetchMock.mock.calls[2][0]).toBe('/api/roadmap')

    expect(wrapper.get('[data-test="placement-level"]').text()).toBe('Python programmer')
    expect(wrapper.get('[data-test="placement-start"]').text()).toContain('Linear Algebra')
    expect(wrapper.get('[data-test="placement-courses"]').text()).toContain('Validated by placement')
    expect(wrapper.findAll('[data-test="placement-courses"] li').map((li) => li.text())).toEqual(['Python Basics', 'Data Structures in Python'])
    expect(wrapper.get('[data-test="placement-threshold"]').text()).toContain('80% or more')
    expect(wrapper.get('[data-test="domain-programming"] [data-test="domain-mastery"]').text()).toBe('Mastered')
    expect(wrapper.get('[data-test="domain-programming"] [data-test="domain-score"]').text()).toBe('100% (3 / 3 correct answers)')
    expect(wrapper.get('[data-test="domain-math"] [data-test="domain-mastery"]').text()).toBe('To learn')
    expect(wrapper.get('[data-test="domain-math"] [data-test="domain-score"]').text()).toContain('66%')
    expect(wrapper.find('[data-test="domain-dl"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="placement-goal"]').text()).toContain('Build LLM apps')
  })

  it('shows the server error and goes back to the faulty question', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(400, { message: 'Invalid placement answers.', errors: { 'programming-len': 'Unknown answer option.' } }))
    const { wrapper } = await openPlacement()
    await wrapper.get('[data-test="start"]').trigger('click')
    for (const o of ['llm-apps', 'three', 'two-x', 'idk']) await answer(wrapper, o)

    expect(wrapper.get('[data-test="submit-error"]').text()).toBe('Invalid placement answers.')
    expect(wrapper.get('[data-test="question-position"]').text()).toBe('Question 2 of 4')
  })

  it('can take the questionnaire again from the result', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(200, samplePlacement()))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openPlacement()
    await wrapper.get('[data-test="start"]').trigger('click')
    for (const o of ['llm-apps', 'three', 'two-x', 'idk']) await answer(wrapper, o)

    await wrapper.get('[data-test="restart"]').trigger('click')
    expect(wrapper.get('[data-test="question-position"]').text()).toBe('Question 1 of 4')
    expect(wrapper.get('[data-test="placement-progress"]').attributes('aria-valuenow')).toBe('0')
  })

  it('returns to the login page when the session is rejected', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { router, auth } = await openPlacement()
    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.user).toBeNull()
  })

  it('takes the questionnaire of another roadmap with ?roadmap= and shows that roadmap afterwards', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(200, samplePlacement()))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap({ id: 'data', title: 'Data Roadmap' })))
    const { wrapper } = await mountAt('/placement?roadmap=data')
    await flushPromises()
    expect(fetchMock.mock.calls[0][0]).toBe('/api/placement/questionnaire?roadmapId=data')

    await wrapper.get('[data-test="start"]').trigger('click')
    for (const option of ['llm-apps', 'three', 'two-x', 'idk']) await answer(wrapper, option)

    expect(fetchMock.mock.calls[1][0]).toBe('/api/placement?roadmapId=data')
    expect(fetchMock.mock.calls[1][1].method).toBe('POST')
    // La roadmap concernée devient la roadmap affichée.
    expect(fetchMock.mock.calls[2][0]).toBe('/api/roadmap?roadmapId=data')
    expect(useRoadmapStore().selectedId).toBe('data')
    expect(localStorage.getItem('learnai.roadmap')).toBe('data')
  })

  it('skips the questionnaire of the roadmap given in the URL', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(200, { skippedAt: '2026-12-01T10:00:00Z' }))
      .mockReturnValue(jsonResponse(200, sampleRoadmap({ id: 'data' })))
    const { wrapper, router } = await mountAt('/placement?roadmap=data')
    await flushPromises()
    await wrapper.get('[data-test="skip"]').trigger('click')
    await settle() // story #122 : page roadmap chargée à la demande

    expect(fetchMock.mock.calls[1][0]).toBe('/api/placement/skip?roadmapId=data')
    expect(router.currentRoute.value.name).toBe('roadmap')
    expect(fetchMock.mock.calls[2][0]).toBe('/api/roadmap?roadmapId=data')
  })
})
