// Story #124 : budget du bundle (scripts/bundleBudget.mjs, utilisé par check-bundle.mjs) : la marge de la page de
// cours est surveillée comme celle de l'entrée, et les morceaux partagés (UiBadge, commun à la roadmap paresseuse)
// comptent dans le poids de la page de cours.
import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { ENTRY_BASE_COMPONENTS, baseComponentsMissingBeforeStyles, LAZY_PAGES, LIMITS, MARGIN_WARNING_KB, budget, entitiesTableMarker, staticClosure, staticViewImports } from '../scripts/bundleBudget.mjs'

describe('bundle budget (story #124)', () => {
  it('warns when the course page margin is small (71.1 kB of 72), not only for the entry', () => {
    expect(budget('CourseView', 71.1, LIMITS.courseViewGzipKb, 'load on demand').warning).toMatch(/margin 0\.9 kB below 3 kB/)
    expect(budget('index', 98, LIMITS.entryGzipKb, 'move code').warning).toMatch(/margin 2\.0 kB/)
    expect(budget('CourseView', 62.8, LIMITS.courseViewGzipKb, 'x')).toEqual({})
    expect(budget('CourseView', 72.4, LIMITS.courseViewGzipKb, 'x').error).toBe('CourseView is 72.4 kB gzip (max 72)')
    expect(MARGIN_WARNING_KB).toBe(3)
  })

  it('counts the chunks shared with other lazy pages, never the entry nor dynamic imports', () => {
    const code = {
      'CourseView-aaaaaaaa.js': 'import{a}from"./UiBadge-bbbbbbbb.js";import{b}from"./index-cccccccc.js";const k=()=>import("./katex-dddddddd.js")',
      'UiBadge-bbbbbbbb.js': 'import{c}from"./InlineText-eeeeeeee.js"',
      'InlineText-eeeeeeee.js': '',
      'RoadmapView-ffffffff.js': 'import{a}from"./UiBadge-bbbbbbbb.js"',
      'index-cccccccc.js': '',
      'katex-dddddddd.js': ''
    }
    const files = Object.keys(code)
    expect(staticClosure('CourseView-aaaaaaaa.js', files, (f) => code[f]).sort())
      .toEqual(['CourseView-aaaaaaaa.js', 'InlineText-eeeeeeee.js', 'UiBadge-bbbbbbbb.js'])
  })

  it('check-bundle applies the budget to the course page and to the entry', () => {
    const script = readFileSync(join(__dirname, '..', 'scripts', 'check-bundle.mjs'), 'utf8')
    expect(script).toMatch(/budget\(course, size, LIMITS\.courseViewGzipKb/)
    expect(script).toMatch(/budget\(entry, size, LIMITS\.entryGzipKb/)
    expect(script).toMatch(/staticClosure\(course, files/)
  })

  // Story #125 : le tableau de bord (accueil) n'est plus dans le bundle d'entrée.
  it('finds the pages imported statically by the router, and the real router imports none', () => {
    expect(staticViewImports("import DashboardView from '../views/DashboardView.vue'\nconst X = () => import('../views/X.vue')"))
      .toEqual(['DashboardView'])
    const router = readFileSync(join(__dirname, '../src/router/index.js'), 'utf8')
    expect(staticViewImports(router)).toEqual([])
    expect(LAZY_PAGES).toContain('DashboardView')
    for (const page of LAZY_PAGES) expect(router).toMatch(new RegExp(`import\\(['"]\\.\\./views/${page}\\.vue['"]\\)`))
  })

  // Story #125 : CSS des composants de base avant les feuilles d'écran, même si aucune page n'est dans l'entrée.
  it('keeps the base components imported before the screen styles in main.js', () => {
    const main = readFileSync(join(__dirname, '../src/main.js'), 'utf8')
    expect(baseComponentsMissingBeforeStyles(main)).toEqual([])
    expect(baseComponentsMissingBeforeStyles("import './style.css'\nimport './components/ui/UiCard.vue'"))
      .toEqual(ENTRY_BASE_COMPONENTS)
  })
})

describe('HTML entities table out of the course page (story #138)', () => {
  it('finds the start of the packed table in the generated entities file', () => {
    const source = 'export const htmlDecodeTree = /* #__PURE__ */ decodeTrieDict("' + 'ab'.repeat(40) + '");'
    expect(entitiesTableMarker(source)).toBe('ab'.repeat(32))
    expect(entitiesTableMarker('nothing here')).toBeNull()
    expect(entitiesTableMarker(undefined)).toBeNull()
  })

  it('is checked by check:bundle', () => {
    const script = readFileSync(join(__dirname, '../scripts/check-bundle.mjs'), 'utf8')
    expect(script).toMatch(/embeds the HTML entities table/)
  })
})
