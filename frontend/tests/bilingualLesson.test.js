// Story #129 : leçons, points clés, résumés, questions de rappel, roadmap et positionnement dans la langue choisie ;
// mention « Contenu disponible en anglais uniquement » à l'endroit de chaque bloc servi en repli ; changement de
// langue au milieu d'une leçon = texte rechargé, même section (reprise #25), progression inchangée ; code identique.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import {
  jsonResponse, loginAs, mountAt, sampleCourse, sampleQuestionnaire, sampleRecall, sampleRecallResult, sampleRoadmap,
  sampleRoadmaps, settle
} from './helpers'
import ContentFallbackNotice from '../src/components/ContentFallbackNotice.vue'
import { CONTENT_LANGUAGE_HEADER } from '../src/services/api'
import { contentLanguageOf, isFallback } from '../src/contentLanguage'
import { setLocale } from '../src/i18n'

const CODE = '```python\nprint("hi")\n```\n'
const FRENCH_ONLY = 'Contenu disponible en anglais uniquement'

/** Rapport `localization` d'une réponse (story #128). */
const report = (language, fallbackFields = []) => ({ language, fallback: fallbackFields.length > 0, fallbackFields, fields: 10 })

/** Cours servi en français (section 2 non traduite si `partial`). */
function frenchCourse(overrides = {}, partial = false) {
  const english = sampleCourse()
  const fr = sampleCourse({
    title: 'Les bases de Python',
    summary: 'Variables, types, structures de contrôle et fonctions.',
    lessonSummary: ['Python est la **colle** de l’IA.', 'Les types appartiennent aux valeurs.', 'Les fonctions commencent par `def`.'],
    localization: report('fr', partial ? ['course:python-basics.section:2.markdown', 'course:python-basics.section:2.keyTakeaways[0]'] : []),
    ...overrides
  })
  fr.sections = english.sections.map((s) => (s.order === 2 && partial ? s : {
    ...s,
    title: `Section ${s.order} en français`,
    markdown: s.order === 1 ? `Python est **le** langage.\n\n${CODE}` : `Texte français de la section ${s.order}.\n`,
    keyTakeaways: s.keyTakeaways.map((_, i) => `Point clé ${s.order}.${i + 1}`)
  }))
  return fr
}

const englishCourse = (overrides = {}) => sampleCourse({ localization: report('en'), ...overrides })

const languageOf = (options = {}) => options.headers?.[CONTENT_LANGUAGE_HEADER]

/**
 * Serveur simulé qui sert le cours dans la langue de l'en-tête X-Content-Language (story #129), enregistre la
 * section affichée (PUT progress) et accepte l'enregistrement de la langue du compte (PATCH /api/me/locale).
 */
function serveBilingual(fetchMock, { fr = frenchCourse(), en = englishCourse(), recall = null } = {}) {
  fetchMock.mockImplementation((url, options = {}) => {
    if (url === '/api/me/locale') return jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: JSON.parse(options.body).locale })
    if (/\/recall\/start$/.test(url)) return jsonResponse(200, { closedBook: true, openElsewhere: false })
    if (/\/recall$/.test(url) && (options.method ?? 'GET') === 'POST') return jsonResponse(200, sampleRecallResult(true))
    if (/\/recall$/.test(url)) return recall ? jsonResponse(200, recall(languageOf(options))) : jsonResponse(404, { code: 'RECALL_NOT_FOUND', errors: {} })
    if (/\/view$/.test(url)) return jsonResponse(204, null)
    if (url.startsWith('/api/progress/')) {
      const section = JSON.parse(options.body).section
      return jsonResponse(200, { courseId: 'python-basics', status: 'IN_PROGRESS', started: false, lastSection: section, readSections: [1, section], totalSections: 3, allSectionsRead: false })
    }
    if (url.startsWith('/api/roadmap')) return jsonResponse(200, sampleRoadmap())
    if (url.startsWith('/api/courses/python-basics')) return jsonResponse(200, languageOf(options) === 'fr' ? fr : en)
    return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
  })
}

const courseCalls = (fetchMock) => fetchMock.mock.calls.filter(([url]) => url === '/api/courses/python-basics')
const progressCalls = (fetchMock) => fetchMock.mock.calls.filter(([url]) => url.startsWith('/api/progress/'))

async function switchTo(wrapper, lang) {
  await wrapper.get(`[data-test="language-${lang}"]`).trigger('click')
  await flushPromises()
  await settle()
  await vi.waitFor(() => expect(wrapper.find('[data-test="markdown"][aria-busy="true"]').exists()).toBe(false))
}

describe('bilingual lessons (story #129)', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    window.scrollTo = vi.fn()
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    setLocale('en')
  })

  it('asks the API for the content in the displayed language', async () => {
    expect(contentLanguageOf('fr')).toBe('fr')
    expect(contentLanguageOf('en-XA')).toBe('en')
    loginAs()
    serveBilingual(fetchMock)
    setLocale('fr')
    await mountAt('/courses/python-basics')
    await flushPromises()
    expect(languageOf(courseCalls(fetchMock)[0][1])).toBe('fr')
  })

  it('shows the lesson, sections, key takeaways and lesson summary in French when FR is selected', async () => {
    loginAs()
    serveBilingual(fetchMock)
    setLocale('fr')
    const { wrapper } = await mountAt('/courses/python-basics?section=3')
    await flushPromises()
    await vi.waitFor(() => expect(wrapper.find('[data-test="lesson-summary"]').exists()).toBe(true))

    expect(wrapper.get('[data-test="course-heading"]').text()).toBe('Les bases de Python')
    expect(wrapper.get('[data-test="course-heading"]').attributes('lang')).toBe('fr')
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Section 3 en français')
    expect(wrapper.get('[data-test="course-section"] [data-test="markdown"]').attributes('lang')).toBe('fr')
    expect(wrapper.get('[data-test="key-takeaways"]').text()).toContain('Point clé 3.1')
    expect(wrapper.get('[data-test="key-takeaways"] [data-test="markdown"]').attributes('lang')).toBe('fr')
    expect(wrapper.get('[data-test="lesson-summary"]').text()).toContain('Les types appartiennent aux valeurs.')
    // tout est traduit : aucune mention de repli
    expect(wrapper.find('[data-test="content-fallback"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="english-content-badge"]').exists()).toBe(false)
  })

  it('shows the same screens in English when EN is selected', async () => {
    loginAs()
    serveBilingual(fetchMock)
    const { wrapper } = await mountAt('/courses/python-basics?section=1')
    await flushPromises()
    expect(languageOf(courseCalls(fetchMock)[0][1])).toBe('en')
    expect(wrapper.get('[data-test="course-heading"]').text()).toBe('Python Basics')
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Why Python')
    expect(wrapper.get('[data-test="course-section"] [data-test="markdown"]').attributes('lang')).toBe('en')
    expect(wrapper.find('[data-test="content-fallback"]').exists()).toBe(false)
  })

  it('marks each block served in English with the translated mention, the rest of the page staying in French', async () => {
    loginAs()
    serveBilingual(fetchMock, { fr: frenchCourse({}, true) })
    setLocale('fr')
    const { wrapper } = await mountAt('/courses/python-basics?section=2')
    await flushPromises()

    const section = wrapper.get('[data-test="course-section"]')
    // le texte de la section et ses points clés sont en repli : une mention à chacun de ces endroits
    const notices = section.findAll('[data-test="content-fallback"]')
    expect(notices).toHaveLength(2)
    notices.forEach((n) => expect(n.text()).toBe(FRENCH_ONLY))
    expect(section.get('[data-test="markdown"]').attributes('lang')).toBe('en')
    expect(section.get('[data-test="key-takeaways"]').text()).toContain(FRENCH_ONLY)
    // le reste de la page reste en français : en-tête traduit sans mention, interface en français
    expect(wrapper.get('[data-test="course-header"]').find('[data-test="content-fallback"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="next-section"]').text()).toContain('Suivant')

    // une section traduite n'a pas de mention
    await wrapper.get('[data-test="toc-1"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="course-section"]').find('[data-test="content-fallback"]').exists()).toBe(false)
  })

  it('reloads the text when the language changes mid-lesson, keeping the resumed section and the progress', async () => {
    loginAs()
    // reprise (#25) : le cours rouvert sans ?section reprend à la section 2
    serveBilingual(fetchMock, { en: englishCourse({ lastSection: 2 }), fr: frenchCourse({ lastSection: 2 }) })
    const { wrapper, router } = await mountAt('/courses/python-basics')
    await flushPromises()
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Variables')
    expect(wrapper.find('[data-test="course-resumed"]').exists()).toBe(true)
    const saved = progressCalls(fetchMock).length

    await switchTo(wrapper, 'fr')

    expect(languageOf(courseCalls(fetchMock).at(-1)[1])).toBe('fr')
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Section 2 en français')
    expect(wrapper.get('[data-test="section-position"]').text()).toContain('2')
    expect(wrapper.find('[data-test="loading"]').exists()).toBe(false)
    expect(router.currentRoute.value.query.section).toBeUndefined() // pas de retour au début, URL inchangée
    // aucune nouvelle lecture ni progression enregistrée par le changement de langue
    expect(progressCalls(fetchMock).length).toBe(saved)

    await switchTo(wrapper, 'en')
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Variables')
    expect(progressCalls(fetchMock).length).toBe(saved)
  })

  it('keeps the same section when it was chosen in the URL and the server position lags behind', async () => {
    loginAs()
    serveBilingual(fetchMock, { en: englishCourse({ lastSection: 1 }), fr: frenchCourse({ lastSection: 1 }) })
    const { wrapper } = await mountAt('/courses/python-basics?section=3')
    await flushPromises()
    await switchTo(wrapper, 'fr')
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Section 3 en français')
  })

  it('copies exactly the same code in French and in English', async () => {
    const writeText = vi.fn(() => Promise.resolve())
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    loginAs()
    serveBilingual(fetchMock)
    const { wrapper } = await mountAt('/courses/python-basics?section=1')
    await flushPromises()
    await vi.waitFor(() => expect(wrapper.find('[data-test="code-copy"]').exists()).toBe(true))
    await wrapper.get('[data-test="code-copy"]').trigger('click')
    await flushPromises()

    await switchTo(wrapper, 'fr')
    await vi.waitFor(() => expect(wrapper.find('[data-test="code-copy"]').exists()).toBe(true))
    expect(wrapper.get('[data-test="course-section"] [data-test="markdown"]').text()).toContain('Python est')
    await wrapper.get('[data-test="code-copy"]').trigger('click')
    await flushPromises()

    expect(writeText).toHaveBeenCalledTimes(2)
    expect(writeText.mock.calls[0][0]).toBe('print("hi")\n')
    expect(writeText.mock.calls[1][0]).toBe(writeText.mock.calls[0][0])
    // bouton Copier inchangé (#106/#107) : libellé et nom accessible fixes, région d'annonce présente
    expect(wrapper.get('[data-test="code-copy"]').attributes('aria-label')).toBeTruthy()
    expect(wrapper.find('[data-test="code-copy-status"]').exists()).toBe(true)
  })

  it('translates a started recall quiz in place, keeping the answers already given', async () => {
    loginAs()
    const recall = (lang) => (lang === 'fr'
      ? sampleRecall({
        localization: report('fr', ['question:braces.prompt']),
        questions: [
          { ...sampleRecall().questions[0], prompt: 'Pourquoi Python est-il le langage principal de l’IA ?', options: [{ id: 'b', label: 'Ses bibliothèques, comme `numpy`' }, { id: 'a', label: 'C’est le plus rapide' }] },
          sampleRecall().questions[1]
        ]
      })
      : sampleRecall({ localization: report('en') }))
    serveBilingual(fetchMock, { recall })
    const { wrapper } = await mountAt('/courses/python-basics?section=1')
    await flushPromises()
    await wrapper.get('[data-test="recall-start"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="recall-option-why-b"]').setValue(true)
    await wrapper.get('[data-test="recall-form-why"]').trigger('submit')
    await flushPromises()
    expect(wrapper.find('[data-test="recall-feedback-why"]').exists()).toBe(true)

    await switchTo(wrapper, 'fr')

    expect(wrapper.get('[data-test="recall-prompt-why"]').text()).toContain('Pourquoi Python')
    expect(wrapper.get('[data-test="recall-prompt-why"] .inline-text').attributes('lang')).toBe('fr')
    // ordre des options conservé (a puis b), libellés traduits
    const labels = wrapper.get('[data-test="recall-question-why"]').findAll('.exam-option').map((o) => o.text())
    expect(labels[0]).toContain('C’est le plus rapide')
    expect(labels[1]).toContain('Ses bibliothèques')
    // réponse déjà corrigée conservée, quiz toujours « livre fermé »
    expect(wrapper.find('[data-test="recall-feedback-why"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="section-hidden"]').exists()).toBe(true)
    // question non traduite : mention de repli à son endroit seulement
    expect(wrapper.get('[data-test="recall-question-braces"]').text()).toContain(FRENCH_ONLY)
    expect(wrapper.get('[data-test="recall-question-why"]').text()).not.toContain(FRENCH_ONLY)
  })
})

describe('bilingual roadmap and placement (story #129)', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    window.scrollTo = vi.fn()
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    setLocale('en')
  })

  function frenchRoadmap() {
    const roadmap = sampleRoadmap({ description: 'De Python à l’IA en production.', localization: report('fr', ['step:machine-learning.description']) })
    roadmap.steps = roadmap.steps.map((s) => (s.id === 'python' ? { ...s, title: 'Python (fr)', description: 'Apprenez Python.' } : s))
    return roadmap
  }

  it('reloads the module titles and descriptions in the new language without changing progress or unlocking', async () => {
    loginAs()
    fetchMock.mockImplementation((url, options = {}) => {
      if (url === '/api/me/locale') return jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: 'fr' })
      if (url.startsWith('/api/roadmaps')) return jsonResponse(200, sampleRoadmaps())
      if (url.startsWith('/api/roadmap')) return jsonResponse(200, languageOf(options) === 'fr' ? frenchRoadmap() : sampleRoadmap({ localization: report('en') }))
      return jsonResponse(404, { errors: {} })
    })
    const { wrapper } = await mountAt('/roadmap')
    await settle()
    await flushPromises()
    const statuses = () => wrapper.findAll('[data-test="step-status"]').map((b) => b.text())
    const statusesBefore = wrapper.findAll('[data-test^="step-"][data-status]').map((s) => s.attributes('data-status'))
    expect(wrapper.get('[data-test="step-python"] [data-test="step-description"]').text()).toBe('Learn Python.')
    expect(statuses().length).toBeGreaterThan(0)

    await wrapper.get('[data-test="language-fr"]').trigger('click')
    await flushPromises()

    const python = wrapper.get('[data-test="step-python"]')
    expect(python.get('[data-test="step-description"]').text()).toBe('Apprenez Python.')
    expect(python.get('[data-test="step-description"]').attributes('lang')).toBe('fr')
    expect(python.find('[data-test="content-fallback"]').exists()).toBe(false)
    // description non traduite : mention à son endroit, attribut lang anglais
    const ml = wrapper.get('[data-test="step-machine-learning"]')
    expect(ml.get('[data-test="content-fallback"]').text()).toBe(FRENCH_ONLY)
    expect(ml.get('[data-test="step-description"]').attributes('lang')).toBe('en')
    // mêmes statuts, même progression
    expect(wrapper.findAll('[data-test^="step-"][data-status]').map((s) => s.attributes('data-status'))).toEqual(statusesBefore)
    expect(wrapper.get('[data-test="progress-count"]').text()).toContain('2')
  })

  it('translates the placement questions without restarting it nor losing the answers', async () => {
    loginAs()
    const french = sampleQuestionnaire({ localization: report('fr', ['placement:ai-engineer-placement.q.programming-len.prompt']) })
    french.questions = french.questions.map((q) => (q.id === 'goal' ? { ...q, prompt: 'Quel est votre objectif principal ?' } : q))
    fetchMock.mockImplementation((url, options = {}) => {
      if (url === '/api/me/locale') return jsonResponse(200, { id: 'u1', email: 'ada@example.com', locale: 'fr' })
      if (url.startsWith('/api/placement/questionnaire')) return jsonResponse(200, languageOf(options) === 'fr' ? french : sampleQuestionnaire({ localization: report('en') }))
      return jsonResponse(404, { errors: {} })
    })
    const { wrapper } = await mountAt('/placement')
    await settle()
    await flushPromises()
    await wrapper.get('[data-test="start"]').trigger('click')
    await wrapper.get('[data-test="option-llm-apps"]').setValue(true)
    await wrapper.get('[data-test="next"]').trigger('submit')
    await flushPromises()
    expect(wrapper.find('[data-test="question-programming-len"]').exists()).toBe(true)

    await wrapper.get('[data-test="language-fr"]').trigger('click')
    await flushPromises()

    // même question affichée (non traduite : mention), réponse précédente gardée
    expect(wrapper.find('[data-test="question-programming-len"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="content-fallback"]').text()).toBe(FRENCH_ONLY)
    expect(wrapper.find('[data-test="placement-intro"]').exists()).toBe(false)
    await wrapper.get('[data-test="previous"]').trigger('click')
    expect(wrapper.get('[data-test="question-prompt"]').text()).toBe('Quel est votre objectif principal ?')
    expect(wrapper.get('[data-test="question-prompt"]').attributes('lang')).toBe('fr')
    expect(wrapper.get('[data-test="option-llm-apps"]').element.checked).toBe(true)
    expect(fetchMock.mock.calls.filter(([url, o]) => url.startsWith('/api/placement') && o.method === 'POST')).toHaveLength(0)
  })
})

describe('ContentFallbackNotice (story #129)', () => {
  afterEach(() => setLocale('en'))

  it('shows the translated mention only for a field served in English in another language', () => {
    const partial = report('fr', ['course:c.section:1.markdown', 'course:c.section:2.keyTakeaways[1]'])
    expect(isFallback(partial, 'course:c.section:1.markdown')).toBe(true)
    expect(isFallback(partial, 'course:c.section:2.keyTakeaways')).toBe(true)
    expect(isFallback(partial, 'course:c.section:1')).toBe(true)
    expect(isFallback(partial, 'course:c.section:10.markdown')).toBe(false)
    expect(isFallback(null, 'course:c.title')).toBe(false)

    setLocale('fr')
    const shown = mount(ContentFallbackNotice, { props: { localization: partial, field: 'course:c.section:1.markdown' } })
    expect(shown.get('[data-test="content-fallback"]').text()).toBe(FRENCH_ONLY)
    expect(mount(ContentFallbackNotice, { props: { localization: partial, field: 'course:c.title' } })
      .find('[data-test="content-fallback"]').exists()).toBe(false)
    setLocale('en')
    expect(mount(ContentFallbackNotice, { props: { localization: partial, field: 'course:c.section:1.markdown' } })
      .find('[data-test="content-fallback"]').exists()).toBe(false)
  })
})
