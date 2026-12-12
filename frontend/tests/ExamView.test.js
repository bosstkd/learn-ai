import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { setLocale } from '../src/i18n'
import { jsonResponse, loginAs, mountAt, sampleExam, sampleExamResult, sampleRoadmap, sampleShortAnswerQuestion, sampleTrueFalseQuestion } from './helpers'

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
    sessionStorage.clear()
    loginAs()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('story #118: in French, the instructions (count, pass mark, buttons) are French and the questions stay English', async () => {
    setLocale('fr')
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam()))
    const { wrapper } = await openExam()

    expect(wrapper.text()).toMatch(/2 questions · au moins 80\s%/)
    expect(wrapper.get('[data-test="english-content-badge"]').text()).toBe('Contenu en anglais')
    expect(wrapper.get('[data-test="exam-heading"]').attributes('lang')).toBe('en')
    const prompt = wrapper.get('[data-test="question-q1"] legend .inline-text')
    expect(prompt.text()).toBe('First?')
    expect(prompt.attributes('lang')).toBe('en')
    expect(wrapper.text()).toContain('Question 1 sur 2')
  })

  it('shows the questions of the course exam', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam()))
    const { wrapper } = await openExam()

    expect(fetchMock.mock.calls[0][0]).toBe('/api/exams/python-basics')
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
    expect(url).toBe('/api/exams/python-basics/attempts')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ answers: { q1: 'a', q2: 'a' } })
    // Story #112 : le fuseau du navigateur programme les flashcards des questions posées.
    expect(options.headers['X-Time-Zone']).toBe(Intl.DateTimeFormat().resolvedOptions().timeZone)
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
      .mockReturnValueOnce(jsonResponse(200, sampleExam()))
    const { wrapper } = await openExam()

    await answer(wrapper, { q1: 'a', q2: 'b' })

    expect(wrapper.get('[data-test="exam-score"]').text()).toContain('Not passed yet — 1/2 (50%)')
    expect(wrapper.get('[data-test="correction-status-q2"]').text()).toBe('Incorrect.')
    // Story #151 : juste/faux distingués sans la couleur : icône de forme différente + texte
    expect(wrapper.get('[data-test="correction-status-q2"] [data-icon]').attributes('data-icon')).toBe('cross')
    expect(wrapper.get('[data-test="correction-status-q1"]').text()).toBe('Correct.')
    expect(wrapper.get('[data-test="correction-status-q1"] [data-icon]').attributes('data-icon')).toBe('check')
    expect(wrapper.get('[data-test="option-mark-q2-a"]').text()).toBe('Correct answer')
    expect(wrapper.get('[data-test="option-mark-q2-b"]').text()).toBe('Your answer, incorrect')
    expect(wrapper.get('[data-test="option-mark-q2-b"] [data-icon]').attributes('data-icon')).toBe('cross')
    expect(wrapper.get('[data-test="option-mark-q1-a"] [data-icon]').attributes('data-icon')).toBe('check')
    expect(wrapper.find('[data-test="option-mark-q1-b"]').exists()).toBe(false)
    // échec : aucune célébration
    expect(wrapper.find('[data-test="exam-celebration"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="illustration-success"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="explanation-q2"]').text()).toBe('Why: Because q2.')
    expect(fetchMock).toHaveBeenCalledTimes(2) // pas de rechargement de la roadmap

    await wrapper.get('[data-test="exam-retry"]').trigger('click')
    await flushPromises()
    // Nouvelle tentative : l'examen est rechargé (nouvel ordre, questions ratées en premier).
    expect(fetchMock).toHaveBeenCalledTimes(3)
    expect(fetchMock.mock.calls[2][0]).toBe('/api/exams/python-basics')
    expect(wrapper.find('[data-test="exam-result"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="option-q1-a"]').element.checked).toBe(false)
  })

  it('shows the given answer, the correct answer and the explanation of every question (story #39)', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleExam()))
      .mockReturnValueOnce(jsonResponse(200, sampleExamResult(false)))
    const { wrapper } = await openExam()

    await answer(wrapper, { q1: 'a', q2: 'b' })

    // Bilan clair : statut, score, seuil et nombre d'erreurs.
    expect(wrapper.get('[data-test="exam-status"]').text()).toBe('Course not validated')
    expect(wrapper.get('[data-test="exam-status"]').classes()).toContain('exam-status--not-validated')
    expect(wrapper.get('[data-test="exam-score"]').text()).toContain('1/2 (50%)')
    expect(wrapper.get('[data-test="exam-threshold"]').text()).toBe('Pass mark: 80%.')
    expect(wrapper.get('[data-test="exam-mistakes"]').text()).toBe('You missed 1 question: its correction is below.')
    // Chaque question : réponse donnée (libellé de l'option), bonne réponse, explication.
    expect(wrapper.get('[data-test="given-q1"]').text()).toBe('Your answer: q1 A')
    expect(wrapper.get('[data-test="expected-q1"]').text()).toBe('Correct answer: q1 A')
    expect(wrapper.get('[data-test="explanation-q1"]').text()).toBe('Why: Because q1.')
    expect(wrapper.get('[data-test="given-q2"]').text()).toBe('Your answer: q2 B')
    expect(wrapper.get('[data-test="expected-q2"]').text()).toBe('Correct answer: q2 A')
    expect(wrapper.get('[data-test="correction-q2"]').classes()).toContain('exam-correction--wrong')
    // Question ratée : lien vers la section du cours ; question réussie : pas de lien.
    expect(wrapper.find('[data-test="review-section-q1"]').exists()).toBe(false)
    const link = wrapper.get('[data-test="review-section-q2"] a')
    expect(link.text()).toBe('Review this in the lesson: 2. Variables and types')
    expect(link.attributes('href')).toBe('/courses/python-basics?section=2&from=exam')
    // Story #101 : lien proposé automatiquement, pas encore confirmé par un expert => signalé.
    expect(wrapper.get('[data-test="section-suggested-q2"]').text()).toContain('not yet confirmed by an expert')
    // Récapitulatif des sections à relire.
    expect(wrapper.get('[data-test="review-2"]').text()).toBe('2. Variables and types (1 mistake)')
    expect(wrapper.find('[data-test="review-1"]').exists()).toBe(false)
  })

  describe('coming back from a section of the course (story #27)', () => {
    beforeEach(() => sessionStorage.clear())

    it('keeps no correction before the exam is submitted', async () => {
      fetchMock.mockReturnValue(jsonResponse(200, sampleExam()))
      await openExam()

      expect(Object.keys(sessionStorage)).toEqual([])
    })

    it('shows the kept correction again, without drawing a new exam', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(200, sampleExam()))
        .mockReturnValueOnce(jsonResponse(200, sampleExamResult(false)))
      const first = await openExam()
      await answer(first.wrapper, { q1: 'a', q2: 'b' })
      first.wrapper.unmount()
      fetchMock.mockClear()

      const { wrapper } = await openExam('/courses/python-basics/exam?correction=1')

      expect(fetchMock).not.toHaveBeenCalled()
      expect(wrapper.get('[data-test="exam-correction-restored"]').text()).toContain('your last attempt')
      expect(wrapper.get('[data-test="exam-score"]').text()).toContain('1/2 (50%)')
      expect(wrapper.get('[data-test="given-q2"]').text()).toBe('Your answer: q2 B')
      expect(wrapper.get('[data-test="expected-q2"]').text()).toBe('Correct answer: q2 A')
      expect(wrapper.get('[data-test="explanation-q2"]').text()).toBe('Why: Because q2.')
      expect(wrapper.get('[data-test="review-section-q2"] a').attributes('href')).toBe('/courses/python-basics?section=2&from=exam')
      expect(wrapper.get('[data-test="option-q2-b"]').element.checked).toBe(true)
      expect(wrapper.find('[data-test="exam-submit"]').exists()).toBe(false)
    })

    it('loads the exam normally when neither the tab nor the server kept a correction', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(404, { message: 'No exam correction to show.', errors: {} }))
        .mockReturnValue(jsonResponse(200, sampleExam()))
      const { wrapper } = await openExam('/courses/python-basics/exam?correction=1')

      expect(fetchMock.mock.calls[0][0]).toBe('/api/exams/python-basics/attempts/latest')
      expect(fetchMock.mock.calls[1][0]).toBe('/api/exams/python-basics')
      expect(wrapper.find('[data-test="exam-result"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="exam-correction-restored"]').exists()).toBe(false)
    })

    // Story #113 : lien ouvert dans un autre onglet ou navigateur rouvert : la correction vient du serveur.
    it('shows the correction kept by the server when the tab has none', async () => {
      fetchMock.mockReturnValueOnce(jsonResponse(200, {
        exam: sampleExam(), answers: { q1: 'a', q2: 'b' }, result: sampleExamResult(false), attemptedAt: '2026-12-06T10:00:00Z'
      }))
      const { wrapper } = await openExam('/courses/python-basics/exam?correction=1')

      expect(fetchMock).toHaveBeenCalledTimes(1)
      expect(fetchMock.mock.calls[0][0]).toBe('/api/exams/python-basics/attempts/latest')
      expect(wrapper.get('[data-test="exam-correction-restored"]').exists()).toBe(true)
      expect(wrapper.find('[data-test="exam-correction-approximate"]').exists()).toBe(false) // copie figée
      expect(wrapper.get('[data-test="exam-score"]').text()).toContain('1/2 (50%)')
      expect(wrapper.get('[data-test="given-q2"]').text()).toBe('Your answer: q2 B')
      expect(wrapper.get('[data-test="option-q2-b"]').element.checked).toBe(true)
      expect(wrapper.find('[data-test="exam-submit"]').exists()).toBe(false)
      // gardée ensuite par l'onglet : le retour suivant ne refait pas de requête
      wrapper.unmount()
      fetchMock.mockClear()
      const again = await openExam('/courses/python-basics/exam?correction=1')
      expect(fetchMock).not.toHaveBeenCalled()
      expect(again.wrapper.get('[data-test="exam-result"]').exists()).toBe(true)
    })

    // Story #157 : tentative antérieure à la copie figée : questions reconstituées, signalées comme approchées.
    it('says when the questions of an old attempt are reconstructed', async () => {
      fetchMock.mockReturnValueOnce(jsonResponse(200, {
        exam: sampleExam(), answers: { q1: 'a', q2: 'b' }, result: sampleExamResult(false),
        attemptedAt: '2026-01-06T10:00:00Z', questionsSource: 'JOURNAL'
      }))
      const { wrapper } = await openExam('/courses/python-basics/exam?correction=1')
      expect(wrapper.get('[data-test="exam-correction-approximate"]').text()).toContain('closely as the history allows')
    })

    it('loads the exam normally when the server correction cannot be read', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(500, { message: 'Boom.', errors: {} }))
        .mockReturnValue(jsonResponse(200, sampleExam()))
      const { wrapper } = await openExam('/courses/python-basics/exam?correction=1')

      expect(fetchMock.mock.calls[1][0]).toBe('/api/exams/python-basics')
      expect(wrapper.find('[data-test="exam-slide-1"]').exists()).toBe(true)
      expect(wrapper.find('[data-test="exam-error"]').exists()).toBe(false)
    })

    it('never shows the correction of another learner', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(200, sampleExam()))
        .mockReturnValueOnce(jsonResponse(200, sampleExamResult(false)))
      const first = await openExam()
      await answer(first.wrapper, { q1: 'a', q2: 'b' })
      first.wrapper.unmount()

      loginAs({ id: 'someone-else', email: 'other@example.com' })
      fetchMock.mockReset()
      fetchMock
        .mockReturnValueOnce(jsonResponse(404, { message: 'No exam correction to show.', errors: {} }))
        .mockReturnValue(jsonResponse(200, sampleExam()))
      const { wrapper } = await openExam('/courses/python-basics/exam?correction=1')

      // l'onglet ne prête pas la correction de l'autre apprenant : seul le serveur est interrogé, pour CE compte
      expect(fetchMock.mock.calls[0][0]).toBe('/api/exams/python-basics/attempts/latest')
      expect(fetchMock.mock.calls[1][0]).toBe('/api/exams/python-basics')
      expect(wrapper.find('[data-test="exam-result"]').exists()).toBe(false)
    })

    it('forgets the kept correction when the learner tries again', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(200, sampleExam()))
        .mockReturnValueOnce(jsonResponse(200, sampleExamResult(false)))
      const first = await openExam()
      await answer(first.wrapper, { q1: 'a', q2: 'b' })
      first.wrapper.unmount()

      fetchMock.mockReset()
      fetchMock.mockReturnValue(jsonResponse(200, sampleExam()))
      const { wrapper, router } = await openExam('/courses/python-basics/exam?correction=1')
      await wrapper.get('[data-test="exam-retry"]').trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.query.correction).toBeUndefined()
      expect(fetchMock.mock.calls[0][0]).toBe('/api/exams/python-basics')
      expect(wrapper.find('[data-test="exam-result"]').exists()).toBe(false)
      expect(Object.keys(sessionStorage)).toEqual([])
    })

    it('forgets every kept correction at the end of the session', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(200, sampleExam()))
        .mockReturnValueOnce(jsonResponse(200, sampleExamResult(false)))
      const { wrapper, auth } = await openExam()
      await answer(wrapper, { q1: 'a', q2: 'b' })
      expect(Object.keys(sessionStorage)).toHaveLength(1)

      auth.endSession()

      expect(Object.keys(sessionStorage)).toEqual([])
    })
  })

  it('does not flag a review link confirmed by an expert (story #101)', async () => {
    const result = sampleExamResult(false)
    result.corrections.forEach((c) => { if (c.section) c.section = { ...c.section, confirmed: true } })
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleExam()))
      .mockReturnValueOnce(jsonResponse(200, result))
    const { wrapper } = await openExam()

    await answer(wrapper, { q1: 'a', q2: 'b' })

    expect(wrapper.get('[data-test="review-section-q2"] a').text()).toBe('Review this in the lesson: 2. Variables and types')
    expect(wrapper.find('[data-test="section-suggested-q2"]').exists()).toBe(false)
  })

  it('shows a validated status without sections to review when every answer is correct', async () => {
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleExam()))
      .mockReturnValueOnce(jsonResponse(200, sampleExamResult(true)))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openExam()

    await answer(wrapper, { q1: 'a', q2: 'a' })

    expect(wrapper.get('[data-test="exam-status"]').text()).toBe('Course validated')
    expect(wrapper.get('[data-test="exam-mistakes"]').text()).toBe('Every answer is correct.')
    // Story #151 : réussite => illustration + célébration
    expect(wrapper.get('[data-test="exam-celebration"]').text()).toBe('Well done, exam passed!')
    expect(wrapper.find('[data-test="exam-celebration"] [data-test="illustration-success"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="exam-review-sections"]').exists()).toBe(false)
    expect(wrapper.find('[data-test^="review-section-"]').exists()).toBe(false)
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

  it('sends the learner back to the unread sections before the exam', async () => {
    fetchMock.mockReturnValue(jsonResponse(403, {
      message: 'Read every section of the course before taking the exam.', errors: {},
      unreadSections: [{ order: 2, title: 'Variables' }, { order: 3, title: 'Functions' }]
    }))
    const { wrapper } = await openExam()

    expect(wrapper.get('[data-test="exam-error"]').text()).toContain('Read every section of the course before taking the exam.')
    expect(wrapper.find('[data-test="exam-prerequisites"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="unread-2"]').text()).toBe('Variables')
    expect(wrapper.get('[data-test="unread-3"] a').attributes('href')).toBe('/courses/python-basics?section=3')
  })

  it('asks short-answer questions with a text field and shows the expected answer after grading', async () => {
    const exam = sampleExam({ questions: [...sampleExam().questions, sampleShortAnswerQuestion()] })
    const result = sampleExamResult(false, {
      correct: 2, total: 3, scorePercent: 66,
      corrections: [
        ...sampleExamResult(true).corrections,
        { questionId: 's1', answer: 'lambda', correctOptionId: null, expectedAnswer: 'def', correct: false, explanation: 'Functions start with `def`.' }
      ]
    })
    fetchMock.mockReturnValueOnce(jsonResponse(200, exam)).mockReturnValueOnce(jsonResponse(200, result))
    const { wrapper } = await openExam()

    const field = wrapper.get('[data-test="answer-s1"]')
    expect(field.attributes('type')).toBe('text')
    expect(field.attributes('maxlength')).toBe('200')
    expect(wrapper.find('[data-test^="option-s1"]').exists()).toBe(false)

    // Réponse vide (espaces) : refusée avant l'envoi.
    await wrapper.get('[data-test="option-q1-a"]').setValue(true)
    await wrapper.get('[data-test="option-q2-a"]').setValue(true)
    await field.setValue('   ')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="submit-error"]').text()).toBe('Please answer every question.')
    expect(fetchMock).toHaveBeenCalledTimes(1)

    await field.setValue('lambda')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/exams/python-basics/attempts')
    expect(JSON.parse(options.body)).toEqual({ answers: { q1: 'a', q2: 'a', s1: 'lambda' } })
    expect(wrapper.get('[data-test="exam-score"]').text()).toContain('2/3 (66%)')
    expect(wrapper.get('[data-test="given-s1"]').text()).toBe('Your answer: lambda')
    expect(wrapper.get('[data-test="expected-s1"]').text()).toBe('Correct answer: def')
    expect(wrapper.get('[data-test="correction-s1"]').text()).toContain('Functions start with')
    expect(wrapper.get('[data-test="answer-s1"]').classes()).toContain('exam-answer--wrong')
    // story #151 : le champ est désactivé (pas le fieldset : le bouton Copier de la correction reste actif)
    expect(wrapper.get('[data-test="answer-s1"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-test="question-s1"]').attributes('disabled')).toBeUndefined()
  })

  it('tells when a course has no exam yet', async () => {
    fetchMock.mockReturnValue(jsonResponse(404, { message: 'Exam not found.', errors: {} }))
    const { wrapper } = await openExam()
    expect(wrapper.get('[data-test="exam-error"]').text()).toContain('This course has no exam yet.')
  })

  it('shows the previous attempts and the next spaced review', async () => {
    const history = {
      attempts: 2, passedAttempts: 1, bestScorePercent: 100, lastScorePercent: 50, averageScorePercent: 75,
      reviewLevel: 0, nextReviewAt: '2026-12-03T10:00:00Z', reviewDue: false,
      recent: [{ attemptedAt: '2026-12-02T10:00:00Z', correct: 1, total: 2, scorePercent: 50, passed: false }]
    }
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam({ history })))
    const { wrapper } = await openExam()

    expect(wrapper.get('[data-test="exam-attempts"]').text()).toBe('2 attempts · best 100% · last 50%')
    expect(wrapper.get('[data-test="exam-next-review"]').text()).toBe('Next review: 3 December 2026')
    // Story #42 : l'API a tiré d'autres questions que la dernière fois.
    expect(wrapper.get('[data-test="exam-different-questions"]').text()).toContain('different questions from your last one')
    expect(wrapper.find('[data-test="exam-repeated-questions"]').exists()).toBe(false)
  })

  it('says when the question bank is too small to avoid the questions of the last attempt', async () => {
    const history = { attempts: 1, passedAttempts: 0, bestScorePercent: 40, lastScorePercent: 40, averageScorePercent: 40,
      reviewLevel: 0, nextReviewAt: null, reviewDue: false,
      recent: [{ attemptedAt: '2026-12-02T10:00:00Z', correct: 2, total: 5, scorePercent: 40, passed: false }] }
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam({ history, repeatedQuestions: 2 })))
    const { wrapper } = await openExam()
    expect(wrapper.get('[data-test="exam-repeated-questions"]').text())
      .toBe('2 questions from your last attempt come back: the question bank is too small to avoid them.')
    expect(wrapper.find('[data-test="exam-different-questions"]').exists()).toBe(false)
  })

  it('says that the questions missed last time come back first (story #125)', async () => {
    const history = { attempts: 1, passedAttempts: 0, bestScorePercent: 60, lastScorePercent: 60, averageScorePercent: 60,
      reviewLevel: 0, nextReviewAt: null, reviewDue: false,
      recent: [{ attemptedAt: '2026-12-02T10:00:00Z', correct: 3, total: 5, scorePercent: 60, passed: false }] }
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam({ history, repeatedQuestions: 0, recalledQuestions: 2 })))
    const { wrapper } = await openExam()
    expect(wrapper.get('[data-test="exam-recalled-questions"]').text())
      .toBe('2 questions you missed last time come back first: answer them from memory to fix them.')
    expect(wrapper.find('[data-test="exam-different-questions"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="exam-repeated-questions"]').exists()).toBe(false)
  })

  it('shows no history before the first attempt, then the planned review after a pass', async () => {
    const planned = { attempts: 1, passedAttempts: 1, bestScorePercent: 100, lastScorePercent: 100,
      reviewLevel: 1, nextReviewAt: '2026-12-03T10:00:00Z', reviewDue: false, recent: [] }
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleExam({ history: { attempts: 0, recent: [] } })))
      .mockReturnValueOnce(jsonResponse(200, sampleExamResult(true, { history: planned })))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openExam()
    expect(wrapper.find('[data-test="exam-history"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="exam-different-questions"]').exists()).toBe(false)

    await answer(wrapper, { q1: 'a', q2: 'a' })
    expect(wrapper.get('[data-test="exam-attempts"]').text()).toBe('1 attempt · best 100% · last 100%')
    expect(wrapper.get('[data-test="exam-review-planned"]').text()).toContain('3 December 2026')
  })

  // --- Banque de questions (story #88) ---

  it('tells that the questions are drawn from a larger bank', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam({ questionBankSize: 8 })))
    const { wrapper } = await openExam()
    expect(wrapper.get('[data-test="exam-bank"]').text()).toContain('bank of 8')
  })

  it('does not mention a bank when every question is asked', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam({ questionBankSize: 2 })))
    const { wrapper } = await openExam()
    expect(wrapper.find('[data-test="exam-bank"]').exists()).toBe(false)
  })

  it('reloads a new draw when the submitted one is no longer current (409)', async () => {
    const newDraw = sampleExam({ questions: [{ id: 'q7', prompt: 'Seventh?', options: [{ id: 'a', label: 'A' }, { id: 'b', label: 'B' }] }] })
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleExam()))
      .mockReturnValueOnce(jsonResponse(409, { message: 'This exam is no longer current, please reload it.', errors: {} }))
      .mockReturnValueOnce(jsonResponse(200, newDraw))
    const { wrapper } = await openExam()

    await answer(wrapper, { q1: 'a', q2: 'a' })
    await flushPromises()

    expect(fetchMock).toHaveBeenCalledTimes(3)
    expect(fetchMock.mock.calls[2][0]).toBe('/api/exams/python-basics')
    expect(wrapper.get('[data-test="exam-reloaded"]').text()).toContain('new set of questions')
    expect(wrapper.find('[data-test="question-q1"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="question-q7"]').text()).toContain('Seventh?')
    expect(wrapper.find('[data-test="submit-error"]').exists()).toBe(false)
  })

  it('shows inline code of prompts, options and explanations as code, without HTML injection', async () => {
    const exam = sampleExam({
      questions: [{ id: 'q1', prompt: 'What does `model.eval()` do?', options: [{ id: 'a', label: 'Uses `<b>x</b>`' }, { id: 'b', label: 'Nothing' }] }]
    })
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, exam))
      .mockReturnValueOnce(jsonResponse(200, sampleExamResult(false, {
        corrections: [{ questionId: 'q1', answer: 'b', correctOptionId: 'a', correct: false, explanation: 'Call `eval()` first.' }]
      })))
    const { wrapper } = await openExam()

    const question = wrapper.get('[data-test="question-q1"]')
    expect(question.get('legend code').text()).toBe('model.eval()')
    expect(question.findAll('label code').map((c) => c.text())).toEqual(['<b>x</b>'])
    expect(question.find('label b').exists()).toBe(false)

    await answer(wrapper, { q1: 'b' })
    expect(wrapper.get('[data-test="explanation-q1"] code').text()).toBe('eval()')
    // Bonne réponse affichée à la correction (story #39) : code en ligne, jamais interprété comme HTML.
    expect(wrapper.get('[data-test="expected-q1"] code').text()).toBe('<b>x</b>')
    expect(wrapper.find('[data-test="expected-q1"] b').exists()).toBe(false)
  })

  // --- Seuil de validation, délai après un échec, historique (story #23) ---

  describe('after a failed attempt', () => {
    const NOW = new Date('2026-12-03T14:00:00Z')
    const RETRY_AT = '2026-12-03T14:30:00Z' // story #42 : 30 min après l'échec
    const failedHistory = {
      attempts: 2, passedAttempts: 0, bestScorePercent: 60, lastScorePercent: 40, averageScorePercent: 50,
      reviewLevel: 0, nextReviewAt: null, reviewDue: false, retryAvailableAt: RETRY_AT,
      recent: [
        { attemptedAt: '2026-12-03T14:00:00Z', correct: 2, total: 5, scorePercent: 40, passed: false },
        { attemptedAt: '2026-12-02T09:30:00Z', correct: 3, total: 5, scorePercent: 60, passed: false }
      ]
    }

    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval', 'Date'] })
      vi.setSystemTime(NOW)
    })

    afterEach(() => vi.useRealTimers())

    it('disables "Try again" until the thirty-minute delay is over', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(200, sampleExam()))
        .mockReturnValueOnce(jsonResponse(200, sampleExamResult(false, { history: failedHistory })))
        .mockReturnValueOnce(jsonResponse(200, sampleExam()))
      const { wrapper } = await openExam()
      await answer(wrapper, { q1: 'a', q2: 'b' })

      expect(wrapper.get('[data-test="exam-retry-wait"]').text()).toMatch(/^You can try again in 30 minutes \(at \d\d:\d\d\)/)
      expect(wrapper.get('[data-test="exam-retry"]').attributes('disabled')).toBeDefined()

      vi.advanceTimersByTime(29 * 60 * 1000 + 30 * 1000)
      await flushPromises()
      expect(wrapper.get('[data-test="exam-retry-wait"]').text()).toContain('in 1 minute (at')

      vi.advanceTimersByTime(30 * 1000)
      await flushPromises()
      expect(wrapper.find('[data-test="exam-retry-wait"]').exists()).toBe(false)
      expect(wrapper.get('[data-test="exam-retry"]').attributes('disabled')).toBeUndefined()
      await wrapper.get('[data-test="exam-retry"]').trigger('click')
      await flushPromises()
      expect(fetchMock.mock.calls[2][0]).toBe('/api/exams/python-basics')
    })

    it('shows the waiting time and the attempt history when the exam is reopened too early (429)', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(429, { message: 'Please wait before retaking this exam: review the course in the meantime.', errors: {}, retryAvailableAt: RETRY_AT }, { 'Retry-After': '1800' }))
        .mockReturnValueOnce(jsonResponse(200, failedHistory))
        .mockReturnValueOnce(jsonResponse(200, sampleExam()))
      const { wrapper } = await openExam()

      expect(fetchMock.mock.calls[1][0]).toBe('/api/exams/python-basics/attempts')
      expect(wrapper.find('[data-test="exam-error"]').exists()).toBe(false)
      expect(wrapper.get('[data-test="exam-cooldown"]').text()).toContain('Take a short break')
      expect(wrapper.get('[data-test="exam-retry-wait"]').text()).toContain('in 30 minutes')
      expect(wrapper.find('[data-test="exam-start"]').exists()).toBe(false)
      expect(wrapper.get('[data-test="attempt-0"] [data-test="attempt-score"]').text()).toBe('40% (2/5)')
      expect(wrapper.get('[data-test="attempt-0"] [data-test="attempt-outcome"]').text()).toBe('not passed')
      expect(wrapper.get('[data-test="attempt-1"] [data-test="attempt-date"]').text()).toContain('2 December 2026')
      expect(wrapper.get('[data-test="attempt-1"] time').attributes('datetime')).toBe('2026-12-02T09:30:00Z')

      vi.advanceTimersByTime(30 * 60 * 1000)
      await flushPromises()
      expect(wrapper.get('[data-test="exam-cooldown-over"]').exists()).toBe(true)
      await wrapper.get('[data-test="exam-start"]').trigger('click')
      await flushPromises()
      expect(fetchMock.mock.calls[2][0]).toBe('/api/exams/python-basics')
      expect(wrapper.get('[data-test="exam-heading"]').text()).toBe('Python Basics')
    })

    // Dette « délai figé » : la règle affichée vient de l'API (EXAM_RETRY_DELAY), jamais d'une valeur en dur.
    it('states the retry delay configured on the server', async () => {
      const history = { ...failedHistory, retryAvailableAt: null, retryDelaySeconds: 1800 }
      fetchMock.mockReturnValueOnce(jsonResponse(200, sampleExam({ history })))
      const { wrapper } = await openExam()
      expect(wrapper.get('[data-test="exam-retry-rule"]').text()).toBe('If you do not pass, you can try again after 30 minutes.')
    })

    it('states the configured delay on the waiting screen and hides the rule when there is no delay', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(429, { message: 'Please wait.', errors: {}, retryAvailableAt: RETRY_AT }))
        .mockReturnValueOnce(jsonResponse(200, { ...failedHistory, retryDelaySeconds: 5400 }))
      const { wrapper } = await openExam()
      expect(wrapper.get('[data-test="exam-cooldown"] [data-test="exam-retry-rule"]').text()).toContain('after 1 h 30 min.')

      fetchMock.mockReturnValueOnce(jsonResponse(200, sampleExam({ history: { ...failedHistory, retryAvailableAt: null, retryDelaySeconds: 0 } })))
      const other = await openExam()
      expect(other.wrapper.find('[data-test="exam-retry-rule"]').exists()).toBe(false)
    })

    it('switches to the waiting screen when the same draw is sent again right after a failure', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(200, sampleExam()))
        .mockReturnValueOnce(jsonResponse(429, { message: 'Please wait.', errors: {}, retryAvailableAt: RETRY_AT }))
        .mockReturnValueOnce(jsonResponse(200, failedHistory))
      const { wrapper } = await openExam()
      await answer(wrapper, { q1: 'a', q2: 'a' })

      expect(wrapper.get('[data-test="exam-cooldown"]').exists()).toBe(true)
      expect(wrapper.find('[data-test="submit-error"]').exists()).toBe(false)
      expect(wrapper.findAll('[data-test^="attempt-"][data-test$="0"]').length).toBeGreaterThan(0)
    })
  })

  it('lists the date and score of every recent attempt with the exam', async () => {
    const history = {
      attempts: 2, passedAttempts: 1, bestScorePercent: 100, lastScorePercent: 100, averageScorePercent: 70,
      reviewLevel: 1, nextReviewAt: '2026-12-04T10:00:00Z', reviewDue: false, retryAvailableAt: null,
      recent: [
        { attemptedAt: '2026-12-03T10:00:00Z', correct: 5, total: 5, scorePercent: 100, passed: true },
        { attemptedAt: '2026-12-02T10:00:00Z', correct: 2, total: 5, scorePercent: 40, passed: false }
      ]
    }
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam({ history })))
    const { wrapper } = await openExam()

    const rows = wrapper.findAll('[data-test="exam-attempt-list"] li')
    expect(rows).toHaveLength(2)
    expect(rows[0].get('[data-test="attempt-score"]').text()).toBe('100% (5/5)')
    expect(rows[0].get('[data-test="attempt-outcome"]').text()).toBe('passed')
    expect(rows[1].get('[data-test="attempt-date"]').text()).toContain('2 December 2026')
  })

  it('announces the 80% threshold', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, sampleExam()))
    const { wrapper } = await openExam()
    expect(wrapper.text()).toContain('answer at least 80% correctly')
  })

  describe('navigation between questions (story #38)', () => {
    // v-show : la question masquée reste dans le DOM avec display: none.
    const visible = (wrapper, n) => wrapper.get(`[data-test="exam-slide-${n}"]`).element.style.display !== 'none'

    it('shows one question at a time with previous/next and a question list', async () => {
      const exam = sampleExam({ questions: [...sampleExam().questions, sampleTrueFalseQuestion()] })
      fetchMock.mockReturnValue(jsonResponse(200, exam))
      const { wrapper } = await openExam()

      expect(wrapper.get('[data-test="exam-progress"]').text()).toBe('Question 1 of 3 · 0/3 answered')
      expect(visible(wrapper, 1)).toBe(true)
      expect(visible(wrapper, 2)).toBe(false)
      expect(wrapper.get('[data-test="exam-prev"]').attributes('disabled')).toBeDefined()
      expect(wrapper.find('[data-test="exam-submit"]').exists()).toBe(false)

      await wrapper.get('[data-test="option-q1-a"]').setValue(true)
      await wrapper.get('[data-test="exam-next"]').trigger('click')
      expect(visible(wrapper, 1)).toBe(false)
      expect(visible(wrapper, 2)).toBe(true)
      expect(wrapper.get('[data-test="exam-progress"]').text()).toBe('Question 2 of 3 · 1/3 answered')
      expect(wrapper.get('[data-test="exam-goto-1"]').classes()).toContain('exam-nav-item--answered')
      expect(wrapper.get('[data-test="exam-goto-2"]').attributes('aria-current')).toBe('step')

      // Saut direct à la dernière question : plus de « suivant », bouton d'envoi affiché.
      await wrapper.get('[data-test="exam-goto-3"]').trigger('click')
      expect(visible(wrapper, 3)).toBe(true)
      expect(wrapper.find('[data-test="exam-next"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="exam-submit"]').exists()).toBe(true)

      await wrapper.get('[data-test="exam-prev"]').trigger('click')
      expect(visible(wrapper, 2)).toBe(true)
    })

    it('goes back to the first unanswered question when some answers are missing', async () => {
      const exam = sampleExam({ questions: [...sampleExam().questions, sampleTrueFalseQuestion()] })
      fetchMock.mockReturnValue(jsonResponse(200, exam))
      const { wrapper } = await openExam()

      await wrapper.get('[data-test="option-q1-a"]').setValue(true)
      await wrapper.get('[data-test="option-t1-true"]').setValue(true)
      await wrapper.get('[data-test="exam-goto-3"]').trigger('click')
      await wrapper.get('form').trigger('submit')
      await flushPromises()

      expect(wrapper.get('[data-test="submit-error"]').text()).toBe('Please answer every question.')
      expect(visible(wrapper, 2)).toBe(true)
      expect(visible(wrapper, 3)).toBe(false)
      expect(fetchMock).toHaveBeenCalledTimes(1)
    })

    it('offers to submit as soon as every question is answered and shows every correction afterwards', async () => {
      fetchMock
        .mockReturnValueOnce(jsonResponse(200, sampleExam()))
        .mockReturnValueOnce(jsonResponse(200, sampleExamResult(false)))
      const { wrapper } = await openExam()

      await wrapper.get('[data-test="option-q1-a"]').setValue(true)
      await wrapper.get('[data-test="option-q2-b"]').setValue(true)
      // Toutes répondues alors que la 1re question est affichée : l'envoi est proposé.
      expect(visible(wrapper, 1)).toBe(true)
      expect(wrapper.find('[data-test="exam-submit"]').exists()).toBe(true)
      await wrapper.get('form').trigger('submit')
      await flushPromises()

      expect(wrapper.find('[data-test="exam-nav"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="exam-progress"]').exists()).toBe(false)
      expect(visible(wrapper, 1)).toBe(true)
      expect(visible(wrapper, 2)).toBe(true)
      expect(wrapper.get('[data-test="correction-q2"]').text()).toContain('Incorrect')
    })
  })

  it('asks true/false statements with True and False options and sends the chosen id', async () => {
    const exam = sampleExam({ questions: [sampleTrueFalseQuestion()] })
    const result = sampleExamResult(true, {
      correct: 1, total: 1, scorePercent: 100,
      corrections: [{ questionId: 't1', answer: 'true', correctOptionId: 'true', expectedAnswer: null, correct: true, explanation: 'Indexing starts at 0.' }]
    })
    fetchMock.mockReturnValueOnce(jsonResponse(200, exam)).mockReturnValueOnce(jsonResponse(200, result))
      .mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openExam()

    expect(wrapper.get('[data-test="true-false-t1"]').text()).toBe('True or false?')
    const labels = wrapper.get('[data-test="question-t1"]').findAll('label').map((l) => l.text())
    expect(labels).toEqual(['False', 'True']) // ordre servi par l'API (tiré au hasard)

    await answer(wrapper, { t1: 'true' })
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({ answers: { t1: 'true' } })
    expect(wrapper.get('[data-test="correction-t1"]').text()).toContain('Indexing starts at 0.')
    expect(wrapper.get('[data-test="option-t1-true"]').element.closest('label').classList).toContain('exam-option--correct')
  })
})
