// Story #142 (pur) : filtrage de l'écran Glossaire. La liste complète est lue une fois (GET glossary) puis filtrée
// dans le navigateur, en ANGLAIS comme en FRANÇAIS (terme, formes anglaises, équivalent français), sans tenir compte
// de la casse, des accents ni des tirets ; ordre : terme exact, puis début de terme, puis terme contenu (ordre de la
// liste conservé à égalité).

/** Forme de comparaison : minuscules, sans accents, tirets/espaces multiples réduits. */
export function foldTerm(text) {
  return String(text ?? '')
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/[-_’']/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
}

function formsOf(term) {
  return [term.term, ...(term.englishForms ?? []), term.frenchTerm].filter(Boolean).map(foldTerm)
}

function rankOf(term, q) {
  let best = Infinity
  for (const form of formsOf(term)) {
    if (form === q || form === q.replace(/s$/, '')) best = Math.min(best, 0)
    else if (form.startsWith(q)) best = Math.min(best, 1)
    else if (form.includes(q)) best = Math.min(best, 2)
  }
  return best
}

/** Termes de `terms` qui correspondent à `query` (vide => tous, dans l'ordre reçu). */
export function filterGlossary(terms, query) {
  const list = terms ?? []
  const q = foldTerm(query)
  if (!q) return list
  return list
    .map((term, index) => ({ term, index, rank: rankOf(term, q) }))
    .filter((x) => x.rank !== Infinity)
    .sort((a, b) => a.rank - b.rank || a.index - b.index)
    .map((x) => x.term)
}
