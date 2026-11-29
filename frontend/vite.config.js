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
  server: {
    proxy: {
      '/api': 'http://localhost:8080'
    }
  },
  test: {
    environment: 'jsdom',
    include: ['tests/**/*.test.js']
  }
})
