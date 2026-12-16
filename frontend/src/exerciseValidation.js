// Story #251 : bouton « Validate » d'un exercice (tests cachés) : calculs d'affichage PURS, testés par
// tests/ExerciseValidation.test.js.

/** Statuts d'ensemble renvoyés par POST /api/exercises/{id}/validate. */
export const VALIDATION_STATUSES = ['PASSED', 'FAILED', 'SYNTAX_ERROR', 'LOAD_ERROR', 'TIMEOUT', 'MEMORY_LIMIT', 'INTERRUPTED']

/** Types d'erreur GÉNÉRIQUES d'un test (aucun détail : ni code, ni valeur attendue). */
export const TEST_ERRORS = ['ASSERTION', 'EXCEPTION', 'TIMEOUT', 'MEMORY_LIMIT', 'SYNTAX_ERROR', 'INTERRUPTED']

/** Le bouton « Validate » existe seulement si l'exercice a des tests cachés (sinon fonctionnement de #61). */
export function hasValidation(exercise) {
  return Boolean(exercise?.validation?.available)
}

/**
 * Raison pour laquelle « Validate » est désactivé : 'unavailable' (service d'exécution indisponible), 'busy'
 * (une exécution ou une validation est en cours), null s'il est utilisable.
 */
export function validateDisabledReason(exercise, { validating = false, executing = false, running = false } = {}) {
  if (!hasValidation(exercise)) return 'none'
  if (exercise.validation.runnerAvailable === false) return 'unavailable'
  if (validating || executing || running) return 'busy'
  return null
}

/** Clé i18n du bilan d'une validation (statut inconnu => INTERRUPTED : jamais un succès). */
export function summaryKey(result) {
  const status = VALIDATION_STATUSES.includes(result?.status) ? result.status : 'INTERRUPTED'
  return `exercise.validation.summary.${status}`
}

/** Clé i18n du type d'erreur d'un test (inconnu => INTERRUPTED). */
export function testErrorKey(error) {
  return `exercise.validation.error.${TEST_ERRORS.includes(error) ? error : 'INTERRUPTED'}`
}

/** Clé du libellé du i-ème test (0..n-1) dans le rapport `localization` (repli anglais). */
export function testLabelField(courseId, i) {
  return `exercise:${courseId}.hiddenTests[${i}]`
}

/** Un test n'est réussi QUE si le serveur l'a dit (jamais déduit côté client). */
export function isPassed(test) {
  return test?.passed === true
}
