import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import SectionRecall from '../src/components/SectionRecall.vue'
import { jsonResponse, sampleRecall, sampleRecallResult } from './helpers'

// Story #56 : question de rappel de fin de section, correction immédiate, réponse enregistrée (POST).
describe('SectionRecall', () => {
  let fetchMock

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  async function mountRecall(props = {}) {
    const wrapper = mount(SectionRecall, { props: { courseId: 'python-basics', section: 1, ...props } })
    await flushPromises()
    return wrapper
  }

  const posts = () => fetchMock.mock.calls.filter(([, o]) => o?.method === 'POST')

  it('asks the question of the section, without its answer', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
    const wrapper = await mountRecall()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/courses/python-basics/sections/1/recall')
    expect(wrapper.get('[data-test="section-recall"] h3').text()).toBe('Quick recall')
    expect(wrapper.get('[data-test="recall-prompt"]').text()).toBe('Why is Python the main language of AI engineering?')
    expect(wrapper.findAll('input[type="radio"]')).toHaveLength(2)
    expect(wrapper.get('[data-test="recall-option-b"]').element.closest('label').querySelector('code').textContent).toBe('numpy')
    expect(wrapper.get('[data-test="recall-submit"]').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-test="recall-feedback"]').exists()).toBe(false)
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([true])
  })

  it('shows the correct answer and the explanation right after a wrong answer, and records it', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
      .mockReturnValueOnce(jsonResponse(200, sampleRecallResult(false)))
    const wrapper = await mountRecall()

    await wrapper.get('[data-test="recall-option-a"]').setValue(true)
    await wrapper.get('[data-test="recall-form"]').trigger('submit')
    await flushPromises()

    const [url, options] = posts()[0]
    expect(url).toBe('/api/courses/python-basics/sections/1/recall')
    expect(JSON.parse(options.body)).toEqual({ questionId: 'why', answer: 'a' })
    expect(options.headers['X-Time-Zone']).toBeTruthy()

    const feedback = wrapper.get('[data-test="recall-feedback"]')
    expect(feedback.classes()).toContain('exam-correction--wrong')
    expect(wrapper.get('[data-test="recall-status"]').text()).toBe('Not quite.')
    expect(wrapper.get('[data-test="recall-given"]').text()).toBe('Your answer: It is the fastest language')
    expect(wrapper.get('[data-test="recall-expected"]').text()).toBe('Correct answer: Its libraries, such as numpy')
    expect(wrapper.get('[data-test="recall-explanation"]').text()).toContain('Python is chosen for its ecosystem')
    expect(wrapper.get('[data-test="recall-review"]').text()).toBe('Added to your spaced repetition: you will see this question again in 1 day.')
    // Options marquées et figées ; plus de bouton d'envoi.
    expect(wrapper.get('[data-test="recall-option-b"]').element.closest('label').classList).toContain('exam-option--correct')
    expect(wrapper.get('[data-test="recall-option-a"]').element.closest('label').classList).toContain('exam-option--wrong')
    expect(wrapper.get('fieldset').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-test="recall-submit"]').exists()).toBe(false)
    expect(wrapper.emitted('answered')[0][0].correct).toBe(false)
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([false])
  })

  it('confirms a correct answer without repeating the given answer', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
      .mockReturnValueOnce(jsonResponse(200, sampleRecallResult(true, { review: { scheduled: false } })))
    const wrapper = await mountRecall()
    await wrapper.get('[data-test="recall-option-b"]').setValue(true)
    await wrapper.get('[data-test="recall-submit"]').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[data-test="recall-status"]').text()).toBe('Correct!')
    expect(wrapper.get('[data-test="recall-feedback"]').classes()).toContain('exam-correction--correct')
    expect(wrapper.find('[data-test="recall-given"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="recall-review"]').exists()).toBe(false)
  })

  it('accepts a typed short answer and a true/false statement', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall({
      question: { id: 'continue', prompt: 'Which keyword skips to the next iteration?', type: 'SHORT_ANSWER', options: [], maxAnswerLength: 200 }
    }))).mockReturnValueOnce(jsonResponse(200, sampleRecallResult(true, {
      questionId: 'continue', givenAnswer: 'Continue', expectedAnswer: 'continue', expectedLabel: 'continue', review: { scheduled: true, intervalDays: 6 }
    })))
    const wrapper = await mountRecall({ section: 3 })
    expect(wrapper.get('[data-test="recall-answer"]').attributes('maxlength')).toBe('200')
    await wrapper.get('[data-test="recall-answer"]').setValue('Continue')
    await wrapper.get('[data-test="recall-form"]').trigger('submit')
    await flushPromises()
    expect(JSON.parse(posts()[0][1].body)).toEqual({ questionId: 'continue', answer: 'Continue' })
    expect(wrapper.get('[data-test="recall-expected"] code').text()).toBe('continue')
    expect(wrapper.get('[data-test="recall-answer"]').classes()).toContain('exam-answer--correct')
    expect(wrapper.get('[data-test="recall-review"]').text()).toContain('in 6 days')

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall({
      question: { id: 'tf', prompt: 'Python uses braces.', type: 'TRUE_FALSE', options: [{ id: 'true', label: 'True' }, { id: 'false', label: 'False' }] }
    })))
    await wrapper.setProps({ section: 1 })
    await flushPromises()
    expect(wrapper.get('[data-test="recall-true-false"]').text()).toBe('True or false?')
    expect(wrapper.find('[data-test="recall-option-false"]').exists()).toBe(true)
  })

  it('is not pending when a recall question of the section was already answered', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall({ answeredBefore: true })))
    const wrapper = await mountRecall()
    expect(wrapper.find('[data-test="section-recall"]').exists()).toBe(true)
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([false])
  })

  it('shows nothing and never blocks when the section has no recall question', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(404, { message: 'No recall question for this section.', errors: {} }))
    const wrapper = await mountRecall()
    expect(wrapper.find('[data-test="section-recall"]').exists()).toBe(false)
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([false])
  })

  it('reloads the question when it is no longer current, and reports other errors', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
      .mockReturnValueOnce(jsonResponse(500, { message: 'Boom', errors: {} }))
      .mockReturnValueOnce(jsonResponse(409, { message: 'This recall question is no longer current, please reload it.', errors: {} }))
      .mockReturnValueOnce(jsonResponse(200, sampleRecall({ question: { ...sampleRecall().question, id: 'other' } })))
    const wrapper = await mountRecall()
    await wrapper.get('[data-test="recall-option-a"]').setValue(true)
    await wrapper.get('[data-test="recall-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="recall-error"]').text()).toBe('Your answer could not be checked. Please try again.')
    expect(wrapper.find('[data-test="recall-feedback"]').exists()).toBe(false)

    await wrapper.get('[data-test="recall-form"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="recall-reloaded"]').text()).toBe('This question has changed: here is the current one.')
    expect(wrapper.find('[data-test="recall-error"]').exists()).toBe(false)
    expect(wrapper.find('input[name="recall-other"]').exists()).toBe(true)
  })
})
