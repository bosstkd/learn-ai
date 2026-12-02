// Détection des formules SANS KaTeX : le vrai plugin @vscode/markdown-it-katex (module virtuel généré par
// frontend/mathRules.mjs, avec un moteur KaTeX inerte) est branché sur un markdown-it identique au rendu, puis on
// cherche ses jetons de formule. Les règles d'analyse sont donc celles du plugin installé, sans copie : le code
// (en ligne, blocs délimités ou indentés), les « $ » échappés et les prix (« $5 and $10 ») sont traités comme au
// rendu, et KaTeX n'est téléchargé que si le rendu l'utiliserait vraiment (stories #82, #88).
import MarkdownIt from 'markdown-it'
import { katexPlugin, inertEngine } from 'virtual:markdown-it-katex-rules'

/** Options du plugin, communes au rendu (src/markdown.js) et à la détection. */
export const KATEX_OPTIONS = Object.freeze({ throwOnError: false })

const detector = new MarkdownIt({ html: false, linkify: true, typographer: false })
  .use(katexPlugin, { ...KATEX_OPTIONS, katex: inertEngine })

const isMath = (token) => token.type.startsWith('math_') || (token.children || []).some(isMath)

let lastSource = null
let lastResult = false

/** Vrai si le rendu de la source avec KaTeX contiendrait au moins une formule. */
export function containsMath(source) {
  const text = String(source || '')
  if (text === lastSource) return lastResult
  lastResult = text.includes('$') && detector.parse(text, {}).some(isMath)
  lastSource = text
  return lastResult
}
