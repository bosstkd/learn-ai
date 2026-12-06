import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import MarkdownContent from '../src/components/MarkdownContent.vue'
import { copyText } from '../src/clipboard'

const SOURCE = 'Intro.\n\n```python difficulty=hard\nimport numpy as np\nx = np.ones(3)  # <b>\n```\n\n```\nplain\n```\n\n    indented'

async function mountRendered(source = SOURCE) {
  const wrapper = mount(MarkdownContent, { props: { source }, attachTo: document.body })
  await vi.waitFor(async () => {
    await flushPromises()
    expect(wrapper.emitted('rendered')).toBeTruthy()
  })
  return wrapper
}

afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
})

describe('code blocks of a lesson', () => {
  it('wraps every code block (fenced or indented), highlighted, with a copy button', async () => {
    // Blocs montés par MarkdownContent (composant CodeBlock) dans le HTML rendu.
    const wrapper = await mountRendered()
    const div = wrapper.element
    const blocks = div.querySelectorAll('[data-test="code-block"]')
    expect(blocks).toHaveLength(3)
    const [python, plain, indented] = blocks
    expect(python.querySelector('pre.hljs code.language-python .hljs-keyword').textContent).toBe('import')
    const button = python.querySelector('button[data-test="code-copy"]')
    expect(button.getAttribute('type')).toBe('button')
    expect(button.textContent).toBe('Copy')
    expect(button.getAttribute('aria-label')).toBe('Copy code')
    expect(plain.querySelector('pre code').textContent).toBe('plain\n')
    // un bloc indenté de 4 espaces a lui aussi son bouton (texte échappé, sans coloration)
    expect(indented.querySelector('button[data-test="code-copy"]')).not.toBeNull()
    expect(indented.querySelector('pre.hljs code.language-text').textContent).toBe('indented\n')
    expect(div.querySelectorAll('pre')).toHaveLength(3)
    expect(div.querySelectorAll('[data-test="code-copy"]')).toHaveLength(3)
  })

  it('copies the raw code of the block in one click, then restores the label', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const writeText = vi.fn().mockResolvedValue(undefined)
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    const wrapper = await mountRendered()

    const button = wrapper.findAll('[data-test="code-copy"]')[0]
    await button.trigger('click')
    await flushPromises()

    expect(writeText).toHaveBeenCalledWith('import numpy as np\nx = np.ones(3)  # <b>\n')
    const status = wrapper.findAll('[data-test="code-copy-status"]')[0]
    expect(status.text()).toBe('Copied!')
    expect(status.attributes('data-state')).toBe('copied')
    expect(button.text()).toBe('Copy')
    expect(wrapper.emitted('copied')[0]).toEqual(['import numpy as np\nx = np.ones(3)  # <b>\n'])

    vi.advanceTimersByTime(2000)
    await flushPromises()
    expect(status.text()).toBe('')
    expect(status.attributes('data-state')).toBeUndefined()
    wrapper.unmount()
  })

  it('copies the raw text of an indented block (escaped HTML restored)', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    const wrapper = await mountRendered('Example:\n\n    if a < b:\n        print("<b>")\n')
    const buttons = wrapper.findAll('[data-test="code-copy"]')
    expect(buttons).toHaveLength(1)
    await buttons[0].trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith('if a < b:\n    print("<b>")\n')
    expect(wrapper.find('b').exists()).toBe(false)
    wrapper.unmount()
  })

  it('copies only the block whose button was clicked', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    const wrapper = await mountRendered()
    await wrapper.findAll('[data-test="code-copy"]')[1].trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith('plain\n')
    // un clic ailleurs dans le contenu ne copie rien
    await wrapper.find('p').trigger('click')
    expect(writeText).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('tells the learner when the copy failed', async () => {
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText: vi.fn().mockRejectedValue(new Error('denied')) } })
    document.execCommand = vi.fn(() => false)
    const wrapper = await mountRendered()
    const button = wrapper.find('[data-test="code-copy"]')
    await button.trigger('click')
    await flushPromises()
    const status = wrapper.find('[data-test="code-copy-status"]')
    expect(status.text()).toBe('Copy failed, select the code manually')
    expect(status.attributes('data-state')).toBe('failed')
    expect(wrapper.emitted('copied')).toBeUndefined()
    wrapper.unmount()
    delete document.execCommand
  })
})

describe('copyText', () => {
  it('falls back to execCommand when the Clipboard API is unavailable (plain HTTP)', async () => {
    vi.stubGlobal('navigator', { ...navigator, clipboard: undefined })
    let selected = null
    document.execCommand = vi.fn(() => {
      selected = document.activeElement?.value ?? document.querySelector('textarea')?.value
      return true
    })
    expect(await copyText('print(1)')).toBe(true)
    expect(document.execCommand).toHaveBeenCalledWith('copy')
    expect(selected).toBe('print(1)')
    expect(document.querySelector('textarea')).toBeNull()
    delete document.execCommand
  })

  it('returns false when no copy mechanism is available', async () => {
    vi.stubGlobal('navigator', { ...navigator, clipboard: undefined })
    expect(await copyText('x')).toBe(false)
  })
})
