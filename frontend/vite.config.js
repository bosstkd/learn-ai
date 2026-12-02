import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// BASE_HREF : préfixe d'URL sous lequel l'interface est servie (ex. /test/learn-ai/). Défaut « / ».
function normalizeBase(value) {
  let base = value && value.trim() ? value.trim() : '/'
  if (!base.startsWith('/')) base = `/${base}`
  if (!base.endsWith('/')) base = `${base}/`
  return base
}

export default defineConfig({
  base: normalizeBase(process.env.BASE_HREF),
  plugins: [vue()],
  build: {
    rollupOptions: {
      output: {
        // KaTeX (JS) dans un morceau nommé, chargé seulement par une section qui contient une formule.
        manualChunks(id) {
          if (/node_modules\/(katex|@vscode\/markdown-it-katex)\//.test(id)) return 'katex'
        }
      }
    }
  },
  server: {
    proxy: {
      '/api': 'http://localhost:8080'
    }
  },
  test: {
    environment: 'jsdom',
    include: ['tests/**/*.test.js'],
    // Cookie CSRF déjà posé (comme après la première réponse de l'API) : pas d'appel GET /api/auth/csrf imprévu.
    setupFiles: ['tests/setup.js']
  }
})
