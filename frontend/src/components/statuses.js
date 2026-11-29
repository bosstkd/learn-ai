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
