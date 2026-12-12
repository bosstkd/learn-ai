// Politique des captures de référence (story #120, story #123), SANS dépendance (testée par deploy-tests/e2e.test.mjs
// sans Playwright) ; utilisée par captures.mjs.
//
// Story #123 : un JEU de références par environnement de rendu (`E2E_SCREENSHOT_SET`) :
// - `local` (défaut) : e2e/tests/__screenshots__/<groupe>/ (machine de développement de référence) ;
// - tout autre nom, `ci` pour la CI : e2e/tests/__screenshots__/<jeu>/<groupe>/ (polices de l'image de la CI).
// Chaque jeu a son empreinte de rendu (rendering.json) : la CI compare donc ses captures à SES références au lieu de
// les joindre seulement. En mode strict (`E2E_SCREENSHOTS_STRICT=1`, CI), un rendu différent de celui du jeu (image
// de la CI changée : autre Chromium, autres polices) fait ÉCHOUER le test avec la marche à suivre au lieu de passer
// en silence.
// Story #124 : en mode strict, une référence ABSENTE n'est plus réenregistrée en silence à chaque passage : elle est
// enregistrée (artefact à relire puis committer) ET le test échoue avec la marche à suivre ('record-and-fail') ; seul
// le réenregistrement demandé (E2E_UPDATE_SCREENSHOTS=1, lancement manuel « update_screenshots ») passe sans comparer.

/** Jeu de références par défaut (dossiers historiques e2e/tests/__screenshots__/<groupe>/). */
export const DEFAULT_SET = 'local'
const SET_NAME = /^[a-z0-9][a-z0-9-]*$/

/** Nom du jeu de références (valeur de E2E_SCREENSHOT_SET) ; nom invalide => erreur. */
export function screenshotSet(value) {
  const set = (value ?? '').trim() || DEFAULT_SET
  if (!SET_NAME.test(set)) throw new Error(`E2E_SCREENSHOT_SET invalide : « ${value} » (lettres minuscules, chiffres, tirets)`)
  return set
}

/** Segments de chemin (sous __screenshots__) des références d'un groupe dans un jeu. */
export function referenceSegments(set, group) {
  return set === DEFAULT_SET ? [group] : [set, group]
}

/** Vrai si deux empreintes de rendu sont identiques. */
export function sameRendering(a, b) {
  return Boolean(a && b) && JSON.stringify(a) === JSON.stringify(b)
}

/**
 * Story #149 : jeu EN ATTENTE D'ACCEPTATION (`pendingAcceptance` dans son rendering.json) : ses références montrent
 * l'ancienne charte ; les nouvelles ne sont figées qu'après acceptation de la story. Tant que la marque est là, chaque
 * capture est JOINTE au rapport (jamais comparée ni réenregistrée), sauf réenregistrement demandé
 * (E2E_UPDATE_SCREENSHOTS=1), qui fige le nouveau jeu et retire la marque.
 */
export function pendingAcceptance(recorded) {
  return typeof recorded?.pendingAcceptance === 'string' && recorded.pendingAcceptance.trim() ? recorded.pendingAcceptance : null
}

/**
 * Décision (pure) pour une capture :
 * - 'off' : captures désactivées ;
 * - 'record' : enregistrée (E2E_UPDATE_SCREENSHOTS=1, ou référence absente hors mode strict : amorçage d'un jeu) ;
 * - 'record-and-fail' : référence absente en mode strict (CI) : enregistrée pour l'artefact, puis échec ;
 * - 'compare' : comparée à la référence (même rendu que le jeu) ;
 * - 'fail' : rendu différent du jeu en mode strict (CI) ;
 * - 'attach' : rendu différent hors mode strict, ou jeu en attente d'acceptation (story #149) : capture jointe au
 *   rapport, test poursuivi.
 */
export function captureAction({ off = false, update = false, referenceExists, recorded, current, strict = false }) {
  if (off) return 'off'
  if (update) return 'record'
  if (pendingAcceptance(recorded)) return 'attach'
  if (!referenceExists) return strict ? 'record-and-fail' : 'record'
  if (sameRendering(recorded, current)) return 'compare'
  return strict ? 'fail' : 'attach'
}

/** Message d'échec du mode strict : ce qui a changé et comment réenregistrer le jeu. */
export function renderingMismatchMessage(set, recorded, current) {
  return `Rendu différent du jeu de captures « ${set} » (enregistré : ${JSON.stringify(recorded)}, ce passage : ` +
    `${JSON.stringify(current)}). L'environnement de rendu a changé (Chromium, polices) : réenregistrer ce jeu ` +
    `(E2E_UPDATE_SCREENSHOTS=1 E2E_SCREENSHOT_SET=${set}, en CI : lancement manuel du workflow avec ` +
    '« update_screenshots »), relire les captures puis les committer.'
}

/** Message d'échec du mode strict quand la référence manque (story #124) : le jeu enregistré est à committer. */
export function missingReferenceMessage(set, file) {
  return `Capture de référence absente du jeu « ${set} » : ${file}. Elle vient d'être enregistrée (artefact ` +
    `e2e-screenshot-references-${set} en CI) : la relire puis la committer dans e2e/tests/__screenshots__/` +
    `${set === DEFAULT_SET ? '' : `${set}/`} pour que les passages suivants la COMPARENT (sans quoi chaque passage la ` +
    'réenregistrerait sans rien vérifier).'
}
