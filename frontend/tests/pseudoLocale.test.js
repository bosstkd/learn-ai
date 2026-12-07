// Story #119 : pseudo-langue allongée (src/pseudoLocale.js), activable en test par la page /styleguide.
import { afterEach, describe, expect, it } from 'vitest'
import { catalog, currentLocale, setLocale, t } from '../src/i18n'
import { PSEUDO_EXPANSION, PSEUDO_LOCALE, disablePseudoLocale, enablePseudoLocale, isPseudoLocale, pseudoCatalog, pseudoText } from '../src/pseudoLocale'

describe('pseudo-language', () => {
  afterEach(() => setLocale('en'))

  it('lengthens every text by at least 40%, accented and framed', () => {
    for (const text of ['Go', 'Log out', 'Start the course', 'Remove the Python filter from the list of courses']) {
      const pseudo = pseudoText(text)
      expect(pseudo.length, text).toBeGreaterThanOrEqual(Math.ceil(text.length * (1 + PSEUDO_EXPANSION)))
      expect(pseudo.startsWith('⟦') && pseudo.endsWith('⟧')).toBe(true)
    }
    expect(pseudoText('Log out')).toMatch(/^⟦Ļôĝ ôûţ ẋ+⟧$/)
  })

  it('keeps the {name} parameters and the texts without letters', () => {
    expect(pseudoText('Hello {name}, {count} cards')).toContain('{name}')
    expect(pseudoText('Hello {name}, {count} cards')).toContain('{count}')
    expect(pseudoText('{n}')).toBe('{n}')
    expect(pseudoText('  ')).toBe('  ')
    expect(pseudoCatalog({ a: 'Yes', b: '{x}' })).toEqual({ a: pseudoText('Yes'), b: '{x}' })
  })

  it('padding words wrap: the filler is made of short words separated by spaces', () => {
    const long = pseudoText('x'.repeat(100))
    expect(Math.max(...long.split(' ').slice(1).map((w) => w.length))).toBeLessThanOrEqual(6)
  })

  it('is enabled for the loaded English texts, then left for a real language', () => {
    enablePseudoLocale()
    expect(isPseudoLocale()).toBe(true)
    expect(currentLocale()).toBe(PSEUDO_LOCALE)
    expect(document.documentElement.lang).toBe(PSEUDO_LOCALE)
    expect(t('nav.logout')).toBe(pseudoText(catalog('en')['nav.logout']))
    expect(disablePseudoLocale('fr')).toBe('fr')
    expect(isPseudoLocale()).toBe(false)
    expect(t('nav.logout')).toBe(catalog('fr')['nav.logout'])
  })
})
