// Table « bibliothèque système -> paquet » de Chromium pour la distribution courante, tirée du Playwright
// INSTALLÉ (playwright-core/lib/server/registry/nativeDeps.js, celle qu'utilise « npx playwright install-deps ») :
// une nouvelle version de Playwright apporte sa propre table, rien n'est maintenu à la main (story #88).
// Usage : node e2e/browser-deps.mjs <clé Playwright, ex. debian12-x64>  -> JSON { key, lib2package, packages }
// (code 2 si la distribution est inconnue de Playwright). Lu par scripts/e2e-browser-libs.py.
import { createRequire } from 'node:module'
import { dirname, join } from 'node:path'

const require = createRequire(import.meta.url)

export function nativeDeps() {
  const root = dirname(require.resolve('playwright-core/package.json'))
  return require(join(root, 'lib/server/registry/nativeDeps.js')).deps
}

/** Table de Chromium pour une clé Playwright (« debian12-x64 », « ubuntu24.04-arm64 »…), null si inconnue. */
export function chromiumTable(key, deps = nativeDeps()) {
  const entry = deps[key]
  if (!entry || !entry.lib2package) return null
  return { key, lib2package: { ...entry.lib2package }, packages: [...(entry.chromium || [])] }
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const key = process.argv[2]
  const table = key ? chromiumTable(key) : null
  if (!table) {
    console.error(`browser-deps: Playwright has no dependency table for "${key}"`)
    process.exit(2)
  }
  console.log(JSON.stringify(table))
}
