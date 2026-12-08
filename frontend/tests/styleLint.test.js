// Story #120 : règle de lint de style de la charte (stylelint.config.mjs, npm run lint:style) : les fichiers des
// écrans migrés n'ont aucune couleur ni taille codée en dur ; la règle détecte bien les valeurs en dur (feuille, bloc
// <style> d'un composant, attribut style="" d'un gabarit) ; la liste couvre tous les écrans refondus.
import { describe, expect, it } from 'vitest'
import { mkdtempSync, writeFileSync, rmSync, readFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { globSync } from 'node:fs'
import { CHARTER_FILES } from '../stylelint.config.mjs'
import { lintCharter } from '../scripts/lint-style.mjs'

const FRONTEND = join(dirname(fileURLToPath(import.meta.url)), '..')

describe('charter style lint (story #120)', () => {
  it('finds no hard-coded colour or size in the migrated screens', async () => {
    const { errors, files } = await lintCharter()
    expect(errors).toEqual([])
    expect(files).toBeGreaterThan(55)
  }, 30_000)

  it('covers every screen (story #122), each entry matching at least one file', () => {
    for (const pattern of CHARTER_FILES) expect(globSync(pattern, { cwd: FRONTEND }), pattern).not.toEqual([])
    const covered = new Set(CHARTER_FILES.flatMap((pattern) => globSync(pattern, { cwd: FRONTEND })))
    const all = [...globSync('src/**/*.vue', { cwd: FRONTEND }), ...globSync('src/**/*.css', { cwd: FRONTEND })]
    // la feuille des tokens est la seule source des valeurs : jamais contrôlée ; tout le reste l'est
    expect(all.filter((file) => !covered.has(file)).sort()).toEqual(['src/styles/tokens.css'])
    for (const screen of ['ExamView', 'DashboardView', 'FlashcardReviewView', 'ProfileView', 'AdminView', 'AdminContentView']) {
      expect(covered.has(`src/views/${screen}.vue`), screen).toBe(true)
    }
  })

  // Story #122 : les écrans utilisent les boutons de la charte (UiButton) ; seuls restent natifs des boutons au rôle
  // particulier, stylés par variables : copie d'un bloc de code, sélecteur de langue, liens d'action de la barre du
  // haut et du bandeau de langue, sommaire de la page de cours.
  it('every button of the screens is a UiButton, apart from a few listed special buttons', () => {
    const NATIVE_BUTTONS = { 'src/components/CodeBlock.vue': 1, 'src/components/LanguageSwitcher.vue': 1, 'src/App.vue': 3, 'src/views/CourseView.vue': 1 }
    const found = {}
    for (const file of globSync('src/{views,components}/*.vue', { cwd: FRONTEND }).concat('src/App.vue')) {
      const count = (readFileSync(join(FRONTEND, file), 'utf8').match(/<button\b/g) ?? []).length
      if (count) found[file] = count
    }
    expect(found).toEqual(NATIVE_BUTTONS)
  })

  // Story #124 : les champs passent par UiField (liste déroulante, zone de texte, code) ; seul reste natif le sélecteur
  // de roadmap (hors formulaire, sans libellé visible propre à la charte) ; plus de classe .admin-control.
  it('every select and textarea of the screens is a UiField, apart from the roadmap selector', () => {
    const found = {}
    for (const file of globSync('src/{views,components}/*.vue', { cwd: FRONTEND }).concat('src/App.vue')) {
      const count = (readFileSync(join(FRONTEND, file), 'utf8').match(/<(select|textarea)\b/g) ?? []).length
      if (count) found[file] = count
    }
    expect(found).toEqual({ 'src/views/RoadmapView.vue': 1 })
    const sources = globSync('src/**/*.{vue,css}', { cwd: FRONTEND }).map((file) => readFileSync(join(FRONTEND, file), 'utf8'))
    expect(sources.filter((code) => code.includes('admin-control'))).toEqual([])
  })

  it('the migrated screens style sheets are imported after the tokens, before the legacy rules', () => {
    const style = readFileSync(join(FRONTEND, 'src', 'style.css'), 'utf8')
    const imports = [...style.matchAll(/@import '([^']+)'/g)].map((m) => m[1])
    expect(imports.slice(0, 3)).toEqual(['./styles/tokens.css', './styles/base.css', './styles/shared.css'])
    for (const screen of ['access', 'placement', 'roadmap', 'course', 'exam', 'flashcards', 'dashboard', 'account', 'admin']) {
      expect(imports).toContain(`./styles/screens/${screen}.css`)
    }
    // story #122 : plus aucune règle « en dur » d'écran non migré dans style.css (seulement des @import)
    expect(style.replace(/\/\*[\s\S]*?\*\//g, '').replace(/@import '[^']+';/g, '').trim()).toBe('')
  })

  it('reports hard-coded colours and sizes in a style sheet, a component style block and a style attribute', async () => {
    const dir = mkdtempSync(join(tmpdir(), 'charter-lint-'))
    try {
      writeFileSync(join(dir, 'bad.css'), '.a { color: #ff0000; margin: 12px; }\n.b { background: rgb(0, 0, 0); font-size: 1.2rem; }\n.c { color: red; }\n')
      writeFileSync(join(dir, 'Bad.vue'), '<template>\n  <p style="color: #123456">x</p>\n</template>\n\n<style>\n.d { padding: 3px; }\n</style>\n')
      writeFileSync(join(dir, 'good.css'), '.e { color: var(--color-text); margin: var(--space-2) 0; width: 50%; transition: var(--transition-fast); }\n'
        + '@media (max-width: 600px) { .e { padding: 0; } }\n')
      const { errors } = await lintCharter(['bad.css', 'Bad.vue', 'good.css'], dir)
      const where = errors.map((e) => e.split(' ')[0])
      expect(where.filter((w) => w.startsWith('bad.css'))).toHaveLength(6)
      expect(where.filter((w) => w.startsWith('Bad.vue'))).toHaveLength(2)
      expect(where.filter((w) => w.startsWith('good.css'))).toEqual([])
      expect(errors.join('\n')).toContain('tokens.css')
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  }, 30_000)
})
