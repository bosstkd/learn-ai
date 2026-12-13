import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount as baseMount, RouterLinkStub } from '@vue/test-utils'
import RoadmapStep from '../src/components/RoadmapStep.vue'
import { jsonResponse, sampleCourseTakeaways, sampleRoadmap } from './helpers'
import { JOURNEY_STATES, journeyState } from '../src/components/statuses'
import { setLocale } from '../src/i18n'

// RoadmapStep contient des liens RouterLink vers les cours : bouchonnés hors routeur.
const mount = (component, options = {}) =>
  baseMount(component, { ...options, global: { stubs: { RouterLink: RouterLinkStub } } })

const [validatedStep, availableStep, lockedStep] = sampleRoadmap().steps

describe('RoadmapStep — missing prerequisites', () => {
  it('lists the missing prerequisites when a locked step is clicked', async () => {
    const wrapper = mount(RoadmapStep, { props: { step: lockedStep } })
    expect(wrapper.find('[data-test="prerequisites"]').exists()).toBe(false)

    await wrapper.get('.step-body').trigger('click')

    const panel = wrapper.get('[data-test="prerequisites"]')
    expect(panel.text()).toContain('Validate the exams of these courses to unlock this step')
    expect(panel.findAll('li').map((li) => li.get('.prerequisite-course').text())).toEqual([
      'Course math-linear-algebra', 'Course math-calculus'
    ])
    expect(panel.get('[data-test="prerequisite-math-calculus"]').text()).toContain('Mathematics')
  })

  it('toggles the list with an accessible button', async () => {
    const wrapper = mount(RoadmapStep, { props: { step: lockedStep } })
    const button = wrapper.get('[data-test="prerequisites-toggle"]')
    expect(button.attributes('aria-expanded')).toBe('false')

    await button.trigger('click')
    expect(button.attributes('aria-expanded')).toBe('true')
    expect(wrapper.find('[data-test="prerequisites"]').exists()).toBe(true)

    await button.trigger('click')
    expect(wrapper.find('[data-test="prerequisites"]').exists()).toBe(false)
  })

  it('does nothing when an unlocked step is clicked', async () => {
    for (const step of [validatedStep, availableStep]) {
      const wrapper = mount(RoadmapStep, { props: { step } })
      expect(wrapper.find('[data-test="prerequisites-toggle"]').exists()).toBe(false)
      await wrapper.get('.step-body').trigger('click')
      expect(wrapper.find('[data-test="prerequisites"]').exists()).toBe(false)
    }
  })

  it('explains that a required step without course blocks this one', async () => {
    const step = {
      ...lockedStep,
      missingPrerequisites: [
        { stepId: 'python', stepTitle: 'Python', courseId: 'python-basics', courseTitle: 'Python Basics', emptyStep: false },
        { stepId: 'math', stepTitle: 'Mathematics', courseId: null, courseTitle: null, emptyStep: true }
      ]
    }
    const wrapper = mount(RoadmapStep, { props: { step } })
    await wrapper.get('.step-body').trigger('click')

    expect(wrapper.find('[data-test="prerequisites-empty"]').exists()).toBe(false)
    const empty = wrapper.get('[data-test="prerequisite-empty-math"]')
    expect(empty.get('.prerequisite-course').text()).toBe('Mathematics has no course yet')
    expect(empty.text()).toContain('cannot be validated until a course is added')
    expect(wrapper.get('[data-test="prerequisite-python-basics"]').text()).toContain('Python Basics')
  })

  it('tells when the step itself has no course', () => {
    const wrapper = mount(RoadmapStep, { props: { step: { ...availableStep, courses: [], progress: { validatedCourses: 0, totalCourses: 0, percent: 0 } } } })
    expect(wrapper.get('[data-test="step-empty"]').text()).toContain('No course in this step yet')
    expect(mount(RoadmapStep, { props: { step: availableStep } }).find('[data-test="step-empty"]').exists()).toBe(false)
  })

  it('falls back to a generic hint when the API gives no prerequisite detail', async () => {
    const wrapper = mount(RoadmapStep, { props: { step: { ...lockedStep, missingPrerequisites: undefined } } })
    await wrapper.get('.step-body').trigger('click')
    expect(wrapper.get('[data-test="prerequisites-empty"]').text()).toBe('Validate every course of the required steps.')
  })

  it('closes the list once the step becomes unlocked', async () => {
    const wrapper = mount(RoadmapStep, { props: { step: lockedStep } })
    await wrapper.get('.step-body').trigger('click')
    await wrapper.setProps({ step: { ...lockedStep, status: 'AVAILABLE', missingPrerequisites: [] } })
    expect(wrapper.find('[data-test="prerequisites"]').exists()).toBe(false)
  })
})

describe('RoadmapStep — statuses and durations', () => {
  const step = {
    ...availableStep, status: 'IN_PROGRESS',
    courses: [
      { id: 'a', order: 1, title: 'A', summary: '', durationMinutes: 45, duration: { readingMinutes: 35, practiceMinutes: 6, examMinutes: 4 }, status: 'VALIDATED', validatedByPlacement: true },
      { id: 'b', order: 2, title: 'B', summary: '', durationMinutes: 50, status: 'IN_PROGRESS' },
      { id: 'c', order: 3, title: 'C', summary: '', durationMinutes: 40, status: 'AVAILABLE' }
    ]
  }

  it('shows each module status, its formatted duration and the time left in the step', () => {
    const wrapper = mount(RoadmapStep, { props: { step } })
    expect(wrapper.findAll('[data-test="course-status"]').map((b) => b.text())).toEqual([
      'Validated by placement', 'In progress', 'Available'
    ])
    expect(wrapper.findAll('[data-test="course-duration"]').map((d) => d.text())).toEqual(['45 min', '50 min', '40 min'])
    expect(wrapper.get('[data-test="course-a"] [data-test="course-duration"]').attributes('title'))
      .toBe('Estimated duration: 45 min (35 min reading · 6 min practice · 4 min exam)')
    expect(wrapper.get('[data-test="course-b"]').classes()).toContain('course--in-progress')
    expect(wrapper.get('[data-test="step-duration"]').text()).toBe('Estimated duration: 2 h 15 min · 1 h 30 min left')
  })

  it('links only the modules that are not locked', () => {
    const wrapper = mount(RoadmapStep, { props: { step: lockedStep } })
    expect(wrapper.findAllComponents(RouterLinkStub)).toHaveLength(0)
    const open = mount(RoadmapStep, { props: { step } })
    expect(open.findAllComponents(RouterLinkStub)).toHaveLength(3)
  })
})

describe('RoadmapStep — prerequisite modules', () => {
  it('lists every required step and marks the validated ones', () => {
    const wrapper = mount(RoadmapStep, { props: { step: lockedStep } })
    const requires = wrapper.get('[data-test="step-requires"]')
    expect(requires.text()).toBe('Requires: ✓ Python, Mathematics')
    expect(wrapper.get('[data-test="requires-python"]').attributes('data-validated')).toBe('true')
    expect(wrapper.get('[data-test="requires-mathematics"]').classes()).not.toContain('step-require--done')
  })

  it('shows nothing for a step without prerequisites or an API without the field', () => {
    expect(mount(RoadmapStep, { props: { step: validatedStep } }).find('[data-test="step-requires"]').exists()).toBe(false)
    const legacy = { ...availableStep, prerequisites: undefined }
    expect(mount(RoadmapStep, { props: { step: legacy } }).find('[data-test="step-requires"]').exists()).toBe(false)
  })
})

// Story #53 : un module affiche chacun des quatre statuts (libellé, classe de couleur, pastille, verrou).
describe('RoadmapStep — one rendering per status', () => {
  const cases = [
    { status: 'LOCKED', label: 'Locked', css: 'locked', marker: 'locked', lockedHelp: true },
    { status: 'AVAILABLE', label: 'Available', css: 'available', marker: 'current', lockedHelp: false },
    { status: 'IN_PROGRESS', label: 'In progress', css: 'in-progress', marker: 'current', lockedHelp: false },
    { status: 'VALIDATED', label: 'Validated', css: 'validated', marker: 'done', lockedHelp: false }
  ]

  it.each(cases)('renders a $status module', ({ status, label, css, marker, lockedHelp }) => {
    const step = { ...lockedStep, status, missingPrerequisites: status === 'LOCKED' ? lockedStep.missingPrerequisites : [] }
    const wrapper = mount(RoadmapStep, { props: { step } })
    expect(wrapper.attributes('data-status')).toBe(status)
    expect(wrapper.classes()).toContain(`step--${css}`)
    const badge = wrapper.get('[data-test="step-status"]')
    expect(badge.text()).toBe(label)
    expect(badge.classes()).toContain(`badge--${css}`)
    expect(wrapper.get('.step-marker').attributes('data-state')).toBe(marker)
    expect(wrapper.find('[data-test="prerequisites-toggle"]').exists()).toBe(lockedHelp)
    expect(wrapper.get('[data-test="step-title"]').text()).toBe('Step 3 · Machine Learning')
  })
})

// Story #150 : parcours visuel à TROIS états, distincts sans la couleur : icône différente + nom accessible FR/EN.
describe('RoadmapStep — journey states (story #150)', () => {
  const states = [
    { status: 'VALIDATED', state: 'done', icon: 'check', en: 'Passed', fr: 'Réussi' },
    { status: 'IN_PROGRESS', state: 'current', icon: 'play', en: 'In progress', fr: 'En cours' },
    { status: 'AVAILABLE', state: 'current', icon: 'play', en: 'In progress', fr: 'En cours' },
    { status: 'LOCKED', state: 'locked', icon: 'lock', en: 'Locked', fr: 'Verrouillé' }
  ]
  afterEach(() => setLocale('en'))

  function marker(status) {
    const step = { ...lockedStep, status, missingPrerequisites: status === 'LOCKED' ? lockedStep.missingPrerequisites : [] }
    const wrapper = mount(RoadmapStep, { props: { step } })
    return { wrapper, marker: wrapper.get('[data-test="step-state"]') }
  }

  it.each(states)('$status => state $state, icon $icon, accessible name in English and French', async ({ status, state, icon, en, fr }) => {
    expect(journeyState(status)).toBe(state)
    let { wrapper, marker: m } = marker(status)
    expect(wrapper.attributes('data-journey')).toBe(state)
    expect(m.attributes('role')).toBe('img')
    expect(m.attributes('aria-label')).toBe(en)
    expect(m.get('svg').attributes('data-icon')).toBe(icon)
    expect(m.get('svg').attributes('aria-hidden')).toBe('true')
    wrapper.unmount()
    setLocale('fr')
    ;({ wrapper, marker: m } = marker(status))
    expect(m.attributes('aria-label')).toBe(fr)
    wrapper.unmount()
  })

  it('the three states differ by their icon shape and their name, in both languages (not only by colour)', () => {
    for (const lang of ['en', 'fr']) {
      setLocale(lang)
      const rendered = ['VALIDATED', 'IN_PROGRESS', 'LOCKED'].map((s) => marker(s).marker)
      expect(new Set(rendered.map((m) => m.get('svg').html())).size).toBe(3)
      expect(new Set(rendered.map((m) => m.attributes('aria-label'))).size).toBe(3)
    }
    expect(JOURNEY_STATES).toEqual(['done', 'current', 'locked'])
  })
})

describe('RoadmapStep — lesson summary (story #41)', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('shows the lesson summary of a course from the module card, loaded once on demand', async () => {
    const fetchMock = vi.fn().mockReturnValue(jsonResponse(200, sampleCourseTakeaways({ id: 'math-calculus' })))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mount(RoadmapStep, { props: { step: availableStep } })
    expect(fetchMock).not.toHaveBeenCalled()
    const toggle = wrapper.get('[data-test="course-summary-toggle-math-calculus"]')
    expect(toggle.attributes('aria-expanded')).toBe('false')
    expect(toggle.attributes('aria-label')).toBe('Show the lesson summary of Course math-calculus')

    await toggle.trigger('click')
    await flushPromises()
    expect(fetchMock.mock.calls[0][0]).toBe('/api/courses/math-calculus/takeaways')
    expect(toggle.attributes('aria-expanded')).toBe('true')
    const panel = wrapper.get('[data-test="course-summary-math-calculus"]')
    await vi.waitFor(() => expect(panel.findAll('[data-test="lesson-summary"] li')).toHaveLength(3))
    expect(panel.get('[data-test="lesson-summary"]').text()).toContain('Types belong to values.')
    expect(panel.getComponent('[data-test="course-summary-takeaways-math-calculus"]').props('to'))
      .toEqual({ name: 'course-takeaways', params: { courseId: 'math-calculus' } })

    await toggle.trigger('click')
    expect(wrapper.find('[data-test="course-summary-math-calculus"]').exists()).toBe(false)
    await toggle.trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="course-summary-math-calculus"]').exists()).toBe(true)
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('reports a summary that could not be loaded and retries on the next click', async () => {
    const fetchMock = vi.fn().mockReturnValueOnce(jsonResponse(500, { message: 'Boom' }))
      .mockReturnValueOnce(jsonResponse(200, sampleCourseTakeaways({ lessonSummary: [] })))
    vi.stubGlobal('fetch', fetchMock)
    const wrapper = mount(RoadmapStep, { props: { step: availableStep } })
    const toggle = wrapper.get('[data-test="course-summary-toggle-math-linear-algebra"]')

    await toggle.trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="course-summary-error-math-linear-algebra"]').text()).toBe('The summary could not be loaded.')
    await toggle.trigger('click')
    await toggle.trigger('click')
    await flushPromises()
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(wrapper.get('[data-test="course-summary-empty-math-linear-algebra"]').text()).toBe('This lesson has no summary yet.')
  })

  it('offers no summary for a locked course', () => {
    const wrapper = mount(RoadmapStep, { props: { step: lockedStep } })
    expect(wrapper.find('[data-test="course-summary-toggle-ml-fundamentals"]').exists()).toBe(false)
  })
})
