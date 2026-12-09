// Story #27 : dernière correction d'examen conservée dans l'onglet (sessionStorage), pour que l'apprenant qui
// suit un lien vers une section du cours retrouve sa correction en revenant (`/courses/:id/exam?correction=1`).
// Rien n'est conservé avant la soumission : la correction n'existe qu'après l'envoi de l'examen.
const PREFIX = 'learnai.examCorrection.'

function keyOf(userId, courseId) {
  return `${PREFIX}${userId ?? 'anonymous'}|${courseId}`
}

function storage() {
  try {
    return globalThis.sessionStorage ?? null
  } catch {
    return null
  }
}

/**
 * Enregistre {exam, answers, result} de la tentative qui vient d'être corrigée (stockage plein => ignoré) ; story
 * #130 : `language` = langue de contenu des textes enregistrés (réaffichés tels quels seulement dans cette langue).
 */
export function saveCorrection(userId, courseId, { exam, answers, result, language = null }) {
  try {
    storage()?.setItem(keyOf(userId, courseId), JSON.stringify({ exam, answers, result, language }))
  } catch {
    // Stockage indisponible ou plein : la correction reste affichée, seul le retour depuis le cours est perdu.
  }
}

/** Dernière correction de ce cours pour cet apprenant, ou null (absente, illisible, incomplète). */
export function readCorrection(userId, courseId) {
  try {
    const raw = storage()?.getItem(keyOf(userId, courseId))
    if (!raw) return null
    const saved = JSON.parse(raw)
    if (!saved?.exam?.questions || !Array.isArray(saved?.result?.corrections)) return null
    const restored = { exam: saved.exam, answers: saved.answers ?? {}, result: saved.result }
    if (saved.language) restored.language = saved.language
    return restored
  } catch {
    return null
  }
}

export function clearCorrection(userId, courseId) {
  try {
    storage()?.removeItem(keyOf(userId, courseId))
  } catch {
    // rien à faire
  }
}

/** Fin de session : aucune correction ne survit à la déconnexion. */
export function clearAllCorrections() {
  const s = storage()
  if (!s) return
  try {
    for (let i = s.length - 1; i >= 0; i--) {
      const key = s.key(i)
      if (key?.startsWith(PREFIX)) s.removeItem(key)
    }
  } catch {
    // rien à faire
  }
}
