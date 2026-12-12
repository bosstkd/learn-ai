// Story #149 : charte v2 : thème sombre = surcharge des SEULS jetons, fichier partagé à jour, durées <= 300 ms,
// polices (2 familles, WOFF2 latin, swap, budget), icônes SVG locales, aucune ressource externe.
import { describe, expect, it } from 'vitest'
import { existsSync, globSync, readFileSync, readdirSync, statSync } from 'node:fs'
import { join } from 'node:path'
import { readTokens, resolvedTheme, colorTokens, TOKENS_FILE } from '../scripts/designTokens.mjs'
import { SHARED_TOKENS_FILE, sharedTokensText } from '../scripts/export-tokens.mjs'
import { FONT_BUDGET_BYTES } from '../scripts/bundleBudget.mjs'

const FRONTEND = join(import.meta.dirname, '..')
const tokens = readTokens()
const css = readFileSync(TOKENS_FILE, 'utf8')

describe('charte v2 : jetons et thème sombre (story #149)', () => {
  it('extends the tokens: vivid primary, accent, gradients, shadows, radii, durations and a high-contrast type scale', () => {
    for (const name of ['--color-primary', '--color-accent', '--gradient-primary', '--gradient-header', '--gradient-title',
      '--shadow-glow', '--radius-xl', '--duration-fast', '--duration-base', '--duration-slow', '--font-size-3xl',
      '--font-family-heading', '--font-family-mono']) {
      expect(tokens.light.has(name), name).toBe(true)
    }
    const rem = (n) => parseFloat(tokens.light.get(n))
    // échelle à fort contraste : chaque palier au moins 1,2 x le précédent au-dessus du corps de texte
    const scale = ['--font-size-md', '--font-size-lg', '--font-size-xl', '--font-size-2xl', '--font-size-3xl'].map(rem)
    for (let i = 1; i < scale.length; i++) expect(scale[i] / scale[i - 1]).toBeGreaterThanOrEqual(1.2)
  })

  it('the dark theme only overrides tokens, in tokens.css, under [data-theme=dark]', () => {
    expect(tokens.dark.size).toBeGreaterThan(40)
    for (const name of tokens.dark.keys()) expect(tokens.light.has(name), `${name} inconnu du thème clair`).toBe(true)
    // le bloc sombre ne contient que des propriétés personnalisées (et color-scheme)
    const block = /\[data-theme='dark'\]\s*\{([^}]*)\}/.exec(css.replace(/\/\*[\s\S]*?\*\//g, ''))[1]
    const properties = [...block.matchAll(/(^|;)\s*([\w-]+)\s*:/g)].map((m) => m[2])
    expect(properties.filter((p) => !p.startsWith('--') && p !== 'color-scheme')).toEqual([])
    // aucun autre fichier de styles ne connaît le thème
    const others = globSync('src/**/*.{css,vue}', { cwd: FRONTEND }).filter((f) => !f.endsWith('styles/tokens.css'))
    const mentions = others.filter((f) => /data-theme|prefers-color-scheme/.test(readFileSync(join(FRONTEND, f), 'utf8')))
    expect(mentions.filter((f) => !f.endsWith('views/StyleguideView.vue'))).toEqual([])
  })

  it('every literal colour and every composed token is redeclared in the dark theme (nested panels recompute them)', () => {
    for (const [name, value] of tokens.light) {
      if (/^(#|rgba?\()/.test(value)) expect(tokens.dark.has(name), `${name} sans valeur sombre`).toBe(true)
      if (/var\(--(color|gradient|focus)/.test(value)) expect(tokens.dark.has(name), `${name} non redéclaré`).toBe(true)
    }
    const light = colorTokens(resolvedTheme(tokens, 'light'))
    const dark = colorTokens(resolvedTheme(tokens, 'dark'))
    expect(Object.keys(dark).sort()).toEqual(Object.keys(light).sort())
    expect(dark['--color-background']).not.toBe(light['--color-background'])
  })

  // image Docker (RUN_TESTS=true, contexte frontend/ seul) : le fichier du backend n'y est pas ; vérifié en CI et ici
  const sharedShipped = process.env.LEARNAI_TESTS_IN_IMAGE !== '1' || existsSync(SHARED_TOKENS_FILE)
  it.runIf(sharedShipped)('the shared tokens file used by the server (emails) is up to date', () => {
    expect(readFileSync(SHARED_TOKENS_FILE, 'utf8'), 'npm run export:tokens').toBe(sharedTokensText())
  })

  // Story #151 : seule exception, la célébration de la réussite d'un examen (<= 800 ms).
  const CELEBRATION = '--duration-celebration'
  it('every micro-animation lasts at most 300 ms, the exam celebration at most 800 ms', () => {
    const ms = (v) => (v.endsWith('ms') ? parseFloat(v) : parseFloat(v) * 1000)
    for (const name of ['--duration-fast', '--duration-base', '--duration-slow']) expect(ms(tokens.light.get(name))).toBeLessThanOrEqual(300)
    // nulle part ailleurs une durée écrite en dur (transitions et animations passent par les jetons)
    const sources = globSync('src/**/*.{css,vue}', { cwd: FRONTEND }).filter((f) => !f.endsWith('styles/tokens.css'))
    for (const file of sources) {
      const text = readFileSync(join(FRONTEND, file), 'utf8').replace(/@media \(prefers-reduced-motion[\s\S]*?\n\}/g, '')
      for (const m of text.matchAll(/(?:transition|animation)(?:-duration)?\s*:\s*([^;}]+)/g)) {
        for (const d of m[1].matchAll(/(?<![\w-])(\d*\.?\d+)(ms|s)\b/g)) expect(ms(d[0]), `${file} : ${m[0]}`).toBeLessThanOrEqual(300)
      }
    }
    // jetons qui contiennent une durée littérale
    for (const [name, value] of tokens.light) {
      const max = name === CELEBRATION ? 800 : 300
      for (const d of value.matchAll(/(?<![\w-])(\d*\.?\d+)(ms|s)\b/g)) expect(ms(d[0]), name).toBeLessThanOrEqual(max)
    }
    expect(ms(tokens.light.get(CELEBRATION))).toBeGreaterThan(300)
  })
})

describe('polices et icônes (story #149)', () => {
  const faces = [...css.matchAll(/@font-face\s*\{([^}]*)\}/g)].map((m) => m[1])

  it('two self-hosted families at most (headings, code), latin WOFF2 subsets with font-display: swap', () => {
    const families = new Set(faces.map((f) => /font-family:\s*'([^']+)'/.exec(f)[1]))
    expect([...families]).toEqual(['Space Grotesk Variable', 'JetBrains Mono'])
    for (const face of faces) {
      expect(face).toMatch(/font-display:\s*swap/)
      expect(face).toMatch(/unicode-range:\s*U\+0000-00FF/)
      for (const url of face.matchAll(/url\('([^']+)'\)/g)) {
        expect(url[1]).toMatch(/^\.\.\/assets\/fonts\/[\w-]+-latin-[\w-]+\.woff2$/)
      }
    }
    // texte courant : pile système ; titres et code : les polices auto-hébergées en tête de pile
    expect(tokens.light.get('--font-family-base')).toMatch(/^system-ui/)
    expect(tokens.light.get('--font-family-heading')).toMatch(/^'Space Grotesk Variable'/)
    expect(tokens.light.get('--font-family-mono')).toMatch(/^'JetBrains Mono'/)
  })

  it('the shipped fonts fit the budget (<= 120 kB in total)', () => {
    const dir = join(FRONTEND, 'src/assets/fonts')
    const fonts = readdirSync(dir).filter((f) => f.endsWith('.woff2'))
    expect(fonts).toHaveLength(2)
    const total = fonts.reduce((sum, f) => sum + statSync(join(dir, f)).size, 0)
    expect(total).toBeLessThanOrEqual(FONT_BUDGET_BYTES)
    // vrais fichiers WOFF2 (signature « wOF2 »)
    for (const f of fonts) expect(readFileSync(join(dir, f)).subarray(0, 4).toString('latin1')).toBe('wOF2')
  })

  it('no external resource anywhere: no remote URL in the styles, the page shell or the components; no icon font', () => {
    const files = globSync('src/**/*.{css,vue}', { cwd: FRONTEND }).concat('index.html')
    for (const file of files) {
      const text = readFileSync(join(FRONTEND, file), 'utf8')
      expect(text, file).not.toMatch(/url\(\s*['"]?(https?:)?\/\//)
      expect(text, file).not.toMatch(/@import\s+(url\()?['"]?(https?:)?\/\//)
      expect(text, file).not.toMatch(/<link[^>]+href=["'](https?:)?\/\//)
      expect(text, file).not.toMatch(/fonts\.(googleapis|gstatic)|font-awesome|material-icons/i)
    }
  })

  it('icons are local SVG components, decorative and coloured by currentColor', () => {
    const icons = globSync('src/components/icons/*.vue', { cwd: FRONTEND })
    expect(icons.length).toBeGreaterThanOrEqual(8)
    for (const file of icons) {
      const text = readFileSync(join(FRONTEND, file), 'utf8')
      expect(text).toMatch(/<svg class="ui-icon"[^>]*aria-hidden="true"/)
      expect(text).toMatch(/stroke="currentColor"/)
      expect(text).not.toMatch(/(?:fill|stroke|stop-color|color)\s*[=:]\s*["']?#[0-9a-f]{3,6}/i)
    }
    const illustrations = globSync('src/components/illustrations/*.vue', { cwd: FRONTEND }).sort()
    expect(illustrations.map((f) => f.split('/').pop())).toEqual(['IllustrationEmpty.vue', 'IllustrationSuccess.vue', 'IllustrationWelcome.vue'])
    for (const file of illustrations) {
      const text = readFileSync(join(FRONTEND, file), 'utf8')
      expect(text).toMatch(/aria-hidden="true"/)
      expect(text, 'couleurs = jetons (classes), aucune en dur').not.toMatch(/(?:fill|stroke|stop-color|color)\s*[=:]\s*["']?#[0-9a-f]{3,6}|fill="(?!none)/i)
      expect(text.length, 'illustration légère').toBeLessThan(2500)
    }
  })
})
