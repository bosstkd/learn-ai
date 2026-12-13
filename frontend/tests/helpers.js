import { flushPromises, mount } from '@vue/test-utils'
import { vi } from 'vitest'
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

/** Date d'expiration de session (ISO), en secondes depuis maintenant. */
export function expiresIn(seconds = 24 * 3600) {
  return new Date(Date.now() + seconds * 1000).toISOString()
}

/** Réponse de POST /api/auth/login ou /register (le JWT est dans le cookie HttpOnly, pas dans le corps). */
export function authResponse(user = { id: 'u1', email: 'ada@example.com', locale: 'en' }, seconds = 7 * 24 * 3600) {
  return { user, expiresAt: expiresIn(seconds) }
}

/** Session locale déjà ouverte (ce que garde le front : utilisateur + expiration). */
export function loginAs(user = { id: 'u1', email: 'ada@example.com', locale: 'en' }, seconds = 24 * 3600) {
  localStorage.setItem('learnai.session', JSON.stringify({ user, expiresAt: expiresIn(seconds) }))
}

/** Nouvelle instance Pinia (relit le localStorage) + routeur en mémoire, puis monte l'App. */
export async function mountAt(path, options = {}) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push(path)
  await router.isReady()
  const wrapper = mount(App, { global: { plugins: [pinia, router] }, ...options })
  return { wrapper, router, auth: useAuthStore(pinia) }
}

/** Roadmap telle que renvoyée par GET /api/roadmap (3 étapes, 5 cours). */
/** Liste des roadmaps (GET /api/roadmaps), demandée par RoadmapView après la roadmap. */
export function sampleRoadmaps(extra = []) {
  return [{ id: 'ai-engineer', title: 'AI Engineer Roadmap', description: 'From Python to production AI.', defaultRoadmap: true }, ...extra]
}

export function sampleRoadmap(overrides = {}) {
  const course = (id, order, status) => ({ id, order, title: `Course ${id}`, summary: `About ${id}`, durationMinutes: 30, status })
  return {
    id: 'ai-engineer',
    title: 'AI Engineer Roadmap',
    description: 'From Python to production AI.',
    progress: { validatedCourses: 2, totalCourses: 5, percent: 40 },
    reviewQuizMinCourses: 2,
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
  // keyTakeaways (story #26) : 3 à 5 points clés en fin de section (Markdown en ligne).
  const section = (order, title, markdown, keyTakeaways, readingMinutes = 2) => ({ order, title, markdown, wordCount: readingMinutes * 150, readingMinutes, keyTakeaways })
  return {
    id: 'python-basics', stepId: 'python', stepTitle: 'Python', order: 1, title: 'Python Basics',
    summary: 'Variables, types, control flow and functions.', durationMinutes: 12, status: 'AVAILABLE',
    duration: { readingMinutes: 6, practiceMinutes: 2, examMinutes: 4 },
    // Sections déjà lues (story #22) : la première, pour que l'ouverture n'envoie pas de lecture.
    readSections: [1],
    // Résumé de la leçon (story #41) : 3 à 5 points essentiels du cours entier.
    lessonSummary: ['Python is the **glue** of AI engineering.', 'Types belong to values.', 'Functions start with `def`.'],
    sections: [
      section(1, 'Why Python', 'Python is **the** language.\n\n```python\nprint("hi")\n```\n',
        ['Python is the **glue** of AI.', 'Run code with `python file.py`.', 'Indentation is syntax.']),
      section(2, 'Variables', 'The norm is $\\lVert v \\rVert$.\n\n![Diagram](assets/vars.svg)\n',
        ['A variable names a value.', 'Types belong to values.', 'Use f-strings.']),
      section(3, 'Functions', 'Use `def`.\n',
        ['Define functions with `def`.', 'Return a value with `return`.', 'Keep functions small.', 'Write a docstring.'])
    ],
    ...overrides
  }
}

/** Récapitulatif tel que renvoyé par GET /api/courses/:id/takeaways (story #94 : sans le Markdown des sections). */
export function sampleCourseTakeaways(overrides = {}) {
  const { id, stepId, stepTitle, order, title, status, readSections, sections, lessonSummary } = sampleCourse()
  return {
    id, stepId, stepTitle, order, title, status, readSections, lessonSummary,
    sections: sections.map((s) => ({ order: s.order, title: s.title, keyTakeaways: s.keyTakeaways })),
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
    id: 'ai-engineer-placement', title: 'Placement questionnaire', totalQuestions: 4, estimatedMinutes: 2, masteryThresholdPercent: 80,
    questions: [
      q('goal', 'goal', 'GOAL', 'What is your main goal?', [['llm-apps', 'Build LLM apps'], ['career-change', 'Switch careers']]),
      q('programming-len', 'Programming', 'KNOWLEDGE', 'len([1, [2, 3], 4])?', [['two', '2'], ['three', '3'], ['idk', "I don't know"]]),
      q('math-derivative', 'Mathematics', 'KNOWLEDGE', 'Derivative of x²?', [['two-x', '2x'], ['x', 'x'], ['idk', "I don't know"]]),
      q('dl-backprop', 'Deep learning', 'KNOWLEDGE', 'What does backpropagation compute?', [['gradients', 'Gradients'], ['idk', "I don't know"]])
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
      { id: 'programming', label: 'Programming', stepId: 'python', correctAnswers: 3, knowledgeQuestions: 3, scorePercent: 100, mastery: 'MASTERED' },
      { id: 'math', label: 'Mathematics', stepId: 'mathematics', correctAnswers: 2, knowledgeQuestions: 3, scorePercent: 66, mastery: 'NONE' },
      { id: 'ml', label: 'Machine learning', stepId: 'machine-learning', correctAnswers: 0, knowledgeQuestions: 3, scorePercent: 0, mastery: 'NONE' },
      { id: 'dl', label: 'Deep learning', stepId: 'deep-learning', correctAnswers: 1, knowledgeQuestions: 3, scorePercent: 33, mastery: 'NONE' }
    ],
    placementValidatedCourses: [{ id: 'python-basics', title: 'Python Basics' }, { id: 'python-data-structures', title: 'Data Structures in Python' }],
    startingPoint: { stepId: 'mathematics', stepTitle: 'Mathematics', courseId: 'math-linear-algebra', courseTitle: 'Linear Algebra' },
    completedAt: '2026-11-29T10:00:00Z',
    masteryThresholdPercent: 80,
    ...overrides
  }
}

/** Examen tel que renvoyé par GET /api/courses/{id}/exam (sans les bonnes réponses). */
export function sampleExam(overrides = {}) {
  const q = (id, prompt) => ({ id, type: 'CHOICE', prompt, options: [{ id: 'a', label: `${id} A` }, { id: 'b', label: `${id} B` }] })
  return {
    courseId: 'python-basics', courseTitle: 'Python Basics', passThresholdPercent: 80,
    questions: [q('q1', 'First?'), q('q2', 'Second?')],
    ...overrides
  }
}

/** Question à réponse courte telle que servie par GET /api/exams/{id}. */
export function sampleShortAnswerQuestion(id = 's1', prompt = 'Which keyword defines a function?') {
  return { id, type: 'SHORT_ANSWER', prompt, options: [], maxAnswerLength: 200 }
}

/** Question vrai/faux telle que servie par GET /api/exams/{id} (options fixes, ordre tiré par l'API). */
export function sampleTrueFalseQuestion(id = 't1', prompt = 'Python lists start at index 0.') {
  return { id, type: 'TRUE_FALSE', prompt, options: [{ id: 'false', label: 'False' }, { id: 'true', label: 'True' }] }
}

/** Correction telle que renvoyée par POST /api/exams/{id}/attempts. */
export function sampleExamResult(passed = true, overrides = {}) {
  // Story #39 : chaque correction renvoie vers la section du cours qui enseigne la notion.
  const sections = { q1: { order: 1, title: 'Why Python' }, q2: { order: 2, title: 'Variables and types' } }
  const c = (questionId, ok) => ({ questionId, answer: ok ? 'a' : 'b', correctOptionId: 'a', expectedAnswer: null, correct: ok, explanation: `Because ${questionId}.`, section: sections[questionId] })
  return {
    courseId: 'python-basics', correct: passed ? 2 : 1, total: 2, scorePercent: passed ? 100 : 50, passThresholdPercent: 80,
    passed,
    corrections: [c('q1', true), c('q2', passed)],
    validation: passed
      ? { courseId: 'python-basics', stepId: 'python', stepValidated: true, unlockedSteps: [{ id: 'mathematics', title: 'Mathematics' }] }
      : null,
    ...overrides
  }
}

/** Corps de GET /api/placement/all (profil) : roadmap par défaut avec résultat, seconde roadmap sans résultat. */
export function samplePlacements({ withResult = true } = {}) {
  return [
    { roadmapId: 'ai-engineer', roadmapTitle: 'AI Engineer', defaultRoadmap: true, result: withResult ? samplePlacement() : null, skippedAt: null },
    { roadmapId: 'data', roadmapTitle: 'Data Engineer', defaultRoadmap: false, result: null, skippedAt: '2026-11-20T10:00:00Z' }
  ]
}

/** Session de révision du jour (GET /api/reviews/due) : une carte déjà révisée puis une nouvelle. */
export function sampleFlashcards(overrides = {}) {
  const intervals = { AGAIN: 1, HARD: 1, GOOD: 1, EASY: 1 }
  return {
    roadmapId: 'ai-engineer',
    dueCount: 2,
    newCount: 1,
    validatedCourses: 2,
    secondsPerCard: 25,
    secondsPerCardMeasured: false,
    // Story #126 : séance ouverte par le serveur (durée mesurée côté serveur).
    sessionId: 'session-1',
    newLaterCount: 0,
    newPerDay: 20,
    cards: [
      {
        id: 'python-basics:types', courseId: 'python-basics', courseTitle: 'Python Basics',
        front: 'What is the type of `3.0`?', back: 'float', explanation: 'A decimal point makes a float.',
        isNew: false,
        state: { repetitions: 2, intervalDays: 6, easeFactor: 2.5, dueAt: '2026-12-03T00:00:00Z', lastReviewedAt: '2026-11-27T09:00:00Z', lastRating: 'GOOD' },
        nextIntervals: { AGAIN: 1, HARD: 15, GOOD: 15, EASY: 15 }
      },
      {
        id: 'python-basics:range', courseId: 'python-basics', courseTitle: 'Python Basics',
        front: 'Which values does `range(3)` produce?', back: '0, 1, 2', explanation: 'range(n) stops before n.',
        isNew: true, state: null, nextIntervals: intervals
      }
    ],
    ...overrides
  }
}

/** Mini-quiz de fin de section (story #56/#28), tel que servi par GET .../sections/{n}/recall : un choix + un vrai/faux. */
export function sampleRecall(overrides = {}) {
  return {
    courseId: 'python-basics',
    section: 1,
    sectionTitle: 'Why Python',
    questions: [
      {
        id: 'why',
        prompt: 'Why is Python the main language of AI engineering?',
        type: 'CHOICE',
        options: [
          { id: 'a', label: 'It is the fastest language' },
          { id: 'b', label: 'Its libraries, such as `numpy`' }
        ]
      },
      {
        id: 'braces',
        prompt: 'Python uses braces to delimit blocks.',
        type: 'TRUE_FALSE',
        options: [{ id: 'true', label: 'True' }, { id: 'false', label: 'False' }]
      }
    ],
    answeredBefore: false,
    skippedBefore: false,
    questionsInSection: 2,
    countsTowardsExam: false,
    ...overrides
  }
}

/** Correction d'une question de rappel (POST .../recall). */
export function sampleRecallResult(correct, overrides = {}) {
  return {
    courseId: 'python-basics',
    section: 1,
    questionId: 'why',
    givenAnswer: correct ? 'b' : 'a',
    correct,
    expectedAnswer: 'b',
    expectedLabel: 'Its libraries, such as `numpy`',
    explanation: 'Python is chosen for its ecosystem, not for raw speed.',
    review: { cardId: 'python-basics:why', scheduled: true, rating: correct ? 'GOOD' : 'AGAIN', intervalDays: 1, dueAt: '2026-12-07T00:00:00Z' },
    ...overrides
  }
}

/** Tableau de bord (GET /api/dashboard, story #29) : 2 cours validés sur 5, série de 3 jours. */
export function sampleDashboard(overrides = {}) {
  const week = ['2026-11-30', '2026-12-01', '2026-12-02', '2026-12-03', '2026-12-04', '2026-12-05', '2026-12-06']
    .map((day, i) => ({ day, active: i >= 4 }))
  return {
    roadmapId: 'ai-engineer',
    roadmapTitle: 'AI Engineer Roadmap',
    courses: { validatedCourses: 2, totalCourses: 5, percent: 40 },
    exams: { attempts: 3, passedAttempts: 2, coursesAttempted: 2, averageScorePercent: 73, averageBestScorePercent: 90 },
    streak: { current: 3, longest: 5, activeToday: true, totalActiveDays: 9, lastActiveDay: '2026-12-06', week, rebuiltUntil: null },
    timeZone: 'Europe/Paris',
    flashcardsDue: 4,
    examReviewsDue: 1,
    modules: { validatedModules: 1, totalModules: 6, percent: 16 },
    primaryAction: { kind: 'REVIEW_FLASHCARDS', courseId: null, courseTitle: null, stepId: null, section: null, count: 4 },
    nextLesson: { kind: 'CONTINUE_COURSE', courseId: 'python-data-structures', courseTitle: 'Python data structures', stepId: 'python', section: 2, count: 0 },
    weeklyQuiz: { state: 'LOCKED', weekStart: '2026-11-30', nextWeekStart: '2026-12-07', validatedModules: 1, minModules: 2, answered: 0, total: 0, scorePercent: null, modulesToReview: 0 },
    // Story #63 : score moyen par module et temps de la semaine
    moduleScores: [
      { stepId: 'python', title: 'Python', status: 'IN_PROGRESS', validatedCourses: 2, totalCourses: 4, attempts: 3, passedAttempts: 2, averageScorePercent: 73 },
      { stepId: 'mathematics', title: 'Mathematics', status: 'LOCKED', validatedCourses: 0, totalCourses: 4, attempts: 0, passedAttempts: 0, averageScorePercent: null }
    ],
    studyTime: {
      weekStart: '2026-11-30',
      weekEnd: '2026-12-06',
      totalSeconds: 5400,
      days: week.map((d, i) => ({ day: d.day, seconds: [0, 0, 0, 0, 1200, 600, 3600][i] })),
      bySource: { READING: 3000, EXAM: 600, REVIEW: 1800 }
    },
    ...overrides
  }
}

/**
 * Attend la fin d'une navigation vers une page chargée à la demande (story #114 : profil, positionnement, pages
 * ouvertes depuis un email sont paresseuses) : promesses en attente + imports dynamiques, deux fois (le composant
 * chargé déclenche à son tour ses requêtes).
 */
export async function settle() {
  for (let i = 0; i < 2; i++) {
    await flushPromises()
    await vi.dynamicImportSettled()
    await flushPromises()
  }
}
