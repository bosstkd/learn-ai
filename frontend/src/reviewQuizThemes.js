// Story #65 (pur) : quiz de révision mixte : condition d'ouverture et résultat PAR THÈME (un thème = un cours).
// Le quiz ne stocke rien côté serveur : le bilan est calculé ici d'après les corrections reçues.

/** Cours validés exigés pour ouvrir le quiz (= ReviewQuizPlan.MIN_VALIDATED_COURSES côté serveur). */
export const MIN_QUIZ_COURSES = 2
/** Seuil par défaut (= ReviewQuizPlan.REVIEW_THRESHOLD_PERCENT) si la réponse du serveur ne le donne pas. */
export const DEFAULT_REVIEW_THRESHOLD_PERCENT = 60

/** Le quiz est-il ouvert avec `validated` cours validés ? */
export function quizUnlockedFor(validated) {
  return Number(validated) >= MIN_QUIZ_COURSES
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
