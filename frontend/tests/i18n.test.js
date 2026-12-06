import { mkdtempSync, readFileSync, readdirSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterEach, describe, expect, it } from 'vitest'
import { parse } from 'vue/compiler-sfc'
import { DEFAULT_LOCALE, messages, setLocale, t, tn } from '../src/i18n'
// Catalogue des écrans d'administration (chargé à la demande) : ajouté comme dans l'application.
import '../src/adminMessages'

// Lettres accentuées ou ligaturées : absentes d'une interface en anglais.
const NON_ENGLISH = /[À-ÖØ-öø-ÿŒœ]/

const SRC = join(__dirname, '../src')

function sourceFiles(dir, extensions) {
  return readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    const path = join(dir, e.name)
    return e.isDirectory() ? sourceFiles(path, extensions) : extensions.some((x) => e.name.endsWith(x)) ? [path] : []
  })
}

function vueFiles(dir) {
  return sourceFiles(dir, ['.vue'])
}

// Types de nœuds de l'AST des gabarits (@vue/compiler-core, NodeTypes).
const ELEMENT = 1
const TEXT = 2
const INTERPOLATION = 5
const ATTRIBUTE = 6
const DIRECTIVE = 7
// Attributs statiques lus par l'utilisateur (ou une aide technique) : leur texte doit venir du catalogue.
const TEXT_ATTRIBUTES = ['placeholder', 'title', 'aria-label', 'alt', 'label']
const LETTER = /\p{L}/u
// Chaîne littérale d'une expression de gabarit ressemblant à une phrase (une lettre et un espace).
const STRING_LITERAL = /(['"`])((?:\\.|(?!\1)[^\\])*)\1/g

/**
 * Exceptions explicites (fichier relatif à src/ -> textes autorisés). Vide : même la marque passe par t().
 * N'ajouter ici qu'un texte qui ne doit jamais être traduit.
 */
const HARD_CODED_TEXT_EXCEPTIONS = {}

/** Textes en dur d'un gabarit .vue : nœuds texte, attributs textuels statiques, phrases littérales des expressions. */
function hardCodedTexts(file) {
  const { descriptor } = parse(readFileSync(file, 'utf8'), { filename: file })
  const found = []
  const inExpression = (expression, where) => {
    for (const [, , literal] of expression.matchAll(STRING_LITERAL)) {
      const text = literal.replace(/\$\{[^}]*\}/g, '') // code interpolé d'un gabarit `...${x}...`
      if (LETTER.test(text) && /\s/.test(text)) found.push(`${where}: ${literal}`)
    }
  }
  const visit = (node) => {
    if (node.type === TEXT && LETTER.test(node.content)) found.push(`text: ${node.content.trim()}`)
    if (node.type === INTERPOLATION) inExpression(node.content.content, 'interpolation')
    if (node.type === ELEMENT) {
      for (const prop of node.props) {
        if (prop.type === ATTRIBUTE && TEXT_ATTRIBUTES.includes(prop.name) && LETTER.test(prop.value?.content ?? '')) {
          found.push(`${prop.name}: ${prop.value.content}`)
        }
        if (prop.type === DIRECTIVE && prop.exp) inExpression(prop.exp.content, `v-${prop.name}`)
      }
    }
    node.children?.forEach(visit)
  }
  if (descriptor.template) visit(descriptor.template.ast)
  return found
}

/** Clés utilisées par le code : t('clé') et tn('clé', n) (=> clé.one et clé.other), toujours littérales. */
function usedKeys() {
  const keys = new Set()
  const dynamic = []
  // i18n.js est exclu : il définit t/tn (appels non littéraux) et en donne des exemples dans ses commentaires.
  for (const file of sourceFiles(SRC, ['.js', '.vue']).filter((f) => !f.endsWith('i18n.js'))) {
    const source = readFileSync(file, 'utf8')
    for (const [, fn, quote, key] of source.matchAll(/(?<![\w.$])(tn?)\(\s*(?:(['"])([^'"]*)\2)?/g)) {
      if (quote === undefined) {
        dynamic.push(`${file}: ${fn}(…)`)
      } else if (fn === 'tn') {
        keys.add(`${key}.one`)
        keys.add(`${key}.other`)
      } else {
        keys.add(key)
      }
    }
  }
  return { keys, dynamic }
}

describe('i18n', () => {
  afterEach(() => setLocale(DEFAULT_LOCALE))

  it('translates a key and fills its parameters', () => {
    expect(t('validation.passwordTooLong', { max: 72 })).toBe('Password must not exceed 72 characters.')
    expect(t('exam.answerRequired')).toBe('Please answer every question.')
  })

  it('fails loudly on a missing key and ignores an unknown locale', () => {
    expect(() => t('nope')).toThrow('Missing translation: nope')
    expect(setLocale('xx')).toBe('en')
  })

  it('every catalog has the same keys as the English one', () => {
    const reference = Object.keys(messages[DEFAULT_LOCALE]).sort()
    for (const [locale, catalog] of Object.entries(messages)) {
      expect(Object.keys(catalog).sort(), locale).toEqual(reference)
    }
  })

  it('picks the singular or plural form with tn', () => {
    expect(tn('course.sections', 1)).toBe('1 section')
    expect(tn('course.sections', 4)).toBe('4 sections')
    expect(tn('exam.intro', 3, { threshold: 75 })).toMatch(/^3 questions · answer at least 75% correctly/)
  })

  it('the English catalog is written in English only', () => {
    for (const [key, text] of Object.entries(messages.en)) {
      expect(NON_ENGLISH.test(text), key).toBe(false)
    }
  })

  it('no template of the interface mixes in another language', () => {
    const files = vueFiles(join(__dirname, '../src'))
    expect(files.length).toBeGreaterThan(5)
    for (const file of files) {
      const template = readFileSync(file, 'utf8').match(/<template>([\s\S]*)<\/template>/)?.[1] ?? ''
      const text = template.replace(/<!--[\s\S]*?-->/g, '')
      expect(NON_ENGLISH.test(text), file).toBe(false)
    }
  })

  it('no template of the interface contains hard-coded text: every visible text goes through t()', () => {
    const files = vueFiles(SRC)
    expect(files.length).toBeGreaterThan(5)
    const offenders = {}
    for (const file of files) {
      const name = file.slice(SRC.length + 1).replaceAll('\\', '/')
      const allowed = HARD_CODED_TEXT_EXCEPTIONS[name] ?? []
      const texts = hardCodedTexts(file).filter((text) => !allowed.includes(text))
      if (texts.length) offenders[name] = texts
    }
    expect(offenders).toEqual({})
  })

  it('the template check detects text, textual attributes and phrases in expressions', () => {
    const dir = mkdtempSync(join(tmpdir(), 'i18n-'))
    const file = join(dir, 'Sample.vue')
    writeFileSync(file, `<template>
  <div title="Some tip" aria-label="x1" data-test="ok">
    Hello · {{ t('a.b') }} → ✓ —
    <input placeholder="Type here" :title="t('a.b')" />
    <img alt="" />
    <span>{{ busy ? 'Saving now…' : 'step--locked' }}</span>
  </div>
</template>`)
    expect(hardCodedTexts(file)).toEqual([
      'title: Some tip', 'aria-label: x1', 'text: Hello ·', 'placeholder: Type here', 'interpolation: Saving now…'
    ])
  })

  it('every key used by the code exists in the English catalog, and every catalog key is used', () => {
    const { keys, dynamic } = usedKeys()
    expect(dynamic, 'keys must be literal').toEqual([])
    const catalog = Object.keys(messages[DEFAULT_LOCALE])
    expect([...keys].filter((k) => !catalog.includes(k)).sort(), 'missing keys').toEqual([])
    expect(catalog.filter((k) => !keys.has(k)).sort(), 'unused keys').toEqual([])
  })
})
