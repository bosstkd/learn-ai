// Outil mongosh scripts/mongosh/learnai-exam-edit.js (story #103) : chaque modification directe d'une question
// d'examen dépose sa version d'avant et d'après dans la file exam_question_direct_edits (inscrite ensuite au journal
// par le backend : ExamQuestionJournal.drainDirectEdits). Exécuté dans un contexte vm avec une fausse base « db ».
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = readFileSync(join(ROOT, 'scripts', 'mongosh', 'learnai-exam-edit.js'), 'utf8')

/** Fausse base mongosh : exam_questions (un document) + file des modifications. */
function fakeMongosh() {
  const questions = new Map([['python-basics:q1', { _id: 'python-basics:q1', courseId: 'python-basics',
    questionId: 'q1', explanation: 'v0', sourceSha256: 'abc' }]])
  const queue = []
  const apply = (doc, update) => {
    const next = structuredClone(doc)
    for (const [field, value] of Object.entries(update.$set || {})) next[field] = value
    return next
  }
  const collections = {
    exam_questions: {
      findOneAndUpdate (filter, update, options) {
        assert.equal(options.returnDocument, 'before')
        const doc = questions.get(filter._id)
        if (!doc) return null
        questions.set(filter._id, apply(doc, update))
        return structuredClone(doc)
      },
      findOne (filter) { return structuredClone(questions.get(filter._id)) }
    },
    exam_question_direct_edits: { insertOne (doc) { queue.push(doc) } }
  }
  const printed = []
  const context = vm.createContext({ db: { getCollection: (name) => collections[name] }, print: (m) => printed.push(m) })
  vm.runInContext(SCRIPT, context)
  return { context, queue, questions, printed }
}

describe('scripts/mongosh/learnai-exam-edit.js', () => {
  test('two quick edits queue every version, in order (none lost)', () => {
    const { context, queue, questions } = fakeMongosh()
    context.learnaiEditExamQuestion('python-basics', 'q1', { $set: { explanation: 'v1' } })
    context.learnaiEditExamQuestion('python-basics', 'q1', { $set: { explanation: 'v2' } })
    assert.equal(questions.get('python-basics:q1').explanation, 'v2')
    assert.deepEqual(queue.map((e) => [e.questionKey, e.before.explanation, e.after.explanation]),
      [['python-basics:q1', 'v0', 'v1'], ['python-basics:q1', 'v1', 'v2']])
    assert.ok(queue.every((e) => typeof e.editedAt.getTime === 'function'))
  })

  test('unknown question, identity fields and non-operator updates are refused without queuing anything', () => {
    const { context, queue } = fakeMongosh()
    assert.throws(() => context.learnaiEditExamQuestion('python-basics', 'nope', { $set: { explanation: 'x' } }),
      /no exam question python-basics:nope/)
    assert.throws(() => context.learnaiEditExamQuestion('python-basics', 'q1', { $set: { sourceSha256: 'x' } }),
      /cannot be changed/)
    assert.throws(() => context.learnaiEditExamQuestion('python-basics', 'q1', { explanation: 'x' }),
      /made of operators/)
    assert.throws(() => context.learnaiEditExamQuestion('', 'q1', { $set: { explanation: 'x' } }), /required/)
    assert.equal(queue.length, 0)
  })

  test('the queue name matches the backend (ExamQuestionJournal.DIRECT_EDITS)', () => {
    const java = readFileSync(join(ROOT, 'backend/src/main/java/com/learnai/exam/ExamQuestionJournal.java'), 'utf8')
    assert.match(java, /DIRECT_EDITS = "exam_question_direct_edits"/)
    assert.match(SCRIPT, /'exam_question_direct_edits'/)
  })
})
