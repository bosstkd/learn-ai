// Story #130 : examens, corrections expliquées et énoncés dans la langue choisie, sans influence sur le résultat.
// Serveur simulé : textes selon l'en-tête X-Content-Language, correction calculée sur les IDENTIFIANTS seulement
// (comme le backend) ; réponses courtes acceptées dans les deux langues sans casse ni accents.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleRoadmap, settle } from './helpers'
import { CONTENT_LANGUAGE_HEADER } from '../src/services/api'
import { withCorrectionTexts, withQuestionTexts } from '../src/examLanguage'
import { setLocale } from '../src/i18n'

const FRENCH_ONLY = 'Contenu disponible en anglais uniquement'
const CODE = '```python\nprint(len("abc"))\n```'
const report = (language, fallbackFields = []) => ({ language, fallback: fallbackFields.length > 0, fallbackFields, fields: 10 })

const TEXTS = {
  en: {
    title: 'Python Basics',
    q1: { prompt: 'What does `len` return?', a: 'The length', b: 'The type', why: `It counts items.\n\n${CODE}` },
    q2: { prompt: 'Lists are mutable.', why: 'You can change a list.' },
    s1: { prompt: 'What do connected neurons form?', expected: 'network', why: 'They form a network.' }
  },
  fr: {
    title: 'Les bases de Python',
    q1: { prompt: 'Que renvoie `len` ?', a: 'La longueur', b: 'Le type', why: `Elle compte les éléments.\n\n${CODE}` },
    q2: { prompt: 'Les listes sont modifiables.', why: 'On peut modifier une liste.' },
    s1: { prompt: 'Que forment des neurones connectés ?', expected: 'réseau', why: 'Ils forment un réseau.' }
  }
}
const ACCEPTED = { s1: ['network', 'a network', 'réseau', 'un réseau'] }
const RIGHT = { q1: 'a', q2: 'true' }
const strip = (s) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().trim()

/** Examen servi dans `lang` (ordre des options : b, a — l'ordre du tirage, fixé à l'affichage). */
function examIn(lang, fallbackFields = []) {
  const t = TEXTS[lang]
  // repli : la question q2 n'est pas traduite (texte anglais servi)
  const q2 = fallbackFields.length ? TEXTS.en.q2 : t.q2
  return {
    courseId: 'python-basics', courseTitle: t.title, passThresholdPercent: 80, questionBankSize: 15,
    localization: report(lang, fallbackFields),
    questions: [
      { id: 'q1', type: 'CHOICE', prompt: t.q1.prompt, options: [{ id: 'b', label: t.q1.b }, { id: 'a', label: t.q1.a }] },
      { id: 'q2', type: 'TRUE_FALSE', prompt: q2.prompt, options: [{ id: 'true', label: lang === 'fr' ? 'Vrai' : 'True' }, { id: 'false', label: lang === 'fr' ? 'Faux' : 'False' }] },
      { id: 's1', type: 'SHORT_ANSWER', prompt: t.s1.prompt, options: [], maxAnswerLength: 200 }
    ]
  }
}

/** Correction calculée sur les identifiants (indépendante de la langue), textes dans `lang`. */
function grade(answers, lang, fallbackFields = []) {
  const t = TEXTS[lang]
  const ok = {
    q1: answers.q1 === RIGHT.q1,
    q2: answers.q2 === RIGHT.q2,
    s1: ACCEPTED.s1.map(strip).includes(strip(answers.s1 ?? ''))
  }
  const correct = Object.values(ok).filter(Boolean).length
  const why = (id) => (fallbackFields.includes(`question:${id}.explanation`) ? TEXTS.en[id].why : t[id].why)
  return {
    courseId: 'python-basics', correct, total: 3, scorePercent: Math.floor((correct * 100) / 3), passThresholdPercent: 80,
    passed: correct === 3,
    localization: report(lang, fallbackFields),
    corrections: [
      { questionId: 'q1', answer: answers.q1, correctOptionId: 'a', expectedAnswer: null, correct: ok.q1, explanation: why('q1'), section: { order: 1, title: lang === 'fr' ? 'Pourquoi Python' : 'Why Python', confirmed: true } },
      { questionId: 'q2', answer: answers.q2, correctOptionId: 'true', expectedAnswer: null, correct: ok.q2, explanation: why('q2'), section: null },
      { questionId: 's1', answer: answers.s1, correctOptionId: null, expectedAnswer: t.s1.expected, correct: ok.s1, explanation: why('s1'), section: null }
    ],
    validation: correct === 3 ? { courseId: 'python-basics', stepId: 'python', stepValidated: true, unlockedSteps: [{ id: 'mathematics', title: lang === 'fr' ? 'Mathématiques' : 'Mathematics' }] } : null,
    history: { attempts: 1, passedAttempts: correct === 3 ? 1 : 0 }
  }
}

const languageOf = (options = {}) => options.headers?.[CONTENT_LANGUAGE_HEADER] ?? 'en'

function serveExam(fetchMock, { fallbackFields = [] } = {}) {
  let submitted = null
  fetchMock.mockImplementation((url, options = {}) => {
    const lang = languageOf(options)
    if (url === '/api/me/locale') return jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: JSON.parse(options.body).locale })
    if (url === '/api/exams/python-basics' || url === '/api/exams/python-basics/draw') return jsonResponse(200, examIn(lang, fallbackFields))
    if (url === '/api/exams/python-basics/attempts' && options.method === 'POST') {
      submitted = JSON.parse(options.body).answers
      return jsonResponse(200, grade(submitted, lang, fallbackFields))
    }
    if (url === '/api/exams/python-basics/attempts/latest') {
      // correction rejouée : score ENREGISTRÉ, textes de la langue demandée, pas de validation
      return jsonResponse(200, { exam: examIn(lang, fallbackFields), answers: submitted, result: { ...grade(submitted, lang, fallbackFields), validation: null, localization: undefined }, localization: report(lang, fallbackFields) })
    }
    if (url.startsWith('/api/roadmap')) return jsonResponse(200, sampleRoadmap())
    return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
  })
}

const calls = (fetchMock, url) => fetchMock.mock.calls.filter(([u]) => u === url)

async function switchTo(wrapper, lang) {
  await wrapper.get(`[data-test="language-${lang}"]`).trigger('click')
  await flushPromises()
  await settle()
}

async function openExam() {
  const mounted = await mountAt('/courses/python-basics/exam')
  await flushPromises()
  await settle()
  return mounted
}

async function answerAll(wrapper, { q1 = 'a', q2 = 'true', s1 = 'reseau' } = {}) {
  await wrapper.get(`[data-test="option-q1-${q1}"]`).setValue(true)
  await wrapper.get(`[data-test="option-q2-${q2}"]`).setValue(true)
  await wrapper.get('[data-test="answer-s1"]').setValue(s1)
}

async function submit(wrapper) {
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  await settle()
}

describe('bilingual exams (story #130)', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    sessionStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    setLocale('en')
  })

  it('serves questions and options in French, in the French language, with the same identifiers as in English', async () => {
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'fr' })
    setLocale('fr')
    serveExam(fetchMock)
    const { wrapper } = await openExam()

    expect(languageOf(calls(fetchMock, '/api/exams/python-basics')[0][1])).toBe('fr')
    const prompt = wrapper.get('[data-test="question-q1"] legend .inline-text')
    expect(prompt.text()).toBe('Que renvoie len ?')
    expect(prompt.attributes('lang')).toBe('fr')
    expect(wrapper.get('[data-test="question-q1"]').text()).toContain('La longueur')
    expect(wrapper.get('[data-test="question-q2"]').text()).toContain('Vrai')
    expect(wrapper.get('[data-test="exam-heading"]').attributes('lang')).toBe('fr')
    expect(wrapper.find('[data-test="content-fallback"]').exists()).toBe(false)
    // mêmes identifiants de questions et d'options qu'en anglais
    expect(wrapper.find('[data-test="option-q1-a"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="answer-s1"]').exists()).toBe(true)
    wrapper.unmount()
  })

  it('switching language between loading and submitting keeps the draw, the answers and gives the same score', async () => {
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'fr' })
    setLocale('fr')
    serveExam(fetchMock)
    const { wrapper } = await openExam()
    await answerAll(wrapper)
    await wrapper.get('[data-test="exam-goto-3"]').trigger('click')

    await switchTo(wrapper, 'en')
    // textes relus SANS nouveau tirage : GET /draw seulement, ordre des options et réponses conservés
    expect(calls(fetchMock, '/api/exams/python-basics')).toHaveLength(1)
    expect(calls(fetchMock, '/api/exams/python-basics/draw')).toHaveLength(1)
    expect(languageOf(calls(fetchMock, '/api/exams/python-basics/draw')[0][1])).toBe('en')
    expect(wrapper.get('[data-test="question-q1"] legend').text()).toContain('What does len return?')
    const labels = wrapper.findAll('[data-test="question-q1"] .exam-option').map((o) => o.text())
    expect(labels).toEqual(['The type', 'The length'])
    expect(wrapper.get('[data-test="option-q1-a"]').element.checked).toBe(true)
    expect(wrapper.get('[data-test="answer-s1"]').element.value).toBe('reseau')
    expect(wrapper.get('[data-test="exam-slide-3"]').isVisible()).toBe(true)

    await submit(wrapper)
    const posted = calls(fetchMock, '/api/exams/python-basics/attempts').find(([, o]) => o.method === 'POST')
    expect(JSON.parse(posted[1].body)).toEqual({ answers: { q1: 'a', q2: 'true', s1: 'reseau' } })
    expect(wrapper.get('[data-test="exam-score"]').text()).toContain('3/3')
    expect(wrapper.get('[data-test="explanation-q1"]').text()).toContain('It counts items.')
    wrapper.unmount()
  })

  it('the same answers give the same score and the same correct questions in French and in English', async () => {
    const outcomes = {}
    for (const lang of ['fr', 'en']) {
      localStorage.clear()
      sessionStorage.clear()
      fetchMock.mockReset()
      loginAs({ id: 'u1', email: 'ada@example.com', locale: lang })
      setLocale(lang)
      serveExam(fetchMock)
      const { wrapper } = await openExam()
      // réponse française ACCENTUÉE dans les deux langues, deuxième question fausse
      await answerAll(wrapper, { q2: 'false', s1: 'Réseau' })
      await submit(wrapper)
      outcomes[lang] = {
        body: JSON.parse(calls(fetchMock, '/api/exams/python-basics/attempts').find(([, o]) => o.method === 'POST')[1].body),
        score: wrapper.get('[data-test="exam-score"]').text().replace(/\D+/g, ' ').trim(),
        statuses: ['q1', 'q2', 's1'].map((id) => wrapper.get(`[data-test="correction-${id}"]`).classes().join(' ')),
        threshold: wrapper.get('[data-test="exam-threshold"]').text().replace(/\D+/g, '')
      }
      wrapper.unmount()
    }
    expect(outcomes.fr.body).toEqual(outcomes.en.body)
    expect(outcomes.fr.score).toBe(outcomes.en.score)
    expect(outcomes.fr.statuses).toEqual(outcomes.en.statuses)
    expect(outcomes.fr.statuses[1]).toContain('exam-correction--wrong')
    expect(outcomes.fr.statuses[2]).toContain('exam-correction--correct')
    expect(outcomes.fr.threshold).toBe(outcomes.en.threshold)
  })

  it('accepts a short answer with or without accents and never validates another question with it', async () => {
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'fr' })
    setLocale('fr')
    serveExam(fetchMock)
    const { wrapper } = await openExam()
    // « reseau » tapé sans accent : envoyé tel quel, accepté ; la réponse de s1 n'est pas une option de q1
    await answerAll(wrapper, { q1: 'b', s1: 'reseau' })
    await submit(wrapper)
    expect(wrapper.get('[data-test="correction-s1"]').classes()).toContain('exam-correction--correct')
    expect(wrapper.get('[data-test="correction-q1"]').classes()).toContain('exam-correction--wrong')
    expect(wrapper.get('[data-test="expected-s1"]').text()).toContain('réseau')
    wrapper.unmount()
  })

  it('marks a question and a correction served in English with "Contenu disponible en anglais uniquement"', async () => {
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'fr' })
    setLocale('fr')
    serveExam(fetchMock, { fallbackFields: ['question:q2.prompt', 'question:q2.explanation'] })
    const { wrapper } = await openExam()
    const notice = wrapper.get('[data-test="question-q2"] [data-test="content-fallback"]')
    expect(notice.text()).toBe(FRENCH_ONLY)
    expect(wrapper.get('[data-test="question-q2"] legend .inline-text').attributes('lang')).toBe('en')
    expect(wrapper.find('[data-test="question-q1"] [data-test="content-fallback"]').exists()).toBe(false)

    await answerAll(wrapper)
    await submit(wrapper)
    expect(wrapper.get('[data-test="correction-q2"] [data-test="content-fallback"]').text()).toBe(FRENCH_ONLY)
    expect(wrapper.find('[data-test="correction-q1"] [data-test="content-fallback"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('an exam passed in French keeps its validation and unlocked modules when the correction is shown in English', async () => {
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'fr' })
    setLocale('fr')
    serveExam(fetchMock)
    const { wrapper } = await openExam()
    await answerAll(wrapper)
    await submit(wrapper)
    expect(wrapper.get('[data-test="unlocked-steps"]').text()).toContain('Mathématiques')
    expect(calls(fetchMock, '/api/roadmap').length + fetchMock.mock.calls.filter(([u]) => u.startsWith('/api/roadmap?')).length).toBeGreaterThan(0)

    await switchTo(wrapper, 'en')
    expect(languageOf(calls(fetchMock, '/api/exams/python-basics/attempts/latest')[0][1])).toBe('en')
    expect(wrapper.get('[data-test="explanation-q2"]').text()).toContain('You can change a list.')
    expect(wrapper.get('[data-test="exam-status"]').text()).toBe('Course validated')
    expect(wrapper.find('[data-test="unlocked-steps"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="exam-score"]').text()).toContain('3/3')
    // le module débloqué reste débloqué : la roadmap rechargée est celle du serveur, quelle que soit la langue
    expect(calls(fetchMock, '/api/exams/python-basics/attempts').filter(([, o]) => o.method === 'POST')).toHaveLength(1)
    wrapper.unmount()
  })

  it('copies the same code byte for byte from a French and an English correction', async () => {
    const writeText = vi.fn(() => Promise.resolve())
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    loginAs({ id: 'u1', email: 'ada@example.com', locale: 'fr' })
    setLocale('fr')
    serveExam(fetchMock)
    const { wrapper } = await openExam()
    await answerAll(wrapper)
    await submit(wrapper)
    await wrapper.get('[data-test="explanation-q1"] [data-test="code-copy"]').trigger('click')
    await flushPromises()
    await switchTo(wrapper, 'en')
    expect(wrapper.get('[data-test="explanation-q1"]').text()).toContain('It counts items.')
    await wrapper.get('[data-test="explanation-q1"] [data-test="code-copy"]').trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledTimes(2)
    expect(writeText.mock.calls[0][0]).toBe('print(len("abc"))\n')
    expect(writeText.mock.calls[1][0]).toBe(writeText.mock.calls[0][0])
    wrapper.unmount()
  })

  it('replaces only texts: identifiers, order, scores and validation are untouched (pure helpers)', () => {
    const fr = examIn('fr')
    const en = withQuestionTexts(fr, examIn('en'))
    expect(en.questions.map((q) => q.id)).toEqual(fr.questions.map((q) => q.id))
    expect(en.questions[0].options.map((o) => o.id)).toEqual(['b', 'a'])
    expect(en.questions[0].options[1].label).toBe('The length')
    expect(en.questionBankSize).toBe(15)
    const result = grade({ q1: 'a', q2: 'true', s1: 'réseau' }, 'fr')
    const replayed = withCorrectionTexts(result, { ...grade({ q1: 'a', q2: 'true', s1: 'réseau' }, 'en'), validation: null, scorePercent: 0 })
    expect(replayed.scorePercent).toBe(result.scorePercent)
    expect(replayed.validation).toEqual(result.validation)
    expect(replayed.corrections.map((c) => c.correct)).toEqual(result.corrections.map((c) => c.correct))
    expect(replayed.corrections[2].expectedAnswer).toBe('network')
    expect(replayed.corrections[0].section).toEqual({ order: 1, title: 'Why Python', confirmed: true })
    expect(withQuestionTexts(null, examIn('en'))).toBe(null)
  })
})
