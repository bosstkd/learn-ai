// Story #150 : charte v2 sur l'ACCÈS, la ROADMAP et la LECTURE, dans un VRAI navigateur (Chromium) :
// accueil (tableau de bord), page publique + connexion, inscription, roadmap, leçon, points clés.
// Matrice : thème clair/sombre x français/anglais x 375/1280 px :
// - ZÉRO violation axe-core (WCAG 2.0/2.1 A et AA) ;
// - aucun texte tronqué ni débordant (scrollWidth <= clientWidth sur boutons, liens, libellés, titres, badges ;
//   libellés FR les plus longs : contenu français réaliste), document jamais plus large que l'écran ;
// puis : parcours de la roadmap à trois états (icône + nom accessible FR/EN, distinction sans la couleur),
// illustrations (accueil, états vides), mesure du texte de leçon (<= 75 caractères par ligne à 1280 px),
// typographie de lecture, police de code, bouton Copier dans les deux thèmes (coin haut-droit, 44 px, focus
// visible), contraste des titres en dégradé, mouvement réduit. Avec CAPTURES : screen-<écran>-<thème>-<langue>-<largeur>.png.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cdp, page, userEvent } from '@vitest/browser/context'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import axe from 'axe-core'
import App from '../src/App.vue'
import { createAppRouter } from '../src/router'
import { changeLocale, setLocale } from '../src/i18n'
import { useThemeStore } from '../src/stores/theme'
import { AA_TEXT, contrast, gradientStops } from '../src/contrast.js'
import '../src/style.css'
import { backgroundBehind, clippedTexts, offscreen } from './screenChecks.js'
import { MAX_LINE_CHARACTERS, NARROWEST_TEXT_TO_ZERO_RATIO, narrowingLetterSpacing } from '../scripts/readingMeasure.mjs'
import { jsonResponse, loginAs, sampleCourse, sampleCourseTakeaways, sampleDashboard, sampleRoadmaps, settle } from '../tests/helpers'

const THEMES = ['light', 'dark']
const LANGS = ['en', 'fr']
const WIDTHS = [375, 1280]
const AXE_TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']
const CAPTURES = import.meta.env.VITE_CAPTURES || ''

// --- Contenu réaliste (le français est plus long) --------------------------------------------------------------
const PROSE = {
  en: 'Python is the glue of modern AI engineering: you load the data, call the libraries that train the model, '
    + 'measure how well it generalises and ship it behind a small service. Each of these steps is a few readable lines, '
    + 'which is exactly why the language became the common ground of researchers and engineers alike, from notebooks to production.',
  fr: 'Python est le liant de l’ingénierie de l’IA moderne : on charge les données, on appelle les bibliothèques qui '
    + 'entraînent le modèle, on mesure sa capacité à généraliser puis on le met en service derrière une petite application. '
    + 'Chacune de ces étapes tient en quelques lignes lisibles, et c’est précisément pour cela que le langage est devenu '
    + 'le terrain commun des chercheurs comme des ingénieurs, du carnet de notes jusqu’à la production.'
}
const CODE = '```python\ndef train(model, batches, epochs: int = 3):\n    for epoch in range(epochs):  # a deliberately long comment that overflows a phone\n        model.fit(batches)\n```\n'
const LONG = {
  en: { course: 'Python data structures: lists, dictionaries, sets and comprehensions in practice', step: 'Machine learning foundations' },
  fr: { course: 'Structures de données en Python : listes, dictionnaires, ensembles et compréhensions', step: 'Fondamentaux de l’apprentissage automatique supervisé' }
}
const report = (lang) => ({ language: lang, fallback: false, fallbackFields: [], fields: 20 })

let lang = 'en'
let emptyStates = false

function lessonCourse() {
  const course = sampleCourse({ title: LONG[lang].course, status: 'IN_PROGRESS', readSections: [1, 2, 3], localization: report(lang) })
  course.sections = course.sections.map((s) => ({
    ...s,
    markdown: `${PROSE[lang]}\n\n${CODE}\n${PROSE[lang]}\n\n- ${PROSE[lang].slice(0, 120)}\n- ${PROSE[lang].slice(120, 220)}\n`,
    keyTakeaways: [PROSE[lang].slice(0, 160), 'Run code with `python file.py`.', PROSE[lang].slice(160, 300)]
  }))
  if (emptyStates) course.sections = []
  return course
}

/** Roadmap : un module de chaque statut de l'API (4) => trois états du parcours. */
const STATUSES = ['VALIDATED', 'IN_PROGRESS', 'AVAILABLE', 'LOCKED', 'LOCKED']
function journeyRoadmap() {
  const ids = ['python', 'mathematics', 'machine-learning', 'deep-learning', 'llm']
  const steps = ids.map((id, i) => {
    const status = STATUSES[i]
    const courses = [1, 2].map((n) => ({
      id: `${id}-${n}`, order: n, title: `${LONG[lang].course} (${n})`, summary: PROSE[lang].slice(0, 110),
      durationMinutes: 95, status: status === 'IN_PROGRESS' && n === 2 ? 'AVAILABLE' : status, validatedByPlacement: false,
      lastSection: status === 'IN_PROGRESS' && n === 1 ? 2 : null
    }))
    return {
      id, order: i + 1, title: i === 2 ? LONG[lang].step : `${LONG[lang].step} ${i + 1}`, description: PROSE[lang].slice(0, 140), status,
      progress: { validatedCourses: status === 'VALIDATED' ? 2 : 0, totalCourses: 2, percent: status === 'VALIDATED' ? 100 : 0 },
      courses: id === 'llm' ? [] : courses,
      prerequisites: i === 0 ? [] : [{ stepId: ids[i - 1], title: `${LONG[lang].step} ${i}`, validated: i === 1 }],
      missingPrerequisites: status === 'LOCKED' ? [{ stepId: ids[i - 1], stepTitle: LONG[lang].step, courseId: `${ids[i - 1]}-1`, courseTitle: LONG[lang].course }] : []
    }
  })
  return {
    id: 'ai-engineer', title: 'AI Engineer Roadmap', description: PROSE[lang].slice(0, 120), localization: report(lang),
    progress: { validatedCourses: 2, totalCourses: 8, percent: 25 }, steps: emptyStates ? [] : steps, placementSkippedAt: '2026-12-01T10:00:00Z'
  }
}

function api(url, options = {}) {
  const path = String(url)
  if (path.includes('/api/dashboard')) return jsonResponse(200, sampleDashboard({ roadmapTitle: LONG[lang].step }))
  if (path.endsWith('/recall/start')) return jsonResponse(200, { closedBook: true, openElsewhere: false })
  if (path.includes('/recall')) return jsonResponse(404, { code: 'RECALL_NOT_FOUND', errors: {} })
  if (path.includes('/view') || path.includes('/time')) return jsonResponse(204, null)
  if (path.includes('/api/progress/')) return jsonResponse(200, { courseId: 'python-basics', status: 'IN_PROGRESS', started: false, lastSection: 1, readSections: [1, 2, 3], totalSections: 3, allSectionsRead: true })
  if (path.endsWith('/takeaways')) {
    const course = lessonCourse()
    return jsonResponse(200, sampleCourseTakeaways({ title: course.title, localization: report(lang), sections: course.sections.map((s) => ({ order: s.order, title: s.title, keyTakeaways: s.keyTakeaways })) }))
  }
  if (path.includes('/api/courses/')) return jsonResponse(200, lessonCourse())
  if (path.endsWith('/roadmaps')) return jsonResponse(200, sampleRoadmaps())
  if (path.includes('/roadmap')) return jsonResponse(200, journeyRoadmap())
  if (path.includes('/auth/csrf')) return jsonResponse(200, {})
  if (options.method && options.method !== 'GET') return jsonResponse(204, null)
  return jsonResponse(404, { code: 'NOT_FOUND', errors: {} })
}

/** Écrans du périmètre : chemin, compte ou visiteur, élément attendu une fois l'écran prêt. */
const SCREENS = {
  home: { path: '/dashboard', auth: true, ready: '[data-test="dashboard-next-action"]' },
  login: { path: '/login', auth: false, ready: '[data-test="auth-hero"]' },
  register: { path: '/register', auth: false, ready: '[data-test="auth-hero"]' },
  roadmap: { path: '/roadmap', auth: true, ready: '[data-test="steps"]' },
  lesson: { path: '/courses/python-basics?section=1', auth: true, ready: '[data-test="code-copy"]' },
  takeaways: { path: '/courses/python-basics/takeaways', auth: true, ready: '[data-test="takeaways-section-1"]' }
}

let wrapper
beforeEach(() => {
  localStorage.clear()
  lang = 'en'
  emptyStates = false
  vi.stubGlobal('fetch', vi.fn(api))
})
afterEach(async () => {
  wrapper?.unmount()
  wrapper = null
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
  document.documentElement.removeAttribute('data-theme')
  setLocale('en')
  localStorage.clear() // langue et thème mémorisés : les autres fichiers de test démarrent en anglais, thème clair
  await cdp().send('Emulation.setEmulatedMedia', { features: [] })
})

async function open(name, { width = 1280, theme = 'light', language = 'en' } = {}) {
  const screen = SCREENS[name]
  lang = language
  await page.viewport(width, 900)
  await changeLocale(language)
  localStorage.clear()
  localStorage.setItem('learnai.locale', language)
  localStorage.setItem('learnai.theme', theme)
  if (screen.auth) loginAs({ id: 'u1', email: 'ada.lovelace@example.com', locale: language, theme })
  const pinia = createPinia()
  setActivePinia(pinia)
  useThemeStore(pinia).apply(theme)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push(screen.path)
  await router.isReady()
  const holder = document.createElement('div')
  document.body.appendChild(holder)
  wrapper = mount(App, { global: { plugins: [pinia, router] }, attachTo: holder })
  await settle()
  if (!emptyStates) await vi.waitFor(() => expect(holder.querySelector(screen.ready)).not.toBeNull(), { timeout: 10000 })
  await vi.waitFor(() => expect(holder.querySelector('[aria-busy="true"]')).toBeNull(), { timeout: 10000 })
  expect(document.documentElement.getAttribute('data-theme')).toBe(theme)
  expect(document.documentElement.lang).toBe(language)
  await Promise.all(document.getAnimations().map((a) => a.finished.catch(() => null)))
  await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
  return holder
}

/** Nombre maximal de caractères sur une ligne VISUELLE du texte de l'élément (nouvelle ligne = retour à gauche). */
function longestLine(el) {
  const range = document.createRange()
  const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT)
  let longest = 0
  let count = 0
  let lastLeft = -Infinity
  let lastTop = -Infinity
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    for (let i = 0; i < node.length; i++) {
      range.setStart(node, i)
      range.setEnd(node, i + 1)
      const r = range.getBoundingClientRect()
      if (r.width === 0 && r.height === 0) continue
      if (r.left < lastLeft - 1 && r.top > lastTop + 1) {
        longest = Math.max(longest, count)
        count = 0
      }
      count++
      lastLeft = r.left
      lastTop = r.top
    }
  }
  return Math.max(longest, count)
}

describe.each(THEMES)('screens of story #150 in the %s theme', (theme) => {
  describe.each(LANGS)('in %s', (language) => {
    describe.each(WIDTHS)('at %i px', (width) => {
      it.each(Object.keys(SCREENS))('%s: zero axe-core violation, no clipped or overflowing text', async (name) => {
        const root = await open(name, { width, theme, language })
        const results = await axe.run(root, { runOnly: { type: 'tag', values: AXE_TAGS }, resultTypes: ['violations'] })
        const summary = results.violations.map((v) => `${v.id}: ${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(' | ')} — ${v.nodes[0]?.failureSummary ?? ''}`)
        expect(summary).toEqual([])
        expect(document.documentElement.scrollWidth, 'document wider than the screen').toBeLessThanOrEqual(window.innerWidth)
        expect(offscreen(root)).toEqual([])
        expect(clippedTexts(root)).toEqual([])
        if (CAPTURES) await page.screenshot({ path: `${CAPTURES}/screen-${name}-${theme}-${language}-${width}.png` })
      })
    })
  })

  it('every screen title drawn with a gradient keeps AA contrast at both ends of the gradient', async () => {
    for (const name of Object.keys(SCREENS)) {
      const root = await open(name, { theme })
      const title = root.querySelector('h1.ui-gradient-title')
      expect(title, `${name}: gradient title`).not.toBeNull()
      const stops = gradientStops(getComputedStyle(title).backgroundImage)
      expect(stops).toHaveLength(2)
      const background = backgroundBehind(title)
      for (const stop of stops) expect(contrast(stop, background), `${name}: ${stop} / ${background}`).toBeGreaterThanOrEqual(AA_TEXT)
      wrapper.unmount()
      wrapper = null
      document.body.innerHTML = ''
    }
  })

  it('lesson: the Copy button stays anchored top right, 44 px, with a visible keyboard focus (#106, #107)', async () => {
    for (const width of WIDTHS) {
      const root = await open('lesson', { width, theme })
      const block = root.querySelector('[data-test="code-block"]')
      const button = block.querySelector('[data-test="code-copy"]')
      const b = block.getBoundingClientRect()
      const r = button.getBoundingClientRect()
      expect(Math.abs(b.right - r.right)).toBeLessThanOrEqual(16)
      expect(Math.abs(r.top - b.top)).toBeLessThanOrEqual(16)
      expect(r.width).toBeGreaterThanOrEqual(44)
      expect(r.height).toBeGreaterThanOrEqual(44)
      const pre = block.querySelector('pre')
      expect(contrast(getComputedStyle(button).color, backgroundBehind(button))).toBeGreaterThanOrEqual(AA_TEXT)
      document.body.focus()
      for (let i = 0; i < 200 && document.activeElement !== button; i++) await userEvent.tab()
      expect(document.activeElement).toBe(button)
      expect(button.matches(':focus-visible')).toBe(true)
      const focused = getComputedStyle(button)
      expect(focused.outlineStyle).toBe('solid')
      expect(parseFloat(focused.outlineWidth)).toBeGreaterThanOrEqual(2)
      expect(contrast(focused.outlineColor, getComputedStyle(pre).backgroundColor)).toBeGreaterThanOrEqual(3)
      // police de code
      expect(getComputedStyle(pre.querySelector('code')).fontFamily).toMatch(/^"?JetBrains Mono/)
      wrapper.unmount()
      wrapper = null
      document.body.innerHTML = ''
    }
  })
})

describe('roadmap journey with three states (story #150)', () => {
  it.each(LANGS)('each state has its own icon and accessible name, in %s, and is not told by colour alone', async (language) => {
    const root = await open('roadmap', { language })
    const markers = [...root.querySelectorAll('[data-test="steps"] > li [data-test="step-state"]')]
    expect(markers.map((m) => m.dataset.state)).toEqual(['done', 'current', 'current', 'locked', 'locked'])
    const names = { en: ['Passed', 'In progress', 'Locked'], fr: ['Réussi', 'En cours', 'Verrouillé'] }[language]
    const byState = { done: markers[0], current: markers[1], locked: markers[3] }
    Object.values(byState).forEach((m, i) => {
      expect(m.getAttribute('role')).toBe('img')
      expect(m.getAttribute('aria-label')).toBe(names[i])
    })
    // nom accessible calculé par le navigateur (arbre d'accessibilité)
    const { frameTree } = await cdp().send('Page.getFrameTree')
    const frames = [frameTree.frame.id, ...(frameTree.childFrames ?? []).map((f) => f.frame.id)]
    const nodes = []
    for (const frameId of frames) nodes.push(...(await cdp().send('Accessibility.getFullAXTree', { frameId })).nodes)
    const imageNames = nodes.filter((n) => n.role?.value === 'image').map((n) => n.name?.value)
    expect(imageNames).toEqual(expect.arrayContaining(names))
    // trois icônes de formes différentes, visibles
    const shapes = Object.values(byState).map((m) => m.querySelector('svg').innerHTML)
    expect(new Set(shapes).size).toBe(3)
    for (const m of Object.values(byState)) {
      const svg = m.querySelector('svg').getBoundingClientRect()
      expect(svg.width).toBeGreaterThanOrEqual(16)
    }
    // en niveaux de gris aussi : le verrouillé a un liseré pointillé, les autres plein
    expect(getComputedStyle(byState.locked).borderTopStyle).toBe('dashed')
    expect(getComputedStyle(byState.done).borderTopStyle).toBe('solid')
    expect(getComputedStyle(byState.current).borderTopStyle).toBe('solid')
    // parcours : jalons alignés verticalement, dans l'ordre
    const tops = markers.map((m) => m.getBoundingClientRect().top)
    tops.slice(1).forEach((top, i) => expect(top).toBeGreaterThan(tops[i]))
  })
})

describe('illustrations (story #150)', () => {
  it('the home page shows its welcome illustration, the public page too', async () => {
    let root = await open('home')
    expect(root.querySelector('[data-test="illustration-welcome"]').getBoundingClientRect().width).toBeGreaterThan(40)
    wrapper.unmount()
    root = await open('login')
    expect(root.querySelector('[data-test="auth-hero"] [data-test="illustration-welcome"]').getBoundingClientRect().width).toBeGreaterThan(40)
  })

  it.each([['roadmap', 'roadmap-empty'], ['lesson', 'course-empty'], ['takeaways', 'takeaways-empty']])('%s without content shows the empty-state illustration', async (name, test) => {
    emptyStates = true
    const root = await open(name)
    await vi.waitFor(() => expect(root.querySelector(`[data-test="${test}"]`)).not.toBeNull())
    const state = root.querySelector(`[data-test="${test}"]`).closest('.empty-state')
    expect(state.querySelector('[data-test="illustration-empty"]').getBoundingClientRect().width).toBeGreaterThan(40)
  })

  it('a module without course shows a small empty-state illustration', async () => {
    const root = await open('roadmap')
    const empty = root.querySelector('[data-test="step-llm"] [data-test="step-empty"]').closest('.empty-state')
    expect(empty.querySelector('[data-test="illustration-empty"]')).not.toBeNull()
  })
})

describe('lesson reading comfort at 1280 px (story #150)', () => {
  it.each(LANGS)('lesson text lines hold %s at most 75 characters, with a comfortable size and line height', async (language) => {
    const root = await open('lesson', { width: 1280, language })
    const blocks = [...root.querySelectorAll('[data-test="course-section"] [data-test="markdown"] > :is(p, ul), [data-test="key-takeaways"] li')]
    expect(blocks.length).toBeGreaterThanOrEqual(4)
    const lengths = blocks.map(longestLine)
    for (const n of lengths) expect(n).toBeLessThanOrEqual(MAX_LINE_CHARACTERS)
    // pas trop étroit non plus : au moins 50 caractères sur les plus longues lignes des paragraphes
    expect(Math.max(...lengths)).toBeGreaterThanOrEqual(50)
    const paragraph = root.querySelector('[data-test="course-section"] [data-test="markdown"] > p')
    const style = getComputedStyle(paragraph)
    const size = parseFloat(style.fontSize)
    expect(size).toBeGreaterThanOrEqual(16)
    expect(size).toBeLessThanOrEqual(20)
    expect(parseFloat(style.lineHeight) / size).toBeGreaterThanOrEqual(1.5)
    expect(parseFloat(style.lineHeight) / size).toBeLessThanOrEqual(1.8)
    // la mesure s'applique au texte, pas au bloc de code (il garde la largeur de la section)
    const code = root.querySelector('[data-test="code-block"]').getBoundingClientRect().width
    expect(code).toBeGreaterThanOrEqual(paragraph.getBoundingClientRect().width)
  })
})

/** Largeur (px) d'un texte sur une ligne, dans la police calculée de `el` (letter-spacing compris). */
function textWidth(el, text) {
  const style = getComputedStyle(el)
  const probe = document.createElement('span')
  probe.textContent = text
  Object.assign(probe.style, { position: 'absolute', visibility: 'hidden', whiteSpace: 'pre', font: style.font, letterSpacing: style.letterSpacing })
  el.appendChild(probe)
  const width = probe.getBoundingClientRect().width
  probe.remove()
  return width
}

// Story #158 : l'unité ch suit la police système du navigateur de test ; une police plus étroite que la sienne
// (lettres plus fines que son « 0 ») donnerait plus de caractères par ligne. On SIMULE la police la plus étroite
// admise (rapport largeur moyenne / « 0 » = NARROWEST_TEXT_TO_ZERO_RATIO, via letter-spacing, qui ne change pas ch)
// et la limite de 75 caractères doit tenir.
describe('lesson measure with a narrower system font (story #158)', () => {
  it.each(LANGS)('%s: lines stay within 75 characters with the narrowest admitted font', async (language) => {
    const root = await open('lesson', { width: 1280, language })
    const blocks = [...root.querySelectorAll('[data-test="course-section"] [data-test="markdown"] > :is(p, ul), [data-test="key-takeaways"] li')]
    const paragraph = blocks[0]
    const sample = paragraph.textContent.trim()
    const zero = textWidth(paragraph, '0'.repeat(100)) / 100
    const average = textWidth(paragraph, sample) / sample.length
    // la police du navigateur de test est plus large que la plus étroite admise : la simulation la rétrécit
    expect(average / zero).toBeGreaterThan(NARROWEST_TEXT_TO_ZERO_RATIO)
    const spacing = narrowingLetterSpacing(average, zero)
    for (const block of blocks) block.style.letterSpacing = `${spacing}px`
    const narrowed = textWidth(paragraph, sample) / sample.length
    expect(narrowed / zero).toBeCloseTo(NARROWEST_TEXT_TO_ZERO_RATIO, 1)
    const lengths = blocks.map(longestLine)
    for (const n of lengths) expect(n).toBeLessThanOrEqual(MAX_LINE_CHARACTERS)
    // la simulation produit bien des lignes plus longues qu'avec la police réelle
    expect(Math.max(...lengths)).toBeGreaterThanOrEqual(60)
  })
})

describe('reduced motion (story #150)', () => {
  it.each(['home', 'login', 'roadmap', 'lesson'])('%s: animations and transitions are neutralised under prefers-reduced-motion', async (name) => {
    await cdp().send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'reduce' }] })
    const root = await open(name, { theme: 'dark' })
    const longest = (v) => Math.max(0, ...String(v).split(',').map((x) => (x.trim().endsWith('ms') ? parseFloat(x) / 1000 : parseFloat(x)) || 0))
    for (const el of [root, ...root.querySelectorAll('*')]) {
      const style = getComputedStyle(el)
      expect(longest(style.transitionDuration) * 1000, String(el.className)).toBeLessThanOrEqual(10)
      expect(longest(style.animationDuration) * 1000, String(el.className)).toBeLessThanOrEqual(10)
    }
  })
})
