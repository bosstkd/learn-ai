// Mise en page du bouton « Copy » dans un VRAI navigateur (story #106) : à 1280 px et 375 px, sur trois blocs
// (une ligne, vingt lignes, une ligne de 300 caractères), le bouton est au même endroit en haut à droite du
// bloc, au-dessus de la première ligne de code, et reste visible et cliquable après un défilement horizontal
// maximal. Story #149 : TOUT le fichier est rejoué en thème clair ET en thème sombre ([data-theme] sur <html>),
// focus visible compris ; captures du thème sombre préfixées « dark- ». Avec CAPTURES=<dossier> (scripts/browser-tests.sh --captures), enregistre les captures de revue.
import { afterEach, beforeAll, beforeEach, describe, expect, it } from 'vitest'
import { page, userEvent } from '@vitest/browser/context'
import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import '../src/style.css'
import CodeBlock from '../src/components/CodeBlock.vue'
import MarkdownContent from '../src/components/MarkdownContent.vue'
import KeyTakeaways from '../src/components/KeyTakeaways.vue'
import ExamCorrection from '../src/components/ExamCorrection.vue'
import { changeLocale, setLocale } from '../src/i18n'

const ONE_LINE = 'print("Hello, world!")\n'
const TWENTY_LINES = Array.from({ length: 20 }, (_, i) => `total = total + ${i}  # line ${i + 1}`).join('\n') + '\n'
const LONG_LINE = `values = [${'x'.repeat(300 - 'values = []'.length)}]\n`
const BLOCKS = { oneLine: ONE_LINE, twentyLines: TWENTY_LINES, longLine: LONG_LINE }
const WIDTHS = [1280, 375]
const CAPTURES = import.meta.env.VITE_CAPTURES || ''

let wrappers = []
afterEach(() => {
  document.documentElement.removeAttribute('data-theme')
  setLocale('en')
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

const THEMES = ['light', 'dark']
for (const theme of THEMES) {
describe(`${theme} theme (story #149)`, () => {
beforeEach(async () => {
  document.documentElement.setAttribute('data-theme', theme)
  // story #149 : police de code auto-hébergée chargée AVANT toute mesure (sinon la largeur change pendant le test)
  await document.fonts.load('16px "JetBrains Mono"')
  await document.fonts.ready
})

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

  it('never overlaps the first line of code (reserved top band of 3.25 rem)', async () => {
    await page.viewport(width, 900)
    const blocks = mountBlocks()
    const rem = parseFloat(getComputedStyle(document.documentElement).fontSize)
    for (const block of Object.values(blocks)) {
      const pre = block.querySelector('pre')
      expect(parseFloat(getComputedStyle(pre).paddingTop)).toBeCloseTo(3.25 * rem, 0)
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
    await expect.poll(() => block.querySelector('[data-test="code-copy-status"]').textContent).toBe('Copied!')
    expect(await navigator.clipboard.readText()).toBe(LONG_LINE)
  })
})

/** Luminance relative WCAG d'une couleur CSS rgb()/rgba() calculée. */
function luminance(color) {
  const [r, g, b] = color.match(/[\d.]+/g).slice(0, 3).map((v) => {
    const c = Number(v) / 255
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

function contrast(a, b) {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x)
  return (hi + 0.05) / (lo + 0.05)
}

describe('copy button accessibility in a real browser (story #107)', () => {
  it('offers a touch target of at least 44 x 44 px at 375 px, above the first line of code', async () => {
    await page.viewport(375, 900)
    const blocks = mountBlocks()
    for (const block of Object.values(blocks)) {
      const button = block.querySelector('[data-test="code-copy"]').getBoundingClientRect()
      expect(button.width).toBeGreaterThanOrEqual(44)
      expect(button.height).toBeGreaterThanOrEqual(44)
      const line = firstLineRect(block)
      expect(intersects(button, line)).toBe(false)
      expect(button.bottom).toBeLessThanOrEqual(line.top)
      expect(button.right).toBeLessThanOrEqual(window.innerWidth)
    }
  })

  it('has a contrast of at least 4.5:1 against the background of the block (text, border and messages)', async () => {
    await page.viewport(375, 900)
    const { oneLine: block } = mountBlocks()
    const background = getComputedStyle(block.querySelector('pre')).backgroundColor
    const button = block.querySelector('[data-test="code-copy"]')
    const style = getComputedStyle(button)
    expect(style.opacity).toBe('1')
    expect(contrast(style.color, style.backgroundColor)).toBeGreaterThanOrEqual(4.5)
    expect(contrast(style.color, background)).toBeGreaterThanOrEqual(4.5)
    expect(contrast(style.borderTopColor, background)).toBeGreaterThanOrEqual(4.5)
    const status = block.querySelector('[data-test="code-copy-status"]')
    for (const state of [undefined, 'copied', 'failed']) {
      if (state) status.dataset.state = state
      expect(contrast(getComputedStyle(status).color, background)).toBeGreaterThanOrEqual(4.5)
    }
  })

  it('shows a visible focus ring with the keyboard, and Enter copies like a click', async () => {
    await page.viewport(375, 900)
    const { oneLine: block } = mountBlocks()
    const button = block.querySelector('[data-test="code-copy"]')
    const status = block.querySelector('[data-test="code-copy-status"]')
    await navigator.clipboard.writeText('nothing yet')
    await userEvent.tab()
    expect(document.activeElement).toBe(button)
    expect(button.matches(':focus-visible')).toBe(true)
    const focused = getComputedStyle(button)
    expect(focused.outlineStyle).toBe('solid')
    expect(parseFloat(focused.outlineWidth)).toBeGreaterThanOrEqual(2)
    expect(contrast(focused.outlineColor, getComputedStyle(block.querySelector('pre')).backgroundColor)).toBeGreaterThanOrEqual(4.5)
    await userEvent.keyboard('{Enter}')
    await expect.poll(() => status.textContent).toBe('Copied!')
    expect(await navigator.clipboard.readText()).toBe(ONE_LINE)
    expect(status.getAttribute('aria-live')).toBe('polite')
  })

  it('announces a second successful copy again: the live region is emptied, then rewritten (story #108)', async () => {
    await page.viewport(1280, 900)
    const { oneLine: block } = mountBlocks()
    const button = block.querySelector('[data-test="code-copy"]')
    const status = block.querySelector('[data-test="code-copy-status"]')
    const texts = []
    const observer = new MutationObserver(() => texts.push(status.textContent))
    observer.observe(status, { childList: true, characterData: true, subtree: true })
    try {
      await userEvent.click(button)
      await expect.poll(() => status.textContent).toBe('Copied!')
      await userEvent.click(button)
      await expect.poll(() => texts.filter((t, i) => t !== texts[i - 1])).toEqual(['Copied!', '', 'Copied!'])
      expect(status.textContent).toBe('Copied!')
      expect(await navigator.clipboard.readText()).toBe(ONE_LINE)
    } finally {
      observer.disconnect()
    }
  })

  it('shows the failure message inside the top band at 375 px when the clipboard is refused', async () => {
    await page.viewport(375, 900)
    const clipboard = navigator.clipboard
    const original = clipboard.writeText
    clipboard.writeText = () => Promise.reject(new DOMException('denied', 'NotAllowedError'))
    const execCommand = document.execCommand
    document.execCommand = () => false
    try {
      const { oneLine: block } = mountBlocks()
      const button = block.querySelector('[data-test="code-copy"]')
      const status = block.querySelector('[data-test="code-copy-status"]')
      await userEvent.click(button)
      await expect.poll(() => status.textContent).toBe('Copy failed, select the code manually')
      const box = status.getBoundingClientRect()
      // message entièrement lisible (pas tronqué), sans recouvrir le bouton ni la première ligne de code
      expect(status.scrollWidth).toBeLessThanOrEqual(status.clientWidth)
      expect(status.scrollHeight).toBeLessThanOrEqual(status.clientHeight)
      expect(intersects(box, button.getBoundingClientRect())).toBe(false)
      expect(box.bottom).toBeLessThanOrEqual(firstLineRect(block).top)
      if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/${theme === 'dark' ? 'dark-' : ''}copy-failed-375.png` })
    } finally {
      clipboard.writeText = original
      document.execCommand = execCommand
    }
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
    if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/${theme === 'dark' ? 'dark-' : ''}${name}-${width}.png` })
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

// Story #118 : bouton Copier traduit (texte, aria-label, messages de succès et d'échec), vérifié dans les DEUX langues
// à 1280 et 375 px : même place (coin haut-droit), zone tactile 44 x 44, jamais sur la première ligne, message entier.
const LANGUAGES = {
  en: { button: 'Copy', label: 'Copy code', copied: 'Copied!', failed: 'Copy failed, select the code manually' },
  fr: { button: 'Copier', label: 'Copier le code', copied: 'Copié !', failed: 'Copie impossible, sélectionnez le code' }
}
const CASES = Object.keys(LANGUAGES).flatMap((lang) => WIDTHS.map((width) => [lang, width]))

describe.each(CASES)('translated copy button (%s) at %i px', (lang, width) => {
  const texts = LANGUAGES[lang]

  it('has a translated text and accessible name, at the same place in every block, above the first line', async () => {
    await page.viewport(width, 900)
    await changeLocale(lang) // story #122 : catalogue français chargé à la demande, comme dans l'application
    const blocks = mountBlocks()
    const reference = offsets(blocks.oneLine)
    for (const block of Object.values(blocks)) {
      const button = block.querySelector('[data-test="code-copy"]')
      expect(button.textContent).toBe(texts.button)
      expect(button.getAttribute('aria-label')).toBe(texts.label)
      const box = button.getBoundingClientRect()
      expect(box.width).toBeGreaterThanOrEqual(44)
      expect(box.height).toBeGreaterThanOrEqual(44)
      expect(box.right).toBeLessThanOrEqual(window.innerWidth)
      expect(box.bottom).toBeLessThanOrEqual(firstLineRect(block).top)
      const { top, right } = offsets(block)
      expect(Math.abs(top - reference.top)).toBeLessThanOrEqual(1)
      expect(Math.abs(right - reference.right)).toBeLessThanOrEqual(1)
      // le texte du bouton n'est pas coupé et ne passe pas sous la zone du message
      expect(button.scrollWidth).toBeLessThanOrEqual(button.clientWidth)
      expect(intersects(box, block.querySelector('[data-test="code-copy-status"]').getBoundingClientRect())).toBe(false)
    }
    expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth)
  })

  it('copies and announces the translated success message', async () => {
    await page.viewport(width, 900)
    await changeLocale(lang) // story #122 : catalogue français chargé à la demande, comme dans l'application
    const { oneLine: block } = mountBlocks()
    const status = block.querySelector('[data-test="code-copy-status"]')
    await userEvent.click(block.querySelector('[data-test="code-copy"]'))
    await expect.poll(() => status.textContent).toBe(texts.copied)
    expect(await navigator.clipboard.readText()).toBe(ONE_LINE)
    if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/${theme === 'dark' ? 'dark-' : ''}copy-${lang}-${width}.png` })
  })

  it('shows the whole translated failure message inside the top band', async () => {
    await page.viewport(width, 900)
    await changeLocale(lang) // story #122 : catalogue français chargé à la demande, comme dans l'application
    const clipboard = navigator.clipboard
    const original = clipboard.writeText
    clipboard.writeText = () => Promise.reject(new DOMException('denied', 'NotAllowedError'))
    const execCommand = document.execCommand
    document.execCommand = () => false
    try {
      const { oneLine: block } = mountBlocks()
      const button = block.querySelector('[data-test="code-copy"]')
      const status = block.querySelector('[data-test="code-copy-status"]')
      await userEvent.click(button)
      await expect.poll(() => status.textContent).toBe(texts.failed)
      expect(status.scrollWidth).toBeLessThanOrEqual(status.clientWidth)
      expect(status.scrollHeight).toBeLessThanOrEqual(status.clientHeight)
      expect(intersects(status.getBoundingClientRect(), button.getBoundingClientRect())).toBe(false)
      expect(status.getBoundingClientRect().bottom).toBeLessThanOrEqual(firstLineRect(block).top)
    } finally {
      clipboard.writeText = original
      document.execCommand = execCommand
    }
  })
})
})
}
