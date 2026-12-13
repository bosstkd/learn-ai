// Story #158 : MESURE du texte de leçon indépendante de la police. --layout-measure est en `ch` (largeur du « 0 ») ;
// le nombre de caractères par ligne vaut mesure / (largeur moyenne d'un caractère de texte / largeur du « 0 »). Ce
// rapport dépend de la police système de l'apprenant : on borne la mesure pour la police la plus ÉTROITE admise
// (rapport NARROWEST_TEXT_TO_ZERO_RATIO, sous celui des polices système courantes, ~0,78-0,85, et des polices
// condensées usuelles), si bien qu'aucune police réaliste ne dépasse MAX_LINE_CHARACTERS. Module PUR (sans Node) :
// utilisé par tests/designTokens.test.js (jsdom) et tests-browser/ScreensCharter.browser.test.js (vrai Chromium, qui
// simule cette police la plus étroite).
export const MAX_LINE_CHARACTERS = 75
export const NARROWEST_TEXT_TO_ZERO_RATIO = 0.7
/** Une ligne réelle compte jusqu'à ~5 % de caractères de plus que la moyenne (lettres fines « i », « l »… groupées). */
export const LINE_PACKING_MARGIN = 1.05

/** Mesure en ch d'une valeur CSS (« 52ch »), NaN sinon. */
export function measureInCh(value) {
  const m = /^\s*(\d*\.?\d+)ch\s*$/.exec(String(value))
  return m ? parseFloat(m[1]) : NaN
}

/** Caractères par ligne au pire (police la plus étroite admise) pour une mesure en ch. */
export function worstCaseLineCharacters(measureCh, ratio = NARROWEST_TEXT_TO_ZERO_RATIO) {
  return Math.floor((measureCh / ratio) * LINE_PACKING_MARGIN + 1e-9)
}

/**
 * Espacement des lettres (px) qui, ajouté à une police de largeur moyenne `averageWidth` et de « 0 » `zeroWidth`,
 * reproduit le rapport `ratio` (l'unité ch ne dépend pas de letter-spacing) : simulation d'une police plus étroite.
 */
export function narrowingLetterSpacing(averageWidth, zeroWidth, ratio = NARROWEST_TEXT_TO_ZERO_RATIO) {
  return ratio * zeroWidth - averageWidth
}
