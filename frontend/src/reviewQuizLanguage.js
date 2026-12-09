// Story #140 (pur) : quiz de révision mixte relu dans une autre langue. Seuls les TEXTES changent : énoncé, libellés
// des options (repérés par leur identifiant, ordre affiché conservé), titre du cours ; identifiants, type, réponses
// et corrections déjà obtenues restent ceux de l'écran.

/** Identifiants `courseId:questionId` des questions du quiz. */
export function quizIds(questions) {
  return (questions ?? []).map((q) => q.id)
}

/** Questions `questions` avec les textes de `texts` (réponse de GET reviews/quiz/questions) ; absentes = inchangées. */
export function withQuizTexts(questions, texts) {
  const byId = new Map((texts ?? []).map((q) => [q.id, q]))
  return (questions ?? []).map((item) => {
    const fresh = byId.get(item.id)
    if (!fresh) return item
    const labels = new Map((fresh.question?.options ?? []).map((o) => [o.id, o.label]))
    return {
      ...item,
      courseTitle: fresh.courseTitle ?? item.courseTitle,
      question: {
        ...item.question,
        prompt: fresh.question?.prompt ?? item.question.prompt,
        options: (item.question.options ?? []).map((o) => ({ ...o, label: labels.get(o.id) ?? o.label }))
      }
    }
  })
}

/** Score du quiz : {answered, correct} d'après les résultats par identifiant. */
export function quizScore(results) {
  const values = Object.values(results ?? {})
  return { answered: values.length, correct: values.filter((r) => r?.correct).length }
}
