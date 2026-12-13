// Story #149 : lecture PURE de src/styles/tokens.css : jetons du thème clair (:root) et surcharges du thème sombre
// ([data-theme='dark']), résolution des var(). Utilisé par l'export partagé (scripts/export-tokens.mjs, emails du
// serveur), les tests de contraste (tests/gradientContrast.test.js) et les tests de la charte (tests/designTokens.test.js).
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'

export const TOKENS_FILE = join(dirname(fileURLToPath(import.meta.url)), '..', 'src', 'styles', 'tokens.css')

function stripComments(css) {
  return css.replace(/\/\*[\s\S]*?\*\//g, '')
}

/** Déclarations `--nom: valeur;` du premier bloc dont le sélecteur vaut `selector`. */
function blockDeclarations(css, selector) {
  const clean = stripComments(css)
  const re = /([^{}]+)\{([^{}]*)\}/g
  let m
  while ((m = re.exec(clean))) {
    if (m[1].trim() !== selector) continue
    const tokens = new Map()
    for (const d of m[2].matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)) tokens.set(d[1], d[2].trim())
    return tokens
  }
  return new Map()
}

/** {light: Map, dark: Map (surcharges seules)} depuis le texte de tokens.css. */
export function parseTokens(css) {
  return { light: blockDeclarations(css, ":root, [data-theme='light']"), dark: blockDeclarations(css, "[data-theme='dark']") }
}

export function readTokens(file = TOKENS_FILE) {
  return parseTokens(readFileSync(file, 'utf8'))
}

/** Jetons effectifs d'un thème (clair + surcharges). */
export function themeTokens(tokens, theme) {
  return theme === 'dark' ? new Map([...tokens.light, ...tokens.dark]) : new Map(tokens.light)
}

/** Valeur d'un jeton, var() résolues récursivement (valeur de repli de var() prise si le jeton n'existe pas). */
export function resolveToken(map, name, seen = new Set()) {
  if (seen.has(name)) throw new Error(`Jeton circulaire : ${name}`)
  const value = map.get(name)
  if (value === undefined) return undefined
  return resolveValue(map, value, new Set([...seen, name]))
}

export function resolveValue(map, value, seen = new Set()) {
  let out = value
  for (let i = 0; i < 20 && out.includes('var('); i++) {
    out = out.replace(/var\(\s*(--[\w-]+)\s*(?:,\s*([^()]*))?\)/g, (_, ref, fallback) => {
      const resolved = resolveToken(map, ref, seen)
      return resolved ?? fallback ?? ''
    })
  }
  return out
}

/** Tous les jetons d'un thème, résolus. */
export function resolvedTheme(tokens, theme) {
  const map = themeTokens(tokens, theme)
  return Object.fromEntries([...map.keys()].map((name) => [name, resolveToken(map, name)]))
}

/** Jetons « couleur » (valeur résolue = une couleur simple) : ceux que le serveur réutilise. */
export function colorTokens(resolved) {
  return Object.fromEntries(Object.entries(resolved)
    .filter(([name, value]) => name.startsWith('--color-') && /^(#[0-9a-f]{3,8}|rgba?\([^)]*\))$/i.test(value)))
}

/**
 * Fichier partagé avec le serveur (emails) : couleurs, dégradés, familles de polices, rayons des deux thèmes.
 * Clés sans le préfixe « -- ». Déterministe (clés triées).
 */
export function sharedTokens(tokens) {
  const pick = (theme) => {
    const resolved = resolvedTheme(tokens, theme)
    const out = {}
    for (const [name, value] of Object.entries(resolved).sort(([a], [b]) => a.localeCompare(b))) {
      const keep = name in colorTokens(resolved) || name.startsWith('--gradient-') || name.startsWith('--font-family-')
        || name.startsWith('--radius-')
      if (keep) out[name.slice(2)] = value
    }
    return out
  }
  return {
    format: 'learnai-design-tokens/1',
    source: 'frontend/src/styles/tokens.css',
    themes: { light: pick('light'), dark: pick('dark') }
  }
}

// Story #158 : règle des 300 ms. Toute micro-animation dure au plus MICRO_ANIMATION_MAX_MS ; une animation plus
// longue n'est admise que si son jeton de durée est déclaré EXCEPTION, dans un commentaire de tokens.css :
//   @long-animation --nom-du-jeton max=800ms reason="justification (au moins LONG_ANIMATION_MIN_REASON caractères)"
// avec un plafond absolu LONG_ANIMATION_CAP_MS. Exception inutile (jeton absent ou <= 300 ms) ou en double = refusée.
export const MICRO_ANIMATION_MAX_MS = 300
export const LONG_ANIMATION_CAP_MS = 1000
export const LONG_ANIMATION_MIN_REASON = 40

/** Durée CSS (« 720ms », « 0.3s ») en millisecondes, NaN si ce n'en est pas une. */
export function durationMs(value) {
  const m = /^\s*(\d*\.?\d+)(ms|s)\s*$/.exec(String(value))
  if (!m) return NaN
  return m[2] === 'ms' ? parseFloat(m[1]) : parseFloat(m[1]) * 1000
}

/** Exceptions déclarées dans les commentaires de tokens.css : [{token, maxMs, reason}]. */
export function longAnimationExceptions(css) {
  const out = []
  for (const comment of css.matchAll(/\/\*([\s\S]*?)\*\//g)) {
    for (const m of comment[1].matchAll(/@long-animation\s+(--[\w-]+)\s+max=(\S+)\s+reason="([^"]*)"/g)) {
      out.push({ token: m[1], maxMs: durationMs(m[2]), reason: m[3].replace(/\s+/g, ' ').trim() })
    }
  }
  return out
}

/** Problèmes de la règle des 300 ms dans le texte de tokens.css (vide = conforme). */
export function animationDurationProblems(css) {
  const { light, dark } = parseTokens(css)
  const exceptions = longAnimationExceptions(css)
  const problems = []
  const byToken = new Map()
  for (const e of exceptions) {
    if (byToken.has(e.token)) problems.push(`${e.token}: exception declared twice`)
    byToken.set(e.token, e)
    if (!(e.maxMs > MICRO_ANIMATION_MAX_MS) || e.maxMs > LONG_ANIMATION_CAP_MS) {
      problems.push(`${e.token}: exception max must be between ${MICRO_ANIMATION_MAX_MS} and ${LONG_ANIMATION_CAP_MS} ms`)
    }
    if (e.reason.length < LONG_ANIMATION_MIN_REASON) problems.push(`${e.token}: exception needs a reason of at least ${LONG_ANIMATION_MIN_REASON} characters`)
  }
  const used = new Set()
  for (const map of [light, dark]) {
    for (const [name, value] of map) {
      for (const d of value.matchAll(/(?<![\w-])(\d*\.?\d+)(ms|s)\b/g)) {
        const ms = durationMs(d[0])
        if (ms <= MICRO_ANIMATION_MAX_MS) continue
        const exception = byToken.get(name)
        if (!exception) problems.push(`${name}: ${d[0]} exceeds ${MICRO_ANIMATION_MAX_MS} ms without a declared @long-animation exception`)
        else {
          used.add(name)
          if (ms > exception.maxMs) problems.push(`${name}: ${d[0]} exceeds its exception max (${exception.maxMs} ms)`)
        }
      }
    }
  }
  for (const e of exceptions) if (!used.has(e.token)) problems.push(`${e.token}: unused @long-animation exception (no duration above ${MICRO_ANIMATION_MAX_MS} ms)`)
  return problems
}
