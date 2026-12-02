// Calcul d'affichage des statuts et durées de la roadmap (fonctions pures, testées dans statuses.test.js).

/** Statuts renvoyés par l'API, dans l'ordre du parcours d'un module. */
export const STATUSES = ['LOCKED', 'AVAILABLE', 'IN_PROGRESS', 'VALIDATED']

// Libellés affichés pour les statuts renvoyés par l'API.
export const STATUS_LABELS = {
  LOCKED: 'Locked',
  AVAILABLE: 'Available',
  IN_PROGRESS: 'In progress',
  VALIDATED: 'Validated'
}

export function statusLabel(status) {
  return STATUS_LABELS[status] ?? status
}

/** Suffixe de classe CSS : IN_PROGRESS -> in-progress ; statut inconnu => locked (affichage prudent). */
export function statusClass(status) {
  return STATUSES.includes(status) ? status.toLowerCase().replace('_', '-') : 'locked'
}

/** Libellé du badge d'un module (cours) : distingue la validation par positionnement. */
export function courseBadge(course) {
  if (course.status === 'VALIDATED' && course.validatedByPlacement) return 'Validated by placement'
  return statusLabel(course.status)
}

/** Un module n'est cliquable (lien vers le cours) que s'il n'est pas verrouillé. */
export function isCourseOpenable(course) {
  return STATUSES.includes(course.status) && course.status !== 'LOCKED'
}

/** Durée estimée lisible : 45 -> « 45 min », 60 -> « 1 h », 90 -> « 1 h 30 min ». */
export function formatDuration(minutes) {
  const total = Math.max(0, Math.round(Number(minutes) || 0))
  const h = Math.floor(total / 60)
  const m = total % 60
  if (h === 0) return `${m} min`
  return m === 0 ? `${h} h` : `${h} h ${m} min`
}

/** Durée estimée totale d'une étape et durée restante (modules non validés), en minutes. */
export function stepDuration(step) {
  const courses = step.courses ?? []
  const minutes = (c) => Math.max(0, Number(c.durationMinutes) || 0)
  return {
    total: courses.reduce((sum, c) => sum + minutes(c), 0),
    remaining: courses.filter((c) => c.status !== 'VALIDATED').reduce((sum, c) => sum + minutes(c), 0)
  }
}

/** Prérequis manquant désignant un module sans cours (aucun cours à valider : le module ne peut pas l'être). */
export function isEmptyStepPrerequisite(p) {
  return Boolean(p?.emptyStep) || p?.courseId == null
}

/** Clé unique d'un prérequis manquant (cours, ou module s'il est vide). */
export function prerequisiteKey(p) {
  return isEmptyStepPrerequisite(p) ? `step:${p.stepId}` : p.courseId
}

/** Libellé d'un prérequis manquant : titre du cours, ou mention explicite d'un module sans cours. */
export function prerequisiteLabel(p) {
  return isEmptyStepPrerequisite(p) ? `${p.stepTitle} has no course yet` : p.courseTitle
}

/**
 * Détail lisible de la durée d'un cours (`duration` de l'API) : « 12 min reading · 6 min practice · 4 min exam »
 * (parts nulles omises) ; chaîne vide si l'API ne le fournit pas.
 */
export function durationBreakdown(duration) {
  if (!duration) return ''
  const parts = [
    [duration.readingMinutes, 'reading'],
    [duration.practiceMinutes, 'practice'],
    [duration.examMinutes, 'exam']
  ]
  return parts
    .filter(([minutes]) => Number(minutes) > 0)
    .map(([minutes, label]) => `${formatDuration(minutes)} ${label}`)
    .join(' · ')
}

/** Date courte en anglais (« 3 December 2026 ») ; valeur illisible renvoyée telle quelle. */
export function formatDay(iso) {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? String(iso) : d.toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric' })
}

/**
 * Prochaine révision espacée d'un examen (historique renvoyé par l'API) : null si aucune n'est prévue (jamais
 * réussi), « Review due now » si elle est échue, sinon « Next review: <date> ».
 */
export function nextReviewLabel(history) {
  if (!history?.nextReviewAt) return null
  return history.reviewDue ? 'Review due now' : `Next review: ${formatDay(history.nextReviewAt)}`
}

/** Résumé des tentatives : « 3 attempts · best 100% · last 75% » (null sans tentative). */
export function attemptsSummary(history) {
  if (!history?.attempts) return null
  const attempts = history.attempts === 1 ? '1 attempt' : `${history.attempts} attempts`
  return `${attempts} · best ${history.bestScorePercent}% · last ${history.lastScorePercent}%`
}
