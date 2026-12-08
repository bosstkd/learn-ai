// Story #118 : contrôle ESLint de l'internationalisation (npm run lint:i18n, CI + devpilot-verify).
// - @intlify/vue-i18n/no-raw-text : aucun texte d'interface écrit en dur dans les gabarits (nœuds texte, attributs
//   lus par l'utilisateur) ni dans les chaînes passées aux gabarits ; seuls les symboles typographiques (flèches,
//   séparateurs, coches) sont tolérés ;
// - @intlify/vue-i18n/no-missing-keys : toute clé t('…') littérale existe dans les catalogues (src/locales/**).
// Périmètre : TOUS les écrans routés de l'apprenant (vues et composants), administration comprise (déjà traduite).
// Complète tests/i18n.test.js (même règle « aucun texte en dur » + clés inutilisées, tn() et catalogues paresseux).
import vueI18n from '@intlify/eslint-plugin-vue-i18n'
import vueParser from 'vue-eslint-parser'

/** Symboles affichés tels quels (pas du texte à traduire) : ponctuation, flèches, séparateurs, coches, chiffres. */
const SYMBOLS = '^[\\s\\d.,:;!?()\\[\\]{}/|·•—–\\-+×*#%=<>←→↑↓✓✔✗⏱…«»"\'’]*$'

export default [
  { ignores: ['dist/**', 'node_modules/**', 'tests/**', 'tests-browser/**', 'scripts/**', '*.config.js', '*.mjs'] },
  ...vueI18n.configs['flat/base'],
  {
    files: ['src/**/*.vue', 'src/**/*.js'],
    languageOptions: {
      parser: vueParser,
      ecmaVersion: 'latest',
      sourceType: 'module'
    },
    settings: {
      'vue-i18n': {
        // catalogues PLATS (clés « écran.texte ») : un fichier par langue, à la racine et par écran paresseux
        localeDir: [
          { pattern: './src/locales/{en,fr}.json', localeKey: 'file' },
          { pattern: './src/locales/*/{en,fr}.json', localeKey: 'file' }
        ],
        messageSyntaxVersion: '^9.0.0'
      }
    },
    rules: {
      '@intlify/vue-i18n/no-raw-text': ['error', {
        attributes: { '/.+/': ['title', 'aria-label', 'aria-description', 'placeholder', 'alt', 'label'] },
        ignorePattern: SYMBOLS
      }],
      '@intlify/vue-i18n/no-missing-keys': 'error'
    }
  }
]
