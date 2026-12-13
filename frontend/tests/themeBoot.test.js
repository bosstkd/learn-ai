// Story #149 : AUCUN FLASH DE THÈME : le script EN LIGNE d'index.html pose data-theme avant le premier rendu, avant
// toute feuille de style et tout module, avec la même règle que src/theme.js (préférence locale, sinon système).
import { afterEach, describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { THEME_STORAGE_KEY, resolveTheme } from '../src/theme'
import { themeBootProblems } from '../scripts/bundleBudget.mjs'

const html = readFileSync(join(import.meta.dirname, '..', 'index.html'), 'utf8')
const script = /<script data-theme-boot>([\s\S]*?)<\/script>/.exec(html)[1]

function runBoot({ stored, prefersDark, storageThrows = false, noMatchMedia = false }) {
  document.documentElement.removeAttribute('data-theme')
  const storage = storageThrows
    ? { getItem() { throw new Error('denied') } }
    : { getItem: (key) => (key === THEME_STORAGE_KEY ? stored ?? null : null) }
  const matchMedia = noMatchMedia ? undefined : (query) => ({ matches: query === '(prefers-color-scheme: dark)' && prefersDark })
  const fakeWindow = { localStorage: storage, matchMedia }
  // eslint-disable-next-line no-new-func
  new Function('window', 'document', script)(fakeWindow, document)
  return document.documentElement.getAttribute('data-theme')
}

afterEach(() => document.documentElement.removeAttribute('data-theme'))

describe('script anti-flash (story #149)', () => {
  it('is inline in <head>, before any stylesheet and before the application module', () => {
    expect(themeBootProblems(html)).toEqual([])
    expect(html.indexOf('data-theme-boot')).toBeLessThan(html.indexOf('src="/src/main.js"'))
    expect(script).not.toMatch(/import|fetch|XMLHttpRequest/)
  })

  it.each([
    [undefined, false, 'light'], [undefined, true, 'dark'],
    ['light', true, 'light'], ['dark', false, 'dark'],
    ['bogus', true, 'dark'], ['system', false, 'light']
  ])('stored %s + system dark %s => %s, exactly like resolveTheme', (stored, prefersDark, expected) => {
    expect(runBoot({ stored, prefersDark })).toBe(expected)
    const preference = stored === 'light' || stored === 'dark' ? stored : 'system'
    expect(resolveTheme(preference, prefersDark)).toBe(expected)
  })

  it('still follows the system when the storage is denied, and falls back to light without matchMedia', () => {
    expect(runBoot({ storageThrows: true, prefersDark: true })).toBe('dark')
    expect(runBoot({ stored: undefined, noMatchMedia: true })).toBe('light')
  })

  it('detects a misplaced or missing script', () => {
    expect(themeBootProblems('<html><head><title>x</title></head></html>')).toEqual(['inline theme script (data-theme-boot) missing from index.html'])
    const late = '<html><head><link rel="stylesheet" href="a.css"><script data-theme-boot>root.setAttribute(\'data-theme\', t)</script></head></html>'
    expect(themeBootProblems(late)).toEqual(['a stylesheet is loaded before the theme script'])
  })
})
