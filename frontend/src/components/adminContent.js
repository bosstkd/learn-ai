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
 * Modèle d'examen à compléter (format des fichiers d'examen) : 3 questions à choix, 1 vrai/faux, 1 réponse courte
 * (un passage = 5 questions). Textes à remplacer par l'auteur.
 */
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
  return [
    choice(1), choice(2), choice(3),
    { id: 'tf1', type: 'TRUE_FALSE', prompt: t('content.exam.templateStatement'), correctOptionId: 'true', explanation: t('content.exam.templateExplanation'), section: 1 },
    { id: 'sa1', type: 'SHORT_ANSWER', prompt: t('content.exam.templateShort'), acceptedAnswers: [t('content.exam.templateAnswer')], explanation: t('content.exam.templateExplanation'), section: 1 }
  ]
}
