// Pseudo-langue allongée (story #119) : chaque texte de l'interface accentué, encadré « ⟦ … ⟧ » et allongé d'AU MOINS
// 40 % (mots de remplissage « ẋẋẋẋẋ » séparés par des espaces), pour vérifier que les libellés passent à la ligne sans
// troncature ni chevauchement ni défilement horizontal (test Playwright e2e/tests/styleguide.spec.mjs à 375 px), comme
// le ferait une traduction plus longue que l'anglais. Les paramètres {nom} restent intacts.
// Activable EN TEST seulement : utilisée par la page de référence /styleguide (route absente des builds de
// production, voir src/router/index.js) via ?lang=pseudo ou son bouton « Pseudo-language ». Ce module n'est jamais
// importé par le bundle d'entrée.
import { deriveLocale, i18n, setLocale } from './i18n'

/** Code de la pseudo-langue (convention : en-XA = anglais allongé et accentué). */
export const PSEUDO_LOCALE = 'en-XA'
/** Allongement minimal de chaque texte. */
export const PSEUDO_EXPANSION = 0.4

const ACCENTS = {
  a: 'à', b: 'ƀ', c: 'ç', d: 'ð', e: 'é', f: 'ƒ', g: 'ĝ', h: 'ĥ', i: 'î', j: 'ĵ', k: 'ķ', l: 'ļ', m: 'ɱ', n: 'ñ',
  o: 'ô', p: 'þ', q: 'ǫ', r: 'ŕ', s: 'š', t: 'ţ', u: 'û', v: 'ṽ', w: 'ŵ', x: 'ẋ', y: 'ý', z: 'ž',
  A: 'Å', B: 'Ɓ', C: 'Ç', D: 'Ð', E: 'É', F: 'Ƒ', G: 'Ĝ', H: 'Ĥ', I: 'Î', J: 'Ĵ', K: 'Ķ', L: 'Ļ', M: 'Ṁ', N: 'Ñ',
  O: 'Ö', P: 'Þ', Q: 'Ǫ', R: 'Ŕ', S: 'Š', T: 'Ţ', U: 'Û', V: 'Ṽ', W: 'Ŵ', X: 'Ẋ', Y: 'Ý', Z: 'Ž'
}
const PARAM = /^\{\w+\}$/
const FILLER = 'ẋẋẋẋẋ'

/** Texte pseudo-localisé (pur) : accentué, encadré, allongé d'au moins `expansion` (hors paramètres {nom}). */
export function pseudoText(text, expansion = PSEUDO_EXPANSION) {
  const source = String(text)
  const parts = source.split(/(\{\w+\})/)
  const visible = parts.filter((p) => !PARAM.test(p)).join('')
  if (!visible.trim()) return source
  const accented = parts.map((p) => (PARAM.test(p) ? p : [...p].map((c) => ACCENTS[c] ?? c).join(''))).join('')
  const extra = Math.ceil(visible.length * expansion)
  let padding = ''
  while (padding.length < extra) padding += (padding ? ' ' : '') + FILLER
  return `⟦${accented} ${padding}⟧`
}

/** Catalogue plat pseudo-localisé (pur). */
export function pseudoCatalog(messages) {
  return Object.fromEntries(Object.entries(messages).map(([key, text]) => [key, pseudoText(text)]))
}

/**
 * Active la pseudo-langue : textes anglais chargés (entrée + écrans déjà importés), transformés ; story #123 : langue
 * DÉRIVÉE (i18n.js deriveLocale), les textes d'un écran importé ensuite sont transformés à leur arrivée.
 */
export function enablePseudoLocale() {
  deriveLocale(PSEUDO_LOCALE, pseudoCatalog)
  i18n.global.locale.value = PSEUDO_LOCALE
  if (typeof document !== 'undefined') document.documentElement.lang = PSEUDO_LOCALE
  return PSEUDO_LOCALE
}

export function isPseudoLocale() {
  return i18n.global.locale.value === PSEUDO_LOCALE
}

/** Quitte la pseudo-langue pour `locale` (fr | en). */
export function disablePseudoLocale(locale) {
  return setLocale(locale)
}
