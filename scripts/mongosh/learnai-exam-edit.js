// Outil mongosh (story #103) : modifier une question d'examen EN BASE sans perdre de version au journal.
//
// MongoDB sans replica set n'offre pas de flux de changements : une modification brute (updateOne) n'est vue que
// par le passage périodique du journal (EXAM_JOURNAL_SWEEP_INTERVAL), et deux modifications rapprochées ne laissent
// que la dernière. Avec cet outil, chaque modification dépose sa version d'AVANT (lue atomiquement par
// findOneAndUpdate) et sa version d'APRÈS dans la file exam_question_direct_edits ; le backend les inscrit TOUTES
// au journal exam_question_revisions, dans l'ordre, au passage suivant (puis vide la file).
//
// Usage (dans le conteneur mongo, base learnai) :
//   mongosh learnai --file learnai-exam-edit.js --eval '...'      ou, dans une session : load("learnai-exam-edit.js")
//   learnaiEditExamQuestion("python-basics", "variables", { $set: { explanation: "Corrected explanation." } })
//
// L'écran « Admin » de l'application reste la voie conseillée (édition validée et journalisée immédiatement).

const LEARNAI_EXAM_QUESTIONS = 'exam_questions'
const LEARNAI_DIRECT_EDITS = 'exam_question_direct_edits'
const LEARNAI_PROTECTED_FIELDS = ['_id', 'courseId', 'questionId', 'sourceSha256']

function learnaiEditExamQuestion(courseId, questionId, update) {
  if (typeof courseId !== 'string' || typeof questionId !== 'string' || !courseId || !questionId) {
    throw new Error('learnaiEditExamQuestion(courseId, questionId, update): course and question ids are required')
  }
  if (update === null || typeof update !== 'object' || Array.isArray(update) || Object.keys(update).length === 0 ||
      !Object.keys(update).every((op) => op.startsWith('$'))) {
    throw new Error('update must be an update document made of operators, e.g. { $set: { explanation: "..." } }')
  }
  for (const op of Object.keys(update)) {
    for (const field of Object.keys(update[op] || {})) {
      if (LEARNAI_PROTECTED_FIELDS.includes(field.split('.')[0])) {
        throw new Error(`field ${field} cannot be changed (identity of the question / version imported from its file)`)
      }
    }
  }
  const key = `${courseId}:${questionId}`
  const editedAt = new Date()
  const before = db.getCollection(LEARNAI_EXAM_QUESTIONS).findOneAndUpdate({ _id: key }, update,
    { returnDocument: 'before' })
  if (!before) {
    throw new Error(`no exam question ${key} in ${LEARNAI_EXAM_QUESTIONS}`)
  }
  const after = db.getCollection(LEARNAI_EXAM_QUESTIONS).findOne({ _id: key })
  db.getCollection(LEARNAI_DIRECT_EDITS).insertOne({ questionKey: key, before, after, editedAt })
  print(`learnai: ${key} edited; both versions queued for the exam question journal.`)
  return after
}

if (typeof module !== 'undefined') {
  module.exports = { learnaiEditExamQuestion }
}
