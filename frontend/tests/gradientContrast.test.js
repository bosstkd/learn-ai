// Story #149 : contraste AA du texte posé sur un DÉGRADÉ, calculé à CHACUNE de ses extrémités, dans les deux thèmes
// (jetons de src/styles/tokens.css). Complété en navigateur réel (tests-browser/Charter.browser.test.js) sur les
// couleurs CALCULÉES des composants.
import { describe, expect, it } from 'vitest'
import { readTokens, resolvedTheme } from '../scripts/designTokens.mjs'
import { AA_TEXT, contrast, gradientStops, parseColor } from '../src/contrast.js'

const tokens = readTokens()

/** Dégradés et textes qui s'y posent : bouton principal, en-têtes, titre détouré (lu sur les fonds de page). */
const PAIRS = [
  { gradient: '--gradient-primary', texts: ['--color-text-inverse'] },
  { gradient: '--gradient-primary-hover', texts: ['--color-text-inverse'] },
  { gradient: '--gradient-header', texts: ['--color-header-text', '--color-header-muted', '--color-header-error'] }
]
const TITLE_BACKGROUNDS = ['--color-surface', '--color-background']

describe.each(['light', 'dark'])('texte sur dégradé, thème %s (story #149)', (theme) => {
  const values = resolvedTheme(tokens, theme)

  it.each(PAIRS)('$gradient : chaque extrémité >= 4,5:1 avec son texte', ({ gradient, texts }) => {
    const stops = gradientStops(values[gradient])
    expect(stops.length, `${gradient} = ${values[gradient]}`).toBeGreaterThanOrEqual(2)
    for (const text of texts) {
      for (const [i, stop] of [[0, stops[0]], [stops.length - 1, stops.at(-1)]]) {
        const ratio = contrast(values[text], stop)
        expect(ratio, `${theme} ${text} sur ${gradient}[${i}] (${values[text]} / ${stop}) = ${ratio.toFixed(2)}`).toBeGreaterThanOrEqual(AA_TEXT)
      }
    }
  })

  it('titre détouré (--gradient-title) : chaque extrémité >= 4,5:1 sur les fonds de page', () => {
    const stops = gradientStops(values['--gradient-title'])
    expect(stops).toHaveLength(2)
    for (const stop of stops) {
      for (const background of TITLE_BACKGROUNDS) {
        const ratio = contrast(stop, values[background])
        expect(ratio, `${theme} ${stop} sur ${background} = ${ratio.toFixed(2)}`).toBeGreaterThanOrEqual(AA_TEXT)
      }
    }
  })

  it('anneau de focus visible (>= 3:1) sur les extrémités des dégradés et sur les fonds', () => {
    for (const stop of gradientStops(values['--gradient-header'])) {
      expect(contrast(values['--color-focus-inverse'], stop)).toBeGreaterThanOrEqual(3)
    }
    for (const background of TITLE_BACKGROUNDS) {
      expect(contrast(values['--color-focus'], values[background])).toBeGreaterThanOrEqual(3)
    }
  })

  it('textes courants AA sur les fonds du thème', () => {
    for (const text of ['--color-text', '--color-text-muted', '--color-primary', '--color-primary-strong', '--color-error']) {
      for (const background of TITLE_BACKGROUNDS) {
        expect(contrast(values[text], values[background]), `${text} / ${background}`).toBeGreaterThanOrEqual(AA_TEXT)
      }
    }
    for (const family of ['primary', 'accent', 'secondary', 'success', 'warning', 'error']) {
      expect(contrast(values[`--color-${family}-strong`], values[`--color-${family}-soft`]), family).toBeGreaterThanOrEqual(AA_TEXT)
    }
    for (const solid of ['--color-primary', '--color-error', '--color-success', '--color-primary-hover']) {
      expect(contrast(values['--color-text-inverse'], values[solid]), solid).toBeGreaterThanOrEqual(AA_TEXT)
    }
  })
})

describe('module de contraste (pur)', () => {
  it('computes the WCAG ratios and reads gradients', () => {
    expect(contrast('#ffffff', '#000000')).toBeCloseTo(21, 5)
    expect(contrast('#777777', '#ffffff')).toBeCloseTo(4.48, 2)
    expect(parseColor('rgba(0, 0, 0, 0.5)')).toEqual({ r: 0, g: 0, b: 0, a: 0.5 })
    expect(contrast('rgba(0, 0, 0, 0.5)', '#ffffff')).toBeGreaterThan(3)
    expect(gradientStops('linear-gradient(135deg, rgb(79, 70, 229), rgb(162, 28, 175))')).toEqual(['rgb(79, 70, 229)', 'rgb(162, 28, 175)'])
    expect(gradientStops('linear-gradient(90deg, #4338ca, #86198f)')).toEqual(['#4338ca', '#86198f'])
  })
})
