import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { fakeJwt, jsonResponse, mountAt, samplePlacement, sampleQuestionnaire, sampleRoadmap } from './helpers'

function loginAs(token = fakeJwt()) {
  localStorage.setItem('learnai.session', JSON.stringify({ token, user: { id: 'u1', email: 'ada@example.com' } }))
  return token
}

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
    const token = loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
    const { wrapper } = await openPlacement()

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/placement/questionnaire')
    expect(options.headers.Authorization).toBe(`Bearer ${token}`)
    expect(wrapper.get('[data-test="placement-intro"]').text()).toContain('Answer 4 short questions')
    expect(wrapper.get('[data-test="placement-intro"]').text()).toContain('about 2 minutes')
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
    expect(wrapper.get('.progress-bar-fill').attributes('style')).toContain('width: 25%')

    await wrapper.get('[data-test="previous"]').trigger('click')
    expect(wrapper.get('[data-test="question-position"]').text()).toBe('Question 1 of 4')
    expect(wrapper.get('[data-test="option-llm-apps"]').element.checked).toBe(true)
  })

  it('submits the answers and shows the starting level and the courses validated by placement', async () => {
    const token = loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(200, samplePlacement()))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openPlacement()
    await wrapper.get('[data-test="start"]').trigger('click')

    await answer(wrapper, 'llm-apps')
    await answer(wrapper, 'advanced')
    await answer(wrapper, 'three')
    expect(wrapper.get('[data-test="next"]').text()).toBe('See my level')
    await answer(wrapper, 'none')

    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/placement')
    expect(options.method).toBe('POST')
    expect(options.headers.Authorization).toBe(`Bearer ${token}`)
    expect(JSON.parse(options.body)).toEqual({
      answers: { goal: 'llm-apps', 'programming-self': 'advanced', 'programming-len': 'three', 'math-self': 'none' }
    })
    // La roadmap est rechargée : les statuts tiennent compte des cours validés par positionnement.
    expect(fetchMock.mock.calls[2][0]).toBe('/api/roadmap')

    expect(wrapper.get('[data-test="placement-level"]').text()).toBe('Python programmer')
    expect(wrapper.get('[data-test="placement-start"]').text()).toContain('Calculus for ML')
    expect(wrapper.get('[data-test="placement-courses"]').text()).toContain('Validated by placement')
    expect(wrapper.findAll('[data-test="placement-courses"] li').map((li) => li.text())).toEqual(['Python Basics', 'Linear Algebra'])
    expect(wrapper.get('[data-test="domain-math"] [data-test="domain-mastery"]').text()).toBe('Partly known')
    expect(wrapper.get('[data-test="placement-goal"]').text()).toContain('Build LLM apps')
  })

  it('shows the server error and goes back to the faulty question', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(400, { message: 'Invalid placement answers.', errors: { 'programming-len': 'Unknown answer option.' } }))
    const { wrapper } = await openPlacement()
    await wrapper.get('[data-test="start"]').trigger('click')
    for (const o of ['llm-apps', 'advanced', 'three', 'none']) await answer(wrapper, o)

    expect(wrapper.get('[data-test="submit-error"]').text()).toBe('Invalid placement answers.')
    expect(wrapper.get('[data-test="question-position"]').text()).toBe('Question 3 of 4')
  })

  it('can take the questionnaire again from the result', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleQuestionnaire()))
      .mockReturnValueOnce(jsonResponse(200, samplePlacement()))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openPlacement()
    await wrapper.get('[data-test="start"]').trigger('click')
    for (const o of ['llm-apps', 'advanced', 'three', 'none']) await answer(wrapper, o)

    await wrapper.get('[data-test="restart"]').trigger('click')
    expect(wrapper.get('[data-test="question-position"]').text()).toBe('Question 1 of 4')
    expect(wrapper.get('[data-test="placement-progress"]').attributes('aria-valuenow')).toBe('0')
  })

  it('returns to the login page when the session is rejected', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { router, auth } = await openPlacement()
    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.token).toBeNull()
  })
})
