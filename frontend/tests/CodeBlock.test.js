// Composant unique de bloc de code (story #106) : rendu du bouton, copie exacte, plusieurs blocs, bloc vide,
// utilisation dans les leçons (MarkdownContent), les points clés (KeyTakeaways) et les corrections d'examen.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { readFileSync, readdirSync } from 'node:fs'
import { join } from 'node:path'
import CodeBlock from '../src/components/CodeBlock.vue'
import MarkdownContent from '../src/components/MarkdownContent.vue'
import KeyTakeaways from '../src/components/KeyTakeaways.vue'
import ExamCorrection from '../src/components/ExamCorrection.vue'
import InlineText from '../src/components/InlineText.vue'
import { codeBlockParts } from '../src/components/statuses'

const TRICKY = 'def f():\n\treturn "été 🚀 – λ"   \n  \n# fin\t \n'

let writeText
beforeEach(() => {
  writeText = vi.fn().mockResolvedValue(undefined)
  vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
})
afterEach(() => {
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
})

async function mountMarkdown(source) {
  const wrapper = mount(MarkdownContent, { props: { source }, attachTo: document.body })
  await vi.waitFor(async () => {
    await flushPromises()
    expect(wrapper.emitted('rendered')).toBeTruthy()
  })
  return wrapper
}

describe('CodeBlock', () => {
  it('renders the copy button next to the scrolling <pre>, never inside it', () => {
    const wrapper = mount(CodeBlock, { props: { code: 'x = 1\n', language: 'python' } })
    const block = wrapper.get('[data-test="code-block"]')
    const button = block.get('[data-test="code-copy"]')
    expect(button.element.parentElement).toBe(block.element)
    expect(block.get('pre').find('button').exists()).toBe(false)
    expect(button.text()).toBe('Copy')
    expect(button.attributes('type')).toBe('button')
    expect(button.attributes('aria-label')).toBe('Copy this code to the clipboard')
    expect(block.get('pre code.language-python').text()).toBe('x = 1')
  })

  it('copies the exact content: tabs, trailing spaces and Unicode', async () => {
    const wrapper = mount(CodeBlock, { props: { code: TRICKY } })
    expect(wrapper.get('pre code').element.textContent).toBe(TRICKY)
    await wrapper.get('[data-test="code-copy"]').trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith(TRICKY)
    expect(wrapper.get('[data-test="code-copy"]').text()).toBe('Copied!')
    expect(wrapper.emitted('copied')[0]).toEqual([TRICKY])
  })

  it('copies the raw text, not the highlighted markup', async () => {
    const wrapper = mount(CodeBlock, {
      props: { code: 'a < b\n', highlighted: '<span class="hljs-keyword">a</span> &lt; b\n', language: 'python' }
    })
    expect(wrapper.find('.hljs-keyword').exists()).toBe(true)
    await wrapper.get('[data-test="code-copy"]').trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith('a < b\n')
  })

  it('handles an empty block without error', async () => {
    const wrapper = mount(CodeBlock, { props: { code: '' } })
    await wrapper.get('[data-test="code-copy"]').trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith('')
    expect(wrapper.get('[data-test="code-copy"]').text()).toBe('Copied!')
  })
})

describe('code blocks in lessons (MarkdownContent)', () => {
  it('renders one CodeBlock, with its button, per code block', async () => {
    const wrapper = await mountMarkdown('A:\n\n```python\nprint(1)\n```\n\nB:\n\n```\nplain\n```\n\n- item\n\n  ```bash\n  ls\n  ```\n')
    const blocks = wrapper.findAll('[data-test="code-block"]')
    expect(blocks).toHaveLength(3)
    blocks.forEach((block) => expect(block.findAll('[data-test="code-copy"]')).toHaveLength(1))
    expect(wrapper.findAllComponents(CodeBlock)).toHaveLength(0) // montés à part (render) : on vérifie le DOM
    wrapper.unmount()
  })

  it('copies the exact content of a lesson block (tabs, trailing spaces, Unicode)', async () => {
    const wrapper = await mountMarkdown('```python\n' + TRICKY + '```\n')
    await wrapper.get('[data-test="code-copy"]').trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith(TRICKY)
    expect(wrapper.emitted('copied')[0]).toEqual([TRICKY])
    wrapper.unmount()
  })

  it('each block of a page copies its own content', async () => {
    const wrapper = await mountMarkdown('```\nfirst\n```\n\n```\nsecond\n```\n\n```\nthird\n```\n')
    const buttons = wrapper.findAll('[data-test="code-copy"]')
    for (const [i, expected] of ['first\n', 'second\n', 'third\n'].entries()) {
      await buttons[i].trigger('click')
      await flushPromises()
      expect(writeText).toHaveBeenLastCalledWith(expected)
    }
    expect(writeText).toHaveBeenCalledTimes(3)
    wrapper.unmount()
  })

  it('an empty block is rendered with its button and copies nothing harmful', async () => {
    const wrapper = await mountMarkdown('Empty:\n\n```\n```\n')
    const button = wrapper.get('[data-test="code-copy"]')
    await button.trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith('')
    wrapper.unmount()
  })

  it('remounts the blocks when the source changes', async () => {
    const wrapper = await mountMarkdown('```\nold\n```\n')
    await wrapper.setProps({ source: '```\nnew\n```\n\n```\nmore\n```\n' })
    await vi.waitFor(() => expect(wrapper.findAll('[data-test="code-copy"]')).toHaveLength(2))
    await wrapper.findAll('[data-test="code-copy"]')[1].trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith('more\n')
    wrapper.unmount()
  })

  it('inline code of a lesson has no button', async () => {
    const wrapper = await mountMarkdown('Use `print()` here.')
    expect(wrapper.find('code').text()).toBe('print()')
    expect(wrapper.find('[data-test="code-copy"]').exists()).toBe(false)
    wrapper.unmount()
  })
})

describe('code blocks in key takeaways and exam corrections', () => {
  it('a key takeaway with a code block uses the same component', async () => {
    const wrapper = mount(KeyTakeaways, { props: { points: ['Run `python3 app.py`:\n\n  ```bash\n  python3 app.py\n  ```'] }, attachTo: document.body })
    await vi.waitFor(async () => {
      await flushPromises()
      expect(wrapper.find('[data-test="code-copy"]').exists()).toBe(true)
    })
    expect(wrapper.findAll('[data-test="code-block"]')).toHaveLength(1)
    wrapper.unmount()
  })

  it('an exam correction shows its code block with the copy button', async () => {
    const question = { id: 'q1', type: 'CHOICE', prompt: 'Output?', options: [{ id: 'a', label: '`1`' }] }
    const correction = {
      questionId: 'q1', answer: 'a', correctOptionId: 'a', correct: true, section: null,
      explanation: 'The loop runs once:\n```python\nfor i in range(1):\n\tprint(i)  \n```\nso it prints `0`.'
    }
    const wrapper = mount(ExamCorrection, { props: { question, correction, courseId: 'c' }, global: { stubs: { RouterLink: RouterLinkStub } } })
    const explanation = wrapper.get('[data-test="explanation-q1"]')
    expect(explanation.findAll('[data-test="code-block"]')).toHaveLength(1)
    expect(explanation.text()).toContain('The loop runs once:')
    expect(explanation.text()).toContain('so it prints 0.')
    await explanation.get('[data-test="code-copy"]').trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith('for i in range(1):\n\tprint(i)  \n')
    // les réponses (code en ligne) n'ont pas de bouton
    expect(wrapper.get('[data-test="expected-q1"]').find('[data-test="code-copy"]').exists()).toBe(false)
  })

  it('InlineText never shows a copy button', () => {
    const wrapper = mount(InlineText, { props: { text: 'Call `f()` then ```g()```.' } })
    expect(wrapper.find('code').exists()).toBe(true)
    expect(wrapper.find('button').exists()).toBe(false)
    expect(wrapper.find('[data-test="code-block"]').exists()).toBe(false)
  })
})

describe('codeBlockParts', () => {
  it('splits prose and fenced blocks, keeping the exact code', () => {
    expect(codeBlockParts('Before\n```py\n\tx = 1  \n```\nafter')).toEqual([
      { block: false, text: 'Before' },
      { block: true, code: '\tx = 1  \n', language: 'py' },
      { block: false, text: 'after' }
    ])
    expect(codeBlockParts('```\n```')).toEqual([{ block: true, code: '', language: 'text' }])
  })

  it('leaves text without (or with unclosed) fences untouched', () => {
    expect(codeBlockParts('Plain `code` text.')).toEqual([{ block: false, text: 'Plain `code` text.' }])
    expect(codeBlockParts('```\nnot closed')).toEqual([{ block: false, text: '```\nnot closed' }])
    expect(codeBlockParts('')).toEqual([])
  })
})

describe('single source of the code block styles', () => {
  it('no stylesheet or component other than CodeBlock.vue styles the copy button or the block', () => {
    const files = []
    const walk = (dir) => readdirSync(dir, { withFileTypes: true }).forEach((e) => {
      const path = join(dir, e.name)
      if (e.isDirectory()) walk(path)
      else if (/\.(css|vue)$/.test(e.name)) files.push(path)
    })
    walk(join(__dirname, '..', 'src'))
    const styling = files.filter((f) => {
      const css = f.endsWith('.vue') ? (readFileSync(f, 'utf8').match(/<style[\s\S]*?<\/style>/g) || []).join('\n') : readFileSync(f, 'utf8')
      return /\.code-(copy|block)\b|pre\.hljs/.test(css)
    })
    expect(styling.map((f) => f.replace(/.*src[\\/]/, ''))).toEqual([join('components', 'CodeBlock.vue')])
  })
})
