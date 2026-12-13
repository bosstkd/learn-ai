import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import SectionRecall from '../src/components/SectionRecall.vue'
import { jsonResponse, sampleRecall, sampleRecallResult } from './helpers'
import { setLocale } from '../src/i18n'

// Story #56/#28 : mini-quiz de fin de section (2 à 3 questions), correction immédiate, hors score d'examen,
// réponses enregistrées (POST), quiz qu'on peut passer (choix enregistré : POST .../skip).
describe('SectionRecall', () => {
  let fetchMock
  let startMock

  beforeEach(() => {
    fetchMock = vi.fn()
    // Story #125 : le démarrage « livre fermé » (POST .../recall/start) a son propre faux serveur.
    startMock = vi.fn(() => jsonResponse(200, { courseId: 'python-basics', section: 1, startedAt: '2026-12-08T10:00:00Z' }))
    vi.stubGlobal('fetch', vi.fn((url, options) => (String(url).endsWith('/recall/start')
      ? startMock(url, options)
      : fetchMock(url, options))))
  })

  afterEach(() => vi.unstubAllGlobals())

  // Story #43 : les questions n'apparaissent qu'après « Start the quiz » ; démarré par défaut.
  async function mountRecall(props = {}, { start = true } = {}) {
    const wrapper = mount(SectionRecall, { props: { courseId: 'python-basics', section: 1, ...props } })
    await flushPromises()
    const button = wrapper.find('[data-test="recall-start"]')
    if (start && button.exists()) {
      await button.trigger('click')
      await flushPromises()
    }
    return wrapper
  }

  const posts = () => fetchMock.mock.calls.filter(([, o]) => o?.method === 'POST')
  const tfResult = (correct) => sampleRecallResult(correct, {
    questionId: 'braces', givenAnswer: correct ? 'false' : 'true', expectedAnswer: 'false', expectedLabel: 'False',
    explanation: 'Python uses indentation.', review: { scheduled: false }
  })

  it('asks every question of the quiz, without the answers, and says it is not scored', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
    const wrapper = await mountRecall()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/courses/python-basics/sections/1/recall')
    expect(wrapper.get('[data-test="section-recall"] h3').text()).toBe('Quick quiz')
    expect(wrapper.get('[data-test="recall-not-scored"]').text()).toBe('This quiz does not count towards your exam score.')
    expect(wrapper.get('[data-test="recall-progress"]').text()).toBe('0 of 2 answered')
    expect(wrapper.get('[data-test="recall-prompt-why"]').text()).toBe('Question 1 of 2. Why is Python the main language of AI engineering?')
    expect(wrapper.get('[data-test="recall-prompt-braces"]').text()).toContain('Question 2 of 2.')
    expect(wrapper.get('[data-test="recall-true-false-braces"]').text()).toBe('True or false?')
    expect(wrapper.findAll('input[type="radio"]')).toHaveLength(4)
    expect(wrapper.get('[data-test="recall-option-why-b"]').element.closest('label').querySelector('code').textContent).toBe('numpy')
    expect(wrapper.get('[data-test="recall-submit-why"]').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-test="recall-feedback-why"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="recall-skip"]').exists()).toBe(true)
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([true])
  })

  it('tells the server when the closed-book quiz starts, and flags a correct answer given with the section visible (story #125)', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
      .mockReturnValueOnce(jsonResponse(200, sampleRecallResult(true, { closedBook: false, review: { scheduled: false } })))
      .mockReturnValueOnce(jsonResponse(200, tfResult(true)))
    const wrapper = await mountRecall({}, { start: false })
    expect(startMock).not.toHaveBeenCalled()
    await wrapper.get('[data-test="recall-start"]').trigger('click')
    await flushPromises()
    expect(startMock).toHaveBeenCalledTimes(1)
    expect(startMock.mock.calls[0][0]).toBe('/api/courses/python-basics/sections/1/recall/start')
    expect(startMock.mock.calls[0][1].method).toBe('POST')

    await wrapper.get('[data-test="recall-option-why-b"]').setValue(true)
    await wrapper.get('[data-test="recall-form-why"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="recall-open-book-why"]').text()).toContain('does not count as recalled from memory')
    expect(wrapper.find('[data-test="recall-review-why"]').exists()).toBe(false)

    await wrapper.get('[data-test="recall-option-braces-false"]').setValue(true)
    await wrapper.get('[data-test="recall-form-braces"]').trigger('submit')
    await flushPromises()
    expect(wrapper.find('[data-test="recall-open-book-braces"]').exists()).toBe(false)
  })

  it('sends the tab id with the start and warns when the section is still open in another tab (story #126)', async () => {
    startMock.mockReturnValueOnce(jsonResponse(200, {
      courseId: 'python-basics', section: 1, startedAt: '2026-12-08T10:00:00Z', closedBook: false, openElsewhere: true
    }))
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
    const wrapper = await mountRecall()
    await flushPromises()
    const tab = startMock.mock.calls[0][1].headers['X-View-Id']
    expect(tab).toMatch(/^[A-Za-z0-9_-]{8,64}$/)
    expect(sessionStorage.getItem('learnai.viewId')).toBe(tab)
    expect(wrapper.get('[data-test="recall-open-elsewhere"]').text()).toContain('open in another tab')
    expect(wrapper.find('[data-test="recall-form-why"]').exists()).toBe(true)
  })

  it('does not warn when no other tab shows the section', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
    const wrapper = await mountRecall()
    await flushPromises()
    expect(wrapper.find('[data-test="recall-open-elsewhere"]').exists()).toBe(false)
  })

  it('keeps the quiz usable when the closed-book start cannot be saved', async () => {
    startMock.mockReturnValueOnce(jsonResponse(503, { message: 'Down', errors: {} }))
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
    const wrapper = await mountRecall()
    expect(startMock).toHaveBeenCalledTimes(1)
    expect(wrapper.find('[data-test="recall-form-why"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="recall-error"]').exists()).toBe(false)
  })

  it('corrects each answer immediately, then summarises the quiz', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
      .mockReturnValueOnce(jsonResponse(200, sampleRecallResult(false)))
      .mockReturnValueOnce(jsonResponse(200, tfResult(true)))
    const wrapper = await mountRecall()

    await wrapper.get('[data-test="recall-option-why-a"]').setValue(true)
    await wrapper.get('[data-test="recall-form-why"]').trigger('submit')
    await flushPromises()

    const [url, options] = posts()[0]
    expect(url).toBe('/api/courses/python-basics/sections/1/recall')
    expect(JSON.parse(options.body)).toEqual({ questionId: 'why', answer: 'a' })
    expect(options.headers['X-Time-Zone']).toBeTruthy()

    const feedback = wrapper.get('[data-test="recall-feedback-why"]')
    expect(feedback.classes()).toContain('exam-correction--wrong')
    expect(wrapper.get('[data-test="recall-status-why"]').text()).toBe('Not quite.')
    expect(wrapper.get('[data-test="recall-given-why"]').text()).toBe('Your answer: It is the fastest language')
    expect(wrapper.get('[data-test="recall-expected-why"]').text()).toBe('Correct answer: Its libraries, such as numpy')
    expect(wrapper.get('[data-test="recall-explanation-why"]').text()).toContain('Python is chosen for its ecosystem')
    expect(wrapper.get('[data-test="recall-review-why"]').text()).toBe('Added to your spaced repetition: you will see this question again in 1 day.')
    expect(wrapper.get('[data-test="recall-option-why-b"]').element.closest('label').classList).toContain('exam-option--correct')
    expect(wrapper.get('[data-test="recall-option-why-a"]').element.closest('label').classList).toContain('exam-option--wrong')
    // Story #151 : icône + texte, pas la couleur seule
    expect(wrapper.get('[data-test="recall-status-why"] [data-icon]').attributes('data-icon')).toBe('cross')
    expect(wrapper.get('[data-test="recall-option-mark-why-b"]').text()).toBe('Correct answer')
    expect(wrapper.get('[data-test="recall-option-mark-why-a"]').text()).toBe('Your answer, incorrect')
    expect(wrapper.get('[data-test="recall-option-mark-why-a"] [data-icon]').attributes('data-icon')).toBe('cross')
    expect(wrapper.get('[data-test="recall-question-why"] fieldset').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-test="recall-submit-why"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="recall-progress"]').text()).toBe('1 of 2 answered')
    expect(wrapper.emitted('answered')[0][0].correct).toBe(false)
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([true]) // une question reste

    await wrapper.get('[data-test="recall-option-braces-false"]').setValue(true)
    await wrapper.get('[data-test="recall-form-braces"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="recall-status-braces"]').text()).toBe('Correct!')
    expect(wrapper.find('[data-test="recall-given-braces"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="recall-review-braces"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="recall-summary"]').text()).toBe('You got 1 of 2 right.')
    expect(wrapper.find('[data-test="recall-skip"]').exists()).toBe(false)
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([false])
  })

  it('asks from memory: questions appear only once started, and the section stays hidden until the last answer', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
      .mockReturnValueOnce(jsonResponse(200, sampleRecallResult(true)))
      .mockReturnValueOnce(jsonResponse(200, tfResult(false)))
    const wrapper = await mountRecall({}, { start: false })

    expect(wrapper.get('[data-test="recall-closed-book"]').text()).toBe('The section will be hidden while you answer, so that you answer from memory.')
    expect(wrapper.find('[data-test="recall-question-why"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="recall-skip"]').exists()).toBe(true)
    expect(wrapper.emitted('update:closedBook').at(-1)).toEqual([false])
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([true])

    await wrapper.get('[data-test="recall-start"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="recall-start"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="recall-question-why"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="recall-section-hidden"]').text()).toBe('The section is hidden until you have answered every question.')
    expect(wrapper.emitted('update:closedBook').at(-1)).toEqual([true])

    await wrapper.get('[data-test="recall-option-why-b"]').setValue(true)
    await wrapper.get('[data-test="recall-form-why"]').trigger('submit')
    await flushPromises()
    expect(wrapper.emitted('update:closedBook').at(-1)).toEqual([true]) // une question reste

    await wrapper.get('[data-test="recall-option-braces-true"]').setValue(true)
    await wrapper.get('[data-test="recall-form-braces"]').trigger('submit')
    await flushPromises()
    expect(wrapper.emitted('update:closedBook').at(-1)).toEqual([false])
    expect(wrapper.find('[data-test="recall-section-hidden"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="recall-status-braces"]').text()).toBe('Not quite.')
    // le retour est immédiat et le quiz ne compte pas dans l'examen
    expect(wrapper.get('[data-test="recall-not-scored"]').exists()).toBe(true)
  })

  it('reveals the section again when a started quiz is skipped', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
      .mockReturnValueOnce(jsonResponse(200, { courseId: 'python-basics', section: 1, skippedQuestionIds: ['why', 'braces'], skippedAt: '2026-12-06T10:00:00Z' }))
    const wrapper = await mountRecall()
    expect(wrapper.emitted('update:closedBook').at(-1)).toEqual([true])
    await wrapper.get('[data-test="recall-skip"]').trigger('click')
    await flushPromises()
    expect(wrapper.emitted('update:closedBook').at(-1)).toEqual([false])
  })

  it('lets the learner skip the quiz and records the unanswered questions', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
      .mockReturnValueOnce(jsonResponse(200, sampleRecallResult(true)))
      .mockReturnValueOnce(jsonResponse(200, { courseId: 'python-basics', section: 1, skippedQuestionIds: ['braces'], skippedAt: '2026-12-06T10:00:00Z' }))
    const wrapper = await mountRecall()
    await wrapper.get('[data-test="recall-option-why-b"]').setValue(true)
    await wrapper.get('[data-test="recall-form-why"]').trigger('submit')
    await flushPromises()

    await wrapper.get('[data-test="recall-skip"]').trigger('click')
    await flushPromises()
    const [url, options] = posts()[1]
    expect(url).toBe('/api/courses/python-basics/sections/1/recall/skip')
    expect(JSON.parse(options.body)).toEqual({ questionIds: ['braces'] })
    expect(wrapper.get('[data-test="recall-skipped"]').text()).toBe('Quiz skipped. You will get it again on your next visit to this section.')
    expect(wrapper.find('[data-test="recall-skip"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="recall-question-braces"] fieldset').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-test="recall-submit-braces"]').exists()).toBe(false)
    expect(wrapper.emitted('skipped')[0][0]).toEqual(['braces'])
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([false])
  })

  it('keeps the quiz pending when the skip could not be saved', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
      .mockReturnValueOnce(jsonResponse(500, { message: 'Boom', errors: {} }))
    const wrapper = await mountRecall()
    await wrapper.get('[data-test="recall-skip"]').trigger('click')
    await flushPromises()
    expect(JSON.parse(posts()[0][1].body)).toEqual({ questionIds: ['why', 'braces'] })
    expect(wrapper.get('[data-test="recall-error"]').text()).toBe('Your choice could not be saved. Please try again.')
    expect(wrapper.find('[data-test="recall-skipped"]').exists()).toBe(false)
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([true])
  })

  it('accepts a typed short answer', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall({
      questions: [{ id: 'continue', prompt: 'Which keyword skips to the next iteration?', type: 'SHORT_ANSWER', options: [], maxAnswerLength: 200 }]
    }))).mockReturnValueOnce(jsonResponse(200, sampleRecallResult(true, {
      questionId: 'continue', givenAnswer: 'Continue', expectedAnswer: 'continue', expectedLabel: 'continue', review: { scheduled: true, intervalDays: 6 }
    })))
    const wrapper = await mountRecall({ section: 3 })
    expect(wrapper.get('[data-test="recall-answer-continue"]').attributes('maxlength')).toBe('200')
    await wrapper.get('[data-test="recall-answer-continue"]').setValue('Continue')
    await wrapper.get('[data-test="recall-form-continue"]').trigger('submit')
    await flushPromises()
    expect(JSON.parse(posts()[0][1].body)).toEqual({ questionId: 'continue', answer: 'Continue' })
    expect(wrapper.get('[data-test="recall-expected-continue"] code').text()).toBe('continue')
    expect(wrapper.get('[data-test="recall-answer-continue"]').classes()).toContain('exam-answer--correct')
    expect(wrapper.get('[data-test="recall-review-continue"]').text()).toContain('in 6 days')
  })

  it('is not pending when the quiz of the section was answered or skipped before', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall({ answeredBefore: true })))
    const wrapper = await mountRecall()
    expect(wrapper.find('[data-test="section-recall"]').exists()).toBe(true)
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([false])

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall({ section: 2, skippedBefore: true })))
    await wrapper.setProps({ section: 2 })
    await flushPromises()
    expect(wrapper.find('[data-test="recall-skip"]').exists()).toBe(true) // on peut toujours le passer à nouveau
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([false])
  })

  it('shows nothing and never blocks when the section has no recall question', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(404, { message: 'No recall question for this section.', errors: {} }))
    const wrapper = await mountRecall()
    expect(wrapper.find('[data-test="section-recall"]').exists()).toBe(false)
    expect(wrapper.emitted('update:pending').at(-1)).toEqual([false])
  })

  it('reloads the quiz when a question is no longer current, and reports other errors', async () => {
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRecall()))
      .mockReturnValueOnce(jsonResponse(500, { message: 'Boom', errors: {} }))
      .mockReturnValueOnce(jsonResponse(409, { message: 'This recall question is no longer current, please reload it.', errors: {} }))
      .mockReturnValueOnce(jsonResponse(200, sampleRecall({ questions: [{ ...sampleRecall().questions[0], id: 'other' }, sampleRecall().questions[1]] })))
    const wrapper = await mountRecall()
    await wrapper.get('[data-test="recall-option-why-a"]').setValue(true)
    await wrapper.get('[data-test="recall-form-why"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="recall-error-why"]').text()).toBe('Your answer could not be checked. Please try again.')
    expect(wrapper.find('[data-test="recall-feedback-why"]').exists()).toBe(false)

    await wrapper.get('[data-test="recall-form-why"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="recall-reloaded"]').text()).toBe('This quiz has changed: here are the current questions.')
    expect(wrapper.find('[data-test="recall-question-why"]').exists()).toBe(false)
    expect(wrapper.find('input[name="recall-other"]').exists()).toBe(true)
  })

  // Story #139 : la correction d'une question déjà répondue est relue dans la nouvelle langue (seuls les textes).
  // Faux serveur routé par URL (des composants d'autres tests encore montés réagissent aussi au changement de langue).
  function routed({ corrections }) {
    const french = sampleRecall({
      localization: { language: 'fr', fallback: false, fallbackFields: [] },
      questions: [
        { ...sampleRecall().questions[0], prompt: "Pourquoi Python est-il le langage principal de l'IA ?",
          options: [{ id: 'a', label: 'Le langage le plus rapide' }, { id: 'b', label: 'Ses bibliothèques, comme `numpy`' }] },
        { ...sampleRecall().questions[1], prompt: 'Python utilise des accolades pour délimiter les blocs.' }
      ]
    })
    let quizzes = 0
    fetchMock.mockImplementation((url, options) => {
      const u = String(url)
      if (u.includes('/recall/corrections')) return corrections()
      if (options?.method === 'POST') return jsonResponse(200, sampleRecallResult(false))
      quizzes++
      return jsonResponse(200, quizzes === 1 ? sampleRecall() : french)
    })
  }
  const correctionCalls = () => fetchMock.mock.calls.filter(([u]) => String(u).includes('/recall/corrections'))

  it('translates the correction of an answered question again when the language changes', async () => {
    routed({
      corrections: () => jsonResponse(200, {
        courseId: 'python-basics', section: 1,
        corrections: [{ questionId: 'why', expectedAnswer: 'b', expectedLabel: 'Ses bibliothèques, comme `numpy`',
          explanation: 'Python est choisi pour son écosystème, pas pour sa vitesse brute.' }],
        localization: { language: 'fr', fallback: false, fallbackFields: [] }
      })
    })
    const wrapper = await mountRecall()
    await wrapper.get('[data-test="recall-option-why-a"]').setValue(true)
    await wrapper.get('[data-test="recall-form-why"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="recall-explanation-why"]').text()).toContain('Python is chosen for its ecosystem')

    setLocale('fr')
    await vi.waitFor(() => expect(wrapper.get('[data-test="recall-explanation-why"]').text()).toContain('Python est choisi pour son écosystème'))

    expect(correctionCalls().map(([u]) => u)).toContain('/api/courses/python-basics/sections/1/recall/corrections?ids=why')
    expect(wrapper.get('[data-test="recall-explanation-why"] [lang]').attributes('lang')).toBe('fr')
    expect(wrapper.get('[data-test="recall-expected-why"]').text()).toContain('Ses bibliothèques')
    // réponse donnée relue avec les libellés traduits, verdict gardé, aucune nouvelle réponse envoyée
    expect(wrapper.get('[data-test="recall-given-why"]').text()).toContain('Le langage le plus rapide')
    expect(wrapper.get('[data-test="recall-status-why"]').text()).toBe('Pas tout à fait.')
    expect(posts()).toHaveLength(1)
    // la question non répondue n'est pas corrigée, son énoncé est traduit
    expect(wrapper.find('[data-test="recall-feedback-braces"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="recall-prompt-braces"]').text()).toContain('accolades')
    wrapper.unmount()
  })

  it('keeps the previous correction texts when they cannot be read again', async () => {
    routed({ corrections: () => jsonResponse(500, { code: 'X', message: 'boom' }) })
    const wrapper = await mountRecall()
    await wrapper.get('[data-test="recall-option-why-a"]').setValue(true)
    await wrapper.get('[data-test="recall-form-why"]').trigger('submit')
    await flushPromises()
    setLocale('fr')
    await vi.waitFor(() => expect(correctionCalls()).not.toHaveLength(0))
    await flushPromises()
    expect(wrapper.get('[data-test="recall-explanation-why"]').text()).toContain('Python is chosen for its ecosystem')
    wrapper.unmount()
  })
})
