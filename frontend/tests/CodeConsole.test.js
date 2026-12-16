// Story #250 : bouton « Run » d'un exercice et sa console (CodeConsole) : états, stdout/stderr séparés, erreur
// Python, codes traduits (TIMEOUT, MEMORY_LIMIT, OUTPUT_TRUNCATED, RUNNER_BUSY, RUNNER_UNAVAILABLE), 429 avec le
// délai, refus local (vide, > 20 Ko) sans appel, double clic = une requête, Unicode intact, FR/EN.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import CodeConsole from '../src/components/CodeConsole.vue'
import CodeExercise from '../src/components/CodeExercise.vue'
import { jsonResponse } from './helpers'
import { changeLocale } from '../src/i18n'
import { consoleState, defaultTab, MAX_RUN_CODE_BYTES, runCodeProblem, utf8Length } from '../src/codeConsole'

function sampleExercise(overrides = {}) {
  return {
    courseId: 'python-basics', exerciseId: 'grade-label', title: 'Label a score',
    prompt: 'Write `grade(score)`.\n\n```python\nprint(grade(50))\n```\n', starterCode: 'def grade(score):\n    pass\n',
    tests: ['a low score fails'], timeoutSeconds: 10, maxCodeLength: 20000, sandboxAvailable: true,
    best: null, last: null, lastCode: null, runs: 0, ...overrides,
  }
}

function sampleOutput(overrides = {}) {
  return {
    exerciseId: 'grade-label', status: 'OK', code: null, params: {}, exitCode: 0, stdout: 'pass\n', stderr: '',
    stdoutTruncated: false, stderrTruncated: false, durationMs: 40, timeoutSeconds: 10, error: null, ...overrides,
  }
}

describe('pure console rules (story #250)', () => {
  it('refuses an empty or a too large code before any call, counted in UTF-8 bytes', () => {
    expect(runCodeProblem('')).toBe('empty')
    expect(runCodeProblem(' \n\t')).toBe('empty')
    expect(runCodeProblem('print(1)')).toBe(null)
    expect(utf8Length('é🎉')).toBe(6)
    expect(runCodeProblem('#' + 'a'.repeat(MAX_RUN_CODE_BYTES - 1))).toBe(null)
    expect(runCodeProblem('é' + 'a'.repeat(MAX_RUN_CODE_BYTES - 1))).toBe('tooLarge')
  })

  it('gives the console state and the tab opened after a run', () => {
    expect(consoleState()).toBe('idle')
    expect(consoleState({ running: true, result: sampleOutput() })).toBe('running')
    expect(consoleState({ result: sampleOutput() })).toBe('ok')
    expect(consoleState({ result: sampleOutput({ status: 'SYNTAX_ERROR' }) })).toBe('error')
    expect(consoleState({ result: sampleOutput({ status: 'TIMEOUT' }) })).toBe('limit')
    expect(consoleState({ failure: { code: 'CODE_RUNNER_UNAVAILABLE', status: 503 } })).toBe('unavailable')
    expect(consoleState({ failure: { code: null, status: 0 } })).toBe('unavailable')
    expect(consoleState({ failure: { code: 'CODE_RUN_RATE_LIMITED', status: 429 } })).toBe('refused')
    expect(defaultTab(sampleOutput())).toBe('stdout')
    expect(defaultTab(sampleOutput({ status: 'RUNTIME_ERROR', stderr: 'boom' }))).toBe('stderr')
    expect(defaultTab(sampleOutput({ stdout: '', stderr: 'warning' }))).toBe('stderr')
  })
})

describe('console component (story #250)', () => {
  afterEach(() => changeLocale('en'))

  it('shows stdout and stderr in separate tabs, switchable with the arrow keys', async () => {
    const w = mount(CodeConsole, { props: { result: null }, attachTo: document.body })
    expect(w.get('[data-test="code-console"]').attributes('data-state')).toBe('idle')
    expect(w.get('[data-test="code-console-message"]').text()).toBe('Click "Run" to see what your code prints.')
    await w.setProps({ result: sampleOutput({ stdout: 'héllo 🎉\n', stderr: 'warn ✓\n' }) })
    expect(w.get('[data-test="code-console-message"]').text()).toBe('Your program ran without errors.')
    expect(w.get('[data-test="code-console-stdout"]').text()).toBe('héllo 🎉')
    expect(w.find('[data-test="code-console-stderr"]').exists()).toBe(false)
    const stdoutTab = w.get('[data-test="code-console-tab-stdout"]')
    expect(stdoutTab.attributes('role')).toBe('tab')
    expect(stdoutTab.attributes('aria-selected')).toBe('true')
    await w.get('[data-test="code-console-tabs"]').trigger('keydown', { key: 'ArrowRight' })
    expect(w.get('[data-test="code-console-tab-stderr"]').attributes('aria-selected')).toBe('true')
    expect(w.get('[data-test="code-console-stderr"]').text()).toBe('warn ✓')
    await w.get('[data-test="code-console-tab-stdout"]').trigger('click')
    expect(w.get('[data-test="code-console-stdout"]').exists()).toBe(true)
    w.unmount()
  })

  it('shows the Python error type, line and message and opens stderr', async () => {
    const w = mount(CodeConsole, {
      props: {
        result: null,
      },
    })
    await w.setProps({
      result: sampleOutput({
        status: 'SYNTAX_ERROR', code: 'CODE_RUN_SYNTAX_ERROR', stdout: '', exitCode: 3,
        stderr: "  File \"<learner>\", line 2\nSyntaxError: '(' was never closed\n",
        error: { type: 'SyntaxError', line: 2, message: "'(' was never closed" },
      }),
    })
    expect(w.get('[data-test="code-console"]').attributes('data-state')).toBe('error')
    expect(w.get('[data-test="code-console-message"]').text()).toBe('Your code has a syntax error.')
    expect(w.get('[data-test="code-console-error-type"]').text()).toBe('SyntaxError')
    expect(w.get('[data-test="code-console-error-line"]').text()).toBe('line 2')
    expect(w.get('[data-test="code-console-error-message"]').text()).toBe("'(' was never closed")
    expect(w.get('[data-test="code-console-stderr"]').text()).toContain('was never closed')
  })

  it.each([
    ['TIMEOUT', 'CODE_RUN_TIMEOUT', { seconds: 10 }, 'Your program was stopped after 10 s: look for an endless loop or a very long computation.', 'Votre programme a été arrêté au bout de 10 s : cherchez une boucle sans fin ou un calcul très long.'],
    ['MEMORY_LIMIT', 'CODE_RUN_MEMORY_LIMIT', {}, 'Your program used more memory than allowed and was stopped.', 'Votre programme a utilisé plus de mémoire que permis et a été arrêté.'],
    ['OUTPUT_TRUNCATED', 'CODE_RUN_OUTPUT_TRUNCATED', {}, 'Your program printed too much: the output has been truncated.', 'Votre programme a affiché trop de texte : la sortie a été tronquée.'],
  ])('translates %s in English and in French', async (status, code, params, en, fr) => {
    const result = sampleOutput({ status, code, params, stdoutTruncated: status === 'OUTPUT_TRUNCATED', stdout: 'x'.repeat(50) })
    const w = mount(CodeConsole, { props: { result } })
    expect(w.get('[data-test="code-console"]').attributes('data-state')).toBe('limit')
    expect(w.get('[data-test="code-console-message"]').text()).toBe(en)
    await changeLocale('fr')
    expect(w.get('[data-test="code-console-message"]').text()).toBe(fr)
    if (status === 'OUTPUT_TRUNCATED') {
      expect(w.get('[data-test="code-console-tab-truncated-stdout"]').text()).toBe('sortie tronquée')
      expect(w.get('[data-test="code-console-truncated-stdout"]').text()).toContain('Sortie tronquée')
    }
  })
})

describe('Run button of a code exercise (story #250)', () => {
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

  it('posts the code to /api/exercises/{id}/run and shows the output, Unicode included', async () => {
    const w = await mountExercise()
    await w.get('[data-test="code-editor"]').setValue("print('café 🎉')\n")
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleOutput({ stdout: 'café 🎉\n' })))
    await w.get('[data-test="code-exercise-execute"]').trigger('click')
    await flushPromises()
    const [url, options] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/exercises/grade-label/run')
    expect(options.method).toBe('POST')
    expect(JSON.parse(options.body)).toEqual({ code: "print('café 🎉')\n" })
    expect(w.get('[data-test="code-console-stdout"]').text()).toBe('café 🎉')
    expect(w.get('[data-test="code-console"]').attributes('data-state')).toBe('ok')
    // le score des tests n'est pas touché par « Run »
    expect(w.find('[data-test="code-exercise-result"]').exists()).toBe(false)
  })

  it('disables the button with a loading indicator while running, and a double click sends one request', async () => {
    const w = await mountExercise()
    let answer
    fetchMock.mockReturnValueOnce(new Promise((resolve) => { answer = resolve }))
    const button = w.get('[data-test="code-exercise-execute"]')
    await button.trigger('click')
    await button.trigger('click')
    await flushPromises()
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(button.attributes('disabled')).toBeDefined()
    expect(button.attributes('aria-busy')).toBe('true')
    expect(button.text()).toBe('Running your code…')
    expect(w.find('[data-test="code-exercise-execute-spinner"]').exists()).toBe(true)
    expect(w.get('[data-test="code-console"]').attributes('data-state')).toBe('running')
    answer(await jsonResponse(200, sampleOutput()))
    await flushPromises()
    expect(button.attributes('disabled')).toBeUndefined()
    expect(button.text()).toBe('Run')
  })

  it('refuses an empty or a too large code without calling the server', async () => {
    const w = await mountExercise()
    await w.get('[data-test="code-editor"]').setValue('  ')
    await w.get('[data-test="code-exercise-execute"]').trigger('click')
    expect(w.get('[data-test="code-editor-error"]').text()).toBe('The editor is empty: write your solution first.')
    await w.get('[data-test="code-editor"]').setValue('#' + '🎉'.repeat(5001))
    await w.get('[data-test="code-exercise-execute"]').trigger('click')
    expect(w.get('[data-test="code-editor-error"]').text()).toBe('Your code is too large (20 KB at most).')
    await flushPromises()
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('keeps the page usable when the runner is stopped or busy, in English and in French', async () => {
    const w = await mountExercise()
    fetchMock.mockReturnValueOnce(jsonResponse(503, { code: 'CODE_RUNNER_UNAVAILABLE', message: 'x', errors: {} }, { 'Retry-After': '30' }))
    await w.get('[data-test="code-exercise-execute"]').trigger('click')
    await flushPromises()
    expect(w.get('[data-test="code-console"]').attributes('data-state')).toBe('unavailable')
    expect(w.get('[data-test="code-console-message"]').text()).toBe('The code runner service is unavailable right now. You can keep writing your code and run it later.')
    // énoncé, éditeur, boutons toujours utilisables
    expect(w.get('[data-test="code-editor"]').attributes('disabled')).toBeUndefined()
    expect(w.get('[data-test="code-exercise-execute"]').attributes('disabled')).toBeUndefined()
    expect(w.get('[data-test="code-exercise-run"]').attributes('disabled')).toBeUndefined()
    await vi.waitFor(() => expect(w.find('[data-test="code-copy"]').exists()).toBe(true))
    expect(w.get('[data-test="code-copy"]').attributes('disabled')).toBeUndefined()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleExercise())) // rechargement des textes
    await changeLocale('fr')
    fetchMock.mockReturnValueOnce(jsonResponse(503, { code: 'CODE_RUNNER_BUSY', message: 'x', errors: {} }, { 'Retry-After': '2' }))
    await flushPromises()
    await w.get('[data-test="code-exercise-execute"]').trigger('click')
    await flushPromises()
    expect(w.get('[data-test="code-console-message"]').text()).toBe("Le service d'exécution est occupé. Réessayez dans quelques secondes.")
  })

  it('tells how long to wait after too many runs (429), in French', async () => {
    await changeLocale('fr')
    const w = await mountExercise()
    fetchMock.mockReturnValueOnce(jsonResponse(429, { code: 'CODE_RUN_RATE_LIMITED', message: 'x', errors: {}, params: { seconds: 42 } }, { 'Retry-After': '42' }))
    await w.get('[data-test="code-exercise-execute"]').trigger('click')
    await flushPromises()
    expect(w.get('[data-test="code-console"]').attributes('data-state')).toBe('refused')
    expect(w.get('[data-test="code-console-message"]').text()).toBe("Vous avez exécuté votre code de nombreuses fois d'affilée. Patientez 42 s avant de l'exécuter à nouveau.")
    expect(w.get('[data-test="code-exercise-execute"]').text()).toBe('Exécuter')
  })
})
