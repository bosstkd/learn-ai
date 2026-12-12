// Story #149 : npm run export:tokens — écrit le fichier de jetons PARTAGÉ avec le serveur (emails) :
// backend/src/main/resources/design-tokens.json, d'après src/styles/tokens.css. `--check` : échoue s'il est périmé
// (tests/designTokens.test.js fait le même contrôle).
import { readFileSync, writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'
import { readTokens, sharedTokens } from './designTokens.mjs'

export const SHARED_TOKENS_FILE = join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'backend', 'src', 'main', 'resources', 'design-tokens.json')

export function sharedTokensText() {
  return JSON.stringify(sharedTokens(readTokens()), null, 2) + '\n'
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const text = sharedTokensText()
  if (process.argv.includes('--check')) {
    let current = ''
    try { current = readFileSync(SHARED_TOKENS_FILE, 'utf8') } catch { /* absent */ }
    if (current !== text) {
      console.error('design-tokens.json périmé : lancer « npm run export:tokens » (frontend/) et committer le fichier.')
      process.exit(1)
    }
    console.log('design-tokens.json à jour.')
  } else {
    writeFileSync(SHARED_TOKENS_FILE, text)
    console.log(`Jetons partagés écrits : ${SHARED_TOKENS_FILE}`)
  }
}
