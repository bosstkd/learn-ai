// Story #251 : bouton « Validate » d'un exercice (tests cachés) : absent sans test caché (#61 inchangé), appel de
// POST /api/exercises/{id}/validate, résultat test par test (libellé, icône + texte, erreur générique), réussite
// enregistrée par le serveur, réponse sans succès non affichée comme réussie, service indisponible (désactivé +
// message), 429, FR/EN.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import CodeExercise from '../src/components/CodeExercise.vue'
import { jsonResponse } from './helpers'
import { changeLocale } from '../src/i18n'
import {
  hasValidation, isPassed, summaryKey, testErrorKey, testLabelField, validateDisabledReason,
} from '../src/exerciseValidation'

function sampleExercise(overrides = {}) {
  return {
    courseId: 'python-basics', exerciseId: 'grade-label', title: 'Label a score',
    prompt: 'Write `grade(score)`.', starterCode: 'def grade(score):\n    pass\n',
    tests: ['a low score fails'], timeoutSeconds: 10, maxCodeLength: 20000, sandboxAvailable: true,
    best: null, last: null, lastCode: null, runs: 0,
    validation: { available: true, testCount: 3, runnerAvailable: true, passedAt: null },
    ...overrides,
  }
}

function sampleValidation(overrides = {}) {
  return {
    exerciseId: 'grade-label', courseId: 'python-basics', status: 'PASSED', passedTests: 3, total: 3,
    tests: [
      { index: 1, label: 'A low score fails', passed: true, error: null },
      { index: 2, label: '50 is a pass', passed: true, error: null },
      { index: 3, label: 'Out of range is refused', passed: true, error: null },
    ],
    recorded: true, exercisePassedAt: '2026-12-16T10:00:00Z', courseValidated: true,
    unlockedSteps: [{ id: 'ml', title: 'Machine learning' }], timeoutSeconds: 10,
    localization: { language: 'en', fallback: false, fallbackFields: [], fields: {} },
    ...overrides,
  }
}

const FAILED = sampleValidation({
  status: 'FAILED', passedTests: 1, recorded: false, exercisePassedAt: null, courseValidated: false, unlockedSteps: [],
  tests: [
    { index: 1, label: 'A low score fails', passed: true, error: null },
    { index: 2, label: '50 is a pass', passed: false, error: 'ASSERTION' },
    { index: 3, label: 'Out of range is refused', passed: false, error: 'EXCEPTION' },
  ],
})

describe('pure validation rules (story #251)', () => {
  it('shows the button only with hidden tests and tells why it is disabled', () => {
    expect(hasValidation(sampleExercise())).toBe(true)
    expect(hasValidation(sampleExercise({ validation: { available: false, testCount: 0 } }))).toBe(false)
    expect(hasValidation(sampleExercise({ validation: undefined }))).toBe(false)
    expect(validateDisabledReason(sampleExercise())).toBe(null)
    expect(validateDisabledReason(sampleExercise(), { executing: true })).toBe('busy')
    expect(validateDisabledReason(sampleExercise({ validation: { available: true, runnerAvailable: false } }))).toBe('unavailable')
  })

  it('never turns an unknown status into a success', () => {
    expect(summaryKey({ status: 'PASSED' })).toBe('exercise.validation.summary.PASSED')
    expect(summaryKey({ status: 'ALL_GOOD' })).toBe('exercise.validation.summary.INTERRUPTED')
    expect(testErrorKey('TIMEOUT')).toBe('exercise.validation.error.TIMEOUT')
    expect(testErrorKey('weird')).toBe('exercise.validation.error.INTERRUPTED')
    expect(isPassed({ passed: 'true' })).toBe(false)
    expect(isPassed({ passed: true })).toBe(true)
    expect(testLabelField('python-basics', 1)).toBe('exercise:python-basics.hiddenTests[1]')
  })
})

describe('Validate button of a code exercise (story #251)', () => {
  let fetchMock
  let wrapper

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(async () => {
    wrapper?.unmount()
    wrapper = null
    vi.unstubAllGlobals()
    await changeLocale('en')
  })

  async function mountExercise(exercise = sampleExercise()) {
    fetchMock.mockReturnValueOnce(jsonResponse(200, exercise))
    wrapper = mount(CodeExercise, { props: { courseId: 'python-basics' }, attachTo: document.body })
    await flushPromises()
    return wrapper
  }

  it('is absent for an exercise without hidden tests: the #61 buttons stay', async () => {
    const w = await mountExercise(sampleExercise({ validation: { available: false, testCount: 0, runnerAvailable: true, passedAt: null } }))
    expect(w.find('[data-test="code-exercise-validate"]').exists()).toBe(false)
    expect(w.find('[data-test="code-exercise-validate-hint"]').exists()).toBe(false)
    expect(w.find('[data-test="code-exercise-run"]').exists()).toBe(true)
    expect(w.find('[data-test="code-exercise-execute"]').exists()).toBe(true)
  })

  it('posts the code and shows every test with an icon and a text, then the recorded success', async () => {
    const w = await mountExercise()
    expect(w.get('[data-test="code-exercise-validate-hint"]').text()).toContain('3 hidden tests')
    await w.get('[data-test="code-editor"]').setValue('def grade(score):\n    return "fail"\n')
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleValidation()))
    await w.get('[data-test="code-exercise-validate"]').trigger('click')
    await flushPromises()
    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/exercises/grade-label/validate')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ code: 'def grade(score):\n    return "fail"\n' })
    const result = w.get('[data-test="validation-result"]')
    expect(result.attributes('data-status')).toBe('PASSED')
    expect(result.attributes('role')).toBe('status')
    expect(w.get('[data-test="validation-summary"]').text()).toBe('Every hidden test passes. Well done!')
    const first = w.get('[data-test="validation-test-0"]')
    expect(first.attributes('data-passed')).toBe('true')
    expect(first.find('[data-icon="check"]').exists()).toBe(true)
    expect(w.get('[data-test="validation-test-status-0"]').text()).toBe('Passed')
    expect(w.get('[data-test="validation-test-label-0"]').text()).toBe('A low score fails')
    expect(w.get('[data-test="validation-recorded"]').text()).toBe('Your success is recorded: this course is now validated on your roadmap.')
    expect(w.get('[data-test="validation-unlocked-ml"]').text()).toBe('Machine learning')
    expect(w.get('[data-test="code-exercise-validated"]').text()).toContain('Exercise validated on')
  })

  it('shows a partial validation with generic error types and no recorded success', async () => {
    const w = await mountExercise()
    fetchMock.mockReturnValueOnce(jsonResponse(200, FAILED))
    await w.get('[data-test="code-exercise-validate"]').trigger('click')
    await flushPromises()
    expect(w.get('[data-test="validation-result"]').attributes('data-status')).toBe('FAILED')
    expect(w.get('[data-test="validation-summary"]').text()).toBe('1 of 3 hidden tests pass: fix your code and validate again.')
    expect(w.get('[data-test="validation-test-1"]').attributes('data-passed')).toBe('false')
    expect(w.get('[data-test="validation-test-1"]').find('[data-icon="cross"]').exists()).toBe(true)
    expect(w.get('[data-test="validation-test-status-1"]').text()).toBe('Failed')
    expect(w.get('[data-test="validation-test-error-1"]').text()).toBe('Assertion failed')
    expect(w.get('[data-test="validation-test-error-2"]').text()).toBe('Exception raised')
    expect(w.find('[data-test="validation-recorded"]').exists()).toBe(false)
    expect(w.find('[data-test="code-exercise-validated"]').exists()).toBe(false)
  })

  it('disables the button while validating: a double click sends one request', async () => {
    const w = await mountExercise()
    let answer
    fetchMock.mockReturnValueOnce(new Promise((resolve) => { answer = resolve }))
    const button = w.get('[data-test="code-exercise-validate"]')
    await button.trigger('click')
    await button.trigger('click')
    await flushPromises()
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(button.attributes('disabled')).toBeDefined()
    expect(button.attributes('aria-busy')).toBe('true')
    expect(w.find('[data-test="code-exercise-validate-spinner"]').exists()).toBe(true)
    answer(await jsonResponse(200, FAILED))
    await flushPromises()
    expect(button.attributes('disabled')).toBeUndefined()
    expect(button.text()).toBe('Validate')
  })

  it('is disabled with a bilingual message when the runner is unavailable, the prompt stays readable', async () => {
    const w = await mountExercise(sampleExercise({ validation: { available: true, testCount: 3, runnerAvailable: false, passedAt: '2026-12-01T09:00:00Z' } }))
    expect(w.get('[data-test="code-exercise-validate"]').attributes('disabled')).toBeDefined()
    expect(w.get('[data-test="code-exercise-validate-unavailable"]').text()).toContain('Validation is unavailable right now')
    expect(w.get('[data-test="code-exercise-prompt"]').text()).toContain('grade(score)')
    expect(w.get('[data-test="code-exercise-validated"]').exists()).toBe(true) // réussite déjà acquise intacte
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleExercise({ validation: { available: true, testCount: 3, runnerAvailable: false, passedAt: null } })))
    await changeLocale('fr')
    await flushPromises()
    expect(w.get('[data-test="code-exercise-validate-unavailable"]').text()).toContain('La validation est indisponible pour le moment')
    expect(w.get('[data-test="code-exercise-validate"]').text()).toBe('Valider')
    // « Vérifier à nouveau » relit l'état : service revenu => bouton actif
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleExercise()))
    await w.get('[data-test="code-exercise-validate-recheck"]').trigger('click')
    await flushPromises()
    expect(w.get('[data-test="code-exercise-validate"]').attributes('disabled')).toBeUndefined()
  })

  it('a 503 during the validation disables the button; a 429 tells how long to wait, in French', async () => {
    const w = await mountExercise()
    fetchMock.mockReturnValueOnce(jsonResponse(503, { code: 'CODE_RUNNER_UNAVAILABLE', message: 'x', errors: {} }))
    await w.get('[data-test="code-exercise-validate"]').trigger('click')
    await flushPromises()
    expect(w.get('[data-test="code-exercise-validate"]').attributes('disabled')).toBeDefined()
    expect(w.find('[data-test="code-exercise-validate-unavailable"]').exists()).toBe(true)
    expect(w.find('[data-test="validation-result"]').exists()).toBe(false)

    wrapper.unmount()
    await changeLocale('fr')
    const v = await mountExercise()
    fetchMock.mockReturnValueOnce(jsonResponse(429, { code: 'CODE_RUN_RATE_LIMITED', message: 'x', errors: {}, params: { seconds: 42 } }, { 'Retry-After': '42' }))
    await v.get('[data-test="code-exercise-validate"]').trigger('click')
    await flushPromises()
    expect(v.get('[data-test="code-exercise-validate-error"]').text()).toBe("Vous avez exécuté votre code de nombreuses fois d'affilée. Patientez 42 s avant de l'exécuter à nouveau.")
  })

  it('shows French labels, a fallback notice for an English-only label, and French statuses', async () => {
    await changeLocale('fr')
    const w = await mountExercise()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleValidation({
      ...FAILED,
      tests: [
        { index: 1, label: 'Une note basse échoue', passed: true, error: null },
        { index: 2, label: '50 is a pass', passed: false, error: 'TIMEOUT' },
        { index: 3, label: 'Hors intervalle refusé', passed: false, error: 'SYNTAX_ERROR' },
      ],
      localization: { language: 'fr', fallback: true, fallbackFields: ['exercise:python-basics.hiddenTests[1]'], fields: {} },
    })))
    await w.get('[data-test="code-exercise-validate"]').trigger('click')
    await flushPromises()
    expect(w.get('[data-test="validation-test-label-0"]').attributes('lang')).toBe('fr')
    expect(w.get('[data-test="validation-test-label-1"]').attributes('lang')).toBe('en')
    expect(w.find('[data-test="content-fallback"]').exists()).toBe(true)
    expect(w.get('[data-test="validation-test-status-1"]').text()).toBe('Échoué')
    expect(w.get('[data-test="validation-test-error-1"]').text()).toBe('Délai dépassé')
    expect(w.get('[data-test="validation-test-error-2"]').text()).toBe('Erreur de syntaxe dans votre code')
  })
})
