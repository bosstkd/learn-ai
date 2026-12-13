// Story #157 : point d'envoi UNIQUE du temps d'apprentissage déclaré par le navigateur (lecture d'une section,
// activités sans mesure serveur), à travers la file de renvoi studyTimeOutbox.
import * as api from './services/api'
import { useAuthStore } from './stores/auth'
import { createStudyTimeOutbox } from './studyTimeOutbox'

let outbox = null

function sendSlice(slice, options) {
  return slice.kind === 'reading'
    ? api.reportStudyTime(slice.courseId, slice.section, slice.seconds, options)
    : api.reportActivityTime(slice.activity, slice.seconds, options)
}

export function studyTimeOutbox() {
  if (!outbox) {
    outbox = createStudyTimeOutbox({ send: sendSlice, userId: () => useAuthStore().user?.id })
  }
  return outbox
}

/** Lecture ACTIVE d'une section (story #63). Jamais d'exception. */
export function reportReadingTime(courseId, section, seconds, options) {
  return studyTimeOutbox().report({ kind: 'reading', courseId, section, seconds }, options).catch(() => false)
}

/** Temps actif d'une activité WEEKLY_QUIZ | REVIEW_QUIZ | GLOSSARY | CODE_EXERCISE. Jamais d'exception. */
export function reportActivityTime(activity, seconds, options) {
  return studyTimeOutbox().report({ kind: 'activity', activity, seconds }, options).catch(() => false)
}

/** Tests : oublie l'instance (nouveau compte, nouveau stockage). */
export function resetStudyTimeReporter() {
  outbox = null
}
