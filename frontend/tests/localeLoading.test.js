// Story #122 : catalogue de la langue INACTIVE chargé à la demande, et plus de compilateur de messages expérimental.
// Chaque test part d'un module src/i18n.js NEUF (vi.resetModules) : sans le préchargement du français fait par
// tests/setup.js pour les autres tests.
import { afterEach, describe, expect, it, vi } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import examEn from '../src/locales/exam/en.json'
import examFr from '../src/locales/exam/fr.json'
import entryEn from '../src/locales/en.json'

async function freshI18n() {
  vi.resetModules()
  return import('../src/i18n')
}

afterEach(() => {
  vi.restoreAllMocks()
  document.documentElement.lang = 'en'
})

describe('lazy catalogs of the inactive language (story #122)', () => {
  it('only English is loaded at first; French arrives with loadLocale/changeLocale', async () => {
    const i18n = await freshI18n()
    expect(i18n.currentLocale()).toBe('en')
    expect(i18n.isLocaleLoaded('fr')).toBe(false)
    expect(Object.keys(i18n.catalog('fr'))).toEqual([])

    expect(await i18n.changeLocale('fr')).toBe('fr')
    expect(i18n.isLocaleLoaded('fr')).toBe(true)
    expect(Object.keys(i18n.catalog('fr')).sort()).toEqual(Object.keys(entryEn).sort())
    expect(i18n.t('validation.passwordTooLong', { max: 72 })).toBe('Le mot de passe ne doit pas dépasser 72 caractères.')
    expect(document.documentElement.lang).toBe('fr')
    i18n.setLocale('en')
  })

  it('a lazy screen catalog registered while French is active loads its French texts; messagesReady waits for them', async () => {
    const i18n = await freshI18n()
    await i18n.changeLocale('fr')
    let release
    const gate = new Promise((resolve) => { release = resolve })
    i18n.registerMessages('exam', examEn, { fr: () => gate.then(() => ({ default: examFr })) })
    expect(i18n.isLocaleLoaded('fr')).toBe(false)
    const ready = i18n.messagesReady()
    release()
    await ready
    expect(i18n.isLocaleLoaded('fr')).toBe(true)
    expect(i18n.t('exam.answerRequired')).toBe(examFr['exam.answerRequired'])
    i18n.setLocale('en')
  })

  it('a screen registered in English is loaded in French only when French is chosen', async () => {
    const i18n = await freshI18n()
    const loader = vi.fn(async () => ({ default: examFr }))
    i18n.registerMessages('exam', examEn, { fr: loader })
    expect(loader).not.toHaveBeenCalled()
    expect(i18n.t('exam.answerRequired')).toBe(examEn['exam.answerRequired'])
    await i18n.changeLocale('fr')
    expect(loader).toHaveBeenCalledTimes(1)
    expect(i18n.t('exam.answerRequired')).toBe(examFr['exam.answerRequired'])
    await i18n.loadLocale('fr') // déjà chargé : aucun nouvel appel
    expect(loader).toHaveBeenCalledTimes(1)
    i18n.setLocale('en')
  })

  it('a catalog that cannot be loaded is retried by the next loadLocale', async () => {
    const i18n = await freshI18n()
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    const loader = vi.fn()
      .mockRejectedValueOnce(new Error('network down'))
      .mockResolvedValueOnce({ default: examFr })
    i18n.registerMessages('exam', examEn, { fr: loader })
    await i18n.loadLocale('fr')
    expect(warn).toHaveBeenCalledWith(expect.stringContaining('fr:exam'), expect.any(Error))
    expect(i18n.isLocaleLoaded('fr')).toBe(false)
    await i18n.loadLocale('fr')
    expect(i18n.isLocaleLoaded('fr')).toBe(true)
  })
})

describe('messages are message functions, no experimental custom compiler (story #122)', () => {
  it('messageFunction fills {name}, keeps unknown parameters and treats @ and | as text', async () => {
    const { messageFunction } = await freshI18n()
    const ctx = (values) => ({ named: (k) => values[k] })
    expect(messageFunction('Hello {name}!')(ctx({ name: 'Ada' }))).toBe('Hello Ada!')
    expect(messageFunction('{count} of {total}')(ctx({ count: 2 }))).toBe('2 of {total}')
    expect(messageFunction('a@b.c | x')(ctx({}))).toBe('a@b.c | x')
  })

  it('translating never logs the vue-i18n "experimental" warning', async () => {
    const warn = vi.spyOn(console, 'warn')
    const i18n = await freshI18n()
    i18n.t('nav.logout')
    await i18n.changeLocale('fr')
    i18n.t('nav.logout')
    i18n.setLocale('en')
    expect(warn.mock.calls.flat().join(' ')).not.toMatch(/experimental|Custom Message Compiler/i)
  })

  it('vue-i18n is a maintained major version (>= 11), without the messageCompiler option', () => {
    const pkg = JSON.parse(readFileSync(join(__dirname, '../node_modules/vue-i18n/package.json'), 'utf8'))
    expect(Number(pkg.version.split('.')[0])).toBeGreaterThanOrEqual(11)
    const source = readFileSync(join(__dirname, '../src/i18n.js'), 'utf8')
    expect(source).not.toMatch(/messageCompiler\s*:/)
    expect(source).not.toMatch(/import\s+\w+\s+from\s+'\.\/locales\/fr\.json'/)
  })
})
