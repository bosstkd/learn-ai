import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { loginAs, jsonResponse, mountAt, sampleRoadmap, sampleRoadmaps, settle } from './helpers'
import { useRoadmapStore } from '../src/stores/roadmap'


async function openRoadmap() {
  const mounted = await mountAt('/roadmap')
  await flushPromises()
  return mounted
}

describe('RoadmapView', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('loads the roadmap with the session cookie', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    await openRoadmap()

    // La roadmap, puis la liste des roadmaps (sélecteur), une seule fois.
    expect(fetchMock.mock.calls.map(([u]) => u)).toEqual(['/api/roadmap', '/api/roadmaps'])
    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/roadmap')
    expect(options.method).toBe('GET')
    expect(options.credentials).toBe('same-origin')
  })

  it('shows every step in order with its title, description and courses', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openRoadmap()

    const steps = wrapper.findAll('.step')
    expect(steps.map((s) => s.get('[data-test="step-title"]').text())).toEqual([
      'Step 1 · Python', 'Step 2 · Mathematics', 'Step 3 · Machine Learning'
    ])
    expect(steps[1].get('[data-test="step-description"]').text()).toBe('Learn maths.')
    expect(steps[1].findAll('[data-test="course-title"]').map((c) => c.text())).toEqual([
      'Course math-linear-algebra', 'Course math-calculus'
    ])
    expect(steps[0].get('[data-test="step-progress"]').text()).toBe('2 / 2 courses validated')
    expect(wrapper.get('[data-test="roadmap-description"]').text()).toBe('From Python to production AI.')
  })

  it('displays the status of each step and course', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openRoadmap()

    const status = (id) => wrapper.get(`[data-test="step-${id}"] [data-test="step-status"]`).text()
    expect(status('python')).toBe('Validated')
    expect(status('mathematics')).toBe('In progress')
    expect(status('machine-learning')).toBe('Locked')
    expect(wrapper.get('[data-test="step-machine-learning"]').classes()).toContain('step--locked')
    expect(wrapper.get('[data-test="course-math-calculus"] [data-test="course-status"]').text()).toBe('Available')
    expect(wrapper.get('[data-test="course-ml-fundamentals"]').attributes('data-status')).toBe('LOCKED')
  })

  it('shows the overall progress and refreshes it after a validated course', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openRoadmap()

    expect(wrapper.get('[data-test="progress-percent"]').text()).toBe('40%')
    expect(wrapper.get('[role="progressbar"]').attributes('aria-valuenow')).toBe('40')
    expect(wrapper.get('[data-test="progress-count"]').text()).toBe('2 of 5 courses validated')

    // Un cours de plus est validé : le prochain chargement de la roadmap met le pourcentage à jour.
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap({ progress: { validatedCourses: 3, totalCourses: 5, percent: 60 } })))
    await useRoadmapStore().load()
    await flushPromises()

    expect(wrapper.get('[data-test="progress-percent"]').text()).toBe('60%')
    expect(wrapper.get('.ui-progress-fill').attributes('style')).toContain('width: 60%')
  })

  it('sends the learner back to the login page when the server rejects the session', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { router, auth } = await openRoadmap()
    await settle() // page de connexion chargée à la demande (story #120)

    expect(router.currentRoute.value.name).toBe('login')
    expect(auth.user).toBeNull()
    expect(localStorage.getItem('learnai.session')).toBeNull()
  })

  it('shows an error with a retry button when the roadmap cannot be loaded', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(Promise.reject(new TypeError('network')))
    const { wrapper } = await openRoadmap()

    expect(wrapper.get('[data-test="roadmap-error"]').text()).toContain('Unable to reach the server.')

    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    await wrapper.get('[data-test="retry"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="roadmap-error"]').exists()).toBe(false)
    expect(wrapper.findAll('.step')).toHaveLength(3)
  })

  // Indicatif (jsdom, réponse simulée) : la mesure dans un vrai navigateur relié à un vrai MongoDB est faite par
  // e2e/tests/dashboard.spec.mjs (Playwright, job CI « e2e »).
  it('renders a roadmap of 100 modules in under 2 seconds', async () => {
    loginAs()
    const statuses = ['VALIDATED', 'IN_PROGRESS', 'AVAILABLE', 'LOCKED']
    // 6 étapes : 17 + 17 + 17 + 17 + 16 + 16 = 100 modules, tous statuts confondus.
    const steps = Array.from({ length: 6 }, (_, s) => {
      const count = s < 4 ? 17 : 16
      return {
        id: `step-${s + 1}`, order: s + 1, title: `Step ${s + 1}`, description: 'desc', status: s === 0 ? 'IN_PROGRESS' : 'LOCKED',
        progress: { validatedCourses: 0, totalCourses: count, percent: 0 },
        courses: Array.from({ length: count }, (_, c) => ({
          id: `c-${s + 1}-${c + 1}`, order: c + 1, title: `Course ${c + 1}`, summary: 's', durationMinutes: 30 + c,
          status: s === 0 ? statuses[c % 3] : 'LOCKED'
        })),
        missingPrerequisites: []
      }
    })
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({ steps, progress: { validatedCourses: 6, totalCourses: 100, percent: 6 } })))

    const start = performance.now()
    const { wrapper } = await openRoadmap()
    const elapsed = performance.now() - start

    expect(wrapper.findAll('.course')).toHaveLength(100)
    expect(wrapper.findAll('[data-test="course-duration"]')).toHaveLength(100)
    expect(elapsed).toBeLessThan(2000)
  })

  it('shows the estimated duration of each module and of each step', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openRoadmap()

    expect(wrapper.get('[data-test="course-math-calculus"] [data-test="course-duration"]').text()).toBe('30 min')
    expect(wrapper.get('[data-test="step-python"] [data-test="step-duration"]').text()).toBe('Estimated duration: 1 h')
    expect(wrapper.get('[data-test="step-mathematics"] [data-test="step-duration"]').text()).toBe('Estimated duration: 1 h')
  })

  it('clears the previous learner roadmap on logout', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap()))
    const { wrapper } = await openRoadmap()
    await wrapper.get('[data-test="logout"]').trigger('click')
    await flushPromises()
    expect(useRoadmapStore().roadmap).toBeNull()
  })
})

describe('RoadmapView — placement', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('invites a learner without placement to take the questionnaire', async () => {
    localStorage.clear()
    loginAs()
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(jsonResponse(200, sampleRoadmap({ placement: null }))))
    const { wrapper } = await openRoadmap()
    expect(wrapper.get('[data-test="placement-link"]').attributes('href')).toBe('/placement')
  })

  it('no longer invites a learner who chose to skip the questionnaire', async () => {
    localStorage.clear()
    loginAs()
    const roadmap = sampleRoadmap({ placement: null, placementSkippedAt: '2026-12-01T10:00:00Z' })
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(jsonResponse(200, roadmap)))
    const { wrapper } = await openRoadmap()
    expect(wrapper.find('[data-test="placement-invite"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="placement-summary"]').exists()).toBe(false)
    expect(wrapper.findAll('.step')).toHaveLength(3)
  })

  it('shows the starting level of a learner who took the questionnaire after skipping it', async () => {
    localStorage.clear()
    loginAs()
    const placement = { levelId: 'PROGRAMMER', levelTitle: 'Python programmer', completedAt: '2026-12-02T10:00:00Z' }
    const roadmap = sampleRoadmap({ placement, placementSkippedAt: '2026-12-01T10:00:00Z' })
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(jsonResponse(200, roadmap)))
    const { wrapper } = await openRoadmap()
    expect(wrapper.get('[data-test="placement-summary"]').text()).toContain('Python programmer')
  })

  it('shows the starting level and the courses validated by placement', async () => {
    localStorage.clear()
    loginAs()
    const roadmap = sampleRoadmap({ placement: { levelId: 'PROGRAMMER', levelTitle: 'Python programmer', completedAt: '2026-11-29T10:00:00Z' } })
    roadmap.steps[0].courses[0].validatedByPlacement = true
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(jsonResponse(200, roadmap)))
    const { wrapper } = await openRoadmap()
    expect(wrapper.get('[data-test="placement-summary"]').text()).toContain('Python programmer')
    expect(wrapper.find('[data-test="placement-invite"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="course-python-basics"] [data-test="course-status"]').text()).toBe('Validated by placement')
    expect(wrapper.get('[data-test="course-python-data"] [data-test="course-status"]').text()).toBe('Validated')
    // Toujours accessible : le titre reste un lien vers le cours.
    expect(wrapper.get('[data-test="course-python-basics"] a').attributes('href')).toBe('/courses/python-basics')
  })
})

describe('RoadmapView — locked steps', () => {
  beforeEach(() => {
    localStorage.clear()
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(jsonResponse(200, sampleRoadmap())))
  })

  afterEach(() => vi.unstubAllGlobals())

  it('shows the missing prerequisites of a locked step on click', async () => {
    loginAs()
    const { wrapper } = await openRoadmap()
    await wrapper.get('[data-test="step-machine-learning"] .step-body').trigger('click')
    const items = wrapper.findAll('[data-test="step-machine-learning"] [data-test="prerequisites"] li')
    expect(items).toHaveLength(2)
    expect(wrapper.findAll('[data-test="prerequisites"]')).toHaveLength(1)
  })
})

describe('RoadmapView — roadmap selector and refused session', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('shows no roadmap selector when there is only one roadmap', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap())).mockReturnValueOnce(jsonResponse(200, sampleRoadmaps()))
    const { wrapper } = await openRoadmap()

    expect(wrapper.find('[data-test="roadmap-select"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="roadmap-heading"]').text()).toBe('Your AI engineer roadmap')
  })

  it('lets the learner switch roadmap and remembers the choice', async () => {
    loginAs()
    const data = { id: 'data', title: 'Data Roadmap', description: 'Pipelines.', defaultRoadmap: false }
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmaps([data])))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap({ id: 'data', title: 'Data Roadmap', placementAvailable: true })))
    const { wrapper } = await openRoadmap()

    const select = wrapper.get('[data-test="roadmap-select"]')
    // Story #126 : champ de la charte (UiField), libellé visible relié au select.
    expect(select.classes()).toContain('ui-field-control')
    expect(wrapper.get('.roadmap-picker label').attributes('for')).toBe(select.attributes('id'))
    expect(select.findAll('option').map((o) => o.text())).toEqual(['AI Engineer Roadmap', 'Data Roadmap'])
    await select.setValue('data')
    await flushPromises()

    expect(fetchMock.mock.calls[2][0]).toBe('/api/roadmap?roadmapId=data')
    expect(wrapper.get('[data-test="roadmap-heading"]').text()).toBe('Data Roadmap')
    expect(localStorage.getItem('learnai.roadmap')).toBe('data')
    // Le positionnement proposé est celui de la roadmap affichée.
    expect(wrapper.get('[data-test="placement-link"]').attributes('href')).toBe('/placement?roadmap=data')

    // Retour à la roadmap par défaut : plus de paramètre.
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    await wrapper.get('[data-test="roadmap-select"]').setValue('ai-engineer')
    await flushPromises()
    expect(fetchMock.mock.calls[3][0]).toBe('/api/roadmap')
    expect(localStorage.getItem('learnai.roadmap')).toBeNull()
  })

  it('loads the remembered roadmap, and falls back to the default one if it no longer exists', async () => {
    localStorage.setItem('learnai.roadmap', 'gone')
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(404, { message: 'Roadmap not found.', errors: {} }))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmaps()))
    const { wrapper } = await openRoadmap()

    expect(fetchMock.mock.calls.map(([u]) => u)).toEqual(['/api/roadmap?roadmapId=gone', '/api/roadmap', '/api/roadmaps'])
    expect(wrapper.find('[data-test="roadmap-error"]').exists()).toBe(false)
    expect(localStorage.getItem('learnai.roadmap')).toBeNull()
  })

  it('does not invite to a placement questionnaire the roadmap does not have', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap({ placementAvailable: false })))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmaps()))
    const { wrapper } = await openRoadmap()

    expect(wrapper.find('[data-test="placement-invite"]').exists()).toBe(false)
  })

  it('forgets the chosen roadmap at sign-out', async () => {
    localStorage.setItem('learnai.roadmap', 'data')
    const store = useRoadmapStore(createPinia())
    expect(store.selectedId).toBe('data')
    store.clear()
    expect(store.selectedId).toBeNull()
    expect(localStorage.getItem('learnai.roadmap')).toBeNull()
  })

  it('leaves a refused session to the global handler, without an error message', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { wrapper, router } = await openRoadmap()

    expect(router.currentRoute.value.name).toBe('login')
    expect(wrapper.find('[data-test="roadmap-error"]').exists()).toBe(false)
    expect(useRoadmapStore().roadmap).toBeNull()
  })

  it('lists the exams due for a spaced review, with a link to each exam', async () => {
    loginAs()
    const reviews = [{ courseId: 'python-basics', courseTitle: 'Python Basics', dueAt: '2026-12-01T10:00:00Z', lastScorePercent: 100 }]
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({ reviews })))
    const { wrapper, router } = await openRoadmap()

    const item = wrapper.get('[data-test="reviews-due"] [data-test="review-python-basics"]')
    expect(item.text()).toContain('Python Basics')
    expect(item.text()).toContain('last score 100%, due since 1 December 2026')
    expect(item.get('a').attributes('href')).toBe(router.resolve({ name: 'exam', params: { courseId: 'python-basics' } }).href)
  })

  it('shows no review section when nothing is due', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({ reviews: [] })))
    const { wrapper } = await openRoadmap()
    expect(wrapper.find('[data-test="reviews-due"]').exists()).toBe(false)
  })

  it('shows how many flashcards are due today, with a link to the review session', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({ flashcardsDue: 12 })))
    const { wrapper } = await openRoadmap()

    expect(wrapper.get('[data-test="flashcards-count"]').text()).toBe('12 cards to review today')
    expect(wrapper.get('[data-test="start-flashcards"]').attributes('href')).toBe('/reviews')
  })

  it('says when every flashcard is reviewed for today', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({ flashcardsDue: 1 })))
    let { wrapper } = await openRoadmap()
    expect(wrapper.get('[data-test="flashcards-count"]').text()).toBe('1 card to review today')

    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({ flashcardsDue: 0 })));
    ({ wrapper } = await openRoadmap())
    expect(wrapper.get('[data-test="flashcards-count"]').text()).toBe('0 cards to review today')
    expect(wrapper.get('[data-test="flashcards-none"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="start-flashcards"]').exists()).toBe(false)
    // story #140 : quiz de révision mixte proposé dès qu'un cours est validé, même sans carte due
    expect(wrapper.get('[data-test="start-review-quiz"]').attributes('href')).toBe('/reviews/quiz')
    expect(wrapper.get('[data-test="start-review-quiz"]').text()).toBe('Practise with a mixed quiz')
  })

  it('disables the mixed quiz button while fewer than two courses are validated (story #65)', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({
      flashcardsDue: 3, progress: { validatedCourses: 1, totalCourses: 5, percent: 20 }
    })))
    const { wrapper } = await openRoadmap()
    const button = wrapper.get('[data-test="start-review-quiz"]')
    expect(button.element.tagName).toBe('BUTTON')
    expect(button.attributes('disabled')).toBeDefined()
    expect(button.attributes('href')).toBeUndefined()
    expect(button.attributes('aria-describedby')).toBe('review-quiz-locked')
    expect(wrapper.get('[data-test="review-quiz-locked"]').text())
      .toBe('Validate at least 2 courses to unlock the mixed quiz (1 validated so far).')
  })

  it('takes the mixed quiz threshold from the roadmap sent by the server (story #163)', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({
      flashcardsDue: 3, reviewQuizMinCourses: 3, progress: { validatedCourses: 2, totalCourses: 5, percent: 40 }
    })))
    let { wrapper } = await openRoadmap()
    expect(wrapper.get('[data-test="start-review-quiz"]').element.tagName).toBe('BUTTON')
    expect(wrapper.get('[data-test="review-quiz-locked"]').text())
      .toBe('Validate at least 3 courses to unlock the mixed quiz (2 validated so far).')

    // seuil absent (ancien serveur) : lien proposé dès un cours validé, le serveur tranche
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({
      flashcardsDue: 3, reviewQuizMinCourses: undefined, progress: { validatedCourses: 1, totalCourses: 5, percent: 20 }
    })));
    ({ wrapper } = await openRoadmap())
    expect(wrapper.get('[data-test="start-review-quiz"]').attributes('href')).toBe('/reviews/quiz')
  })

  it('hides the flashcards while no course of the roadmap is validated', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleRoadmap({
      flashcardsDue: 0, progress: { validatedCourses: 0, totalCourses: 5, percent: 0 }
    })))
    const { wrapper } = await openRoadmap()
    expect(wrapper.find('[data-test="flashcards-due"]').exists()).toBe(false)
  })
})
