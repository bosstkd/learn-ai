// Story #140 : quiz de révision mixte (questions des cours validés, alternées) : affichage, correction une à une,
// score final, état vide, textes dans la langue affichée et changement de langue sans perte des réponses.
// Serveur simulé : textes selon l'en-tête X-Content-Language.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleRoadmap, settle } from './helpers'
import { CONTENT_LANGUAGE_HEADER } from '../src/services/api'
import { quizIds, quizScore, withQuizTexts } from '../src/reviewQuizLanguage'
import { quizMinCourses, quizThemes, quizUnlockedFor } from '../src/reviewQuizThemes'
import { setLocale } from '../src/i18n'

const TEXTS = {
  en: { basics: 'Python Basics', data: 'Data Structures', types: 'Which type does `3.0` have?', float: 'A float', int: 'An integer',
    why: 'A decimal point makes a float.', list: 'Lists keep their order.', listWhy: 'A list is ordered.' },
  fr: { basics: 'Les bases de Python', data: 'Structures de données', types: 'Quel est le type de `3.0` ?', float: 'Un flottant',
    int: 'Un entier', why: 'Un point décimal donne un flottant.', list: 'Les listes gardent leur ordre.', listWhy: 'Une liste est ordonnée.' }
}
const languageOf = (options = {}) => options.headers?.[CONTENT_LANGUAGE_HEADER] ?? 'en'
const report = (language) => ({ language, fields: 6, fallbackFields: [], fallback: false })

function questionsIn(lang) {
  const t = TEXTS[lang]
  return [
    { id: 'python-basics:types', courseId: 'python-basics', courseTitle: t.basics,
      question: { id: 'types', prompt: t.types, type: 'CHOICE', options: [{ id: 'b', label: t.int }, { id: 'a', label: t.float }] } },
    { id: 'python-data:order', courseId: 'python-data', courseTitle: t.data,
      question: { id: 'order', prompt: t.list, type: 'TRUE_FALSE', options: [{ id: 'true', label: lang === 'fr' ? 'Vrai' : 'True' }, { id: 'false', label: lang === 'fr' ? 'Faux' : 'False' }] } }
  ]
}

function resultIn(lang, body) {
  const t = TEXTS[lang]
  const types = body.questionId === 'python-basics:types'
  const expected = types ? 'a' : 'true'
  return {
    id: body.questionId, questionId: types ? 'types' : 'order', givenAnswer: body.answer, correct: body.answer === expected,
    expectedAnswer: expected, expectedLabel: types ? t.float : (lang === 'fr' ? 'Vrai' : 'True'),
    explanation: types ? t.why : t.listWhy, section: 1, localization: report(lang)
  }
}

function serve(fetchMock, { empty = false, min } = {}) {
  fetchMock.mockImplementation((url, options = {}) => {
    const lang = languageOf(options)
    if (url === '/api/me/locale') return jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: JSON.parse(options.body).locale })
    if (url === '/api/reviews/quiz') {
      if (empty) return jsonResponse(404, { code: 'REVIEW_QUIZ_EMPTY', message: 'x', errors: {}, ...(min ? { params: { min } } : {}) })
      return jsonResponse(200, { roadmapId: 'ai-engineer', validatedCourses: 2, countsTowardsExam: false, questions: questionsIn(lang), localization: report(lang) })
    }
    if (url.startsWith('/api/reviews/quiz/questions?')) {
      const ids = decodeURIComponent(url.split('ids=')[1]).split(',')
      return jsonResponse(200, { roadmapId: 'ai-engineer', questions: questionsIn(lang).filter((q) => ids.includes(q.id)), localization: report(lang) })
    }
    if (url === '/api/reviews/quiz/answers') return jsonResponse(200, resultIn(lang, JSON.parse(options.body)))
    if (url.startsWith('/api/roadmap')) return jsonResponse(200, sampleRoadmap())
    return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
  })
}

const calls = (fetchMock, prefix) => fetchMock.mock.calls.filter(([u]) => u.startsWith(prefix))
const draws = (fetchMock) => fetchMock.mock.calls.filter(([u]) => u === '/api/reviews/quiz')
const mounted = []

async function open() {
  const m = await mountAt('/reviews/quiz')
  mounted.push(m.wrapper)
  await flushPromises()
  await settle()
  return m
}

async function answer(wrapper, qid, option) {
  await wrapper.get(`[data-test="recall-option-${qid}-${option}"]`).setValue(true)
  await wrapper.get(`[data-test="recall-form-${qid}"]`).trigger('submit')
  await flushPromises()
}

describe('reviewQuizLanguage (pure)', () => {
  it('replaces the texts only, keeping ids, displayed option order and the rest', () => {
    const shown = questionsIn('en')
    const next = withQuizTexts(shown, [questionsIn('fr')[0]])
    expect(next[0].question.prompt).toBe(TEXTS.fr.types)
    expect(next[0].question.options.map((o) => o.id)).toEqual(['b', 'a'])
    expect(next[0].question.options.map((o) => o.label)).toEqual([TEXTS.fr.int, TEXTS.fr.float])
    expect(next[0].courseTitle).toBe(TEXTS.fr.basics)
    expect(next[1]).toBe(shown[1])
    expect(quizIds(shown)).toEqual(['python-basics:types', 'python-data:order'])
    expect(quizScore({ a: { correct: true }, b: { correct: false } })).toEqual({ answered: 2, correct: 1 })
  })
})

describe('reviewQuizThemes (pure, story #65)', () => {
  const q = (courseId, n, title = courseId) => ({ id: `${courseId}:${n}`, courseId, courseTitle: title })

  it('opens the quiz from the threshold sent by the server (story #163: no copy on the screen side)', () => {
    expect(quizMinCourses({ reviewQuizMinCourses: 2 })).toBe(2)
    expect(quizMinCourses({ reviewQuizMinCourses: 4 })).toBe(4)
    expect(quizMinCourses({})).toBeNull()
    expect(quizMinCourses(null)).toBeNull()
    expect(quizMinCourses({ reviewQuizMinCourses: 0 })).toBeNull()
    expect(quizUnlockedFor(0, 2)).toBe(false)
    expect(quizUnlockedFor(1, 2)).toBe(false)
    expect(quizUnlockedFor(2, 2)).toBe(true)
    expect(quizUnlockedFor(2, 3)).toBe(false)
    expect(quizUnlockedFor(undefined, 2)).toBe(false)
    // seuil inconnu : ouvert dès un cours validé, le serveur tranche
    expect(quizUnlockedFor(1, null)).toBe(true)
    expect(quizUnlockedFor(0, null)).toBe(false)
  })

  it('scores each topic and lists the ones to work on first, weakest first', () => {
    const questions = [q('a', 1), q('b', 1), q('a', 2), q('c', 1), q('b', 2), q('a', 3), q('c', 2)]
    const results = {
      'a:1': { correct: true }, 'a:2': { correct: true }, 'a:3': { correct: false },
      'b:1': { correct: false }, 'b:2': { correct: false },
      'c:1': { correct: true }, 'c:2': { correct: false }
    }
    const themes = quizThemes(questions, results, 60)
    expect(themes.map((t) => [t.courseId, t.correct, t.total, t.percent, t.toReview])).toEqual([
      ['b', 0, 2, 0, true], ['c', 1, 2, 50, true], ['a', 2, 3, 67, false]])
    // le seuil est strict : 60 % pile = acquis
    expect(quizThemes([q('x', 1), q('x', 2), q('x', 3), q('x', 4), q('x', 5)],
      { 'x:1': { correct: true }, 'x:2': { correct: true }, 'x:3': { correct: true } }, 60)[0].toReview).toBe(false)
    // question non répondue = non réussie, comptée dans le total
    expect(quizThemes([q('y', 1), q('y', 2)], { 'y:1': { correct: true } })[0]).toMatchObject({ answered: 1, total: 2, percent: 50 })
  })
})

describe('ReviewQuizView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    loginAs()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    mounted.splice(0).forEach((w) => w.unmount())
    vi.unstubAllGlobals()
  })

  it('shows mixed questions with their course, grades them one by one and ends with the score', async () => {
    serve(fetchMock)
    const { wrapper } = await open()
    expect(wrapper.get('[data-test="quiz-heading"]').text()).toBe('Mixed review quiz')
    expect(wrapper.get('[data-test="quiz-not-scored"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="quiz-course-0"]').text()).toContain('Python Basics')
    expect(wrapper.get('[data-test="quiz-course-1"]').text()).toContain('Data Structures')
    expect(wrapper.find('[data-test="quiz-summary"]').exists()).toBe(false)

    await answer(wrapper, 'types', 'a')
    expect(wrapper.get('[data-test="recall-status-types"]').text()).toBe('Correct!')
    expect(wrapper.get('[data-test="quiz-progress"]').text()).toContain('1 of 2')
    await answer(wrapper, 'order', 'false')
    expect(wrapper.get('[data-test="recall-expected-order"]').text()).toContain('True')

    const posts = calls(fetchMock, '/api/reviews/quiz/answers')
    expect(posts.map(([, o]) => JSON.parse(o.body))).toEqual([
      { questionId: 'python-basics:types', answer: 'a' }, { questionId: 'python-data:order', answer: 'false' }])
    expect(wrapper.get('[data-test="quiz-score"]').text()).toBe('You got 1 of 2 right.')
    // story #65 : résultat par thème, thème raté en tête avec un lien vers ses points clés
    const themes = wrapper.findAll('[data-test^="quiz-theme-python"]').filter((w) => w.attributes('data-review'))
    expect(themes.map((w) => w.attributes('data-test'))).toEqual(['quiz-theme-python-data', 'quiz-theme-python-basics'])
    expect(wrapper.get('[data-test="quiz-theme-python-data"]').attributes('data-review')).toBe('true')
    expect(wrapper.get('[data-test="quiz-theme-state-python-data"]').text()).toBe('To work on')
    expect(wrapper.get('[data-test="quiz-theme-review-python-data"]').attributes('href')).toBe('/courses/python-data/takeaways')
    expect(wrapper.get('[data-test="quiz-theme-score-python-basics"]').text()).toBe('1 of 1 right (100%)')
    expect(wrapper.get('[data-test="quiz-theme-state-python-basics"]').text()).toBe('Solid')
    expect(wrapper.find('[data-test="quiz-theme-review-python-basics"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="quiz-themes-ok"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="quiz-themes-rule"]').text()).toContain('60%')

    await wrapper.get('[data-test="quiz-again"]').trigger('click')
    await flushPromises()
    expect(draws(fetchMock)).toHaveLength(2)
    expect(wrapper.find('[data-test="quiz-summary"]').exists()).toBe(false)
  })

  it('explains that a course must be validated first when there is no quiz', async () => {
    serve(fetchMock, { empty: true, min: 2 })
    const { wrapper } = await open()
    expect(wrapper.get('[data-test="quiz-empty"]').text()).toContain('validate at least 2 courses')
    expect(wrapper.find('[data-test="quiz-error"]').exists()).toBe(false)
  })

  it('shows the threshold sent with the 404, never a copy of it (story #163)', async () => {
    serve(fetchMock, { empty: true, min: 3 })
    let { wrapper } = await open()
    expect(wrapper.get('[data-test="quiz-empty"]').text()).toContain('validate at least 3 courses')
    mounted.splice(0).forEach((w) => w.unmount())

    // sans paramètre : message traduit du code (errors.REVIEW_QUIZ_EMPTY sans seuil connu => repli) ou seuil de la roadmap
    serve(fetchMock, { empty: true });
    ({ wrapper } = await open())
    expect(wrapper.get('[data-test="quiz-empty"]').text()).not.toBe('')
  })

  it('serves the questions in the displayed language and switching language keeps the answers', async () => {
    serve(fetchMock)
    setLocale('fr')
    const { wrapper } = await open()
    expect(languageOf(draws(fetchMock)[0][1])).toBe('fr')
    expect(wrapper.get('[data-test="recall-prompt-types"]').text()).toContain('Quel est le type de')
    expect(wrapper.get('[data-test="quiz-course-0"] [lang]').attributes('lang')).toBe('fr')
    await answer(wrapper, 'types', 'b')
    expect(wrapper.get('[data-test="recall-explanation-types"]').text()).toContain('Un point décimal')

    await wrapper.get('[data-test="language-en"]').trigger('click')
    await flushPromises()
    await settle()

    expect(draws(fetchMock)).toHaveLength(1) // aucun nouveau tirage
    const texts = calls(fetchMock, '/api/reviews/quiz/questions?')
    expect(texts).toHaveLength(1)
    expect(languageOf(texts[0][1])).toBe('en')
    expect(wrapper.get('[data-test="recall-prompt-types"]').text()).toContain('Which type does')
    expect(wrapper.get('[data-test="quiz-course-0"]').text()).toContain('Python Basics')
    // réponse et correction gardées, textes de la correction relus (sans compter une nouvelle réponse)
    expect(wrapper.get('[data-test="recall-status-types"]').text()).toBe('Not quite.')
    expect(wrapper.get('[data-test="recall-explanation-types"]').text()).toContain('A decimal point')
    const posts = calls(fetchMock, '/api/reviews/quiz/answers').map(([, o]) => JSON.parse(o.body))
    expect(posts).toEqual([{ questionId: 'python-basics:types', answer: 'b' },
      { questionId: 'python-basics:types', answer: 'b', reread: true }])
    expect(wrapper.get('[data-test="quiz-progress"]').text()).toContain('1 of 2')
  })
})
