import { afterEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import MarkdownContent from '../src/components/MarkdownContent.vue'
import { prepareMarkdown } from '../src/markdown'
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
  it('wraps every fenced block, highlighted, with a copy button', async () => {
    const div = document.createElement('div')
    div.innerHTML = await prepareMarkdown(SOURCE)
    const blocks = div.querySelectorAll('[data-test="code-block"]')
    expect(blocks).toHaveLength(2)
    const [python, plain] = blocks
    expect(python.querySelector('pre.hljs code.language-python .hljs-keyword').textContent).toBe('import')
    const button = python.querySelector('button[data-test="code-copy"]')
    expect(button.getAttribute('type')).toBe('button')
    expect(button.textContent).toBe('Copy')
    expect(button.getAttribute('aria-label')).toBe('Copy this code to the clipboard')
    expect(plain.querySelector('pre code').textContent).toBe('plain\n')
    // un bloc indenté n'est pas un exemple délimité : pas de bouton
    expect(div.querySelectorAll('pre')).toHaveLength(3)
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
    expect(button.text()).toBe('Copied!')
    expect(button.attributes('data-state')).toBe('copied')
    expect(wrapper.emitted('copied')[0]).toEqual(['import numpy as np\nx = np.ones(3)  # <b>\n'])

    vi.advanceTimersByTime(2000)
    expect(button.text()).toBe('Copy')
    expect(button.attributes('data-state')).toBeUndefined()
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
    expect(button.text()).toBe('Copy failed')
    expect(button.attributes('data-state')).toBe('failed')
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
