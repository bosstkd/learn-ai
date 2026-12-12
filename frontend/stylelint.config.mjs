// Story #120 : règle de lint de style de la charte (npm run lint:style, CI + devpilot-verify).
// Story #122 : TOUS les écrans sont migrés : la règle couvre chaque feuille de src/ (hors tokens.css) et chaque
// composant .vue (vues, composants, composants de base ui/) : AUCUNE couleur ni taille codée en dur. Couleurs (hex,
// nommées, rgb()/hsl()…) et longueurs (px, rem, em…) n'existent que dans src/styles/tokens.css ; les écrans écrivent
// var(--…). Tolérés : 0, %, fr, vw/vh, durées, nombres sans unité (opacité, flex), mots-clés (transparent,
// currentColor, inherit), largeurs des requêtes média (px : var() y est impossible). Les attributs style="" des
// gabarits sont contrôlés aussi (postcss-html). Un nouvel écran est couvert d'office (tests/styleLint.test.js).
// Story #149 : charte v2 : couleurs littérales interdites partout hors de tokens.css (seule source, thème sombre
// compris) ; la CI (job frontend) et devpilot-verify.sh échouent à la moindre violation.

/** Fichiers soumis à la règle (relatifs à frontend/). */
export const CHARTER_FILES = [
  'src/style.css',
  'src/styles/base.css',
  'src/styles/shared.css',
  'src/styles/screens/*.css',
  'src/App.vue',
  'src/components/**/*.vue',
  'src/views/*.vue',
  // Story #149 : la page d'accueil HTML aussi (script anti-flash du thème : aucun style en ligne n'y est admis en dur)
  'index.html'
]

/** Unités de longueur interdites hors de tokens.css. */
const LENGTH_UNITS = ['px', 'rem', 'em', 'ex', 'ch', 'pt', 'pc', 'cm', 'mm', 'in', 'q', 'vmin', 'vmax', 'lh', 'rlh']

export default {
  overrides: [{ files: ['**/*.vue', '**/*.html'], customSyntax: 'postcss-html' }],
  rules: {
    'color-no-hex': [true, { message: 'Couleur en dur interdite : utiliser une variable de src/styles/tokens.css' }],
    'color-named': ['never', { message: 'Couleur nommée interdite : utiliser une variable de src/styles/tokens.css' }],
    'function-disallowed-list': [
      ['rgb', 'rgba', 'hsl', 'hsla', 'hwb', 'lab', 'lch', 'oklab', 'oklch', 'color', 'color-mix'],
      { message: 'Couleur en dur interdite : utiliser une variable de src/styles/tokens.css' }
    ],
    'unit-disallowed-list': [LENGTH_UNITS, {
      ignoreMediaFeatureNames: { px: ['width', 'max-width', 'min-width'] },
      message: 'Taille en dur interdite : utiliser une variable de src/styles/tokens.css'
    }],
    'declaration-property-value-allowed-list': [{
      'font-size': ['/^var\\(/', 'inherit', '/^calc\\(.*var\\(/'],
      'font-weight': ['/^var\\(/', 'inherit', 'normal'],
      'font-family': ['/^var\\(/', 'inherit'],
      'line-height': ['/^var\\(/', 'inherit', 'normal', '1']
    }, { message: 'Valeur hors charte : utiliser une variable de src/styles/tokens.css' }]
  }
}
