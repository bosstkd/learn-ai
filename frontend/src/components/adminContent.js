// Calculs d'affichage de l'administration du contenu (story #30), purs ; chargés avec l'écran (hors bundle d'entrée).
import '../adminMessages'
import { t } from '../i18n'

/**
 * Message d'erreur d'un écran d'administration (story #30) : 403 => page réservée ; sinon message du serveur suivi
 * du détail par champ (`errors`).
 */
export function adminErrorMessage(e) {
  if (e?.status === 403 && !Object.keys(e.fieldErrors || {}).length) return t('admin.forbidden')
  const details = Object.values(e?.fieldErrors || {})
  if (details.length) return `${e.message} ${details.join(' ')}`
  return e?.message || t('api.unexpected')
}

/**
 * Modèle d'examen à compléter (format des fichiers d'examen) : 13 questions à choix, 1 vrai/faux, 1 réponse courte
 * = `EXAM_MIN_BANK_SIZE` (story #57 : banque d'au moins 15 questions, condition de publication ; un passage = 5
 * questions tirées). Textes à remplacer par l'auteur.
 */
/** Taille minimale d'une banque d'examen publiable (miroir de `ExamDefinition.MIN_BANK_SIZE`, story #57). */
export const EXAM_MIN_BANK_SIZE = 15

export function examTemplate() {
  const choice = (n) => ({
    id: `q${n}`,
    prompt: t('content.exam.templatePrompt', { n }),
    options: [
      { id: 'a', label: t('content.exam.templateRight') },
      { id: 'b', label: t('content.exam.templateWrong', { n: 1 }) },
      { id: 'c', label: t('content.exam.templateWrong', { n: 2 }) }
    ],
    correctOptionId: 'a',
    explanation: t('content.exam.templateExplanation'),
    section: 1
  })
  const choices = Array.from({ length: EXAM_MIN_BANK_SIZE - 2 }, (_, i) => choice(i + 1))
  return [
    ...choices,
    { id: 'tf1', type: 'TRUE_FALSE', prompt: t('content.exam.templateStatement'), correctOptionId: 'true', explanation: t('content.exam.templateExplanation'), section: 1 },
    { id: 'sa1', type: 'SHORT_ANSWER', prompt: t('content.exam.templateShort'), acceptedAnswers: [t('content.exam.templateAnswer')], explanation: t('content.exam.templateExplanation'), section: 1 }
  ]
}
