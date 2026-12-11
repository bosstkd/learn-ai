// Story #61 : édition de code Python dans une zone de texte (éditeur intégré de l'exercice). Fonctions PURES : chacune
// reçoit le texte et la sélection {start, end} et renvoie {value, start, end} (nouvelle sélection), ou null si la
// touche garde son comportement normal.

/** Largeur d'un niveau d'indentation (PEP 8). */
export const INDENT = '    '

function lineStart(value, index) {
  return value.lastIndexOf('\n', index - 1) + 1
}

/** Tabulation : 4 espaces au curseur, ou indentation de chaque ligne sélectionnée. */
export function indent(value, start, end) {
  if (start === end || !value.slice(start, end).includes('\n')) {
    return { value: value.slice(0, start) + INDENT + value.slice(end), start: start + INDENT.length, end: start + INDENT.length }
  }
  const first = lineStart(value, start)
  const block = value.slice(first, end)
  const lines = block.split('\n')
  const indented = lines.map((line, i) => (i === lines.length - 1 && line === '' ? line : INDENT + line)).join('\n')
  return { value: value.slice(0, first) + indented + value.slice(end), start: start + INDENT.length, end: end + (indented.length - block.length) }
}

/** Maj+Tab : retire jusqu'à 4 espaces au début de chaque ligne touchée par la sélection. */
export function dedent(value, start, end) {
  const first = lineStart(value, start)
  const block = value.slice(first, end)
  let removedFirst = 0
  const lines = block.split('\n').map((line, i) => {
    const spaces = line.match(/^ {0,4}/)[0].length
    if (i === 0) removedFirst = spaces
    return line.slice(spaces)
  })
  const dedented = lines.join('\n')
  const removed = block.length - dedented.length
  if (!removed) return { value, start, end }
  return {
    value: value.slice(0, first) + dedented + value.slice(end),
    start: Math.max(first, start - removedFirst),
    end: Math.max(first, end - removed),
  }
}

/** Entrée : nouvelle ligne avec l'indentation de la ligne courante, un niveau de plus après « : ». */
export function newline(value, start, end) {
  const first = lineStart(value, start)
  const current = value.slice(first, start)
  let prefix = current.match(/^[ \t]*/)[0]
  if (/:\s*(#.*)?$/.test(current)) prefix += INDENT
  const inserted = '\n' + prefix
  return { value: value.slice(0, start) + inserted + value.slice(end), start: start + inserted.length, end: start + inserted.length }
}

/** Retour arrière dans une indentation (espaces seuls avant le curseur) : revient au niveau précédent. */
export function backspace(value, start, end) {
  if (start !== end) return null
  const before = value.slice(lineStart(value, start), start)
  if (!before.length || /[^ ]/.test(before)) return null
  const remove = before.length % INDENT.length || INDENT.length
  return { value: value.slice(0, start - remove) + value.slice(end), start: start - remove, end: start - remove }
}

/** Nombre de lignes (numérotation de l'éditeur). */
export function lineCount(value) {
  return (value ?? '').split('\n').length
}

/**
 * Touche -> modification (null = comportement normal). `escaped` : l'utilisateur a appuyé sur Échap juste avant, la
 * tabulation sort alors de l'éditeur (pas de piège au clavier, WCAG 2.1.2).
 */
export function editForKey(key, { shiftKey = false, ctrlKey = false, metaKey = false, altKey = false } = {}, value, start, end, escaped = false) {
  if (ctrlKey || metaKey || altKey) return null
  if (key === 'Tab') {
    if (escaped) return null
    return shiftKey ? dedent(value, start, end) : indent(value, start, end)
  }
  if (key === 'Enter' && !shiftKey) return newline(value, start, end)
  if (key === 'Backspace') return backspace(value, start, end)
  return null
}
