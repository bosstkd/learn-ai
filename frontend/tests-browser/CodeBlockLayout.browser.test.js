// Mise en page du bouton « Copy » dans un VRAI navigateur (story #106) : à 1280 px et 375 px, sur trois blocs
// (une ligne, vingt lignes, une ligne de 300 caractères), le bouton est au même endroit en haut à droite du
// bloc, au-dessus de la première ligne de code, et reste visible et cliquable après un défilement horizontal
// maximal. Avec CAPTURES=<dossier> (scripts/browser-tests.sh --captures), enregistre les captures de revue.
import { afterEach, beforeAll, describe, expect, it } from 'vitest'
import { page, userEvent } from '@vitest/browser/context'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import '../src/style.css'
import CodeBlock from '../src/components/CodeBlock.vue'
import MarkdownContent from '../src/components/MarkdownContent.vue'
import KeyTakeaways from '../src/components/KeyTakeaways.vue'
import ExamCorrection from '../src/components/ExamCorrection.vue'

const ONE_LINE = 'print("Hello, world!")\n'
const TWENTY_LINES = Array.from({ length: 20 }, (_, i) => `total = total + ${i}  # line ${i + 1}`).join('\n') + '\n'
const LONG_LINE = `values = [${'x'.repeat(300 - 'values = []'.length)}]\n`
const BLOCKS = { oneLine: ONE_LINE, twentyLines: TWENTY_LINES, longLine: LONG_LINE }
const WIDTHS = [1280, 375]
const CAPTURES = import.meta.env.VITE_CAPTURES || ''

let wrappers = []
afterEach(() => {
  wrappers.forEach((w) => w.unmount())
  wrappers = []
  document.body.innerHTML = ''
})

beforeAll(() => {
  expect(LONG_LINE.trimEnd()).toHaveLength(300)
  expect(TWENTY_LINES.trimEnd().split('\n')).toHaveLength(20)
})

/** Page simplifiée : colonne de lecture comme la page de cours (padding, min-width: 0). */
function host() {
  const main = document.createElement('main')
  main.className = 'course-section'
  main.style.margin = '0 8px'
  document.body.appendChild(main)
  return main
}

function mountBlocks() {
  const target = host()
  const blocks = {}
  for (const [name, code] of Object.entries(BLOCKS)) {
    const holder = document.createElement('div')
    target.appendChild(holder)
    const wrapper = mount(CodeBlock, { props: { code, language: 'python' }, attachTo: holder })
    wrappers.push(wrapper)
    blocks[name] = wrapper.element
  }
  return blocks
}

/** Écart (px) entre le coin haut-droit du bouton et celui du bloc (conteneur). */
function offsets(block) {
  const box = block.getBoundingClientRect()
  const button = block.querySelector('[data-test="code-copy"]').getBoundingClientRect()
  return { top: button.top - box.top, right: box.right - button.right }
}

/** Bande de la première ligne de code : hauteur du premier caractère, toute la largeur du bloc. */
function firstLineRect(block) {
  const code = block.querySelector('pre code')
  if (!code.textContent) return null
  const walker = document.createTreeWalker(code, NodeFilter.SHOW_TEXT)
  const text = walker.nextNode()
  const range = document.createRange()
  range.setStart(text, 0)
  range.setEnd(text, 1)
  const glyph = range.getBoundingClientRect()
  const pre = block.querySelector('pre').getBoundingClientRect()
  return { left: pre.left, right: pre.right, top: glyph.top, bottom: glyph.bottom }
}

function intersects(a, b) {
  return a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
}

describe.each(WIDTHS)('copy button layout at %i px', (width) => {
  it('is anchored at the same place in the top right corner of every block, outside the <pre>', async () => {
    await page.viewport(width, 900)
    const blocks = mountBlocks()
    const reference = offsets(blocks.oneLine)
    expect(reference.top).toBeGreaterThan(0)
    expect(reference.right).toBeGreaterThan(0)
    for (const block of Object.values(blocks)) {
      const style = getComputedStyle(block)
      expect(style.position).toBe('relative')
      const pre = block.querySelector('pre')
      expect(getComputedStyle(pre).overflowX).toBe('auto')
      const button = block.querySelector('[data-test="code-copy"]')
      expect(getComputedStyle(button).position).toBe('absolute')
      expect(button.parentElement).toBe(block)
      expect(pre.contains(button)).toBe(false)
      const { top, right } = offsets(block)
      expect(Math.abs(top - reference.top)).toBeLessThanOrEqual(1)
      expect(Math.abs(right - reference.right)).toBeLessThanOrEqual(1)
      // le bouton ne s'étire pas (la règle globale « button { width: 100% } » ne s'applique pas)
      expect(button.getBoundingClientRect().width).toBeLessThan(block.getBoundingClientRect().width / 2)
    }
  })

  it('never overlaps the first line of code (reserved top band of about 2.5 rem)', async () => {
    await page.viewport(width, 900)
    const blocks = mountBlocks()
    const rem = parseFloat(getComputedStyle(document.documentElement).fontSize)
    for (const block of Object.values(blocks)) {
      const pre = block.querySelector('pre')
      expect(parseFloat(getComputedStyle(pre).paddingTop)).toBeCloseTo(2.5 * rem, 0)
      const button = block.querySelector('[data-test="code-copy"]').getBoundingClientRect()
      const line = firstLineRect(block)
      expect(intersects(button, line)).toBe(false)
      expect(button.bottom).toBeLessThanOrEqual(line.top)
    }
  })

  it('stays fully visible at the same place and copies after a maximal horizontal scroll', async () => {
    await page.viewport(width, 900)
    const { longLine: block } = mountBlocks()
    const pre = block.querySelector('pre')
    const button = block.querySelector('[data-test="code-copy"]')
    expect(pre.scrollWidth).toBeGreaterThan(pre.clientWidth)
    // la page elle-même ne déborde pas : seule la ligne longue défile
    expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth)
    const before = button.getBoundingClientRect()

    pre.scrollLeft = pre.scrollWidth
    await new Promise((resolve) => requestAnimationFrame(resolve))
    expect(pre.scrollLeft).toBeGreaterThan(0)
    expect(Math.ceil(pre.scrollLeft + pre.clientWidth)).toBeGreaterThanOrEqual(pre.scrollWidth)

    const after = button.getBoundingClientRect()
    expect(Math.abs(after.top - before.top)).toBeLessThanOrEqual(1)
    expect(Math.abs(after.right - before.right)).toBeLessThanOrEqual(1)
    expect(after.left).toBeGreaterThanOrEqual(0)
    expect(after.right).toBeLessThanOrEqual(window.innerWidth)
    expect(after.top).toBeGreaterThanOrEqual(0)
    // rien ne le recouvre : le point au centre du bouton est bien le bouton
    expect(document.elementFromPoint((after.left + after.right) / 2, (after.top + after.bottom) / 2)).toBe(button)

    await userEvent.click(button)
    await expect.poll(() => button.textContent).toBe('Copied!')
    expect(await navigator.clipboard.readText()).toBe(LONG_LINE)
  })
})

describe.each(WIDTHS)('real screens at %i px', (width) => {
  async function settle(predicate) {
    await expect.poll(async () => {
      await flushPromises()
      return predicate()
    }, { timeout: 5000 }).toBe(true)
  }

  async function capture(name) {
    if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/${name}-${width}.png` })
  }

  function checkBlocks(root) {
    const blocks = [...root.querySelectorAll('[data-test="code-block"]')]
    expect(blocks.length).toBeGreaterThan(0)
    for (const block of blocks) {
      const button = block.querySelector('[data-test="code-copy"]').getBoundingClientRect()
      expect(intersects(button, firstLineRect(block))).toBe(false)
      expect(button.right).toBeLessThanOrEqual(window.innerWidth)
    }
    expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth)
  }

  it('lesson section', async () => {
    await page.viewport(width, 900)
    const source = '## Lists\n\nA list keeps its items in order:\n\n```python\nfruits = ["apple", "banana"]\nfruits.append("cherry")\nprint(fruits)\n```\n\n'
      + 'A long line scrolls inside its block:\n\n```python\n' + LONG_LINE + '```\n\nInline `code` has no button.\n'
    const wrapper = mount(MarkdownContent, { props: { source }, attachTo: host() })
    wrappers.push(wrapper)
    await settle(() => wrapper.findAll('[data-test="code-copy"]').length === 2)
    checkBlocks(wrapper.element)
    await capture('lesson')
  })

  it('key takeaways', async () => {
    await page.viewport(width, 900)
    const points = ['Lists are ordered and mutable.', 'Append an item:\n\n```python\nfruits.append("cherry")\n```', 'Use `len()` to count the items.']
    const wrapper = mount(KeyTakeaways, { props: { points }, attachTo: host() })
    wrappers.push(wrapper)
    await settle(() => wrapper.findAll('[data-test="code-copy"]').length === 1)
    checkBlocks(wrapper.element)
    await capture('key-takeaways')
  })

  it('exam correction', async () => {
    await page.viewport(width, 900)
    const question = { id: 'q1', type: 'CHOICE', prompt: 'What does it print?', options: [{ id: 'a', label: '`0`' }, { id: 'b', label: '`1`' }] }
    const correction = {
      questionId: 'q1', answer: 'b', correctOptionId: 'a', correct: false, section: { order: 2, title: 'Loops', confirmed: true },
      explanation: 'The loop runs once with `i = 0`:\n```python\nfor i in range(1):\n    print(i)\n```\nso it prints `0`.'
    }
    const wrapper = mount(ExamCorrection, {
      props: { question, correction, courseId: 'python-basics' }, attachTo: host(), global: { stubs: { RouterLink: RouterLinkStub } }
    })
    wrappers.push(wrapper)
    await settle(() => wrapper.findAll('[data-test="code-copy"]').length === 1)
    checkBlocks(wrapper.element)
    await capture('exam-correction')
  })
})
