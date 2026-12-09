// Story #130 : examen et correction dans la langue choisie, SANS influence sur le résultat. Quand la langue de
// contenu change, seuls les TEXTES sont remplacés (énoncés, libellés des options, explications, réponse attendue,
// titre de section) ; identifiants, ordre des questions et des options, réponses saisies, score, seuil, tentatives
// et validation restent ceux déjà affichés. Fonctions pures.

/** Examen `exam` avec les textes de `fresh` (mêmes identifiants), ordre et état d'origine conservés. */
export function withQuestionTexts(exam, fresh) {
  if (!exam || !fresh?.questions) return exam
  const byId = new Map(fresh.questions.map((q) => [q.id, q]))
  return {
    ...exam,
    courseTitle: fresh.courseTitle ?? exam.courseTitle,
    localization: fresh.localization ?? null,
    questions: exam.questions.map((q) => {
      const f = byId.get(q.id)
      if (!f) return q
      const labels = new Map((f.options ?? []).map((o) => [o.id, o.label]))
      return { ...q, prompt: f.prompt, options: (q.options ?? []).map((o) => ({ ...o, label: labels.get(o.id) ?? o.label })) }
    })
  }
}

/**
 * Correction `result` avec les textes de `fresh` (correction rejouée dans la nouvelle langue) : explication,
 * réponse attendue et titre de section ; justesse, score, seuil, historique et validation INCHANGÉS.
 */
export function withCorrectionTexts(result, fresh, localization = null) {
  if (!result || !Array.isArray(fresh?.corrections)) return result
  const byId = new Map(fresh.corrections.map((c) => [c.questionId, c]))
  return {
    ...result,
    localization: localization ?? fresh.localization ?? null,
    corrections: result.corrections.map((c) => {
      const f = byId.get(c.questionId)
      if (!f) return c
      return {
        ...c,
        explanation: f.explanation,
        expectedAnswer: c.expectedAnswer == null ? c.expectedAnswer : (f.expectedAnswer ?? c.expectedAnswer),
        section: c.section && f.section && f.section.order === c.section.order ? { ...c.section, title: f.section.title } : c.section
      }
    })
  }
}
