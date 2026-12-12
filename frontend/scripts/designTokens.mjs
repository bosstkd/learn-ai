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
