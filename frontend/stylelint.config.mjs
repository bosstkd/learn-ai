// Story #120 : règle de lint de style de la charte (npm run lint:style, CI + devpilot-verify).
// Sur les fichiers MIGRÉS vers la charte (CHARTER_FILES : feuilles de src/styles/ hors tokens.css, composants de base
// src/components/ui/, écrans d'accès, positionnement, roadmap, lecture de cours et points clés) : AUCUNE couleur ni
// taille codée en dur. Couleurs (hex, nommées, rgb()/hsl()…) et longueurs (px, rem, em…) n'existent que dans
// src/styles/tokens.css ; les écrans écrivent var(--…). Tolérés : 0, %, fr, vw/vh, durées, nombres sans unité
// (opacité, flex), mots-clés (transparent, currentColor, inherit), largeurs des requêtes média (px : var() y est
// impossible). Les attributs style="" des gabarits sont contrôlés aussi (postcss-html).
// Un écran migré à son tour : l'ajouter à CHARTER_FILES (tests/styleLint.test.js vérifie la liste).

/** Fichiers soumis à la règle (relatifs à frontend/). */
export const CHARTER_FILES = [
  'src/styles/base.css',
  'src/styles/shared.css',
  'src/styles/screens/*.css',
  'src/components/ui/*.vue',
  'src/App.vue',
  'src/components/LanguageSwitcher.vue',
  // accès : inscription, connexion, vérification de l'email
  'src/views/RegisterView.vue',
  'src/views/LoginView.vue',
  'src/views/VerifyEmailView.vue',
  'src/components/ResendVerification.vue',
  // questionnaire de positionnement
  'src/views/PlacementView.vue',
  'src/components/PlacementResult.vue',
  // roadmap
  'src/views/RoadmapView.vue',
  'src/components/RoadmapStep.vue',
  // lecture de cours et points clés
  'src/views/CourseView.vue',
  'src/views/CourseTakeawaysView.vue',
  'src/components/KeyTakeaways.vue',
  'src/components/MarkdownContent.vue',
  'src/components/CodeBlock.vue',
  'src/components/SectionRecall.vue',
  'src/components/RecallQuizQuestion.vue',
  'src/components/InlineText.vue',
  'src/components/EnglishContentBadge.vue'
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
