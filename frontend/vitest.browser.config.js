// Tests de mise en page dans un VRAI navigateur (mode navigateur de Vitest, fournisseur Playwright, Chromium
// headless) : `npm run test:browser`, lancé par scripts/browser-tests.sh (navigateur + bibliothèques sans sudo),
// devpilot-verify.sh et la CI. Les tests jsdom restent dans vite.config.js (`npm test`).
import { defineConfig } from 'vitest/config'
import viteConfig from './vite.config.js'

// Même configuration Vite (plugins, base) ; options de test propres (pas de fusion : les listes s'ajouteraient).
// vite.config.js est une fonction (alias propre au build, story #115) : configuration de « serve ».
const { test: _jsdomTests, ...vite } = viteConfig({ command: 'serve', mode: 'test' })

export default defineConfig({
  ...vite,
  // pré-optimisées d'emblée : sinon Vite recharge le test à leur découverte (page complète, story #53)
  // story #110 : aussi les langages highlight.js (pages examen/flashcards : rendu Markdown chargé à la demande),
  // sinon le rechargement à froid interrompt les tests de mise en page suivants
  optimizeDeps: {
    ...vite.optimizeDeps,
    include: [...(vite.optimizeDeps?.include ?? []), 'vue-router', 'pinia', 'highlight.js/lib/core', 'highlight.js/lib/languages/*']
  },
  test: {
    include: ['tests-browser/**/*.browser.test.js'],
    browser: {
      enabled: true,
      provider: 'playwright',
      headless: true,
      screenshotFailures: false,
      // fenêtre plus large que la plus grande largeur testée : l'iframe des tests n'est jamais réduite
      viewport: { width: 1280, height: 900 },
      instances: [{
        browser: 'chromium',
        context: { viewport: { width: 1400, height: 1000 }, permissions: ['clipboard-read', 'clipboard-write'] }
      }]
    }
  }
})
