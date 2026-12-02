// Plugin Vite : module virtuel « virtual:markdown-it-katex-rules » = le VRAI @vscode/markdown-it-katex installé
// (même fichier, même version que le rendu), chargé SANS KaTeX : son « require('katex') » reçoit un moteur
// inerte. src/mathDetection.js l'utilise pour savoir si une source contient une formule avant de télécharger
// KaTeX : aucune règle d'analyse n'est recopiée, une mise à jour du plugin s'applique d'elle-même (story #88).
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'

export const VIRTUAL_ID = 'virtual:markdown-it-katex-rules'
const RESOLVED_ID = '\0' + VIRTUAL_ID
const require = createRequire(import.meta.url)

/** Chemin du plugin installé (point d'entrée CommonJS du paquet). */
export function pluginFile() {
  return require.resolve('@vscode/markdown-it-katex')
}

/**
 * Source ESM du module virtuel : le code CommonJS du plugin dans une fonction qui lui fournit « module »,
 * « exports » et un « require » ne connaissant que « katex » (moteur inerte : la détection ne rend rien).
 * Toute autre dépendance fait échouer le build et les tests : il faudrait alors l'ajouter ici.
 */
export function moduleSource(code = readFileSync(pluginFile(), 'utf8')) {
  return `const inertKatex = { renderToString: () => '' }
function load() {
  const module = { exports: {} }
  const exports = module.exports
  const require = (name) => {
    if (name === 'katex') return inertKatex
    throw new Error('@vscode/markdown-it-katex requires an unexpected module: ' + name + ' (see frontend/mathRules.mjs)')
  }
  ;(function (module, exports, require) {
${code}
  })(module, exports, require)
  return module.exports
}
const loaded = load()
const plugin = loaded.default ?? loaded
if (typeof plugin !== 'function') throw new Error('@vscode/markdown-it-katex: plugin function not found')
export const katexPlugin = plugin
export const inertEngine = inertKatex
`
}

export default function mathRulesPlugin() {
  return {
    name: 'learnai-markdown-it-katex-rules',
    resolveId(id) {
      return id === VIRTUAL_ID ? RESOLVED_ID : null
    },
    load(id) {
      return id === RESOLVED_ID ? moduleSource() : null
    }
  }
}
