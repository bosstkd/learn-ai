// Story #249 : section « Tests cachés » de l'exercice d'un cours (administration) : chargée au clic, exercice sans
// test caché éditable, ajout / modification / ordre / suppression, enregistrement de la liste entière, erreurs par
// champ traduites (fr/en), 409 => liste rechargée, cours sans exercice, code en police à chasse fixe.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import AdminHiddenTests from '../src/components/AdminHiddenTests.vue'
import {
  editableHiddenTests, emptyHiddenTest, hiddenTestError, hiddenTestsRequest, missingFrenchLabels, moveHiddenTest,
  removeHiddenTest, withHiddenTestField
} from '../src/components/hiddenTests'
import { setLocale } from '../src/i18n'
import { jsonResponse } from './helpers'

const PATH = '/api/admin/exercises/python-basics/hidden-tests'

function view(hiddenTests = [], fingerprint = 'fp-0') {
  return {
    courseId: 'python-basics', exerciseId: 'grade-label', title: 'Label a score', tests: ['a low score fails', '50 is a pass'],
    hiddenTests, fingerprint, maxHiddenTests: 30, maxCodeLength: 20000, updatedAt: null, updatedBy: null
  }
}

const ONE = { name: 'negative', labelEn: 'Negative score', labelFr: 'Note négative', code: 'def test_negative():\n    assert True\n' }
const TWO = { name: 'upper', labelEn: 'Upper bound', labelFr: null, code: 'def test_upper():\n    assert True\n' }

describe('hiddenTests (pure)', () => {
  it('moves, removes, edits and builds the request without changing the input', () => {
    const list = [{ name: 'a' }, { name: 'b' }, { name: 'c' }]
    expect(moveHiddenTest(list, 2, -1).map((x) => x.name)).toEqual(['a', 'c', 'b'])
    expect(moveHiddenTest(list, 0, -1).map((x) => x.name)).toEqual(['a', 'b', 'c'])
    expect(removeHiddenTest(list, 1).map((x) => x.name)).toEqual(['a', 'c'])
    expect(withHiddenTestField(list, 1, 'name', 'z')[1].name).toBe('z')
    expect(list.map((x) => x.name)).toEqual(['a', 'b', 'c'])
    expect(hiddenTestsRequest('fp', [{ name: 'a', labelEn: 'A', labelFr: '  ', code: 'x' }]))
      .toEqual({ fingerprint: 'fp', hiddenTests: [{ name: 'a', labelEn: 'A', labelFr: null, code: 'x' }] })
    expect(editableHiddenTests([TWO])[0].labelFr).toBe('')
    expect(missingFrenchLabels(editableHiddenTests([ONE, TWO]))).toBe(1)
    expect(hiddenTestError({ 'hiddenTests[1].code': 'Bad' }, 1, 'code')).toBe('Bad')
    expect(hiddenTestError({}, 0, 'code')).toBe('')
    expect(emptyHiddenTest().code).toContain('def test_')
  })
})

describe('AdminHiddenTests', () => {
  let fetchMock
  let stored
  let wrapper

  beforeEach(() => {
    stored = view()
    fetchMock = vi.fn((url, options = {}) => {
      const method = options.method ?? 'GET'
      if (url === PATH && method === 'GET') return jsonResponse(200, stored)
      if (url === PATH && method === 'PUT') {
        const body = JSON.parse(options.body)
        if (body.fingerprint !== stored.fingerprint) {
          return jsonResponse(409, { code: 'EXERCISE_HIDDEN_TESTS_STALE', message: 'stale', errors: {} })
        }
        const names = body.hiddenTests.map((x) => x.name)
        const duplicate = names.findIndex((n, i) => names.indexOf(n) !== i)
        if (body.hiddenTests.some((x) => !x.name) || duplicate >= 0) {
          const errors = {}
          const fieldCodes = {}
          body.hiddenTests.forEach((x, i) => {
            if (!x.name) { errors[`hiddenTests[${i}].name`] = 'x'; fieldCodes[`hiddenTests[${i}].name`] = 'EXERCISE_HIDDEN_TEST_NAME_REQUIRED' }
          })
          if (duplicate >= 0) { errors[`hiddenTests[${duplicate}].name`] = 'x'; fieldCodes[`hiddenTests[${duplicate}].name`] = 'EXERCISE_HIDDEN_TEST_NAME_DUPLICATE' }
          return jsonResponse(400, { code: 'EXERCISE_HIDDEN_TESTS_INVALID', message: 'Invalid hidden tests.', errors, fieldCodes })
        }
        stored = view(body.hiddenTests, `fp-${Number(stored.fingerprint.slice(3)) + 1}`)
        return jsonResponse(200, stored)
      }
      if (url === '/api/admin/exercises/python-numpy-pandas/hidden-tests') {
        return jsonResponse(404, { code: 'CODE_EXERCISE_NOT_FOUND', message: 'This exam has no code exercise.', errors: {} })
      }
      return jsonResponse(500, { code: 'NOPE', errors: {} })
    })
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.unstubAllGlobals()
  })

  async function open(courseId = 'python-basics') {
    wrapper = mount(AdminHiddenTests, { props: { courseId } })
    expect(fetchMock).not.toHaveBeenCalled()
    await wrapper.get('[data-test="hidden-tests-load"]').trigger('click')
    await flushPromises()
  }

  const puts = () => fetchMock.mock.calls.filter(([, o]) => o?.method === 'PUT').map(([, o]) => JSON.parse(o.body))

  it('opens an exercise without hidden tests and adds the first one', async () => {
    await open()
    expect(wrapper.get('h3').text()).toBe('Hidden tests')
    expect(wrapper.get('[data-test="hidden-tests-empty"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="hidden-tests-visible"]').text()).toContain('a low score fails')
    await wrapper.get('[data-test="hidden-tests-add"]').trigger('click')
    await wrapper.get('[data-test="hidden-test-0-name"]').setValue('negative')
    await wrapper.get('[data-test="hidden-test-0-label"]').setValue('Negative score')
    await wrapper.get('[data-test="hidden-test-0-label-fr"]').setValue('Note négative')
    await wrapper.get('[data-test="hidden-test-0-code"]').setValue(ONE.code)
    // code en police à chasse fixe, sans correcteur orthographique
    const code = wrapper.get('[data-test="hidden-test-0-code"]')
    expect(code.classes()).toContain('ui-field-control--code')
    expect(code.attributes('spellcheck')).toBe('false')
    await wrapper.get('[data-test="hidden-tests-save"]').trigger('click')
    await flushPromises()
    expect(puts()).toEqual([{ fingerprint: 'fp-0', hiddenTests: [{ ...ONE }] }])
    expect(wrapper.get('[data-test="hidden-tests-saved"]').text()).toBe('Hidden tests saved.')
    expect(wrapper.get('[data-test="hidden-tests-count"]').attributes('data-count')).toBe('1')
  })

  it('reorders, edits and removes tests then saves the whole list in order', async () => {
    stored = view([ONE, TWO], 'fp-4')
    await open()
    expect(wrapper.get('[data-test="hidden-tests-fr-missing"]').text()).toBe('1 label without French')
    expect(wrapper.get('[data-test="hidden-test-1-label-fr-missing"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="hidden-test-0-up"]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-test="hidden-test-1-up"]').trigger('click')
    expect(wrapper.get('[data-test="hidden-test-0-name"]').element.value).toBe('upper')
    await wrapper.get('[data-test="hidden-test-0-label-fr"]').setValue('Borne haute')
    await wrapper.get('[data-test="hidden-tests-add"]').trigger('click')
    await wrapper.get('[data-test="hidden-test-2-remove"]').trigger('click')
    await wrapper.get('[data-test="hidden-test-1-remove"]').trigger('click')
    await wrapper.get('[data-test="hidden-tests-save"]').trigger('click')
    await flushPromises()
    expect(puts()).toEqual([{ fingerprint: 'fp-4', hiddenTests: [{ ...TWO, labelFr: 'Borne haute' }] }])
    expect(wrapper.findAll('[data-test^="hidden-test-"][data-test$="-name"]')).toHaveLength(1)
  })

  it('shows the coded field errors under the fields, in French too', async () => {
    stored = view([ONE], 'fp-1')
    await open()
    await wrapper.get('[data-test="hidden-tests-add"]').trigger('click')
    await wrapper.get('[data-test="hidden-test-1-name"]').setValue('negative')
    await wrapper.get('[data-test="hidden-tests-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="hidden-test-1-name-error"]').text()).toBe('Another hidden test already has this name.')
    expect(wrapper.get('[data-test="hidden-tests-error"]').text()).toBe('Invalid hidden tests.')
    await wrapper.get('[data-test="hidden-test-1-name"]').setValue('')
    setLocale('fr')
    await wrapper.get('[data-test="hidden-tests-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="hidden-test-1-name-error"]').text()).toBe('Saisissez le nom technique du test.')
    expect(wrapper.get('[data-test="hidden-tests-error"]').text()).toBe('Tests cachés invalides.')
    expect(wrapper.get('h3').text()).toBe('Tests cachés')
    // toute modification de la liste efface les erreurs de position
    await wrapper.get('[data-test="hidden-test-1-remove"]').trigger('click')
    expect(wrapper.find('[data-test="hidden-test-1-name-error"]').exists()).toBe(false)
  })

  it('reloads the list after a concurrent change (409)', async () => {
    await open()
    stored = view([ONE], 'fp-9')
    await wrapper.get('[data-test="hidden-tests-add"]').trigger('click')
    await wrapper.get('[data-test="hidden-tests-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="hidden-tests-error"]').text())
      .toBe('The hidden tests have changed since they were loaded, please reload them.')
    expect(wrapper.get('[data-test="hidden-test-0-name"]').element.value).toBe('negative')
  })

  it('says so when the course has no practical exercise', async () => {
    await open('python-numpy-pandas')
    expect(wrapper.get('[data-test="hidden-tests-none"]').text()).toBe('This course has no practical exercise.')
    expect(wrapper.find('[data-test="hidden-tests-error"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="hidden-tests-load"]').exists()).toBe(false)
  })
})
