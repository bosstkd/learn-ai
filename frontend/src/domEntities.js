// Story #138 : `decodeHTMLStrict` du paquet « entities » pour markdown-it, sans sa table (voir frontend/domEntities.mjs).
// markdown-it ne l'appelle qu'avec une référence « &nom; » ; toute autre entrée est rendue telle quelle.
const NAMED = /^&[a-z][a-z0-9]{1,31};$/i
// Repli sans DOM (rendu hors navigateur) : les références les plus courantes.
const BASIC = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ' }
let area = null

/** Référence nommée décodée, ou `text` inchangé si elle n'existe pas (pur, sauf le <textarea> réutilisé). */
export function decodeHTMLStrict(text) {
  if (typeof text !== 'string' || !NAMED.test(text)) return text
  if (typeof document === 'undefined') return BASIC[text.slice(1, -1)] ?? text
  area ??= document.createElement('textarea')
  area.innerHTML = text
  const decoded = area.value
  // Une entité décode en 1 ou 2 points de code. Un préfixe historique sans « ; » (« &ampfoo; » -> « &foo; ») laisse
  // au moins un caractère du nom et le « ; » : 3 points de code ou plus => ce n'est pas une référence stricte.
  if (decoded === text || [...decoded].length > 2) return text
  return decoded
}
