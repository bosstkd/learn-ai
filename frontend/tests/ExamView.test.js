import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleExam, sampleExamResult, sampleRoadmap } from './helpers'

async function openExam(path = '/courses/python-basics/exam') {
  const mounted = await mountAt(path)
  await flushPromises()
  return mounted
}

async function answer(wrapper, choices) {
  for (const [q, o] of Object.entries(choices)) {
    await wrapper.get(`[data-test="option-${q}-${o}"]`).setValue(true)
  }
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('ExamView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    loginAs()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('shows the questions of the course exam', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam()))
    const { wrapper } = await openExam()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/courses/python-basics/exam')
    expect(wrapper.get('[data-test="exam-heading"]').text()).toBe('Python Basics')
    expect(wrapper.get('[data-test="question-q1"]').text()).toContain('1. First?')
    expect(wrapper.findAll('input[type="radio"]')).toHaveLength(4)
  })

  it('requires an answer to every question', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam()))
    const { wrapper } = await openExam()

    await answer(wrapper, { q1: 'a' })
    expect(wrapper.get('[data-test="submit-error"]').text()).toBe('Please answer every question.')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('submits the answers, shows the unlocked modules and reloads the roadmap', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleExam()))
      .mockReturnValueOnce(jsonResponse(200, sampleExamResult(true)))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openExam()

    await answer(wrapper, { q1: 'a', q2: 'a' })

    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/courses/python-basics/exam')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ answers: { q1: 'a', q2: 'a' } })
    expect(wrapper.get('[data-test="exam-score"]').text()).toContain('Passed — 2/2 (100%)')
    expect(wrapper.get('[data-test="unlocked-steps"]').text()).toBe('Unlocked: Mathematics')
    expect(wrapper.get('[data-test="correction-q1"]').text()).toContain('Because q1.')
    expect(fetchMock.mock.calls[2][0]).toBe('/api/roadmap')
    expect(wrapper.find('[data-test="exam-retry"]').exists()).toBe(false)
  })

  it('explains the mistakes of a failed exam and lets the learner try again', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleExam()))
      .mockReturnValueOnce(jsonResponse(200, sampleExamResult(false)))
    const { wrapper } = await openExam()

    await answer(wrapper, { q1: 'a', q2: 'b' })

    expect(wrapper.get('[data-test="exam-score"]').text()).toContain('Not passed yet — 1/2 (50%)')
    expect(wrapper.get('[data-test="correction-q2"]').text()).toContain('✗ Incorrect. Because q2.')
    expect(fetchMock).toHaveBeenCalledTimes(2) // pas de rechargement de la roadmap

    await wrapper.get('[data-test="exam-retry"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="exam-result"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="option-q1-a"]').element.checked).toBe(false)
  })

  it('lists the missing prerequisites of a locked course', async () => {
    fetchMock.mockReturnValue(jsonResponse(403, {
      message: 'This course is locked.', errors: {},
      missingPrerequisites: [{ stepId: 'python', stepTitle: 'Python', courseId: 'python-basics', courseTitle: 'Python Basics' }]
    }))
    const { wrapper } = await openExam('/courses/ml-fundamentals/exam')

    expect(wrapper.get('[data-test="exam-error"]').text()).toContain('This course is locked.')
    expect(wrapper.get('[data-test="exam-prerequisites"]').text()).toContain('Python Basics')
  })

  it('tells when a course has no exam yet', async () => {
    fetchMock.mockReturnValue(jsonResponse(404, { message: 'Exam not found.', errors: {} }))
    const { wrapper } = await openExam()
    expect(wrapper.get('[data-test="exam-error"]').text()).toContain('This course has no exam yet.')
  })
})
