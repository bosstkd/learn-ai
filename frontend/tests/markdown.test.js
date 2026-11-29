import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { renderMarkdown, resolveAssetUrl } from '../src/markdown'
import MarkdownContent from '../src/components/MarkdownContent.vue'

function render(source) {
  const div = document.createElement('div')
  div.innerHTML = renderMarkdown(source)
  return div
}

describe('renderMarkdown', () => {
  it('renders headings, emphasis, lists, tables and quotes', () => {
    const html = render('### Key takeaways\n\n1. **Bold** and *italic*\n2. `code`\n\n| A | B |\n| --- | --- |\n| 1 | 2 |\n\n> Remember')
    expect(html.querySelector('h3').textContent).toBe('Key takeaways')
    expect(html.querySelectorAll('ol li')).toHaveLength(2)
    expect(html.querySelector('strong').textContent).toBe('Bold')
    expect(html.querySelector('em').textContent).toBe('italic')
    expect(html.querySelector('li code').textContent).toBe('code')
    expect(html.querySelectorAll('table td')).toHaveLength(2)
    expect(html.querySelector('blockquote').textContent.trim()).toBe('Remember')
  })

  it('highlights fenced code blocks by language', () => {
    const html = render('```python\ndef f(x):\n    return 42\n```')
    const code = html.querySelector('pre.hljs code.language-python')
    expect(code).not.toBeNull()
    expect(code.querySelector('.hljs-keyword').textContent).toBe('def')
    expect(code.querySelector('.hljs-number').textContent).toBe('42')
    expect(code.textContent).toBe('def f(x):\n    return 42\n')
  })

  it('escapes code of unknown languages without highlighting it', () => {
    const html = render('```cobol\n<b>MOVE</b>\n```')
    const code = html.querySelector('pre code')
    expect(code.querySelector('b')).toBeNull()
    expect(code.textContent).toBe('<b>MOVE</b>\n')
  })

  it('renders inline and block math with KaTeX', () => {
    const html = render('Inline $a^2 + b^2$ here.\n\n$$\n\\sum_{i=1}^{n} x_i\n$$')
    expect(html.querySelector('p .katex')).not.toBeNull()
    expect(html.querySelector('.katex-display')).not.toBeNull()
    expect(html.querySelector('annotation').textContent).toBe('a^2 + b^2')
  })

  it('does not throw on invalid formulas', () => {
    expect(() => renderMarkdown('$\\frac{1$')).not.toThrow()
  })

  it('resolves relative images against the course assets of the API', () => {
    const img = render('![Vector addition](assets/vector-addition.svg)').querySelector('img')
    expect(img.getAttribute('src')).toBe('/api/courses/assets/vector-addition.svg')
    expect(img.getAttribute('alt')).toBe('Vector addition')
    expect(resolveAssetUrl('https://example.com/a.png')).toBe('https://example.com/a.png')
    expect(resolveAssetUrl('/static/a.png')).toBe('/static/a.png')
  })

  it('escapes raw HTML and opens external links safely', () => {
    const html = render('<script>alert(1)</script> <img src=x onerror=alert(1)> [docs](https://docs.python.org)')
    expect(html.querySelector('script')).toBeNull()
    expect(html.querySelector('img')).toBeNull()
    const link = html.querySelector('a')
    expect(link.getAttribute('target')).toBe('_blank')
    expect(link.getAttribute('rel')).toBe('noopener noreferrer')
  })
})

describe('MarkdownContent', () => {
  it('renders its Markdown source and updates when it changes', async () => {
    const wrapper = mount(MarkdownContent, { props: { source: '# Title\n\n```python\nx = 1\n```' } })
    expect(wrapper.get('h1').text()).toBe('Title')
    expect(wrapper.find('.hljs-number').exists()).toBe(true)

    await wrapper.setProps({ source: 'Formula $x$' })
    expect(wrapper.find('h1').exists()).toBe(false)
    expect(wrapper.find('.katex').exists()).toBe(true)
  })
})
