import { mount } from '@vue/test-utils'
import { createMemoryHistory } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import App from '../src/App.vue'
import { createAppRouter } from '../src/router'
import { useAuthStore } from '../src/stores/auth'

export function jsonResponse(status, body, headers = {}) {
  const lower = Object.fromEntries(Object.entries(headers).map(([k, v]) => [k.toLowerCase(), v]))
  return Promise.resolve({
    ok: status >= 200 && status < 300,
    status,
    headers: { get: (name) => lower[name.toLowerCase()] ?? null },
    json: () => Promise.resolve(body)
  })
}

/** Jeton factice (non signé) avec la date d'expiration voulue, en secondes depuis maintenant. */
export function fakeJwt(expiresInSeconds = 24 * 3600) {
  const b64 = (o) => btoa(JSON.stringify(o)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_')
  const now = Math.floor(Date.now() / 1000)
  return `${b64({ alg: 'HS256' })}.${b64({ sub: 'u1', iat: now, exp: now + expiresInSeconds })}.sig`
}

/** Nouvelle instance Pinia (relit le localStorage) + routeur en mémoire, puis monte l'App. */
export async function mountAt(path) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push(path)
  await router.isReady()
  const wrapper = mount(App, { global: { plugins: [pinia, router] } })
  return { wrapper, router, auth: useAuthStore(pinia) }
}

/** Roadmap telle que renvoyée par GET /api/roadmap (3 étapes, 5 cours). */
export function sampleRoadmap(overrides = {}) {
  const course = (id, order, status) => ({ id, order, title: `Course ${id}`, summary: `About ${id}`, durationMinutes: 30, status })
  return {
    id: 'ai-engineer',
    title: 'AI Engineer Roadmap',
    description: 'From Python to production AI.',
    progress: { validatedCourses: 2, totalCourses: 5, percent: 40 },
    steps: [
      {
        id: 'python', order: 1, title: 'Python', description: 'Learn Python.', status: 'VALIDATED',
        progress: { validatedCourses: 2, totalCourses: 2, percent: 100 },
        courses: [course('python-basics', 1, 'VALIDATED'), course('python-data', 2, 'VALIDATED')],
        missingPrerequisites: [],
        prerequisites: []
      },
      {
        id: 'mathematics', order: 2, title: 'Mathematics', description: 'Learn maths.', status: 'IN_PROGRESS',
        progress: { validatedCourses: 0, totalCourses: 2, percent: 0 },
        courses: [course('math-linear-algebra', 1, 'IN_PROGRESS'), course('math-calculus', 2, 'AVAILABLE')],
        missingPrerequisites: [],
        prerequisites: [{ stepId: 'python', title: 'Python', validated: true }]
      },
      {
        id: 'machine-learning', order: 3, title: 'Machine Learning', description: 'Learn ML.', status: 'LOCKED',
        progress: { validatedCourses: 0, totalCourses: 1, percent: 0 },
        courses: [course('ml-fundamentals', 1, 'LOCKED')],
        missingPrerequisites: [
          { stepId: 'mathematics', stepTitle: 'Mathematics', courseId: 'math-linear-algebra', courseTitle: 'Course math-linear-algebra' },
          { stepId: 'mathematics', stepTitle: 'Mathematics', courseId: 'math-calculus', courseTitle: 'Course math-calculus' }
        ],
        prerequisites: [
          { stepId: 'python', title: 'Python', validated: true },
          { stepId: 'mathematics', title: 'Mathematics', validated: false }
        ]
      }
    ],
    ...overrides
  }
}

/** Cours tel que renvoyé par GET /api/courses/{id} (3 sections Markdown). */
export function sampleCourse(overrides = {}) {
  const section = (order, title, markdown, readingMinutes = 2) => ({ order, title, markdown, wordCount: readingMinutes * 150, readingMinutes })
  return {
    id: 'python-basics', stepId: 'python', stepTitle: 'Python', order: 1, title: 'Python Basics',
    summary: 'Variables, types, control flow and functions.', durationMinutes: 45, status: 'AVAILABLE',
    readingMinutes: 6,
    sections: [
      section(1, 'Why Python', 'Python is **the** language.\n\n```python\nprint("hi")\n```\n'),
      section(2, 'Variables', 'The norm is $\\lVert v \\rVert$.\n\n![Diagram](assets/vars.svg)\n'),
      section(3, 'Functions', 'Use `def`.\n')
    ],
    ...overrides
  }
}

/** Questionnaire tel que renvoyé par GET /api/placement/questionnaire (4 questions). */
export function sampleQuestionnaire(overrides = {}) {
  const q = (id, domain, kind, prompt, options) => ({
    id, domain, domainLabel: domain === 'goal' ? 'Your goal' : domain, kind, prompt,
    options: options.map(([oid, label]) => ({ id: oid, label }))
  })
  return {
    id: 'ai-engineer-placement', title: 'Placement questionnaire', totalQuestions: 4, estimatedMinutes: 2,
    questions: [
      q('goal', 'goal', 'GOAL', 'What is your main goal?', [['llm-apps', 'Build LLM apps'], ['career-change', 'Switch careers']]),
      q('programming-self', 'Programming', 'SELF_ASSESSMENT', 'Your Python experience?', [['none', 'None'], ['advanced', 'Advanced']]),
      q('programming-len', 'Programming', 'KNOWLEDGE', 'len([1, [2, 3], 4])?', [['two', '2'], ['three', '3'], ['idk', "I don't know"]]),
      q('math-self', 'Mathematics', 'SELF_ASSESSMENT', 'Your maths level?', [['none', 'None'], ['advanced', 'Advanced']])
    ],
    ...overrides
  }
}

/** Résultat tel que renvoyé par POST/GET /api/placement. */
export function samplePlacement(overrides = {}) {
  return {
    level: { id: 'PROGRAMMER', title: 'Python programmer', description: 'You start with the mathematics of AI.' },
    goal: { id: 'llm-apps', label: 'Build LLM apps', focus: 'Head for the LLM step.' },
    domains: [
      { id: 'programming', label: 'Programming', selfLevel: 3, correctAnswers: 3, knowledgeQuestions: 3, mastery: 'MASTERED' },
      { id: 'math', label: 'Mathematics', selfLevel: 1, correctAnswers: 2, knowledgeQuestions: 3, mastery: 'PARTIAL' },
      { id: 'ml', label: 'Machine learning', selfLevel: 0, correctAnswers: 0, knowledgeQuestions: 3, mastery: 'NONE' }
    ],
    placementValidatedCourses: [{ id: 'python-basics', title: 'Python Basics' }, { id: 'math-linear-algebra', title: 'Linear Algebra' }],
    startingPoint: { stepId: 'mathematics', stepTitle: 'Mathematics', courseId: 'math-calculus', courseTitle: 'Calculus for ML' },
    completedAt: '2026-11-29T10:00:00Z',
    ...overrides
  }
}
