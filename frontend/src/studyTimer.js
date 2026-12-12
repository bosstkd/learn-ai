// Story #63 : temps passé PAR SECTION. Le navigateur mesure le temps ACTIF sur la section affichée (onglet visible et
// une interaction (défilement, clavier, pointeur) depuis moins de STUDY_IDLE_MS) et le déclare par tranches
// (POST /api/progress/{courseId}/time) ; le serveur ne crédite jamais plus que le temps écoulé entre deux
// déclarations. Module pur : horloge et envoi injectés.

/** Inactivité au-delà de laquelle le temps ne compte plus (page laissée ouverte). */
export const STUDY_IDLE_MS = 120_000

/** Plus longue tranche acceptée par le serveur (StudyTime.MAX_REPORT_SECONDS). */
export const MAX_REPORT_SECONDS = 300

/**
 * @param {{send: (courseId: string, section: number, seconds: number, options?: object) => void,
 *          now?: () => number, idleMs?: number}} deps
 */
export function createStudyTimer({ send, now = () => Date.now(), idleMs = STUDY_IDLE_MS }) {
  let target = null
  let pendingMs = 0
  let lastTick = null
  let lastActivity = null
  let visible = true

  // Ajoute le temps actif écoulé depuis le dernier point (borné par la dernière interaction + idleMs).
  function tick() {
    const t = now()
    if (target && visible && lastTick !== null && lastActivity !== null) {
      const activeUntil = Math.min(t, lastActivity + idleMs)
      if (activeUntil > lastTick) pendingMs += activeUntil - lastTick
    }
    lastTick = t
  }

  function flush(options) {
    tick()
    const seconds = Math.floor(pendingMs / 1000)
    if (!target || seconds < 1) return 0
    pendingMs -= seconds * 1000
    const sent = Math.min(seconds, MAX_REPORT_SECONDS)
    send(target.courseId, target.section, sent, options)
    return sent
  }

  return {
    /** Section affichée : le temps accumulé sur la précédente lui est d'abord déclaré. */
    start(courseId, section) {
      if (target && target.courseId === courseId && target.section === section) return
      flush()
      target = { courseId, section }
      pendingMs = 0
      lastTick = now()
      lastActivity = lastTick
    },
    /** Interaction de l'apprenant : il est actif. */
    touch() {
      tick()
      lastActivity = now()
    },
    /** Onglet visible ou caché (le temps caché ne compte pas). */
    setVisible(isVisible) {
      tick()
      visible = isVisible
      if (isVisible) lastActivity = now()
    },
    /** Déclare le temps accumulé (>= 1 s) ; renvoie les secondes envoyées. */
    flush,
    /** Fin de la lecture : dernière déclaration puis arrêt. */
    stop(options) {
      const sent = flush(options)
      target = null
      pendingMs = 0
      return sent
    },
    /** Secondes accumulées non déclarées (tests). */
    pendingSeconds() {
      tick()
      return Math.floor(pendingMs / 1000)
    }
  }
}
