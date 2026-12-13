// Story #65 (pur) : quiz de révision mixte : condition d'ouverture et résultat PAR THÈME (un thème = un cours).
// Le quiz ne stocke rien côté serveur : le bilan est calculé ici d'après les corrections reçues.

/** Seuil par défaut (= ReviewQuizPlan.REVIEW_THRESHOLD_PERCENT) si la réponse du serveur ne le donne pas. */
export const DEFAULT_REVIEW_THRESHOLD_PERCENT = 60

/**
 * Story #163 : nombre de cours validés exigé pour ouvrir le quiz, lu dans la réponse de la roadmap
 * (`reviewQuizMinCourses`, valeur UNIQUE du serveur : aucune copie ici) ; null s'il est absent ou invalide.
 */
export function quizMinCourses(roadmap) {
  const min = Number(roadmap?.reviewQuizMinCourses)
  return Number.isInteger(min) && min > 0 ? min : null
}

/**
 * Le quiz est-il ouvert avec `validated` cours validés et le seuil `min` du serveur ? Seuil inconnu (ancien serveur) :
 * ouvert dès un cours validé, le serveur tranche (404 REVIEW_QUIZ_EMPTY avec le seuil en paramètre).
 */
export function quizUnlockedFor(validated, min) {
  const count = Number(validated)
  if (!Number.isFinite(count)) return false
  return min == null ? count > 0 : count >= min
}

/**
 * Bilan par thème : [{courseId, courseTitle, correct, answered, total, percent, toReview}], thèmes à retravailler
 * d'abord (taux le plus faible en tête), puis les autres ; ordre du quiz à égalité.
 * `toReview` : taux de réussite (bonnes / questions du thème) STRICTEMENT inférieur à `threshold`.
 */
export function quizThemes(questions, results, threshold = DEFAULT_REVIEW_THRESHOLD_PERCENT) {
  const themes = new Map()
  for (const item of questions ?? []) {
    let theme = themes.get(item.courseId)
    if (!theme) {
      theme = { courseId: item.courseId, courseTitle: item.courseTitle, correct: 0, answered: 0, total: 0 }
      themes.set(item.courseId, theme)
    }
    theme.total++
    const result = results?.[item.id]
    if (result) {
      theme.answered++
      if (result.correct) theme.correct++
    }
  }
  const list = [...themes.values()].map((theme, index) => {
    const percent = theme.total ? Math.round((theme.correct * 100) / theme.total) : 0
    return { ...theme, percent, toReview: percent < threshold, index }
  })
  list.sort((a, b) => (Number(b.toReview) - Number(a.toReview)) || (a.toReview ? a.percent - b.percent : 0) || a.index - b.index)
  return list.map(({ index, ...theme }) => theme)
}
