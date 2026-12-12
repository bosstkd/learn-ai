import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import highlightLanguages from './highlightLanguages.mjs'
import mathRules from './mathRules.mjs'
import { markdownItEntities } from './domEntities.mjs'
import { styleguideEnabled } from './styleguideFlag.mjs'

// BASE_HREF : préfixe d'URL sous lequel l'interface est servie (ex. /test/learn-ai/). Défaut « / ».
function normalizeBase(value) {
  let base = value && value.trim() ? value.trim() : '/'
  if (!base.startsWith('/')) base = `/${base}`
  if (!base.endsWith('/')) base = `${base}/`
  return base
}

const apiProxy = { '/api': process.env.API_PROXY_TARGET || 'http://localhost:8080' }

// Story #116/#122 : build « runtime » de vue-i18n 11 (sans compilateur de messages ni `new Function`) ; src/i18n.js
// transforme chaque texte en fonction de message (`{nom}`). Partout (dev, tests, build) pour un comportement identique.
const VUE_I18N_RUNTIME = fileURLToPath(new URL('./node_modules/vue-i18n/dist/vue-i18n.runtime.esm-bundler.js', import.meta.url))

export default defineConfig(({ command }) => ({
  // Story #115 : en build, @vue/devtools-api (importé par Pinia, inutilisé en production) -> module vide.
  resolve: {
    alias: {
      'vue-i18n': VUE_I18N_RUNTIME,
      ...(command === 'build' ? { '@vue/devtools-api': fileURLToPath(new URL('./devtoolsApiStub.mjs', import.meta.url)) } : {})
    }
  },
  // Options de compilation de vue-i18n : API de composition seule, pas d'outils de développement en production.
  define: {
    __VUE_I18N_FULL_INSTALL__: false,
    __VUE_I18N_LEGACY_API__: false,
    __INTLIFY_PROD_DEVTOOLS__: false,
    __INTLIFY_JIT_COMPILATION__: false,
    __INTLIFY_DROP_MESSAGE_COMPILER__: true,
    // Story #119 : /styleguide seulement en dev, sous Vitest et dans un build STYLEGUIDE=true (styleguideFlag.mjs).
    __LEARNAI_STYLEGUIDE__: JSON.stringify(styleguideEnabled(command))
  },
  base: normalizeBase(process.env.BASE_HREF),
  plugins: [vue(), highlightLanguages(), mathRules(), markdownItEntities()],
  build: {
    rollupOptions: {
      output: {
        // Story #149 : polices de la charte (src/assets/fonts/) dans assets/fonts/ : budget (check-bundle.mjs) et
        // cache immutable dédié (nginx/locations.conf). Les polices de KaTeX restent avec leur feuille, à la demande.
        assetFileNames(asset) {
          const names = [...(asset.originalFileNames ?? []), ...(asset.names ?? []), asset.name ?? '']
          if (names.some((n) => /(space-grotesk|jetbrains-mono)-latin-[\w-]+\.woff2$/.test(n))) return 'assets/fonts/[name]-[hash][extname]'
          return 'assets/[name]-[hash][extname]'
        },
        // KaTeX (JS) dans un morceau nommé, chargé seulement par une section qui contient une formule.
        manualChunks(id) {
          // Assistants CommonJS de Rollup (partagés par highlight.js, markdown-it et KaTeX) : morceau à part, sinon
          // ils atterrissent dans « katex » et la page de cours importe KaTeX statiquement.
          if (id.includes('commonjsHelpers')) return 'commonjs-helpers'
          if (/node_modules\/(katex|@vscode\/markdown-it-katex)\//.test(id)) return 'katex'
        }
      }
    }
  },
  // Développement (npm run dev) et aperçu du build (vite preview, utilisé par le test navigateur local
  // scripts/e2e.sh) : /api relayé vers le backend (API_PROXY_TARGET, défaut http://localhost:8080).
  server: { proxy: apiProxy },
  preview: { proxy: apiProxy },
  test: {
    environment: 'jsdom',
    include: ['tests/**/*.test.js'],
    // Cookie CSRF déjà posé (comme après la première réponse de l'API) : pas d'appel GET /api/auth/csrf imprévu.
    setupFiles: ['tests/setup.js'],
    // Story #159 : marge pour une machine saturée (CI, devpilot-verify en parallèle de Maven) : le test le plus lent
    // mesuré au calme prend ~1 s une fois les écrans préchauffés (tests/warmUp.js) ; 5 s par défaut ne laissaient
    // pas assez de marge. Vérifié par tests/warmUp.test.js.
    testTimeout: 15_000,
    hookTimeout: 30_000
  }
}))
