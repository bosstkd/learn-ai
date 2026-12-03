// Registre de relecture des cours (scripts/course-review.py) : inscription d'une relecture de la version actuelle,
// contrôle « à jour », et barrière de diffusion publique (relecture HUMAINE exigée), sur un dépôt factice.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts', 'course-review.py')

const question = (id, section) => ({
  id, prompt: `Prompt ${id}?`, correctOptionId: 'b', explanation: `Because ${id}.`, section,
  options: [{ id: 'a', label: `Wrong ${id}` }, { id: 'b', label: `Right ${id}` }]
})

const shortAnswer = (id) => ({
  id, type: 'SHORT_ANSWER', prompt: `Short ${id}?`, acceptedAnswers: [`answer ${id}`, `alt ${id}`],
  explanation: `Since ${id}.`
})

const trueFalse = (id) => ({
  id, type: 'TRUE_FALSE', prompt: `Statement ${id}.`, correctOptionId: 'false', explanation: `As ${id}.`
})

function withRepo(fn) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-review-'))
  try {
    mkdirSync(join(dir, 'backend/src/main/resources/courses'), { recursive: true })
    mkdirSync(join(dir, 'backend/src/main/resources/exams'), { recursive: true })
    mkdirSync(join(dir, 'backend/src/test/resources'), { recursive: true })
    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'), '# Intro\r\n\r\n## One\r\n\r\nText.\r\n')
    writeFileSync(join(dir, 'backend/src/main/resources/exams/intro.json'),
      JSON.stringify({ courseId: 'intro', questions: [question('q1', 1), question('q2'), shortAnswer('s1'), trueFalse('t1')] }))
    writeFileSync(join(dir, 'backend/src/main/resources/course-reviews.json'), JSON.stringify({ courses: {} }))
    fn(dir)
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

const run = (dir, ...args) => spawnSync('python3', [SCRIPT, '--root', dir, ...args], { encoding: 'utf8' })
const register = (dir) => JSON.parse(readFileSync(join(dir, 'backend/src/main/resources/course-reviews.json'), 'utf8'))

describe('scripts/course-review.py', () => {
  test('a missing review fails the check', () => withRepo((dir) => {
    const check = run(dir, 'check')
    assert.equal(check.status, 1)
    assert.match(check.stderr, /intro: review missing/)
  }))

  test('record writes the fingerprints (LF line endings, like CourseReviewRegisterTest) and the exam questions', () => withRepo((dir) => {
    const rec = run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'First pass.', '--date', '2026-12-02')
    assert.equal(rec.status, 0, rec.stderr)
    const entry = register(dir).courses.intro
    const lf = '# Intro\n\n## One\n\nText.\n'
    assert.equal(entry.courseSha256, createHash('sha256').update(lf).digest('hex'))
    assert.equal(entry.reviewerKind, 'ai-assisted')
    assert.equal(entry.reviewedAt, '2026-12-02')
    assert.deepEqual(entry.examQuestionsReviewed, ['q1', 'q2', 's1', 't1'])
    assert.deepEqual(entry.checked, ['english', 'technical-accuracy', 'fit-with-summary', 'anchoring', 'exam', 'originality'])
    assert.equal(run(dir, 'check').status, 0)

    // Diffusion publique : une relecture assistée par IA ne suffit pas.
    const release = run(dir, 'check', '--require-human')
    assert.equal(release.status, 1)
    assert.match(release.stderr, /intro: awaiting a human review/)
  }))

  test('a human review unlocks the public release until the course changes again', () => withRepo((dir) => {
    run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'First pass.')
    const human = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'Checked the maths.', '--append-notes')
    assert.equal(human.status, 0, human.stderr)
    assert.equal(register(dir).courses.intro.notes, 'First pass. Checked the maths.')
    const ok = run(dir, 'check', '--require-human')
    assert.equal(ok.status, 0, ok.stderr)
    assert.match(ok.stdout, /1\/1 course\(s\) reviewed by a human/)

    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'), '# Intro\n\n## One\n\nChanged.\n')
    const stale = run(dir, 'check', '--require-human')
    assert.equal(stale.status, 1)
    assert.match(stale.stderr, /intro: review stale/)
  }))

  test('a human review must name the human reviewer', () => withRepo((dir) => {
    const refused = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'James (relecture assistée par IA)', '--notes', 'x')
    assert.notEqual(refused.status, 0)
    assert.match(refused.stderr, /human reviewer/)
    assert.deepEqual(register(dir).courses, {})
  }))

  test('sheet writes one review sheet per course for the human expert (every exam question)', () => withRepo((dir) => {
    const out = join(dir, 'sheets')
    // Story #94 : points clés de chaque section (bloc de code ignoré, ligne indentée = suite du point).
    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'), [
      '# Intro', '', '## One', '', 'Text.', '', '```python', '## not a section', '```', '',
      '### Key takeaways', '', '- First point.', '- Second point', '  continued.', '1. Third point.', '',
      '## Two', '', 'More text.', ''
    ].join('\n'))
    const sheet = run(dir, 'sheet', '--out', out)
    assert.equal(sheet.status, 0, sheet.stderr)
    assert.match(sheet.stdout, /1 review sheet\(s\) written/)
    const text = readFileSync(join(out, 'intro.md'), 'utf8')
    assert.match(text, /^# Review sheet: intro$/m)
    assert.equal(text.match(/^# /gm).length, 1, 'un seul titre de niveau 1')
    assert.match(text, /- \[ \] technical-accuracy: /)
    assert.match(text, /### 1\. `q1`: Prompt q1\?/)
    assert.match(text, /### 2\. `q2`: Prompt q2\?/)
    assert.match(text, /- b\) Right q1 \(\*\*correct\*\*\)/)
    assert.match(text, /- a\) Wrong q1 \(distractor\)/)
    assert.match(text, /Explanation: Because q2\./)
    // Story #39 : section du cours liée à la question, avec sa case à cocher (absente sans section).
    assert.match(text, /Course section linked in the correction: 1\. One/)
    assert.equal(text.match(/- \[ \] The linked course section is the one that teaches this notion/g).length, 1)
    // Réponse courte : réponses acceptées et cases propres à ce type, sans options.
    assert.match(text, /### 3\. `s1`: Short s1\?/)
    assert.match(text, /Short answer\. Accepted: `answer s1`, `alt s1`/)
    assert.match(text, /- \[ \] Only one answer fits the prompt/)
    // Vrai/faux (story #38) : réponse attendue et cases propres à ce type.
    assert.match(text, /### 4\. `t1`: Statement t1\./)
    assert.match(text, /True or false\. Correct answer: \*\*False\*\*/)
    assert.match(text, /- \[ \] The statement is unambiguously true or false/)
    assert.match(text, /record intro --kind human --reviewer/)
    assert.match(text, /^## Key takeaways$/m)
    assert.match(text, /3 key takeaways close the sections of this course/)
    assert.match(text, /### Section 1\. One\n\n- \[ \] First point\.\n- \[ \] Second point continued\.\n- \[ \] Third point\./)
    assert.match(text, /### Section 2\. Two\n\n- \(no key takeaways\)/)
    assert.doesNotMatch(text, /not a section/)

    // --pending : un cours déjà relu par un humain n'a plus de fiche.
    run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok')
    const pending = run(dir, 'sheet', '--pending', '--out', join(dir, 'pending'))
    assert.equal(pending.status, 0, pending.stderr)
    assert.match(pending.stdout, /0 review sheet\(s\) written/)
    assert.notEqual(run(dir, 'sheet', 'nope').status, 0)
  }))
})
