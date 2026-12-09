// Story #132 : révision des flashcards dans la langue affichée. Une carte garde UN identifiant ; au changement de
// langue, seuls ses TEXTES (recto, verso, explication, titre du cours) sont remplacés : ordre, carte affichée, face
// retournée, notes, état SM-2 et intervalles restent ceux de la séance. Fonctions pures.

const TEXT_FIELDS = ['courseTitle', 'front', 'back', 'explanation']

/** Cartes de la séance avec les textes relus (`texts` = [{id, courseTitle, front, back, explanation}]). */
export function withCardTexts(cards, texts) {
  const byId = new Map((texts ?? []).map((c) => [c.id, c]))
  return (cards ?? []).map((card) => {
    const text = byId.get(card.id)
    if (!text) return card
    const next = { ...card }
    for (const f of TEXT_FIELDS) if (f in text) next[f] = text[f]
    return next
  })
}

/**
 * Rapport de langue d'une carte ajoutée à la séance (carte à répéter renvoyée par la notation) : champs en repli
 * réunis, langue du plus récent.
 */
export function mergeLocalization(base, extra) {
  if (!extra) return base ?? null
  if (!base) return extra
  const fallbackFields = [...new Set([...(base.fallbackFields ?? []), ...(extra.fallbackFields ?? [])])]
  return { ...base, ...extra, fallbackFields, fallback: fallbackFields.length > 0 }
}

/** Identifiants distincts des cartes de la séance (relecture des textes). */
export function cardIds(cards) {
  return [...new Set((cards ?? []).map((c) => c.id))]
}
