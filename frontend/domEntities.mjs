// Story #138 : remplace, POUR markdown-it SEULEMENT (plugin `markdownItEntities` de vite.config.js), le paquet
// « entities » dont markdown-it n'utilise que `decodeHTMLStrict` sur UNE référence nommée « &nom; ». Sa table de
// décodage (~13 kB gzip) pesait sur la page de cours ; le navigateur connaît déjà toutes les entités HTML : on lui
// fait décoder la référence dans un <textarea> détaché (RCDATA : aucun balisage interprété, rien n'est exécuté).
// Équivalence avec le vrai `decodeHTMLStrict` vérifiée par tests/domEntities.test.js.
import { fileURLToPath } from 'node:url'

/** Chemin absolu de src/domEntities.js (fonction : sous Vitest, import.meta.url n'est pas toujours un fichier). */
export function stubFile() {
  const url = new URL('./src/domEntities.js', import.meta.url)
  return url.protocol === 'file:' ? fileURLToPath(url) : decodeURIComponent(url.pathname)
}

/** Plugin Vite : « entities » importé par markdown-it -> src/domEntities.js (autres importateurs inchangés). */
export function markdownItEntities() {
  return {
    name: 'learnai-markdown-it-entities',
    enforce: 'pre',
    resolveId(source, importer) {
      if (source === 'entities' && importer && /[\\/]markdown-it[\\/]/.test(importer)) return stubFile()
      return null
    }
  }
}
