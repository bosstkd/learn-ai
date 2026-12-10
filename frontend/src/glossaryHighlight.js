// Story #60 : mise en évidence des termes du glossaire dans le texte d'un cours (DOM, sans Vue). Les termes viennent
// de la réponse du cours (`course.glossary` : [{id, term, englishForms, frenchTerm, definition}], définition
// ANGLAISE). Règles : formes ANGLAISES seulement (mot entier, casse ignorée, pluriel régulier s/es, espace ou tiret
// indifférents) ; PREMIÈRE occurrence de chaque terme dans la zone (section) ; jamais dans le code, les liens, les
// boutons, les titres, les formules ni un terme déjà mis en évidence. Le texte n'est pas modifié (textContent
// identique : l'ancre de lecture reste valable), chaque occurrence retenue est enveloppée dans
// `<span class="glossary-mark" data-glossary-term="<id>">`.

export const MARK_CLASS = 'glossary-mark'
export const SKIP_SELECTOR = [
  'pre', 'code', 'a', 'button', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'script', 'style', 'textarea', 'input',
  'select', '.katex', '[data-code-block]', '[data-no-glossary]', `.${MARK_CLASS}`
].join(',')

const WORD = '[\\p{L}\\p{N}]'

/** Forme de comparaison d'un terme : minuscules, sans accents, tirets et espaces réduits à une espace. */
export function foldForm(text) {
  return String(text ?? '').normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[\s _-]+/g, ' ').trim()
}

function escapeRegExp(text) {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

/**
 * Prépare la recherche des termes (pur) : `null` si aucun terme. `match(text)` renvoie les occurrences
 * [{start, end, term}] dans `text` (toutes, dans l'ordre ; la forme la plus longue l'emporte).
 */
export function glossaryMatcher(terms) {
  const byForm = new Map()
  for (const term of terms ?? []) {
    if (!term?.id) continue
    for (const form of [term.term, ...(term.englishForms ?? [])]) {
      const folded = foldForm(form)
      if (folded && !byForm.has(folded)) byForm.set(folded, term)
    }
  }
  if (!byForm.size) return null
  const alternatives = [...byForm.keys()]
    .sort((a, b) => b.length - a.length)
    .map((form) => form.split(' ').map(escapeRegExp).join('[\\s\\u00a0-]+'))
  const pattern = `(?<!${WORD})(?:${alternatives.join('|')})(?:es|s)?(?!${WORD})`
  const termOf = (raw) => {
    const folded = foldForm(raw)
    return byForm.get(folded) ?? byForm.get(folded.replace(/s$/, '')) ?? byForm.get(folded.replace(/es$/, '')) ?? null
  }
  return {
    match(text) {
      const found = []
      const regex = new RegExp(pattern, 'giu')
      let m
      while ((m = regex.exec(text)) !== null) {
        const term = termOf(m[0])
        if (term) found.push({ start: m.index, end: m.index + m[0].length, term })
      }
      return found
    }
  }
}

/** Termes déjà mis en évidence dans `root`. */
function highlightedIds(root) {
  return new Set([...root.querySelectorAll(`.${MARK_CLASS}`)].map((el) => el.dataset.glossaryTerm))
}

function markOf(doc, text, term) {
  const span = doc.createElement('span')
  span.className = MARK_CLASS
  span.dataset.glossaryTerm = term.id
  span.dataset.test = `glossary-mark-${term.id}`
  span.setAttribute('tabindex', '0')
  span.setAttribute('role', 'button')
  span.setAttribute('aria-haspopup', 'dialog')
  span.setAttribute('aria-expanded', 'false')
  span.setAttribute('lang', 'en')
  span.textContent = text
  return span
}

/**
 * Met en évidence dans `root` la première occurrence de chaque terme pas encore mis en évidence (idempotent) ;
 * renvoie le nombre de termes ajoutés.
 */
export function highlightGlossary(root, matcher) {
  if (!root || !matcher) return 0
  const doc = root.ownerDocument
  const used = highlightedIds(root)
  const walker = doc.createTreeWalker(root, 4 /* NodeFilter.SHOW_TEXT */, {
    acceptNode: (node) => (node.parentElement?.closest(SKIP_SELECTOR) || !node.nodeValue.trim() ? 2 : 1)
  })
  const nodes = []
  while (walker.nextNode()) nodes.push(walker.currentNode)
  let added = 0
  for (const node of nodes) {
    const text = node.nodeValue
    const kept = matcher.match(text).filter((m) => {
      if (used.has(m.term.id)) return false
      used.add(m.term.id)
      return true
    })
    if (!kept.length) continue
    const fragment = doc.createDocumentFragment()
    let at = 0
    for (const m of kept) {
      if (m.start > at) fragment.appendChild(doc.createTextNode(text.slice(at, m.start)))
      fragment.appendChild(markOf(doc, text.slice(m.start, m.end), m.term))
      at = m.end
    }
    if (at < text.length) fragment.appendChild(doc.createTextNode(text.slice(at)))
    node.parentNode.replaceChild(fragment, node)
    added += kept.length
  }
  return added
}

/** Retire toute mise en évidence de `root` (texte rétabli à l'identique). */
export function clearGlossary(root) {
  if (!root) return
  for (const mark of [...root.querySelectorAll(`.${MARK_CLASS}`)]) {
    const parent = mark.parentNode
    parent.replaceChild(root.ownerDocument.createTextNode(mark.textContent), mark)
    parent.normalize()
  }
}
