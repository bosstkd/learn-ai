// Story #124 : les classes des feuilles COMMUNES (src/styles/shared.css) servent encore : chaque classe qu'elles
// définissent apparaît dans un gabarit, une liaison :class ou une chaîne du code (classe produite dynamiquement :
// préfixe d'une chaîne gabarit `x--${…}`), sauf les classes posées par une bibliothèque. Les anciennes classes des
// écrans d'avant la charte (.card, .field, .error, .notice…) sont retirées et ne reviennent pas.
import { describe, expect, it } from 'vitest'
import { globSync, readFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const FRONTEND = join(dirname(fileURLToPath(import.meta.url)), '..')
const read = (file) => readFileSync(join(FRONTEND, file), 'utf8')
/** Classes posées par une bibliothèque (vue-router, KaTeX), jamais écrites dans nos sources. */
const LIBRARY_CLASSES = ['router-link-active', 'katex-display']
const RETIRED = ['card', 'field', 'error', 'notice', 'switch', 'secondary', 'secondary-button', 'retry-button', 'nav-button', 'admin-control', 'admin-json', 'progress-bar', 'progress-bar-fill']

function sources() {
  return globSync('src/**/*.{vue,js}', { cwd: FRONTEND })
    .map((file) => read(file).replace(/<style[\s\S]*?<\/style>/g, '').replace(/^\s*(\/\/|\*).*$/gm, ''))
}

/** Mots des chaînes du code (gabarits compris) et préfixes des chaînes gabarits dynamiques. */
function usedClasses() {
  const words = new Set()
  const prefixes = new Set()
  for (const code of sources()) {
    for (const quote of ['"', "'", '`']) {
      for (const m of code.matchAll(new RegExp(`${quote}([^${quote}\\n]*)${quote}`, 'g'))) {
        for (const word of m[1].split(/[^\w-]+/)) if (word) words.add(word)
        for (const p of m[1].matchAll(/([a-zA-Z][\w-]*-)\$\{/g)) prefixes.add(p[1])
      }
    }
  }
  return { words, prefixes }
}

function classesOf(sheet) {
  const css = read(sheet).replace(/\/\*[\s\S]*?\*\//g, '').replace(/url\([^)]*\)/g, '')
  return [...new Set([...css.matchAll(/\.(-?[a-zA-Z_][\w-]*)/g)].map((m) => m[1]))]
}

/** Classes écrites dans les attributs class="…" et les liaisons :class des gabarits. */
function templateClasses() {
  const found = new Set()
  for (const code of sources()) {
    for (const m of code.matchAll(/(?<![\w:-])class="([^"]*)"/g)) {
      for (const word of m[1].split(/\s+/)) if (word) found.add(word)
    }
    // liaison :class : seules ses chaînes sont des classes (les expressions ${…} d'une chaîne gabarit n'en sont pas)
    for (const m of code.matchAll(/:class="([^"]*)"/g)) {
      for (const s of m[1].replace(/\$\{[^}]*\}/g, '').matchAll(/(['`])([^'`]*)\1/g)) {
        for (const word of s[2].split(/\s+/)) if (word) found.add(word)
      }
    }
  }
  return found
}

describe('shared style sheet (story #124)', () => {
  it('every class of shared.css is used by a screen or a component', () => {
    const { words, prefixes } = usedClasses()
    const orphans = classesOf('src/styles/shared.css')
      .filter((name) => !LIBRARY_CLASSES.includes(name) && !words.has(name) && ![...prefixes].some((p) => name.startsWith(p)))
    expect(orphans).toEqual([])
  })

  it('the classes of the screens before the charter are gone from the style sheets and the templates', () => {
    const sheets = globSync('src/**/*.css', { cwd: FRONTEND }).concat(globSync('src/**/*.vue', { cwd: FRONTEND }))
    for (const sheet of sheets) {
      const css = (sheet.endsWith('.vue') ? (read(sheet).match(/<style[\s\S]*?<\/style>/g) ?? []).join('\n') : read(sheet))
        .replace(/\/\*[\s\S]*?\*\//g, '')
      for (const name of RETIRED) expect(css, `${sheet} .${name}`).not.toMatch(new RegExp(`\\.${name}(?![\\w-])`))
    }
    const used = templateClasses()
    expect(RETIRED.filter((name) => used.has(name))).toEqual([])
  })

  it('detects an orphan class (the check is not blind)', () => {
    const { words } = usedClasses()
    expect(words.has('language-banner--applied')).toBe(true)
    expect(words.has('definitely-unused-class-name')).toBe(false)
  })
})
