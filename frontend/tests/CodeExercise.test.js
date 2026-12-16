// Story #61 : exercice de code d'un examen (CodeExercise + CodeEditor) et son branchement dans ExamView.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import CodeExercise from '../src/components/CodeExercise.vue'
import { jsonResponse, loginAs, mountAt, sampleExam, settle } from './helpers'
import { changeLocale } from '../src/i18n'

function sampleExercise(overrides = {}) {
  return {
    courseId: 'python-basics', exerciseId: 'grade-label', title: 'Label a score',
    prompt: 'Write a function `grade(score)`.', starterCode: 'def grade(score):\n    pass\n',
    tests: ['a low score fails', '50 is a pass', 'an out-of-range score is refused'],
    timeoutSeconds: 10, maxCodeLength: 20000, sandboxAvailable: true, best: null, last: null, lastCode: null, runs: 0,
    ...overrides,
  }
}

function sampleRun(passed, overrides = {}) {
  const names = sampleExercise().tests
  return {
    status: 'OK', passed, total: 3, allPassed: passed === 3,
    tests: names.map((name, i) => ({ name, passed: i < passed, message: i < passed ? '' : "grade(50) should return 'pass'" })),
    error: null, output: '', outputTruncated: false, durationMs: 80, timeoutSeconds: 10,
    best: { passed, total: 3, at: '2026-12-11T10:00:00Z' }, ...overrides,
  }
}

describe('code exercise (story #61)', () => {
  let fetchMock
  let wrapper

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    wrapper?.unmount()
    wrapper = null
    vi.unstubAllGlobals()
  })

  async function mountExercise(exercise = sampleExercise()) {
    fetchMock.mockReturnValueOnce(jsonResponse(200, exercise))
    wrapper = mount(CodeExercise, { props: { courseId: 'python-basics' }, attachTo: document.body })
    await flushPromises()
    return wrapper
  }

  it('shows the prompt, the test names and the starter code in the editor', async () => {
    const w = await mountExercise()
    expect(fetchMock.mock.calls[0][0]).toBe('/api/exams/python-basics/exercise')
    expect(w.get('[data-test="code-exercise-title"]').text()).toBe('Label a score')
    expect(w.get('[data-test="code-exercise-rule"]').text()).toContain('10 seconds')
    await vi.waitFor(() => expect(w.get('[data-test="code-exercise-prompt"]').text()).toContain('grade(score)'))
    expect(w.findAll('[data-test^="code-test-status-"]').map((s) => s.text())).toEqual(['Not run yet', 'Not run yet', 'Not run yet'])
    const editor = w.get('[data-test="code-editor"]')
    expect(editor.element.tagName).toBe('TEXTAREA')
    expect(editor.element.value).toBe('def grade(score):\n    pass\n')
    expect(editor.attributes('spellcheck')).toBe('false')
    expect(w.get('[data-test="code-editor-status"]').text()).toContain('3 lines')
  })

  it('resumes the last code sent and shows the best score', async () => {
    const w = await mountExercise(sampleExercise({ lastCode: 'def grade(score):\n    return "pass"\n', best: { passed: 2, total: 3, at: 'x' } }))
    expect(w.get('[data-test="code-editor"]').element.value).toContain('return "pass"')
    expect(w.get('[data-test="code-exercise-best"]').text()).toBe('Your best score: 2 / 3 tests passed.')
  })

  it('runs the code and shows the number of passed tests over the total, test by test', async () => {
    const w = await mountExercise()
    await w.get('[data-test="code-editor"]').setValue('def grade(score):\n    return "fail"\n')
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRun(1, { output: 'debug\n' })))
    await w.get('form').trigger('submit')
    await flushPromises()
    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/exams/python-basics/exercise/runs')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ code: 'def grade(score):\n    return "fail"\n' })
    const result = w.get('[data-test="code-exercise-result"]')
    expect(result.attributes('data-passed')).toBe('1')
    expect(result.attributes('data-total')).toBe('3')
    expect(w.get('[data-test="code-exercise-score"]').text()).toBe('Tests passed: 1 / 3')
    expect(w.get('[data-test="code-test-0"]').attributes('data-passed')).toBe('true')
    expect(w.get('[data-test="code-test-1"]').attributes('data-passed')).toBe('false')
    expect(w.get('[data-test="code-test-message-1"]').text()).toBe("grade(50) should return 'pass'")
    expect(w.get('[data-test="code-exercise-output"]').text()).toContain('debug')
    expect(w.find('[data-test="code-exercise-all-passed"]').exists()).toBe(false)
    expect(w.get('[data-test="code-exercise-best"]').text()).toContain('1 / 3')
  })

  it('reports a time-out and an error in the code', async () => {
    const w = await mountExercise()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRun(0, { status: 'TIMEOUT', error: 'Time limit exceeded' })))
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(w.get('[data-test="code-exercise-timeout"]').text()).toContain('10 seconds')
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRun(0, { error: 'SyntaxError: invalid syntax (line 1)' })))
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(w.get('[data-test="code-exercise-code-error"]').text()).toContain('SyntaxError: invalid syntax (line 1)')
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRun(3)))
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(w.get('[data-test="code-exercise-all-passed"]').exists()).toBe(true)
  })

  it('story #254: shows the outcome code of the engine and the kind of each failure', async () => {
    const w = await mountExercise()
    const names = sampleExercise().tests
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRun(1, {
      engine: 'runner-service', code: 'CODE_RUN_MEMORY_LIMIT', params: {},
      tests: names.map((name, i) => ({
        name, passed: i === 0, message: i === 1 ? 'grade(50) should be pass' : (i === 2 ? 'KeyError' : ''),
        status: ['PASSED', 'ASSERTION', 'MEMORY_LIMIT'][i],
      })),
    })))
    await w.get('form').trigger('submit')
    await flushPromises()
    const result = w.get('[data-test="code-exercise-result"]')
    expect(result.attributes('data-engine')).toBe('runner-service')
    expect(w.get('[data-test="code-exercise-run-code"]').attributes('data-code')).toBe('CODE_RUN_MEMORY_LIMIT')
    expect(w.get('[data-test="code-exercise-run-code"]').text()).toContain('more memory than allowed')
    expect(w.find('[data-test="code-test-kind-0"]').exists()).toBe(false)
    expect(w.get('[data-test="code-test-kind-1"]').text()).toBe('Assertion failed')
    expect(w.get('[data-test="code-test-kind-2"]').text()).toBe('Memory limit exceeded')
    expect(w.get('[data-test="code-test-message-1"]').text()).toBe('grade(50) should be pass')
    // en français
    await changeLocale('fr')
    await flushPromises()
    expect(w.get('[data-test="code-test-kind-1"]').text()).not.toBe('Assertion failed')
    expect(w.get('[data-test="code-exercise-run-code"]').text()).not.toContain('more memory than allowed')
  })

  it('story #254: the sandbox answer without engine details keeps working', async () => {
    const w = await mountExercise()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRun(2)))
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(w.find('[data-test="code-exercise-run-code"]').exists()).toBe(false)
    expect(w.find('[data-test="code-test-kind-2"]').exists()).toBe(false)
  })

  it('refuses an empty editor without calling the server and shows server errors', async () => {
    const w = await mountExercise()
    await w.get('[data-test="code-editor"]').setValue('   ')
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(w.get('[data-test="code-editor-error"]').text()).toBe('The editor is empty: write your solution first.')
    await w.get('[data-test="code-editor"]').setValue('x = 1')
    fetchMock.mockReturnValueOnce(jsonResponse(503, { code: 'CODE_SANDBOX_UNAVAILABLE', message: 'x', errors: {} }, { 'Retry-After': '30' }))
    await w.get('form').trigger('submit')
    await flushPromises()
    expect(w.get('[data-test="code-exercise-error"]').text()).toBe('Code cannot be run right now. Please try again later.')
    expect(w.get('[data-test="code-exercise-unavailable"]').exists()).toBe(true)
  })

  it('starts again from the template', async () => {
    const w = await mountExercise(sampleExercise({ lastCode: 'old = 1\n' }))
    await w.get('[data-test="code-exercise-reset"]').trigger('click')
    expect(w.get('[data-test="code-editor"]').element.value).toBe('def grade(score):\n    pass\n')
  })

  it('indents with Tab, keeps the indentation on Enter and lets Escape then Tab leave the editor', async () => {
    const w = await mountExercise(sampleExercise({ starterCode: 'def f():' }))
    const editor = w.get('[data-test="code-editor"]')
    const el = editor.element
    el.setSelectionRange(8, 8)
    await editor.trigger('keydown', { key: 'Enter' })
    expect(el.value).toBe('def f():\n    ')
    expect(el.selectionStart).toBe(13)
    await editor.trigger('keydown', { key: 'Tab' })
    expect(el.value).toBe('def f():\n        ')
    await editor.trigger('keydown', { key: 'Escape' })
    expect(w.find('[data-test="code-editor-escaped"]').exists()).toBe(true)
    const tab = new KeyboardEvent('keydown', { key: 'Tab', cancelable: true })
    el.dispatchEvent(tab)
    expect(tab.defaultPrevented).toBe(false)
    expect(el.value).toBe('def f():\n        ')
  })

  it('reloads the texts in the other language and keeps the code being written', async () => {
    const w = await mountExercise()
    await w.get('[data-test="code-editor"]').setValue('mine = True\n')
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleExercise({ title: 'Attribuer une mention', localization: { language: 'fr', fallback: false, fallbackFields: [], fields: 2 } })))
    await changeLocale('fr')
    await flushPromises()
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(w.get('[data-test="code-exercise-title"]').text()).toBe('Attribuer une mention')
    expect(w.get('[data-test="code-exercise-title"]').attributes('lang')).toBe('fr')
    expect(w.get('[data-test="code-editor"]').element.value).toBe('mine = True\n')
  })
})

describe('exam screen with a code exercise (story #61)', () => {
  let fetchMock

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    loginAs()
  })

  afterEach(() => vi.unstubAllGlobals())

  it('shows the exercise only when the exam has one', async () => {
    fetchMock.mockImplementation((url) => Promise.resolve(url.endsWith('/exercise')
      ? jsonResponse(200, sampleExercise())
      : jsonResponse(200, sampleExam({ codeExercise: true }))))
    const { wrapper } = await mountAt('/courses/python-basics/exam')
    await settle()
    await flushPromises()
    expect(wrapper.get('[data-test="code-exercise"]').exists()).toBe(true)
    expect(fetchMock.mock.calls.map((c) => c[0])).toContain('/api/exams/python-basics/exercise')
    wrapper.unmount()
  })

  it('asks nothing more when the exam has no exercise', async () => {
    fetchMock.mockImplementation(() => Promise.resolve(jsonResponse(200, sampleExam())))
    const { wrapper } = await mountAt('/courses/python-basics/exam')
    await settle()
    await flushPromises()
    expect(wrapper.find('[data-test="code-exercise"]').exists()).toBe(false)
    expect(fetchMock.mock.calls.map((c) => c[0])).not.toContain('/api/exams/python-basics/exercise')
    wrapper.unmount()
  })
})
