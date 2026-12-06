import { beforeEach, describe, expect, it } from 'vitest'
import { clearAllCorrections, clearCorrection, readCorrection, saveCorrection } from '../src/examCorrections'

// Story #27 : correction conservée dans l'onglet, par apprenant et par cours.
describe('examCorrections', () => {
  const snapshot = { exam: { questions: [{ id: 'q1' }] }, answers: { q1: 'a' }, result: { corrections: [{ questionId: 'q1' }] } }

  beforeEach(() => sessionStorage.clear())

  it('keeps a correction per learner and per course', () => {
    saveCorrection('u1', 'python-basics', snapshot)

    expect(readCorrection('u1', 'python-basics')).toEqual(snapshot)
    expect(readCorrection('u2', 'python-basics')).toBeNull()
    expect(readCorrection('u1', 'math')).toBeNull()
  })

  it('ignores unreadable or incomplete entries', () => {
    sessionStorage.setItem('learnai.examCorrection.u1|python-basics', '{not json')
    expect(readCorrection('u1', 'python-basics')).toBeNull()
    sessionStorage.setItem('learnai.examCorrection.u1|python-basics', JSON.stringify({ exam: {} }))
    expect(readCorrection('u1', 'python-basics')).toBeNull()
  })

  it('forgets one correction, or all of them without touching other keys', () => {
    saveCorrection('u1', 'python-basics', snapshot)
    saveCorrection('u1', 'math', snapshot)
    sessionStorage.setItem('other', 'kept')

    clearCorrection('u1', 'python-basics')
    expect(readCorrection('u1', 'python-basics')).toBeNull()
    expect(readCorrection('u1', 'math')).toEqual(snapshot)

    clearAllCorrections()
    expect(readCorrection('u1', 'math')).toBeNull()
    expect(sessionStorage.getItem('other')).toBe('kept')
  })
})
