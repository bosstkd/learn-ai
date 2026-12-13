import { mkdtempSync, readFileSync, readdirSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterEach, describe, expect, it } from 'vitest'
import { parse } from 'vue/compiler-sfc'
import { DEFAULT_LOCALE, SUPPORTED_LOCALES, browserLocale, catalog, missingKeys, resolveLocale, setLocale, t, tn } from '../src/i18n'
// Catalogue des écrans d'administration (chargé à la demande) : ajouté comme dans l'application.
import '../src/adminMessages'
import { learningMessages } from '../src/learningMessages'
import { accountMessages } from '../src/accountMessages'
import { examMessages } from '../src/examMessages'
import { adminMessages } from '../src/adminMessages'
import { styleguideMessages } from '../src/styleguideMessages'
import { dashboardMessages } from '../src/dashboardMessages'
import { accessMessages } from '../src/accessMessages'

// Lettres accentuées ou ligaturées : absentes du catalogue anglais et des gabarits.
const NON_ENGLISH = /[À-ÖØ-öø-ÿŒœ]/
// Noms des langues écrits dans leur propre langue (sélecteur) : identiques dans tous les catalogues.
const ENDONYMS = ['language.name.fr', 'language.name.en']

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
  // Story #117 : `errors.<CODE>` / `success.<CODE>` sont lus d'après le code renvoyé par l'API (codeText) : utilisés
  // si le backend déclare le code (export error-codes.json, contrôlé par scripts/check-locales.mjs).
  const codes = JSON.parse(readFileSync(join(SRC, 'locales', 'error-codes.json'), 'utf8'))
  for (const { code } of codes.errors) keys.add(`errors.${code}`)
  for (const { code } of codes.successes) keys.add(`success.${code}`)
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
    // le gestionnaire « missing » l'a aussi noté : tests/setup.js ferait échouer ce test s'il n'était pas attendu
    expect(missingKeys.splice(0)).toEqual(['en:nope'])
    expect(setLocale('xx')).toBe('en')
  })

  it('switches to French without reloading and sets the lang attribute of the page', () => {
    expect(setLocale('fr')).toBe('fr')
    expect(document.documentElement.lang).toBe('fr')
    expect(t('validation.passwordTooLong', { max: 72 })).toBe('Le mot de passe ne doit pas dépasser 72 caractères.')
    expect(tn('course.sections', 2)).toBe('2 sections')
    // texte demandé dans une autre langue que la langue active (message affiché dans la langue précédente)
    expect(t('language.accountApplied', { name: 'English' }, 'en')).toBe('Your account language was applied: English.')
    setLocale('en')
    expect(document.documentElement.lang).toBe('en')
  })

  it('resolves the language: profile, then local choice, then browser, then English', () => {
    expect(resolveLocale({ profile: 'en', stored: 'fr', browser: 'fr' })).toBe('en')
    expect(resolveLocale({ profile: null, stored: 'fr', browser: 'en' })).toBe('fr')
    expect(resolveLocale({ profile: 'de', stored: null, browser: 'fr' })).toBe('fr')
    expect(resolveLocale({})).toBe('en')
    // story #124 : un choix non enregistré sur le compte est plus récent que le profil
    expect(resolveLocale({ pending: 'fr', profile: 'en', stored: 'fr', browser: 'en' })).toBe('fr')
    expect(resolveLocale({ pending: null, profile: 'en', stored: 'fr' })).toBe('en')
    expect(browserLocale('fr-CA')).toBe('fr')
    expect(browserLocale('FR')).toBe('fr')
    expect(browserLocale('en-GB')).toBe('en')
    expect(browserLocale('de-DE')).toBe('en')
    expect(browserLocale(undefined)).toBe('en')
  })

  it('every catalog has the same keys as the English one', () => {
    const reference = Object.keys(catalog(DEFAULT_LOCALE)).sort()
    for (const locale of SUPPORTED_LOCALES) {
      expect(Object.keys(catalog(locale)).sort(), locale).toEqual(reference)
    }
  })

  it('picks the singular or plural form with tn', () => {
    expect(tn('course.sections', 1)).toBe('1 section')
    expect(tn('course.sections', 4)).toBe('4 sections')
    expect(tn('exam.intro', 3, { threshold: '75%' })).toMatch(/^3 questions · answer at least 75% correctly/)
  })

  it('the English catalog is written in English only', () => {
    for (const [key, text] of Object.entries(catalog('en')).filter(([k]) => !ENDONYMS.includes(k))) {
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
    const known = Object.keys(catalog(DEFAULT_LOCALE))
    expect([...keys].filter((k) => !known.includes(k)).sort(), 'missing keys').toEqual([])
    expect(known.filter((k) => !keys.has(k)).sort(), 'unused keys').toEqual([])
  })

  // Story #114 : le bundle d'entrée est proche de sa limite ; les textes des écrans chargés à la demande vivent dans
  // des catalogues séparés (adminMessages, learningMessages, examMessages, accountMessages), jamais importés par le code d'entrée.
  describe('texts of lazy screens stay out of the entry bundle', () => {
    const LAZY_CATALOGS = { adminMessages, learningMessages, examMessages, accountMessages, styleguideMessages, dashboardMessages, accessMessages }
    // Fonctions pures partagées appelées SEULEMENT par des écrans paresseux (ExamView, FlashcardReviewView), qui
    // importent eux-mêmes le catalogue avant tout appel : le fichier est dans l'entrée, les textes non.
    const RUNTIME_ONLY_USERS = { 'components/statuses.js': ['exam.', 'reviews.'] }
    const rel = (file) => file.slice(SRC.length + 1).replaceAll('\\', '/')

    /** Fichiers de src/ importés STATIQUEMENT depuis main.js (les import() dynamiques sont exclus). */
    function entryClosure() {
      const seen = new Set()
      const pending = [join(SRC, 'main.js')]
      while (pending.length) {
        const file = pending.pop()
        if (seen.has(file)) continue
        seen.add(file)
        const code = readFileSync(file, 'utf8')
        for (const [, spec] of code.matchAll(/^\s*import\s+(?:[^'"()]*?\s+from\s+)?['"](\.{1,2}\/[^'"]+)['"]/gm)) {
          const base = join(file, '..', spec)
          const target = [base, `${base}.js`, `${base}/index.js`].find((f) => {
            try { return readFileSync(f) && true } catch { return false }
          })
          if (target && /\.(js|vue)$/.test(target)) pending.push(target)
        }
      }
      return seen
    }

    it('no file of the entry bundle imports a lazy catalog', () => {
      const closure = [...entryClosure()].map(rel)
      expect(closure).toContain('router/index.js')
      expect(closure).not.toContain('views/CourseView.vue')
      const offenders = closure.filter((f) => Object.keys(LAZY_CATALOGS)
        .some((name) => readFileSync(join(SRC, f), 'utf8').includes(`/${name}'`)))
      expect(offenders).toEqual([])
    })

    it('every file using a key of a lazy catalog imports that catalog', () => {
      const offenders = []
      for (const file of sourceFiles(SRC, ['.js', '.vue']).filter((f) => !/(i18n|Messages)\.js$/.test(f))) {
        const source = readFileSync(file, 'utf8')
        for (const [name, lazy] of Object.entries(LAZY_CATALOGS)) {
          const keys = new Set(Object.keys(lazy.en).map((k) => k.replace(/\.(one|other)$/, '')))
          const used = [...source.matchAll(/(?<![\w.$])tn?\(\s*['"]([^'"]+)['"]/g)].map((m) => m[1]).filter((k) => keys.has(k))
          const allowed = RUNTIME_ONLY_USERS[rel(file)] ?? []
          const unexplained = used.filter((k) => !allowed.some((prefix) => k.startsWith(prefix)))
          if (unexplained.length && !source.includes(`/${name}'`)) offenders.push(`${rel(file)}: ${name} (${unexplained[0]})`)
        }
      }
      expect(offenders).toEqual([])
    })

    // Story #115 : les appels d'API d'administration vivent dans des modules chargés avec l'écran d'administration.
    it('administration API calls stay out of the entry bundle', () => {
      const closure = [...entryClosure()].map(rel)
      expect(closure).toContain('services/api.js')
      const offenders = closure.filter((f) => /services\/admin\w*Api'/.test(readFileSync(join(SRC, f), 'utf8'))
        || /['"`]admin\//.test(readFileSync(join(SRC, f), 'utf8')))
      expect(offenders).toEqual([])
    })

    // Story #126 : le tableau de bord est une page paresseuse : ses textes quittent le catalogue d'entrée.
    it('dashboard texts live in their own lazy catalog, not in the entry catalog', () => {
      const entry = JSON.parse(readFileSync(join(SRC, 'locales', 'en.json'), 'utf8'))
      expect(Object.keys(entry).filter((k) => k.startsWith('dashboard.'))).toEqual([])
      expect(Object.keys(dashboardMessages.en).length).toBeGreaterThan(40)
      expect(Object.keys(dashboardMessages.en).every((k) => k.startsWith('dashboard.'))).toBe(true)
    })

    // Story #158 : marge du bundle d'entrée : la présentation publique (AuthHero) et les écrans d'accès (connexion,
    // inscription, vérification, mots de passe), tous paresseux, ont leurs textes dans un catalogue chargé à la demande.
    it('public presentation and access screen texts live in their own lazy catalog, not in the entry catalog', () => {
      const ACCESS = ['auth.hero.', 'login.', 'register.', 'verify.', 'forgotPassword.', 'resetPassword.', 'changePassword.', 'resend.', 'validation.']
      const entry = JSON.parse(readFileSync(join(SRC, 'locales', 'en.json'), 'utf8'))
      expect(Object.keys(entry).filter((k) => ACCESS.some((p) => k.startsWith(p)))).toEqual([])
      expect(Object.keys(accessMessages.en).every((k) => ACCESS.some((p) => k.startsWith(p)))).toBe(true)
      for (const p of ACCESS) expect(Object.keys(accessMessages.en).some((k) => k.startsWith(p)), p).toBe(true)
      const closure = [...entryClosure()].map(rel)
      for (const lazy of ['components/AuthHero.vue', 'views/LoginView.vue', 'views/RegisterView.vue', 'validation.js']) expect(closure).not.toContain(lazy)
    })

    it('lazy catalogs do not redefine keys of the entry catalog', () => {
      const all = Object.values(LAZY_CATALOGS).flatMap((c) => Object.keys(c.en))
      expect(new Set(all).size).toBe(all.length)
    })
  })
})
