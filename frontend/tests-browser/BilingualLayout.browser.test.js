// Story #129 : écrans de contenu en FRANÇAIS (textes plus longs que l'anglais) dans un VRAI navigateur, sur
// ordinateur (1280 px) et téléphone (360 px) : leçon (section, points clés, mention de repli, bloc de code et bouton
// Copier), récapitulatif des points clés, roadmap (titres et descriptions des modules) et questionnaire de
// positionnement, examen et sa correction (story #130). Aucun débordement horizontal, aucun élément visible hors de l'écran (sauf zone qui défile, comme
// un bloc de code), mention « Contenu disponible en anglais uniquement » visible en entier, bouton Copier toujours
// dans le coin du bloc. Avec CAPTURES : bilingual-<écran>-<largeur>.png.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { page } from '@vitest/browser/context'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import App from '../src/App.vue'
import { createAppRouter } from '../src/router'
import { changeLocale, setLocale } from '../src/i18n'
import '../src/style.css'
import { jsonResponse, loginAs, sampleCourse, sampleCourseTakeaways, sampleQuestionnaire, sampleRoadmap, sampleRoadmaps } from '../tests/helpers'

const WIDTHS = [360, 1280]
const CAPTURES = import.meta.env.VITE_CAPTURES || ''
const CODE = '```python\nclass Model:\n    def __init__(self, name: str, layers: int):\n        self.name = name  # a deliberately long comment that overflows a phone screen\n```\n'
const LONG_FR = 'Les bibliothèques d’apprentissage profond (deep learning) fixent des versions précises de CUDA et de NumPy ; '
  + 'mélanger plusieurs projets dans un seul environnement global est le plus sûr moyen de casser un modèle (model) qui fonctionnait. '
  + 'Anticonstitutionnellement_identifiant_sans_espace_très_long.'
const report = (fallbackFields) => ({ language: 'fr', fallback: fallbackFields.length > 0, fallbackFields, fields: 20 })

function frenchCourse() {
  const course = sampleCourse({
    title: 'Modules, paquets et programmation orientée objet : organiser un projet d’intelligence artificielle',
    summary: 'Organisez le code avec des modules, des environnements virtuels et des classes réutilisables.',
    stepTitle: 'Python',
    readSections: [1, 2, 3],
    lessonSummary: ['Les modules et les paquets découpent le code en fichiers et en dossiers importables.', 'Un environnement virtuel isole les dépendances de chaque projet.', 'Les classes regroupent données et comportement.'],
    localization: report(['course:python-basics.section:2.markdown', 'course:python-basics.section:2.keyTakeaways[0]'])
  })
  course.sections = course.sections.map((s) => ({
    ...s,
    title: `Environnements virtuels, gestionnaires de paquets et reproductibilité (${s.order})`,
    markdown: s.order === 2 ? s.markdown : `${LONG_FR}\n\n${CODE}\n${LONG_FR}\n`,
    keyTakeaways: s.order === 2 ? s.keyTakeaways : [
      'Utilisez un environnement virtuel par projet, créé avec `python -m venv .venv`.',
      'Installez les bibliothèques avec `pip install` et notez les versions avec `pip freeze > requirements.txt`.',
      'Versionnez `requirements.txt` ou `pyproject.toml`, jamais le dossier `.venv`.'
    ]
  }))
  return course
}

function frenchRoadmap() {
  const roadmap = sampleRoadmap({
    description: 'Un parcours pas à pas, des bases de Python jusqu’au déploiement et à l’exploitation de systèmes d’intelligence artificielle en production.',
    localization: report(['step:machine-learning.description'])
  })
  roadmap.steps = roadmap.steps.map((s) => ({
    ...s,
    title: s.id === 'python' ? 'Python' : 'Apprentissage automatique supervisé et non supervisé',
    description: s.id === 'machine-learning' ? s.description : 'Maîtrisez le langage de l’IA : syntaxe, structures de données, outillage et écosystème scientifique de Python.',
    courses: s.courses.map((c) => ({ ...c, title: 'Structures de données en Python : listes, dictionnaires et compréhensions', summary: 'Listes, dictionnaires, ensembles, tuples et compréhensions (comprehensions).' }))
  }))
  return roadmap
}

function frenchQuestionnaire() {
  const q = sampleQuestionnaire({ localization: report(['placement:ai-engineer-placement.goal.prompt']) })
  q.questions = q.questions.map((question) => ({
    ...question,
    domainLabel: 'Apprentissage automatique',
    options: question.options.map((o) => ({ ...o, label: o.id === 'idk' ? 'Je ne sais pas' : 'Créer des applications fondées sur des grands modèles de langage (large language models)' }))
  }))
  return q
}

// Story #130 : examen et correction en français (question 2 servie en anglais : mention de repli).
const EXAM_CODE = '```python\nprint(len(["une", "liste", "de", "mots", "assez", "longue", "pour", "déborder", "d’un", "téléphone"]))\n```'
function frenchExam() {
  return {
    courseId: 'python-basics', courseTitle: 'Modules, paquets et programmation orientée objet', passThresholdPercent: 80, questionBankSize: 15,
    localization: report(['question:q2.prompt', 'question:q2.explanation']),
    questions: [
      { id: 'q1', type: 'CHOICE', prompt: 'Quelle commande recrée l’environnement d’un collègue à partir de `requirements.txt` ?', options: [{ id: 'a', label: '`pip install -r requirements.txt`' }, { id: 'b', label: 'Isoler les paquets d’un projet de ceux des autres projets de la même machine' }] },
      { id: 'q2', type: 'TRUE_FALSE', prompt: 'A subclass cannot replace a method that it inherits from its parent class.', options: [{ id: 'true', label: 'Vrai' }, { id: 'false', label: 'Faux' }] },
      { id: 's1', type: 'SHORT_ANSWER', prompt: 'Comment appelle-t-on une instance créée à partir d’une classe, comme un biscuit découpé à l’emporte-pièce ?', options: [], maxAnswerLength: 200 }
    ]
  }
}
function frenchExamResult() {
  return {
    courseId: 'python-basics', correct: 2, total: 3, scorePercent: 66, passThresholdPercent: 80, passed: false,
    localization: report(['question:q2.explanation']),
    corrections: [
      { questionId: 'q1', answer: 'a', correctOptionId: 'a', expectedAnswer: null, correct: true, explanation: `L’option \`-r\` demande à pip de lire la liste des paquets dans le fichier.\n\n${EXAM_CODE}`, section: { order: 1, title: 'Environnements virtuels et pip', confirmed: true } },
      { questionId: 'q2', answer: 'true', correctOptionId: 'false', expectedAnswer: null, correct: false, explanation: 'Defining a method with the same name in the subclass overrides the inherited one.', section: { order: 3, title: 'Classes, héritage et redéfinition de méthodes', confirmed: false } },
      { questionId: 's1', answer: 'objet', correctOptionId: null, expectedAnswer: 'objet', correct: true, explanation: 'La classe décrit la forme, et chaque objet est une instance concrète.', section: null }
    ],
    validation: null,
    history: { attempts: 1, passedAttempts: 0, retryAvailableAt: null, retryDelaySeconds: 1800 }
  }
}

function api(url, options = {}) {
  const path = String(url)
  if (path.endsWith('/api/exams/python-basics/attempts') && options.method === 'POST') return jsonResponse(200, frenchExamResult())
  if (path.includes('/api/exams/python-basics')) return jsonResponse(200, frenchExam())
  if (path.includes('/recall')) return jsonResponse(404, { code: 'RECALL_NOT_FOUND', errors: {} })
  if (path.includes('/view')) return jsonResponse(204, null)
  if (path.includes('/api/progress/')) return jsonResponse(200, { courseId: 'python-basics', status: 'IN_PROGRESS', started: false, lastSection: 1, readSections: [1, 2, 3], totalSections: 3, allSectionsRead: true })
  if (path.endsWith('/takeaways')) return jsonResponse(200, sampleCourseTakeaways({ ...frenchCourse(), sections: frenchCourse().sections.map((s) => ({ order: s.order, title: s.title, keyTakeaways: s.keyTakeaways })) }))
  if (path.includes('/api/courses/')) return jsonResponse(200, frenchCourse())
  if (path.endsWith('/roadmaps')) return jsonResponse(200, sampleRoadmaps())
  if (path.includes('/roadmap')) return jsonResponse(200, frenchRoadmap())
  if (path.includes('/placement/questionnaire')) return jsonResponse(200, frenchQuestionnaire())
  return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
}

let wrapper
beforeEach(async () => {
  localStorage.clear()
  vi.stubGlobal('fetch', vi.fn(api))
  await changeLocale('fr')
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
  setLocale('en')
  localStorage.clear() // langue mémorisée : les autres fichiers de test démarrent en anglais
})

async function open(path, width) {
  await page.viewport(width, 900)
  loginAs({ id: 'u1', email: 'ada@example.com', locale: 'fr' })
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push(path)
  await router.isReady()
  const holder = document.createElement('div')
  document.body.appendChild(holder)
  wrapper = mount(App, { global: { plugins: [pinia, router] }, attachTo: holder })
  await flushPromises()
  await vi.waitFor(() => expect(holder.querySelector('[aria-busy="true"]')).toBeNull())
  return holder
}

function insideHorizontalScroller(el, root) {
  for (let p = el.parentElement; p && p !== root; p = p.parentElement) {
    const overflow = getComputedStyle(p).overflowX
    if (overflow === 'auto' || overflow === 'scroll') return true
  }
  return false
}

function offscreen(root) {
  const out = []
  for (const el of root.querySelectorAll('*')) {
    const r = el.getBoundingClientRect()
    if (r.width === 0 || r.height === 0 || insideHorizontalScroller(el, root)) continue
    if (r.right > window.innerWidth + 1 || r.left < -1) {
      out.push(`${el.tagName.toLowerCase()}${el.dataset.test ? `[data-test=${el.dataset.test}]` : ''} ${Math.round(r.left)}..${Math.round(r.right)}`)
    }
  }
  return out
}

async function expectNoOverflow(root, name, width) {
  expect(document.documentElement.lang).toBe('fr')
  expect(offscreen(root)).toEqual([])
  expect(document.documentElement.scrollWidth, 'document wider than the screen').toBeLessThanOrEqual(window.innerWidth)
  for (const el of root.querySelectorAll('button, [data-test="content-fallback"], h1, h2, h3')) {
    if (el.getBoundingClientRect().width === 0 || insideHorizontalScroller(el, root)) continue
    expect(el.scrollWidth, `clipped text: ${el.textContent.trim()}`).toBeLessThanOrEqual(el.clientWidth + 1)
  }
  if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/bilingual-${name}-${width}.png` })
}

describe.each(WIDTHS)('French content layout at %i px (story #129)', (width) => {
  it('lesson: translated section with its code block, then a section served in English with its mention', async () => {
    const root = await open('/courses/python-basics?section=1', width)
    await vi.waitFor(() => expect(root.querySelector('[data-test="code-copy"]')).not.toBeNull(), { timeout: 10000 })
    expect(root.querySelector('[data-test="course-section"] [data-test="markdown"]').getAttribute('lang')).toBe('fr')
    // bouton Copier dans le coin haut-droit du bloc (#106), cible tactile >= 44 px (#107)
    const block = root.querySelector('[data-test="code-block"]').getBoundingClientRect()
    const button = root.querySelector('[data-test="code-copy"]').getBoundingClientRect()
    expect(Math.abs(block.right - button.right)).toBeLessThanOrEqual(16)
    expect(Math.abs(button.top - block.top)).toBeLessThanOrEqual(16)
    expect(button.width).toBeGreaterThanOrEqual(44)
    expect(button.height).toBeGreaterThanOrEqual(44)
    expect(button.right).toBeLessThanOrEqual(window.innerWidth)
    await expectNoOverflow(root, 'lesson', width)

    root.querySelector('[data-test="toc-2"]').click()
    await flushPromises()
    await vi.waitFor(() => expect(root.querySelectorAll('[data-test="course-section"] [data-test="content-fallback"]')).toHaveLength(2), { timeout: 10000 })
    for (const notice of root.querySelectorAll('[data-test="content-fallback"]')) {
      expect(notice.textContent).toBe('Contenu disponible en anglais uniquement')
      expect(notice.getBoundingClientRect().width).toBeGreaterThan(0)
    }
    await expectNoOverflow(root, 'lesson-fallback', width)
  })

  it('key takeaways recap', async () => {
    const root = await open('/courses/python-basics/takeaways', width)
    await vi.waitFor(() => expect(root.querySelector('[data-test="takeaways-section-1"]')).not.toBeNull(), { timeout: 10000 })
    await vi.waitFor(() => expect(root.querySelector('[aria-busy="true"]')).toBeNull())
    expect(root.querySelector('[data-test="takeaways-section-2"] [data-test="content-fallback"]')).not.toBeNull()
    await expectNoOverflow(root, 'takeaways', width)
  })

  it('roadmap modules', async () => {
    const root = await open('/roadmap', width)
    await vi.waitFor(() => expect(root.querySelector('[data-test="step-python"]')).not.toBeNull(), { timeout: 10000 })
    expect(root.querySelector('[data-test="step-machine-learning"] [data-test="content-fallback"]')).not.toBeNull()
    await expectNoOverflow(root, 'roadmap', width)
  })

  it('exam then its explained correction (story #130)', async () => {
    const root = await open('/courses/python-basics/exam', width)
    await vi.waitFor(() => expect(root.querySelector('[data-test="question-q1"]')).not.toBeNull(), { timeout: 10000 })
    expect(root.querySelector('[data-test="question-q1"] legend .inline-text').getAttribute('lang')).toBe('fr')
    await expectNoOverflow(root, 'exam', width)
    root.querySelector('[data-test="option-q1-a"]').click()
    root.querySelector('[data-test="exam-goto-2"]').click()
    await flushPromises()
    const notice = root.querySelector('[data-test="question-q2"] [data-test="content-fallback"]')
    expect(notice.textContent).toBe('Contenu disponible en anglais uniquement')
    expect(notice.getBoundingClientRect().width).toBeGreaterThan(0)
    await expectNoOverflow(root, 'exam-fallback', width)
    root.querySelector('[data-test="option-q2-true"]').click()
    const input = root.querySelector('[data-test="answer-s1"]')
    input.value = 'objet'
    input.dispatchEvent(new Event('input'))
    await flushPromises()
    root.querySelector('form').dispatchEvent(new Event('submit', { cancelable: true }))
    await vi.waitFor(() => expect(root.querySelector('[data-test="exam-result"]')).not.toBeNull(), { timeout: 10000 })
    await vi.waitFor(() => expect(root.querySelector('[data-test="explanation-q1"] [data-test="code-copy"]')).not.toBeNull())
    expect(root.querySelector('[data-test="correction-q2"] [data-test="content-fallback"]')).not.toBeNull()
    const block = root.querySelector('[data-test="explanation-q1"] [data-test="code-block"]').getBoundingClientRect()
    const button = root.querySelector('[data-test="explanation-q1"] [data-test="code-copy"]').getBoundingClientRect()
    expect(Math.abs(block.right - button.right)).toBeLessThanOrEqual(16)
    expect(button.right).toBeLessThanOrEqual(window.innerWidth)
    await expectNoOverflow(root, 'exam-correction', width)
  })

  it('placement questionnaire', async () => {
    const root = await open('/placement', width)
    await vi.waitFor(() => expect(root.querySelector('[data-test="start"]')).not.toBeNull(), { timeout: 10000 })
    root.querySelector('[data-test="start"]').click()
    await flushPromises()
    await vi.waitFor(() => expect(root.querySelector('[data-test="question-goal"]')).not.toBeNull())
    expect(root.querySelector('[data-test="content-fallback"]')).not.toBeNull()
    await expectNoOverflow(root, 'placement', width)
  })
})
