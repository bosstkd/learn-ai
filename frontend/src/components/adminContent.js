// Calculs d'affichage de l'administration du contenu (story #30), purs ; chargés avec l'écran (hors bundle d'entrée).
import '../adminMessages'
import { codeText, t } from '../i18n'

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
 * Motifs de blocage de la publication d'un cours, dans la langue de l'interface (story #127) : `course.blockers`
 * = `[{code, message, params}]` traduits par `errors.<code>` (texte anglais du serveur si le code est inconnu) ;
 * repli sur `publicationBlockers` (anglais) pour une réponse sans codes.
 */
export function blockerLabels(course) {
  if (Array.isArray(course?.blockers)) {
    return course.blockers.map((b) => codeText('errors', b.code, b.params || {}) ?? b.message)
  }
  return course?.publicationBlockers || []
}

/**
 * Modèle d'examen à compléter (format des fichiers d'examen) : `minBankSize` questions (taille minimale publiable,
 * fournie par le serveur = `ExamDefinition.MIN_BANK_SIZE`, story #127 : jamais écrite côté front) dont 1 vrai/faux
 * et 1 réponse courte, le reste à choix. Textes à remplacer par l'auteur.
 */
export function examTemplate(minBankSize) {
  if (!Number.isInteger(minBankSize) || minBankSize < 3) throw new Error(`Invalid exam bank size: ${minBankSize}`)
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
  const choices = Array.from({ length: minBankSize - 2 }, (_, i) => choice(i + 1))
  return [
    ...choices,
    { id: 'tf1', type: 'TRUE_FALSE', prompt: t('content.exam.templateStatement'), correctOptionId: 'true', explanation: t('content.exam.templateExplanation'), section: 1 },
    { id: 'sa1', type: 'SHORT_ANSWER', prompt: t('content.exam.templateShort'), acceptedAnswers: [t('content.exam.templateAnswer')], explanation: t('content.exam.templateExplanation'), section: 1 }
  ]
}

/** Story #145 (pur) : formes d'un terme du glossaire saisies une par ligne (espaces retirés, lignes vides ignorées). */
export function glossaryForms(text) {
  return String(text ?? '').split('\n').map((line) => line.trim()).filter(Boolean)
}
