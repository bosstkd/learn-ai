// Story #48 : quiz de rappel hebdomadaire : 5 questions de 2 modules validés, correction une à une, bilan par
// module (module sous 60 % => flashcards remises en révision), quiz verrouillé, corrections déjà enregistrées
// réaffichées, rechargement au changement de langue ; carte du tableau de bord selon l'état.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleDashboard, settle } from './helpers'
import { CONTENT_LANGUAGE_HEADER } from '../src/services/api'

const languageOf = (options = {}) => options.headers?.[CONTENT_LANGUAGE_HEADER] ?? 'en'
const report = (language) => ({ language, fields: 4, fallbackFields: [], fallback: false })
const IDS = ['python-basics:q1', 'math-calculus:q2', 'python-oop:q3', 'math-statistics:q4', 'python-basics:q5']

function question(id, lang) {
  const [courseId, qid] = id.split(':')
  const python = courseId.startsWith('python')
  return {
    id, stepId: python ? 'python' : 'mathematics', stepTitle: python ? 'Python' : (lang === 'fr' ? 'Mathématiques' : 'Mathematics'),
    courseId, courseTitle: courseId,
    question: { id: qid, prompt: `${lang === 'fr' ? 'Question' : 'Prompt'} ${qid}`, type: 'CHOICE', options: [{ id: 'a', label: 'A' }, { id: 'b', label: 'B' }] },
    correction: null
  }
}

const summary = {
  correct: 2, total: 5, scorePercent: 40, reviewThresholdPercent: 60,
  modules: [
    { stepId: 'python', stepTitle: 'Python', correct: 0, total: 3, percent: 0, needsReview: true, requeuedCards: 4 },
    { stepId: 'mathematics', stepTitle: 'Mathematics', correct: 2, total: 2, percent: 100, needsReview: false, requeuedCards: 0 }
  ]
}

function quiz(lang, { answered = [] } = {}) {
  return {
    roadmapId: 'ai-engineer', weekStart: '2026-12-07', nextWeekStart: '2026-12-14', reviewThresholdPercent: 60,
    completed: false, summary: null, localization: report(lang),
    questions: IDS.map((id) => {
      const q = question(id, lang)
      if (answered.includes(id)) q.correction = correction(id, 'b', lang, answered.length === IDS.length)
      return q
    })
  }
}

function correction(id, answer, lang, completed = false) {
  const [courseId, qid] = id.split(':')
  const right = courseId.startsWith('math')
  return { id, courseId, questionId: qid, givenAnswer: answer, correct: right && answer === 'a' ? true : answer === 'a' && right,
    expectedAnswer: 'a', expectedLabel: 'A', explanation: lang === 'fr' ? 'Parce que.' : 'Because.', section: 1,
    completed, summary: completed ? summary : null }
}

describe('WeeklyQuizView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  function serve({ locked = false, answered = [] } = {}) {
    let count = 0
    fetchMock.mockImplementation((url, options = {}) => {
      const lang = languageOf(options)
      if (url === '/api/me/locale') return jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: JSON.parse(options.body).locale })
      if (url === '/api/reviews/weekly-quiz') {
        if (locked) return jsonResponse(404, { code: 'WEEKLY_QUIZ_LOCKED', message: 'x', errors: {}, params: { min: 2 } })
        return jsonResponse(200, quiz(lang, { answered }))
      }
      if (url.startsWith('/api/reviews/weekly-quiz/answers')) {
        const body = JSON.parse(options.body)
        count++
        return jsonResponse(200, correction(body.questionId, body.answer, lang, count === IDS.length))
      }
      if (url.startsWith('/api/dashboard')) return jsonResponse(200, sampleDashboard())
      return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
    })
  }

  async function open() {
    loginAs()
    const mounted = await mountAt('/reviews/weekly')
    await settle()
    return mounted
  }

  it('shows five questions with their module and the review rule, with the browser time zone', async () => {
    serve()
    const { wrapper } = await open()
    expect(wrapper.get('[data-test="weekly-heading"]').text()).toBe("This week's recall quiz")
    expect(wrapper.findAll('[data-test^="weekly-item-"]')).toHaveLength(5)
    expect(wrapper.get('[data-test="weekly-module-1"]').text()).toContain('Mathematics')
    expect(wrapper.get('[data-test="weekly-rule"]').text()).toContain('60%')
    expect(wrapper.get('[data-test="weekly-progress"]').text()).toBe('Answered: 0 of 5.')
    const [, options] = fetchMock.mock.calls.find(([u]) => u === '/api/reviews/weekly-quiz')
    expect(options.headers['X-Time-Zone']).toBeTruthy()
  })

  it('grades each answer and shows the per-module summary with the flashcards put back into review', async () => {
    serve()
    const { wrapper } = await open()
    for (const id of IDS) {
      const qid = id.split(':')[1]
      await wrapper.get(`[data-test="recall-option-${qid}-${id.startsWith('math') ? 'a' : 'b'}"]`).setValue(true)
      await wrapper.get(`[data-test="recall-form-${qid}"]`).trigger('submit')
      await flushPromises()
    }
    const posts = fetchMock.mock.calls.filter(([u]) => u === '/api/reviews/weekly-quiz/answers?roadmapId=ai-engineer')
    expect(posts).toHaveLength(5)
    expect(JSON.parse(posts[0][1].body)).toEqual({ questionId: IDS[0], answer: 'b' })
    expect(wrapper.get('[data-test="weekly-progress"]').text()).toBe('Answered: 5 of 5.')
    expect(wrapper.get('[data-test="weekly-score"]').text()).toBe('Your score this week: 2 of 5 (40%).')
    expect(wrapper.get('[data-test="weekly-result-python"]').attributes('data-review')).toBe('true')
    expect(wrapper.get('[data-test="weekly-requeued-python"]').text()).toBe('Below 60%: 4 flashcards are due again today.')
    expect(wrapper.find('[data-test="weekly-ok-mathematics"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="weekly-review-cards"]').attributes('href')).toBe('/reviews')
    expect(wrapper.get('[data-test="weekly-next"]').text()).toContain('2026')
  })

  it('shows the corrections already saved by the server and reloads them in the other language', async () => {
    serve({ answered: [IDS[0], IDS[1]] })
    const { wrapper } = await open()
    expect(wrapper.get('[data-test="weekly-progress"]').text()).toBe('Answered: 2 of 5.')
    expect(wrapper.get('[data-test="recall-status-q1"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="recall-submit-q1"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="recall-explanation-q2"]').text()).toContain('Because.')
    await wrapper.get('[data-test="language-fr"]').trigger('click')
    await settle()
    expect(fetchMock.mock.calls.filter(([u]) => u === '/api/reviews/weekly-quiz').length).toBeGreaterThanOrEqual(2)
    expect(wrapper.get('[data-test="recall-explanation-q2"]').text()).toContain('Parce que.')
    expect(wrapper.get('[data-test="recall-prompt-q3"]').text()).toContain('Question q3')
  })

  it('explains that two validated modules are needed', async () => {
    serve({ locked: true })
    const { wrapper } = await open()
    expect(wrapper.get('[data-test="weekly-locked-text"]').text()).toBe('Validate at least 2 modules to unlock the weekly review quiz.')
    expect(wrapper.find('[data-test="weekly-item-0"]').exists()).toBe(false)
  })
})

describe('Dashboard weekly quiz card (story #48)', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  async function dashboardWith(weeklyQuiz) {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleDashboard({ weeklyQuiz })))
    const { wrapper } = await mountAt('/dashboard')
    await settle()
    return wrapper
  }

  const base = { weekStart: '2026-12-07', nextWeekStart: '2026-12-14', validatedModules: 2, minModules: 2, answered: 0, total: 5, scorePercent: null, modulesToReview: 0 }

  it('is locked below two validated modules', async () => {
    const wrapper = await dashboardWith({ ...base, state: 'LOCKED', validatedModules: 1, total: 0 })
    expect(wrapper.get('[data-test="dashboard-weekly-quiz"]').attributes('data-state')).toBe('LOCKED')
    expect(wrapper.get('[data-test="dashboard-weekly-locked"]').text()).toContain('Modules validated so far: 1')
    expect(wrapper.find('[data-test="dashboard-start-weekly-quiz"]').exists()).toBe(false)
  })

  it('offers this week\'s quiz, then the remaining questions', async () => {
    let wrapper = await dashboardWith({ ...base, state: 'AVAILABLE' })
    expect(wrapper.get('[data-test="dashboard-weekly-text"]').text()).toBe('5 questions from your validated modules are waiting for you this week.')
    expect(wrapper.get('[data-test="dashboard-start-weekly-quiz"]').attributes('href')).toBe('/reviews/weekly')
    expect(wrapper.get('[data-test="dashboard-start-weekly-quiz"]').text()).toBe("Take this week's quiz")
    wrapper.unmount()
    wrapper = await dashboardWith({ ...base, state: 'IN_PROGRESS', answered: 3 })
    expect(wrapper.get('[data-test="dashboard-weekly-text"]').text()).toBe('You have answered 3 of 5 questions this week.')
    expect(wrapper.get('[data-test="dashboard-start-weekly-quiz"]').text()).toBe('Finish the quiz')
  })

  it('shows the score, the modules back in review and the next quiz date once done', async () => {
    const wrapper = await dashboardWith({ ...base, state: 'COMPLETED', answered: 5, scorePercent: 40, modulesToReview: 1 })
    expect(wrapper.get('[data-test="dashboard-weekly-score"]').text()).toBe("This week's score: 40%")
    expect(wrapper.get('[data-test="dashboard-weekly-review"]').text()).toBe('1 module is back in your flashcard reviews.')
    expect(wrapper.get('[data-test="dashboard-weekly-next"]').text()).toContain('2026')
    expect(wrapper.find('[data-test="dashboard-start-weekly-quiz"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="dashboard-weekly-results"]').attributes('href')).toBe('/reviews/weekly')
  })
})
