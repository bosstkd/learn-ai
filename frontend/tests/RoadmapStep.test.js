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
    expect(wrapper.get('[data-test="prerequisites-empty"]').text()).toBe('Validate every course of the previous step.')
  })

  it('closes the list once the step becomes unlocked', async () => {
    const wrapper = mount(RoadmapStep, { props: { step: lockedStep } })
    await wrapper.get('.step-body').trigger('click')
    await wrapper.setProps({ step: { ...lockedStep, status: 'AVAILABLE', missingPrerequisites: [] } })
    expect(wrapper.find('[data-test="prerequisites"]').exists()).toBe(false)
  })
})
