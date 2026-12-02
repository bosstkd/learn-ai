// Détection des formules SANS KaTeX : mêmes règles d'analyse que @vscode/markdown-it-katex (délimiteurs $…$,
// $$…$$ en ligne et blocs $$) branchées sur un markdown-it léger, mais sans rendu. Le code (en ligne, blocs
// délimités ou indentés) et les « $ » échappés sont donc ignorés comme au rendu, et un prix (« $5 and $10 »)
// n'est pas une formule : KaTeX n'est téléchargé que si le rendu l'utiliserait vraiment (story #82).
// Toute évolution du plugin doit être reportée ici : tests/markdown.test.js compare les deux sur un corpus.
import MarkdownIt from 'markdown-it'

const isWhitespace = (c) => /^\s$/u.test(c)
const isWordCharacterOrNumber = (c) => /^[\w\d]$/u.test(c)

function inlineDelim(src, pos) {
  const prev = src[pos - 1]
  const next = src[pos + 1]
  return {
    canOpen: prev !== '$' && prev !== '\\' && (prev === undefined || isWhitespace(prev) || !isWordCharacterOrNumber(prev)),
    canClose: next !== '$' && (next === undefined || isWhitespace(next) || !isWordCharacterOrNumber(next))
  }
}

// Position du prochain délimiteur non échappé (nombre pair de « \ » devant), -1 sinon.
function closing(src, delimiter, from) {
  let match = from
  while ((match = src.indexOf(delimiter, match)) !== -1) {
    let pos = match - 1
    while (src[pos] === '\\') pos -= 1
    if ((match - pos) % 2 === 1) return match
    match += delimiter.length
  }
  return -1
}

function literal(state, silent, text, pos) {
  if (!silent) state.pending += text
  state.pos = pos
  return true
}

function inlineMath(state, silent) {
  const src = state.src
  if (src[state.pos] !== '$') return false
  if (!inlineDelim(src, state.pos).canOpen) return literal(state, silent, '$', state.pos + 1)
  const start = state.pos + 1
  const match = closing(src, '$', start)
  if (match === -1) return literal(state, silent, '$', start)
  if (match === start) return literal(state, silent, '$$', start + 1)
  if (!inlineDelim(src, match).canClose) return literal(state, silent, '$', start)
  if (!silent) state.push('math_inline', 'math', 0)
  state.pos = match + 1
  return true
}

const blockDelim = (src, pos) => src[pos] === '$' && src[pos - 1] !== '$' && src[pos - 1] !== '\\'
  && src[pos + 1] === '$' && src[pos + 2] !== '$'

function inlineMathBlock(state, silent) {
  const src = state.src
  if (src.slice(state.pos, state.pos + 2) !== '$$') return false
  if (!blockDelim(src, state.pos)) return literal(state, silent, '$$', state.pos + 2)
  const start = state.pos + 2
  const match = closing(src, '$$', start)
  if (match === -1) return literal(state, silent, '$$', start)
  if (match === start) return literal(state, silent, '$$$$', start + 2)
  if (!blockDelim(src, match)) return literal(state, silent, '$$', start)
  if (!silent) state.push('math_block', 'math', 0)
  state.pos = match + 2
  return true
}

// Bloc « $$ » en début de ligne : le plugin le rend comme formule, même sans « $$ » de fin.
function blockMath(state, start, end, silent) {
  const pos = state.bMarks[start] + state.tShift[start]
  const max = state.eMarks[start]
  if (pos + 2 > max || state.src.slice(pos, pos + 2) !== '$$') return false
  const firstLine = state.src.slice(pos + 2, max)
  const ends = [...firstLine.matchAll(/\$\$/g)]
  if (ends.length > 1) return false
  if (silent) return true
  state.line = start + 1
  state.push('math_block', 'math', 0).map = [start, state.line]
  return true
}

const detector = new MarkdownIt({ html: false })
detector.inline.ruler.after('escape', 'math_inline', inlineMath)
detector.inline.ruler.after('escape', 'math_inline_block', inlineMathBlock)
detector.block.ruler.after('blockquote', 'math_block', blockMath, { alt: ['paragraph', 'reference', 'blockquote', 'list'] })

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
