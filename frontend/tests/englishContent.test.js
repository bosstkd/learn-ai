// Story #118 : le contenu pédagogique reste en anglais et le dit : conteneurs marqués lang="en", badge
// « Contenu en anglais » près du titre du cours dans une interface non anglaise.
import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import EnglishContentBadge from '../src/components/EnglishContentBadge.vue'
import InlineText from '../src/components/InlineText.vue'
import MarkdownContent from '../src/components/MarkdownContent.vue'
import { setLocale } from '../src/i18n'

afterEach(() => setLocale('en'))

describe('English content in a French interface', () => {
  it('shows the "Contenu en anglais" badge in French only, and follows a change of language', async () => {
    const badge = mount(EnglishContentBadge)
    expect(badge.find('[data-test="english-content-badge"]').exists()).toBe(false)
    setLocale('fr')
    await nextTick()
    expect(badge.get('[data-test="english-content-badge"]').text()).toBe('Contenu en anglais')
    expect(badge.get('[data-test="english-content-badge"]').attributes('title')).toMatch(/en anglais/)
    setLocale('en')
    await nextTick()
    expect(badge.find('[data-test="english-content-badge"]').exists()).toBe(false)
  })

  it('marks lessons and short exam texts as English in both languages', () => {
    setLocale('fr')
    expect(mount(MarkdownContent, { props: { source: 'Some **text**.' } }).get('[data-test="markdown"]').attributes('lang')).toBe('en')
    expect(mount(InlineText, { props: { text: 'What does `len()` return?' } }).attributes('lang')).toBe('en')
  })
})
