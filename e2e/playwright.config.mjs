// Test navigateur de bout en bout (Chromium) : pile Docker complète (Nginx HTTPS) ou pile locale sans Docker
// (scripts/e2e.sh ; E2E_BASE_URL fourni par le script).
// Story #116 : deux projets, « desktop » (1280 px) et « mobile » (375 px) ; chaque scénario tourne dans les deux,
// sauf ceux qui se limitent explicitement au desktop (mesure de performance, copie).
import { defineConfig, devices } from '@playwright/test'

export default defineConfig({
  testDir: './tests',
  timeout: 60_000,
  retries: 0,
  workers: 1,
  reporter: [['list']],
  // Story #120 : captures de référence versionnées (captures.mjs), un fichier par écran, langue et projet.
  snapshotPathTemplate: '{testDir}/__screenshots__/{arg}{ext}',
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'https://localhost',
    ignoreHTTPSErrors: true, // certificat autosigné de la recette
    trace: 'retain-on-failure',
    locale: 'en-US' // langue du navigateur par défaut (le sélecteur de langue est testé à part)
  },
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'], viewport: { width: 1280, height: 800 } } },
    { name: 'mobile', use: { ...devices['Desktop Chrome'], viewport: { width: 375, height: 812 }, isMobile: true, hasTouch: true } }
  ]
})
