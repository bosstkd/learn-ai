import { describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import {
  canonicalLanguage, isReady, languagesOf, loadedFeatures, needsMath, prepareMarkdown, renderMarkdown,
  resolveAssetUrl, SUPPORTED_LANGUAGES
} from '../src/markdown'
import MarkdownContent from '../src/components/MarkdownContent.vue'
import { readdirSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'

async function render(source) {
  const div = document.createElement('div')
  div.innerHTML = await prepareMarkdown(source)
  return div
}

// Attend la fin des imports dynamiques (morceaux KaTeX / langages).
async function settle(check) {
  await vi.waitFor(async () => {
    await flushPromises()
    expect(check()).toBe(true)
  })
}

describe('lazy loading of KaTeX and highlighting languages', () => {
  it('loads nothing for plain prose, then only what a section uses', async () => {
    vi.resetModules()
    const fresh = await import('../src/markdown')
    expect(fresh.loadedFeatures()).toEqual({ math: false, languages: [] })

    const html = await fresh.prepareMarkdown('Plain text with `$HOME` in code.\n\n```bash\necho $PATH\n```')
    expect(html).not.toContain('katex')
    expect(fresh.loadedFeatures()).toEqual({ math: false, languages: ['bash'] })

    await fresh.prepareMarkdown('Formula $x^2$')
    expect(fresh.loadedFeatures().math).toBe(true)
    expect(fresh.isReady('Formula $y$')).toBe(true)
  })

  it('detects formulas outside code only', () => {
    expect(needsMath('Cost is $J(w)$')).toBe(true)
    expect(needsMath('$$\nx\n$$')).toBe(true)
    expect(needsMath('Use `$PATH`')).toBe(false)
    expect(needsMath('```bash\necho $HOME\n```\nDone.')).toBe(false)
    expect(needsMath('No formula')).toBe(false)
  })

  it('lists the supported languages of the fenced blocks, aliases included', () => {
    expect(languagesOf('```py\nx\n```\n~~~sql\nSELECT 1\n~~~\n```cobol\nX\n```\n```ts\nlet a\n```'))
      .toEqual(['python', 'sql', 'typescript'])
    expect(canonicalLanguage('YML')).toBe('yaml')
    expect(canonicalLanguage('cobol')).toBeNull()
    expect(SUPPORTED_LANGUAGES.length).toBeGreaterThanOrEqual(30)
  })
})

describe('renderMarkdown', () => {
  it('renders headings, emphasis, lists, tables and quotes', async () => {
    const html = await render('### Key takeaways\n\n1. **Bold** and *italic*\n2. `code`\n\n| A | B |\n| --- | --- |\n| 1 | 2 |\n\n> Remember')
    expect(html.querySelector('h3').textContent).toBe('Key takeaways')
    expect(html.querySelectorAll('ol li')).toHaveLength(2)
    expect(html.querySelector('strong').textContent).toBe('Bold')
    expect(html.querySelector('em').textContent).toBe('italic')
    expect(html.querySelector('li code').textContent).toBe('code')
    expect(html.querySelectorAll('table td')).toHaveLength(2)
    expect(html.querySelector('blockquote').textContent.trim()).toBe('Remember')
  })

  it('highlights fenced code blocks by language', async () => {
    const html = await render('```python\ndef f(x):\n    return 42\n```')
    const code = html.querySelector('pre.hljs code.language-python')
    expect(code).not.toBeNull()
    expect(code.querySelector('.hljs-keyword').textContent).toBe('def')
    expect(code.querySelector('.hljs-number').textContent).toBe('42')
    expect(code.textContent).toBe('def f(x):\n    return 42\n')
  })

  it.each([
    ['sql', 'SELECT name FROM users', '.hljs-keyword', 'SELECT'],
    ['java', 'public class A {}', '.hljs-keyword', 'public'],
    ['typescript', 'const n: number = 1', '.hljs-keyword', 'const'],
    ['dockerfile', 'FROM python:3.12', '.hljs-keyword', 'FROM'],
    ['go', 'func main() {}', '.hljs-keyword', 'func'],
    ['rust', 'fn main() {}', '.hljs-keyword', 'fn'],
    ['toml', '[tool]\nname = "x"', '.hljs-section', '[tool]']
  ])('highlights %s code blocks (loaded on demand)', async (lang, code, selector, text) => {
    const html = await render(`\`\`\`${lang}\n${code}\n\`\`\``)
    expect(html.querySelector(`pre.hljs code.language-${lang} ${selector}`).textContent).toBe(text)
  })

  it('escapes code of unknown languages without highlighting it', async () => {
    const html = await render('```cobol\n<b>MOVE</b>\n```')
    const code = html.querySelector('pre code')
    expect(code.querySelector('b')).toBeNull()
    expect(code.textContent).toBe('<b>MOVE</b>\n')
  })

  it('renders inline and block math with KaTeX', async () => {
    const html = await render('Inline $a^2 + b^2$ here.\n\n$$\n\\sum_{i=1}^{n} x_i\n$$')
    expect(html.querySelector('p .katex')).not.toBeNull()
    expect(html.querySelector('.katex-display')).not.toBeNull()
    expect(html.querySelector('annotation').textContent).toBe('a^2 + b^2')
  })

  it('does not throw on invalid formulas', async () => {
    await expect(prepareMarkdown('$\\frac{1$')).resolves.toContain('katex')
    expect(() => renderMarkdown('$\\frac{1$')).not.toThrow()
  })

  it('resolves relative images against the course assets of the API', async () => {
    const img = (await render('![Vector addition](assets/vector-addition.svg)')).querySelector('img')
    expect(img.getAttribute('src')).toBe('/api/courses/assets/vector-addition.svg')
    expect(img.getAttribute('alt')).toBe('Vector addition')
    expect(resolveAssetUrl('https://example.com/a.png')).toBe('https://example.com/a.png')
    expect(resolveAssetUrl('/static/a.png')).toBe('/static/a.png')
  })

  it('escapes raw HTML and opens external links safely', async () => {
    const html = await render('<script>alert(1)</script> <img src=x onerror=alert(1)> [docs](https://docs.python.org)')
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
    await settle(() => wrapper.find('.hljs-number').exists())
    expect(wrapper.get('h1').text()).toBe('Title')

    await wrapper.setProps({ source: 'Formula $x$' })
    await settle(() => wrapper.find('.katex').exists())
    expect(wrapper.find('h1').exists()).toBe(false)
    expect(wrapper.find('[aria-busy]').exists()).toBe(false)
  })

  it('renders immediately when everything needed is already loaded', async () => {
    await prepareMarkdown('```python\nx = 1\n```')
    expect(isReady('```py\ny = 2\n```')).toBe(true)
    const wrapper = mount(MarkdownContent, { props: { source: '```py\ny = 2\n```' } })
    expect(wrapper.find('.hljs-number').exists()).toBe(true)
    expect(loadedFeatures().languages).toContain('python')
  })
})

// Cours réels (backend) : tout langage de bloc de code utilisé doit être coloré (ex. dockerfile de mlops-model-serving).
const COURSES_DIR = resolve(process.cwd(), '../backend/src/main/resources/courses') + '/'
const courseFiles = readdirSync(COURSES_DIR).filter((f) => f.endsWith('.md'))
const FENCE_LANGUAGE = /^ {0,3}(?:`{3,}|~{3,})[ \t]*([^\s`{]+)/gm

describe('highlighting of the real courses', () => {
  it('finds the course files', () => {
    expect(courseFiles.length).toBeGreaterThanOrEqual(25)
  })

  it('supports every language used by a fenced code block of a course', () => {
    const unsupported = []
    for (const file of courseFiles) {
      const source = readFileSync(COURSES_DIR + file, 'utf8')
      for (const [, lang] of source.matchAll(FENCE_LANGUAGE)) {
        if (!canonicalLanguage(lang)) unsupported.push(`${file}: ${lang}`)
      }
    }
    expect(unsupported).toEqual([])
  })

  it('highlights the Dockerfile of the model serving course', async () => {
    const source = readFileSync(COURSES_DIR + 'mlops-model-serving.md', 'utf8')
    expect(languagesOf(source)).toContain('dockerfile')
    const html = await render(source)
    const code = html.querySelector('pre.hljs code.language-dockerfile')
    expect(code).not.toBeNull()
    const keywords = [...code.querySelectorAll('.hljs-keyword')].map((k) => k.textContent)
    expect(keywords).toEqual(expect.arrayContaining(['FROM', 'WORKDIR', 'RUN', 'CMD']))
  })
})
