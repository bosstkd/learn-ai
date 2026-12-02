// Test navigateur de bout en bout (Chromium) : pile Docker complète (Nginx HTTPS) ou pile locale sans Docker
// (scripts/e2e.sh ; E2E_BASE_URL fourni par le script).
import { defineConfig, devices } from '@playwright/test'

export default defineConfig({
  testDir: './tests',
  timeout: 60_000,
  retries: 0,
  workers: 1,
  reporter: [['list']],
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'https://localhost',
    ignoreHTTPSErrors: true, // certificat autosigné de la recette
    trace: 'retain-on-failure'
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }]
})
