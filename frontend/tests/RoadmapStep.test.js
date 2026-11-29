import { describe, expect, it } from 'vitest'
import { mount as baseMount, RouterLinkStub } from '@vue/test-utils'
import RoadmapStep from '../src/components/RoadmapStep.vue'
import { sampleRoadmap } from './helpers'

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
      { id: 'a', order: 1, title: 'A', summary: '', durationMinutes: 45, status: 'VALIDATED', validatedByPlacement: true },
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
