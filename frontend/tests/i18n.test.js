import { readFileSync, readdirSync } from 'node:fs'
import { join } from 'node:path'
import { afterEach, describe, expect, it } from 'vitest'
import { DEFAULT_LOCALE, messages, setLocale, t } from '../src/i18n'

// Lettres accentuées ou ligaturées : absentes d'une interface en anglais.
const NON_ENGLISH = /[À-ÖØ-öø-ÿŒœ]/

function vueFiles(dir) {
  return readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    const path = join(dir, e.name)
    return e.isDirectory() ? vueFiles(path) : e.name.endsWith('.vue') ? [path] : []
  })
}

describe('i18n', () => {
  afterEach(() => setLocale(DEFAULT_LOCALE))

  it('translates a key and fills its parameters', () => {
    expect(t('validation.passwordTooLong', { max: 72 })).toBe('Password must not exceed 72 characters.')
    expect(t('register.emailTaken')).toBe('This email is already associated with an account.')
  })

  it('fails loudly on a missing key and ignores an unknown locale', () => {
    expect(() => t('nope')).toThrow('Missing translation: nope')
    expect(setLocale('xx')).toBe('en')
  })

  it('every catalog has the same keys as the English one', () => {
    const reference = Object.keys(messages[DEFAULT_LOCALE]).sort()
    for (const [locale, catalog] of Object.entries(messages)) {
      expect(Object.keys(catalog).sort(), locale).toEqual(reference)
    }
  })

  it('the English catalog is written in English only', () => {
    for (const [key, text] of Object.entries(messages.en)) {
      expect(NON_ENGLISH.test(text), key).toBe(false)
    }
  })

  it('no template of the interface mixes in another language', () => {
    const files = vueFiles(join(__dirname, '../src'))
    expect(files.length).toBeGreaterThan(5)
    for (const file of files) {
      const template = readFileSync(file, 'utf8').match(/<template>([\s\S]*)<\/template>/)?.[1] ?? ''
      const text = template.replace(/<!--[\s\S]*?-->/g, '')
      expect(NON_ENGLISH.test(text), file).toBe(false)
    }
  })
})
