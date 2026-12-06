import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import highlightLanguages from './highlightLanguages.mjs'
import mathRules from './mathRules.mjs'

// BASE_HREF : préfixe d'URL sous lequel l'interface est servie (ex. /test/learn-ai/). Défaut « / ».
function normalizeBase(value) {
  let base = value && value.trim() ? value.trim() : '/'
  if (!base.startsWith('/')) base = `/${base}`
  if (!base.endsWith('/')) base = `${base}/`
  return base
}

const apiProxy = { '/api': process.env.API_PROXY_TARGET || 'http://localhost:8080' }

export default defineConfig(({ command }) => ({
  // Story #115 : en build, @vue/devtools-api (importé par Pinia, inutilisé en production) -> module vide.
  resolve: command === 'build'
    ? { alias: { '@vue/devtools-api': fileURLToPath(new URL('./devtoolsApiStub.mjs', import.meta.url)) } }
    : {},
  base: normalizeBase(process.env.BASE_HREF),
  plugins: [vue(), highlightLanguages(), mathRules()],
  build: {
    rollupOptions: {
      output: {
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
    setupFiles: ['tests/setup.js']
  }
}))
