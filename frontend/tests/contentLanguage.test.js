// Story #128 : contenu servi dans la langue de l'apprenant, ou en anglais avec une mention quand la variante manque.
import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import EnglishContentBadge from '../src/components/EnglishContentBadge.vue'
import MarkdownContent from '../src/components/MarkdownContent.vue'
import { contentLang, servedInEnglish } from '../src/contentLanguage'
import { setLocale } from '../src/i18n'

afterEach(() => setLocale('en'))

const partial = {
  language: 'fr',
  fallback: true,
  fallbackFields: ['course:c.section:1.markdown', 'course:other.title'],
  fields: 4,
}

describe('content language', () => {
  it('gives the real language of each served field', () => {
    expect(contentLang(null, 'course:c.title')).toBe('en')
    expect(contentLang(partial, 'course:c.title')).toBe('fr')
    expect(contentLang(partial, 'course:c.section:1.markdown')).toBe('en')
    expect(contentLang({ language: 'en', fallbackFields: [] }, 'course:c.title')).toBe('en')
  })

  it('tells whether a scope was served (partly) in English', () => {
    expect(servedInEnglish(null, ['course:c'])).toBe(true)
    expect(servedInEnglish(partial, ['course:c'])).toBe(true)
    expect(servedInEnglish(partial, ['course:x'])).toBe(false)
    expect(servedInEnglish({ language: 'fr', fallback: false, fallbackFields: [] }, ['question:'])).toBe(false)
  })

  it('shows the English content badge only when the French variant is missing', () => {
    setLocale('fr')
    const translated = { language: 'fr', fallback: false, fallbackFields: [] }
    expect(mount(EnglishContentBadge, { props: { localization: translated, scope: ['course:c'] } })
      .find('[data-test="english-content-badge"]').exists()).toBe(false)
    expect(mount(EnglishContentBadge, { props: { localization: partial, scope: ['course:c'] } })
      .find('[data-test="english-content-badge"]').exists()).toBe(true)
    expect(mount(EnglishContentBadge).find('[data-test="english-content-badge"]').exists()).toBe(true)
  })

  it('marks a French lesson with lang="fr"', () => {
    expect(mount(MarkdownContent, { props: { source: 'Du **texte**.', lang: 'fr' } })
      .get('[data-test="markdown"]').attributes('lang')).toBe('fr')
  })
})
