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
/** Fiche de relecture de la version actuelle, remplie par l'expert : toutes les cases cochées. */
function tickedSheet(dir, course = 'intro') {
  const out = join(dir, 'filled')
  assert.equal(run(dir, 'sheet', course, '--out', out).status, 0)
  const file = join(out, `${course}.md`)
  writeFileSync(file, readFileSync(file, 'utf8').replaceAll('- [ ] ', '- [x] '))
  return file
}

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

  test('a question removed from the exam must be declared: formerIds (renamed) or --retire (removed)', () => withRepo((dir) => {
    const exam = join(dir, 'backend/src/main/resources/exams/intro.json')
    const record = (...extra) => run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)',
      '--notes', 'Pass.', '--date', '2026-12-04', ...extra)
    assert.equal(record().status, 0)
    // Renommage NON déclaré : q2 devient q2-new avec un autre énoncé, sans formerIds => refusé, signalé par check.
    writeFileSync(exam, JSON.stringify({ courseId: 'intro', questions: [question('q1', 1), question('q2-new'), shortAnswer('s1'), trueFalse('t1')] }))
    const refused = record()
    assert.equal(refused.status, 1)
    assert.match(refused.stderr, /question\(s\) q2 removed from the exam\. Renamed\? Add the former id to "formerIds"/)
    assert.deepEqual(register(dir).courses.intro.examQuestionsReviewed, ['q1', 'q2', 's1', 't1'], 'register unchanged')
    const check = run(dir, 'check')
    assert.equal(check.status, 1)
    assert.match(check.stderr, /intro: question\(s\) q2 removed without formerIds \(renamed\?\) nor --retire/)
    // Déclaré : accepté.
    writeFileSync(exam, JSON.stringify({ courseId: 'intro', questions: [question('q1', 1), { ...question('q2-new'), formerIds: ['q2'] }, shortAnswer('s1'), trueFalse('t1')] }))
    assert.equal(record().status, 0)
    assert.equal(register(dir).courses.intro.retiredQuestionIds, undefined)
    // Vraiment retirée : --retire, inscrit dans le registre (et plus jamais redemandé).
    writeFileSync(exam, JSON.stringify({ courseId: 'intro', questions: [question('q1', 1), { ...question('q2-new'), formerIds: ['q2'] }, shortAnswer('s1')] }))
    assert.equal(record().status, 1)
    assert.equal(record('--retire', 't1').status, 0)
    assert.deepEqual(register(dir).courses.intro.retiredQuestionIds, ['t1'])
    assert.equal(record().status, 0)
    assert.deepEqual(register(dir).courses.intro.retiredQuestionIds, ['t1'])
    assert.equal(run(dir, 'check').status, 0)
  }))

  test('a human review unlocks the public release until the course changes again', () => withRepo((dir) => {
    run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'First pass.')
    const human = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'Checked the maths.', '--append-notes', '--sheet', tickedSheet(dir))
    assert.equal(human.status, 0, human.stderr)
    assert.equal(register(dir).courses.intro.notes, 'First pass. Checked the maths.')
    // Story #95 : affirmations vrai/faux et liens question -> section confirmés un par un par l'expert.
    assert.deepEqual(register(dir).courses.intro.humanConfirmations,
      { trueFalseStatements: ['t1'], sectionLinks: ['q1'], keyTakeaways: [], authoredFlashcards: [] })
    const ok = run(dir, 'check', '--require-human')
    assert.equal(ok.status, 0, ok.stderr)
    assert.match(ok.stdout, /1\/1 course\(s\) reviewed by a human/)

    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'), '# Intro\n\n## One\n\nChanged.\n')
    const stale = run(dir, 'check', '--require-human')
    assert.equal(stale.status, 1)
    assert.match(stale.stderr, /intro: review stale/)
  }))

  test('a human review requires the review sheet of the current version with every box ticked', () => withRepo((dir) => {
    const missing = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok')
    assert.notEqual(missing.status, 0)
    assert.match(missing.stderr, /requires --sheet/)

    const file = tickedSheet(dir)
    const filled = readFileSync(file, 'utf8')
    // une case vrai/faux oubliée
    writeFileSync(file, filled.replace('- [x] The statement is unambiguously true or false', '- [ ] The statement is unambiguously true or false'))
    const unticked = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', file)
    assert.notEqual(unticked.status, 0)
    assert.match(unticked.stderr, /1 box\(es\) not ticked/)
    // la case du lien question -> section supprimée de la fiche
    writeFileSync(file, filled.replace(/- \[x\] The linked course section.*\n/, ''))
    const removed = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', file)
    assert.notEqual(removed.status, 0)
    assert.match(removed.stderr, /box missing from the sheet: - \[ \] The linked course section/)
    // fiche d'une version antérieure du cours
    writeFileSync(file, filled)
    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'), '# Intro\n\n## One\n\nChanged.\n')
    const old = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', file)
    assert.notEqual(old.status, 0)
    assert.match(old.stderr, /not the one of the current version/)
    assert.deepEqual(register(dir).courses, {})

    // dossier de fiches (plusieurs cours) : intro.md du dossier
    const ok = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', dirname(tickedSheet(dir)))
    assert.equal(ok.status, 0, ok.stderr)
  }))

  test('the public release requires the true/false statements and the section links to be confirmed', () => withRepo((dir) => {
    run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', tickedSheet(dir))
    assert.equal(run(dir, 'check', '--require-human').status, 0)
    const status = run(dir, 'status')
    assert.match(status.stdout, /Awaiting a human confirmation: 0 true\/false statement\(s\), 0 question-to-section link\(s\)/)

    // ancienne entrée humaine (avant la story #95) : sans confirmations => diffusion refusée
    const data = register(dir)
    delete data.courses.intro.humanConfirmations
    writeFileSync(join(dir, 'backend/src/main/resources/course-reviews.json'), JSON.stringify(data))
    const release = run(dir, 'check', '--require-human')
    assert.equal(release.status, 1)
    assert.match(release.stderr, /intro: true\/false statements, question-to-section links, key takeaways or authored flashcards not confirmed/)
    assert.equal(run(dir, 'check').status, 0, 'hors diffusion publique, le registre reste valide')
    assert.match(run(dir, 'status').stdout, /Awaiting a human confirmation: 1 true\/false statement\(s\), 1 question-to-section link\(s\)/)
  }))

  // Story #99 : vrai/faux et liens confirmés un par un, partiellement, indépendamment de la relecture du cours.
  test('true/false statements and section links can be confirmed item by item, and a changed item comes back', () => withRepo((dir) => {
    run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'Claude', '--notes', 'draft')
    const out = join(dir, 'items')
    assert.equal(run(dir, 'sheet', '--items', '--out', out).status, 0)
    const file = join(out, 'items.md')
    const sheet = readFileSync(file, 'utf8')
    assert.match(sheet, /2 item\(s\) awaiting a human confirmation/)
    assert.match(sheet, /Statement: Statement t1\./)
    assert.match(sheet, /Linked course section: 1\. One/)

    // l'expert ne coche que le vrai/faux : seul lui est confirmé
    writeFileSync(file, sheet.replace(/- \[ \] (Unambiguously[^\n]*\{tf:)/, '- [x] $1'))
    assert.equal(run(dir, 'confirm', '--sheet', file, '--reviewer', 'GPT helper').status, 1, 'reviewer must be human')
    const confirmed = run(dir, 'confirm', '--sheet', file, '--reviewer', 'Dr Ada Lovelace', '--date', '2026-12-04')
    assert.equal(confirmed.status, 0, confirmed.stderr)
    assert.match(confirmed.stdout, /1 item\(s\) confirmed/)
    const item = register(dir).courses.intro.itemConfirmations.trueFalseStatements.t1
    assert.equal(item.reviewer, 'Dr Ada Lovelace')
    assert.equal(item.confirmedAt, '2026-12-04')
    assert.match(item.sha256, /^[0-9a-f]{64}$/)
    assert.match(run(dir, 'status').stdout, /Awaiting a human confirmation: 0 true\/false statement\(s\), 1 question-to-section link\(s\)/)
    // la nouvelle fiche ne propose plus que le lien
    run(dir, 'sheet', '--items', '--out', out)
    assert.match(readFileSync(file, 'utf8'), /1 item\(s\) awaiting/)

    // une nouvelle relecture du cours (record) garde les confirmations élément par élément
    run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'Claude', '--notes', 'again')
    assert.ok(register(dir).courses.intro.itemConfirmations.trueFalseStatements.t1)

    // l'affirmation change : sa confirmation ne vaut plus, et une fiche ancienne est refusée
    const examFile = join(dir, 'backend/src/main/resources/exams/intro.json')
    const exam = JSON.parse(readFileSync(examFile, 'utf8'))
    exam.questions[3].prompt = 'Statement t1, reworded.'
    writeFileSync(examFile, JSON.stringify(exam))
    assert.match(run(dir, 'status').stdout, /1 true\/false statement\(s\), 1 question-to-section link/)
    // (la fiche précédente ne contenait que le lien : le confirmer ne touche pas le vrai/faux modifié)
    writeFileSync(file, readFileSync(file, 'utf8').replaceAll('- [ ] ', '- [x] '))
    assert.equal(run(dir, 'confirm', '--sheet', file, '--reviewer', 'Dr Ada Lovelace').status, 0)
    assert.match(run(dir, 'status').stdout, /1 true\/false statement\(s\), 0 question-to-section link/)
    run(dir, 'sheet', '--items', '--out', out)
    writeFileSync(file, readFileSync(file, 'utf8').replaceAll('- [ ] ', '- [x] '))
    exam.questions[3].explanation = 'Changed again.'
    writeFileSync(examFile, JSON.stringify(exam))
    const refused = run(dir, 'confirm', '--sheet', file, '--reviewer', 'Dr Ada Lovelace')
    assert.equal(refused.status, 1)
    assert.match(refused.stderr, /intro\/t1: changed since the sheet was written/)
  }))

  // Story #98 : flashcards rédigées et points clés intégrés au registre de relecture.
  test('authored flashcards are part of the reviewed version, and every card and key takeaway is confirmed one by one', () => withRepo((dir) => {
    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'), [
      '# Intro', '', '## One', '', 'Text.', '', '### Key takeaways', '', '- First point.', '- Second point.', ''
    ].join('\n'))
    run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'First pass.')
    assert.equal(run(dir, 'check').status, 0)
    assert.equal(register(dir).courses.intro.flashcardsSha256, undefined)

    const cards = join(dir, 'backend/src/main/resources/flashcards')
    mkdirSync(cards)
    const deck = JSON.stringify({ courseId: 'intro', cards: [
      { id: 'c1', front: 'Front one?', back: 'Back one', explanation: 'Why one.' },
      { id: 'c2', front: 'Front two?', back: 'Back two' }] })
    writeFileSync(join(cards, 'intro.json'), deck)
    const stale = run(dir, 'check')
    assert.equal(stale.status, 1, 'cartes ajoutées : relecture périmée')
    assert.match(stale.stderr, /intro: review stale/)

    run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'Cards.', '--append-notes')
    const entry = register(dir).courses.intro
    assert.equal(entry.flashcardsSha256, createHash('sha256').update(deck).digest('hex'))
    assert.deepEqual(entry.flashcardsReviewed, ['c1', 'c2'])
    assert.equal(run(dir, 'check').status, 0)
    assert.match(run(dir, 'status').stdout, /2 key takeaway\(s\), 2 authored flashcard\(s\)/)

    // Fiche : chaque carte et chaque point clé a sa case ; empreinte des cartes exigée.
    const out = join(dir, 'sheets')
    run(dir, 'sheet', 'intro', '--out', out)
    const text = readFileSync(join(out, 'intro.md'), 'utf8')
    assert.match(text, /Authored flashcards: `backend\/src\/main\/resources\/flashcards\/intro\.json`/)
    assert.match(text, /^## Authored flashcards$/m)
    assert.match(text, /### Card `c1`\n\nFront: Front one\?\n\nBack: Back one\n\nExplanation: Why one\./)
    assert.equal(text.match(/- \[ \] Correct, answerable from the course/g).length, 2)
    assert.match(text, /- \[ \] First point\./)

    const sheet = tickedSheet(dir)
    const filled = readFileSync(sheet, 'utf8')
    writeFileSync(sheet, filled.replace(/- \[x\] Correct, answerable from the course.*\n/, ''))
    const missing = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', sheet)
    assert.notEqual(missing.status, 0)
    assert.match(missing.stderr, /box missing from the sheet: - \[ \] Correct, answerable/)
    writeFileSync(sheet, filled)
    const human = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', sheet)
    assert.equal(human.status, 0, human.stderr)
    assert.deepEqual(register(dir).courses.intro.humanConfirmations.keyTakeaways, ['s1.1', 's1.2'])
    assert.deepEqual(register(dir).courses.intro.humanConfirmations.authoredFlashcards, ['c1', 'c2'])
    assert.equal(run(dir, 'check', '--require-human').status, 0)

    // Une carte ajoutée ensuite : relecture périmée, nouvelle confirmation exigée.
    writeFileSync(join(cards, 'intro.json'), deck.replace(']}', ',{"id":"c3","front":"Three?","back":"3"}]}'))
    assert.equal(run(dir, 'check', '--require-human').status, 1)
  }))

  test('a human review must name the human reviewer', () => withRepo((dir) => {
    const refused = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'James (relecture assistée par IA)', '--notes', 'x', '--sheet', tickedSheet(dir))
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
    assert.match(text, /To confirm one by one: 1 true\/false statement\(s\) and 1 question-to-section link\(s\)/)
    assert.match(text, /--sheet review-sheets\/intro\.md/)
    const ticked = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', tickedSheet(dir))
    assert.equal(ticked.status, 0, ticked.stderr)
    const pending = run(dir, 'sheet', '--pending', '--out', join(dir, 'pending'))
    assert.equal(pending.status, 0, pending.stderr)
    assert.match(pending.stdout, /0 review sheet\(s\) written/)
    assert.notEqual(run(dir, 'sheet', 'nope').status, 0)
  }))
})
