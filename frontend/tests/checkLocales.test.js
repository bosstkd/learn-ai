// Story #116 : non-régression du script CI scripts/check-locales.mjs (clé retirée volontairement, valeur vide…).
import { cpSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { spawnSync } from 'node:child_process'
import { describe, expect, it } from 'vitest'
import { checkLocales } from '../scripts/check-locales.mjs'

const LOCALES_DIR = join(__dirname, '../src/locales')
const SCRIPT = join(__dirname, '../scripts/check-locales.mjs')

/** Copie des vrais catalogues, modifiable. */
function copy() {
  const dir = mkdtempSync(join(tmpdir(), 'locales-'))
  cpSync(LOCALES_DIR, dir, { recursive: true })
  return dir
}

function edit(file, change) {
  const data = JSON.parse(readFileSync(file, 'utf8'))
  change(data)
  writeFileSync(file, JSON.stringify(data, null, 2))
}

const run = (dir) => spawnSync(process.execPath, [SCRIPT, dir], { encoding: 'utf8' })

describe('check-locales (CI)', () => {
  it('accepts the shipped catalogs', () => {
    expect(checkLocales(LOCALES_DIR)).toEqual([])
    const result = run(LOCALES_DIR)
    expect(result.status).toBe(0)
    expect(result.stdout).toMatch(/6 catalog pair\(s\)/)
  })

  it('fails when a key is deliberately removed from fr.json', () => {
    const dir = copy()
    edit(join(dir, 'fr.json'), (data) => delete data['login.title'])
    expect(checkLocales(dir)).toEqual(['.: "login.title" is in en.json but not in fr.json'])
    const result = run(dir)
    expect(result.status).toBe(1)
    expect(result.stderr).toContain('"login.title" is in en.json but not in fr.json')
  })

  it('fails when a key exists only in en.json of a lazy screen, or only in fr.json', () => {
    const dir = copy()
    edit(join(dir, 'exam', 'en.json'), (data) => { data['exam.extra'] = 'Extra' })
    edit(join(dir, 'admin', 'fr.json'), (data) => { data['admin.extra'] = 'En trop' })
    expect(checkLocales(dir)).toEqual([
      'admin: "admin.extra" is in fr.json but not in en.json',
      'exam: "exam.extra" is in en.json but not in fr.json'
    ])
    expect(run(dir).status).toBe(1)
  })

  it('fails on an empty value, a non-text value or a missing catalog', () => {
    const dir = copy()
    edit(join(dir, 'en.json'), (data) => { data['login.title'] = '  ' })
    edit(join(dir, 'fr.json'), (data) => { data['login.intro'] = 3 })
    writeFileSync(join(dir, 'learning', 'fr.json'), 'not json')
    const errors = checkLocales(dir)
    expect(errors).toContain('./en.json: "login.title" is empty')
    expect(errors).toContain('./fr.json: "login.intro" is not a text')
    expect(errors.some((e) => e.includes('learning') && e.includes('invalid JSON'))).toBe(true)
    expect(run(dir).status).toBe(1)
  })

  // Story #117 : codes déclarés par le backend (export error-codes.json).
  it('fails when a code declared by the backend has no French or English translation', () => {
    const dir = copy()
    edit(join(dir, 'fr.json'), (data) => delete data['errors.EXAM_NOT_FOUND'])
    edit(join(dir, 'en.json'), (data) => delete data['errors.EXAM_NOT_FOUND'])
    const errors = checkLocales(dir)
    expect(errors).toContain('fr.json: no translation for the backend code errors.EXAM_NOT_FOUND')
    expect(errors).toContain('en.json: no translation for the backend code errors.EXAM_NOT_FOUND')
    expect(run(dir).status).toBe(1)
  })

  it('fails when the backend declares a new code that nobody translated', () => {
    const dir = copy()
    edit(join(dir, 'error-codes.json'), (data) => {
      data.errors.push({ code: 'EXAM_SOMETHING_NEW', message: 'New.', params: [] })
      data.successes.push({ code: 'AUTH_DONE', message: 'Done.', params: [] })
    })
    expect(checkLocales(dir)).toEqual([
      'fr.json: no translation for the backend code errors.EXAM_SOMETHING_NEW',
      'fr.json: no translation for the backend code success.AUTH_DONE',
      'en.json: no translation for the backend code errors.EXAM_SOMETHING_NEW',
      'en.json: no translation for the backend code success.AUTH_DONE'
    ])
  })

  it('fails on a translation of an undeclared code or with an unknown parameter', () => {
    const dir = copy()
    edit(join(dir, 'en.json'), (data) => { data['errors.NOT_A_CODE'] = 'x'; data['errors.EXAM_NOT_FOUND'] = 'No {exam}' })
    edit(join(dir, 'fr.json'), (data) => { data['errors.NOT_A_CODE'] = 'x' })
    expect(checkLocales(dir)).toEqual([
      'fr.json: "errors.NOT_A_CODE" translates a code the backend does not declare',
      'en.json: "errors.EXAM_NOT_FOUND" uses unknown parameter(s) exam',
      'en.json: "errors.NOT_A_CODE" translates a code the backend does not declare'
    ])
  })

  it('the admin codes may live in the admin catalog only', () => {
    const shipped = JSON.parse(readFileSync(join(LOCALES_DIR, 'admin', 'fr.json'), 'utf8'))
    expect(shipped['errors.CONTENT_NO_EXAM']).toBeTruthy()
    const entry = JSON.parse(readFileSync(join(LOCALES_DIR, 'fr.json'), 'utf8'))
    expect(entry['errors.CONTENT_NO_EXAM']).toBeUndefined()
    expect(entry['errors.generic']).toBe('Une erreur est survenue. Réessayez.')
  })
})
