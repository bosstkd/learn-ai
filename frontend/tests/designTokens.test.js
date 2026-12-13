// Story #149 : charte v2 : thème sombre = surcharge des SEULS jetons, fichier partagé à jour, durées <= 300 ms,
// polices (2 familles, WOFF2 latin, swap, budget), icônes SVG locales, aucune ressource externe.
import { describe, expect, it } from 'vitest'
import { globSync, readFileSync, readdirSync, statSync } from 'node:fs'
import { join } from 'node:path'
import { readTokens, resolvedTheme, colorTokens, TOKENS_FILE, animationDurationProblems, longAnimationExceptions, durationMs } from '../scripts/designTokens.mjs'
import { SHARED_TOKENS_FILE, sharedTokensText } from '../scripts/export-tokens.mjs'
import { FONT_BUDGET_BYTES } from '../scripts/bundleBudget.mjs'
import { MAX_LINE_CHARACTERS, NARROWEST_TEXT_TO_ZERO_RATIO, measureInCh, narrowingLetterSpacing, worstCaseLineCharacters } from '../scripts/readingMeasure.mjs'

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

  // story #155 : aussi dans l'image (RUN_TESTS=true, contexte racine : le fichier du backend y est copié)
  it('the shared tokens file used by the server (emails) is up to date', () => {
    expect(readFileSync(SHARED_TOKENS_FILE, 'utf8'), 'npm run export:tokens').toBe(sharedTokensText())
  })

  // Story #151 / #158 : la célébration de la réussite d'un examen est une exception DÉCLARÉE (@long-animation dans
  // tokens.css, justification + plafond) ; toute nouvelle animation longue doit l'être de la même façon.
  it('every micro-animation lasts at most 300 ms; longer ones are declared, justified exceptions (story #158)', () => {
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
    // jetons : seules les exceptions déclarées dépassent 300 ms, chacune sous son plafond
    expect(animationDurationProblems(css)).toEqual([])
    const exceptions = longAnimationExceptions(css)
    expect(exceptions.map((e) => e.token)).toEqual(['--duration-celebration'])
    expect(exceptions[0].maxMs).toBe(800)
    expect(ms(tokens.light.get('--duration-celebration'))).toBeGreaterThan(300)
  })

  describe('the 300 ms rule refuses an undeclared or badly declared long animation (story #158)', () => {
    const REASON = 'A long enough justification explaining why this animation must exceed 300 ms.'
    const sheet = (declarations, comment = '') => `:root, [data-theme='light'] {\n  /* ${comment} */\n  ${declarations}\n}\n[data-theme='dark'] { }`

    it('parses durations', () => {
      expect(durationMs('720ms')).toBe(720)
      expect(durationMs('0.3s')).toBe(300)
      expect(durationMs('fast')).toBeNaN()
    })

    it('accepts short durations and a declared exception under its max', () => {
      expect(animationDurationProblems(sheet('--duration-a: 200ms; --duration-b: 0.3s;'))).toEqual([])
      expect(animationDurationProblems(sheet('--duration-long: 600ms;', `@long-animation --duration-long max=700ms reason="${REASON}"`))).toEqual([])
    })

    it('refuses a new long animation without exception, even inside a composed token', () => {
      expect(animationDurationProblems(sheet('--duration-intro: 450ms;'))).toEqual(['--duration-intro: 450ms exceeds 300 ms without a declared @long-animation exception'])
      expect(animationDurationProblems(sheet('--animation-intro: intro 1s ease both;'))).toHaveLength(1)
    })

    it('refuses a value above the exception max, a missing reason, an excessive max, a duplicate or an unused exception', () => {
      expect(animationDurationProblems(sheet('--duration-long: 900ms;', `@long-animation --duration-long max=800ms reason="${REASON}"`)))
        .toEqual(['--duration-long: 900ms exceeds its exception max (800 ms)'])
      expect(animationDurationProblems(sheet('--duration-long: 600ms;', '@long-animation --duration-long max=800ms reason="looks nice"')))
        .toEqual(['--duration-long: exception needs a reason of at least 40 characters'])
      expect(animationDurationProblems(sheet('--duration-long: 600ms;', `@long-animation --duration-long max=2s reason="${REASON}"`))[0]).toMatch(/max must be between/)
      const twice = `@long-animation --duration-long max=800ms reason="${REASON}" @long-animation --duration-long max=800ms reason="${REASON}"`
      expect(animationDurationProblems(sheet('--duration-long: 600ms;', twice))).toEqual(['--duration-long: exception declared twice'])
      expect(animationDurationProblems(sheet('--duration-long: 200ms;', `@long-animation --duration-long max=800ms reason="${REASON}"`)))
        .toEqual(['--duration-long: unused @long-animation exception (no duration above 300 ms)'])
    })
  })
})

// Story #158 : la mesure en ch dépend de la police système ; elle est bornée pour la police la plus étroite admise.
describe('lesson measure independent of the system font (story #158)', () => {
  it('the lesson measure holds at most 75 characters per line even with the narrowest admitted font', () => {
    const measure = measureInCh(tokens.light.get('--layout-measure'))
    expect(measure).toBeGreaterThan(0)
    expect(worstCaseLineCharacters(measure)).toBeLessThanOrEqual(MAX_LINE_CHARACTERS)
    // pas trop étroite pour autant : environ 60 caractères avec une police système courante (rapport ~0,85)
    expect(measure / 0.85).toBeGreaterThanOrEqual(58)
  })

  it('pure helpers', () => {
    expect(measureInCh('56ch')).toBe(56)
    expect(measureInCh('30em')).toBeNaN()
    // l'ancienne mesure (56ch) aurait pu donner 84 caractères avec une police étroite
    expect(worstCaseLineCharacters(56)).toBe(84)
    expect(worstCaseLineCharacters(52)).toBe(78)
    expect(worstCaseLineCharacters(50)).toBe(75)
    expect(narrowingLetterSpacing(8, 10)).toBeCloseTo(NARROWEST_TEXT_TO_ZERO_RATIO * 10 - 8)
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
