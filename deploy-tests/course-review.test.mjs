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
      { trueFalseStatements: ['t1'], sectionLinks: ['q1'], keyTakeaways: [], authoredFlashcards: [], recallQuestions: [] })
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
    assert.match(release.stderr, /intro: true\/false statements, question-to-section links, key takeaways, authored flashcards or recall questions not confirmed/)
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

  // Story #105 : points clés et flashcards rédigées confirmables un par un, comme les vrai/faux et les liens.
  test('key takeaways and authored flashcards can be confirmed item by item', () => withRepo((dir) => {
    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'), [
      '# Intro', '', '## One', '', 'Text.', '', '### Key takeaways', '', '- First point.', '- Second point', '  continued.', ''
    ].join('\n'))
    const cards = join(dir, 'backend/src/main/resources/flashcards')
    mkdirSync(cards)
    writeFileSync(join(cards, 'intro.json'), JSON.stringify({ courseId: 'intro', cards: [
      { id: 'c1', front: 'Front one?', back: 'Back one', explanation: 'Why one.' }] }))
    run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'Claude', '--notes', 'draft')
    const out = join(dir, 'items')
    assert.equal(run(dir, 'sheet', '--items', '--out', out).status, 0)
    const file = join(out, 'items.md')
    const sheet = readFileSync(file, 'utf8')
    assert.match(sheet, /5 item\(s\) awaiting a human confirmation/)
    assert.match(sheet, /### Key takeaway `s1\.2` \(section 1\. One\)\n\nPoint: Second point continued\./)
    assert.match(sheet, /### Authored flashcard `c1`\n\nFront: Front one\?\n\nBack: Back one\n\nExplanation: Why one\./)
    // empreintes : même calcul que CourseReviewRegisterTest.keyTakeawaySha256 / authoredCardSha256
    const kt = createHash('sha256').update('key-takeaway\nOne\nSecond point continued.').digest('hex')
    const card = createHash('sha256').update('authored-flashcard\nFront one?\nBack one\nWhy one.').digest('hex')
    assert.ok(sheet.includes(`{kt:intro:s1.2:${kt}}`))
    assert.ok(sheet.includes(`{card:intro:c1:${card}}`))

    // l'expert coche le 2e point clé et la carte
    writeFileSync(file, sheet.replace(/- \[ \] ([^\n]*\{kt:intro:s1\.2:)/, '- [x] $1').replace(/- \[ \] ([^\n]*\{card:)/, '- [x] $1'))
    const confirmed = run(dir, 'confirm', '--sheet', file, '--reviewer', 'Dr Ada Lovelace', '--date', '2026-12-05')
    assert.equal(confirmed.status, 0, confirmed.stderr)
    assert.match(confirmed.stdout, /2 item\(s\) confirmed/)
    const entry = register(dir).courses.intro.itemConfirmations
    assert.equal(entry.keyTakeaways['s1.2'].sha256, kt)
    assert.equal(entry.authoredFlashcards.c1.reviewer, 'Dr Ada Lovelace')
    assert.match(run(dir, 'status').stdout, /1 key takeaway\(s\), 0 authored flashcard\(s\)/)

    // le point clé change : sa confirmation ne vaut plus
    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'), [
      '# Intro', '', '## One', '', 'Text.', '', '### Key takeaways', '', '- First point.', '- Second point, reworded.', ''
    ].join('\n'))
    assert.match(run(dir, 'status').stdout, /2 key takeaway\(s\), 0 authored flashcard\(s\)/)
  }))

  // Story #105 : la difficulté DÉDUITE de chaque exemple de code est confirmée par l'expert dans sa fiche.
  test('the review sheet asks the expert to confirm the inferred difficulty of every code example', () => withRepo((dir) => {
    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'), [
      '# Intro', '', '## One', '', 'Text.', '', '```python', 'for x in xs:', '', '    print(x)', '```', '',
      '```python difficulty=hard', 'y = 1', '```', '', '```output', '1', '```', ''
    ].join('\n'))
    // sans rapport des difficultés : la relecture humaine est refusée
    const refused = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', tickedSheet(dir))
    assert.equal(refused.status, 1)
    assert.match(refused.stderr, /practice difficulty of code example\(s\) \[1, 2\] is not in/)

    const sha = (lines) => createHash('sha256').update(lines.join('\n')).digest('hex')
    writeFileSync(join(dir, 'backend/src/test/resources/practice-difficulty.json'), JSON.stringify({ courses: { intro: { examples: [
      { index: 1, section: 1, language: 'python', codeSha256: sha(['for x in xs:', '    print(x)']), firstLine: 'for x in xs:',
        difficulty: 'normal', declared: false, reasons: ['control-flow'], practiceMinutes: 2 },
      { index: 2, section: 1, language: 'python', codeSha256: sha(['y = 1']), firstLine: 'y = 1',
        difficulty: 'hard', declared: true, reasons: [], practiceMinutes: 4 }] } } }))
    const out = join(dir, 'sheets')
    run(dir, 'sheet', 'intro', '--out', out)
    const text = readFileSync(join(out, 'intro.md'), 'utf8')
    assert.match(text, /^## Code examples: practice difficulty$/m)
    assert.match(text, /- \[ \] Example 1 \(`python`, section 1, first line: `for x in xs:`\): inferred difficulty \*\*normal\*\* \(control flow\) is right; otherwise add `difficulty=easy\|normal\|hard`/)
    assert.match(text, /- Example 2 \(`python`, section 1, first line: `y = 1`\): difficulty \*\*hard\*\* declared by the author/)
    assert.doesNotMatch(text, /Example 3/, 'output block: not a practice example')

    // rapport à jour : check sans avertissement ; exemple modifié : avertissement, échec en mode strict (CI)
    assert.doesNotMatch(run(dir, 'check').stderr, /practice-difficulty/)
    // case de difficulté retirée de la fiche : refusée ; complète : relecture humaine inscrite
    const sheet = tickedSheet(dir)
    const filled = readFileSync(sheet, 'utf8')
    writeFileSync(sheet, filled.replace(/- \[x\] Example 1 .*\n/, ''))
    const missing = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', sheet)
    assert.equal(missing.status, 1)
    assert.match(missing.stderr, /box missing from the sheet: - \[ \] Example 1/)
    writeFileSync(sheet, filled)
    const human = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', sheet)
    assert.equal(human.status, 0, human.stderr)
    const course = join(dir, 'backend/src/main/resources/courses/intro.md')
    writeFileSync(course, readFileSync(course, 'utf8').replace('print(x)', 'print(x * 2)'))
    assert.match(run(dir, 'check').stderr, /practice-difficulty\.json does not cover 1 code example\(s\) \(intro#1\)/)
    assert.match(run(dir, 'check', '--strict-triage').stderr, /practice-difficulty\.json does not cover/)
  }))

  test('the end-of-section recall bank is part of the reviewed version and of the review sheet (story #110)', () => withRepo((dir) => {
    const recallDir = join(dir, 'backend/src/main/resources/recall')
    mkdirSync(recallDir, { recursive: true })
    const recall = (prompt) => JSON.stringify({
      courseId: 'intro',
      questions: [{ ...question('s1-a', 1), prompt }, { ...trueFalse('s1-b'), section: 1 }]
    })
    writeFileSync(join(recallDir, 'intro.json'), recall('Recall prompt?'))
    assert.equal(run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'Recall.').status, 0)
    const entry = register(dir).courses.intro
    assert.equal(entry.recallSha256, createHash('sha256').update(recall('Recall prompt?')).digest('hex'))
    assert.deepEqual(entry.recallQuestionsReviewed, ['s1-a', 's1-b'])
    assert.equal(run(dir, 'check').status, 0)

    // La fiche de l'expert liste chaque question de rappel avec ses cases.
    const out = join(dir, 'sheets')
    assert.equal(run(dir, 'sheet', 'intro', '--out', out).status, 0)
    const sheet = readFileSync(join(out, 'intro.md'), 'utf8')
    assert.match(sheet, /## End-of-section recall questions/)
    assert.match(sheet, /### Recall `s1-a` \(section 1\. One\): Recall prompt\?/)
    assert.match(sheet, /- \[ \] Distinct from every exam question/)
    assert.ok(sheet.includes(entry.recallSha256))

    // Une question de rappel modifiée rend la relecture périmée.
    writeFileSync(join(recallDir, 'intro.json'), recall('Changed recall prompt?'))
    const check = run(dir, 'check')
    assert.equal(check.status, 1)
    assert.match(check.stderr, /intro/)
    // Une fiche d'avant la modification est refusée pour une relecture humaine.
    writeFileSync(join(out, 'intro.md'), sheet.replaceAll('- [ ] ', '- [x] '))
    const human = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Ada Lovelace', '--notes', 'Ok.', '--sheet', join(out, 'intro.md'))
    assert.notEqual(human.status, 0)
    assert.match(human.stderr, /not the one of the current version/)
  }))

  // Story #111 : chaque question de rappel est confirmable UNE PAR UNE (fiche --items), et la relecture humaine
  // complète l'inscrit dans humanConfirmations.
  test('recall questions can be confirmed one by one and are part of the human confirmations (story #111)', () => withRepo((dir) => {
    const recallDir = join(dir, 'backend/src/main/resources/recall')
    mkdirSync(recallDir, { recursive: true })
    const bank = (prompt) => JSON.stringify({
      courseId: 'intro', questions: [{ ...question('s1-a', 1), prompt }, { ...trueFalse('s1-b'), section: 1 }]
    })
    writeFileSync(join(recallDir, 'intro.json'), bank('Recall prompt?'))
    assert.equal(run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'Claude', '--notes', 'draft').status, 0)
    assert.match(run(dir, 'status').stdout, /2 recall question\(s\)/)

    const out = join(dir, 'items')
    assert.equal(run(dir, 'sheet', '--items', '--out', out).status, 0)
    const file = join(out, 'items.md')
    const sheet = readFileSync(file, 'utf8')
    assert.match(sheet, /### Recall question `s1-a` \(section 1\. One\)\n\nQuestion: Recall prompt\?/)
    assert.match(sheet, /- b\) Right s1-a \(\*\*correct\*\*\)/)
    // empreinte : même calcul que CourseReviews.recallSha256
    const sha = createHash('sha256').update('recall-question\n1\nCHOICE\nRecall prompt?\na) Wrong s1-a\nb) Right s1-a\nb\nBecause s1-a.').digest('hex')
    assert.ok(sheet.includes(`{recall:intro:s1-a:${sha}}`))

    writeFileSync(file, sheet.replace(/- \[ \] ([^\n]*\{recall:intro:s1-a:)/, '- [x] $1'))
    const confirmed = run(dir, 'confirm', '--sheet', file, '--reviewer', 'Dr Ada Lovelace', '--date', '2026-12-06')
    assert.equal(confirmed.status, 0, confirmed.stderr)
    assert.equal(register(dir).courses.intro.itemConfirmations.recallQuestions['s1-a'].sha256, sha)
    assert.match(run(dir, 'status').stdout, /1 recall question\(s\)/)

    // la question change : sa confirmation ne vaut plus
    writeFileSync(join(recallDir, 'intro.json'), bank('Reworded recall prompt?'))
    assert.match(run(dir, 'status').stdout, /2 recall question\(s\)/)

    // relecture humaine complète : toutes les questions de rappel confirmées
    const human = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', tickedSheet(dir))
    assert.equal(human.status, 0, human.stderr)
    assert.deepEqual(register(dir).courses.intro.humanConfirmations.recallQuestions, ['s1-a', 's1-b'])
    assert.equal(run(dir, 'check', '--require-human').status, 0)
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
      '# Intro', '', '### Lesson summary', '', '- Big idea one.', '- Big idea', '  two.', '- Big idea three.', '',
      '## One', '', 'Text.', '', '```python', '## not a section', '```', '',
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
    // Story #41 : résumé de la leçon, une case par point.
    assert.match(text, /^## Lesson summary$/m)
    assert.match(text, /3 points summarise the whole lesson/)
    assert.match(text, /- \[ \] Big idea one\.\n- \[ \] Big idea two\.\n- \[ \] Big idea three\./)
    assert.match(text, /3 key takeaways close the sections of this course/)
    assert.match(text, /### Section 1\. One\n\n- \[ \] First point\.\n- \[ \] Second point continued\.\n- \[ \] Third point\./)
    assert.match(text, /### Section 2\. Two\n\n- \(no key takeaways\)/)
    assert.doesNotMatch(text, /^#+ not a section/m)

    // --pending : un cours déjà relu par un humain n'a plus de fiche.
    assert.match(text, /To confirm one by one: 1 true\/false statement\(s\) and 1 question-to-section link\(s\)/)
    assert.match(text, /--sheet review-sheets\/intro\.md/)
    // Story #105 : difficulté de l'exemple de code connue (rapport des difficultés) avant la relecture humaine.
    writeFileSync(join(dir, 'backend/src/test/resources/practice-difficulty.json'), JSON.stringify({ courses: { intro: { examples: [
      { index: 1, section: 1, language: 'python', codeSha256: createHash('sha256').update('## not a section').digest('hex'),
        firstLine: '## not a section', difficulty: 'easy', declared: false, reasons: [], practiceMinutes: 1 }] } } }))
    const ticked = run(dir, 'record', 'intro', '--kind', 'human', '--reviewer', 'Dr Ada Lovelace', '--notes', 'ok', '--sheet', tickedSheet(dir))
    assert.equal(ticked.status, 0, ticked.stderr)
    const pending = run(dir, 'sheet', '--pending', '--out', join(dir, 'pending'))
    assert.equal(pending.status, 0, pending.stderr)
    assert.match(pending.stdout, /0 review sheet\(s\) written/)
    assert.notEqual(run(dir, 'sheet', 'nope').status, 0)
  }))

  // Story #101 : une correction faite EN BASE (export /actuator/examedits) est reportée dans le fichier relu et tracée.
  test('adopt reports database edits into the exam file, traces them and makes the course stale', () => withRepo((dir) => {
    const examFile = join(dir, 'backend/src/main/resources/exams/intro.json')
    assert.equal(run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'Pass.').status, 0)
    const base = question('q1', 1)
    const edited = { ...base, prompt: 'Prompt q1, fixed in MongoDB?' }
    const authored = { id: 'db1', type: 'TRUE_FALSE', prompt: 'Written in MongoDB.', correctOptionId: 'true', explanation: 'Database only.', section: 1 }
    const exportFile = join(dir, 'edits.json')
    writeFileSync(exportFile, JSON.stringify({
      count: 2,
      edits: [
        { courseId: 'intro', questionId: 'q1', kind: 'edited', base, edited, changedFields: ['prompt'], fingerprint: 'f'.repeat(64), firstSeenAt: '2026-12-04T10:00:00Z' },
        { courseId: 'intro', questionId: 'db1', kind: 'database-only', base: null, edited: authored, changedFields: ['prompt'], fingerprint: 'e'.repeat(64), firstSeenAt: null }
      ]
    }))
    const adopted = run(dir, 'adopt', '--edits', exportFile, '--date', '2026-12-04')
    assert.equal(adopted.status, 0, adopted.stderr)
    assert.match(adopted.stdout, /intro\/q1: database edit reported/)
    assert.match(adopted.stdout, /record intro --kind/)
    const exam = JSON.parse(readFileSync(examFile, 'utf8'))
    assert.equal(exam.questions[0].prompt, 'Prompt q1, fixed in MongoDB?')
    assert.deepEqual(exam.questions.at(-1), authored)
    assert.deepEqual(register(dir).courses.intro.databaseEdits.map((e) => [e.questionId, e.adoptedAt, e.changedFields]),
      [['q1', '2026-12-04', ['prompt']], ['db1', '2026-12-04', ['prompt']]])
    // le fichier a changé : la relecture doit être inscrite à nouveau, la trace est gardée
    assert.equal(run(dir, 'check').status, 1)
    assert.equal(run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'Edits reviewed.').status, 0)
    assert.equal(register(dir).courses.intro.databaseEdits.length, 2)
    assert.equal(run(dir, 'check').status, 0)
    // relancé : déjà reporté, rien ne change
    assert.match(run(dir, 'adopt', '--edits', exportFile).stdout, /Nothing to adopt/)

    // le fichier a changé depuis la version de base de la modification : refus, rien n'est écrit
    const before = readFileSync(examFile, 'utf8')
    writeFileSync(exportFile, JSON.stringify({ edits: [{ courseId: 'intro', questionId: 'q2', kind: 'edited', base: { ...question('q2'), prompt: 'Older?' }, edited: { ...question('q2'), prompt: 'Other?' } }] }))
    const refused = run(dir, 'adopt', '--edits', exportFile)
    assert.equal(refused.status, 1)
    assert.match(refused.stderr, /Nothing adopted:\nintro\/q2: the exam file no longer holds the version/)
    assert.equal(readFileSync(examFile, 'utf8'), before)
    assert.notEqual(run(dir, 'adopt', '--edits', join(dir, 'backend/src/main/resources/course-reviews.json')).status, 0)
  }))

  // Story #121 : banque de RAPPEL modifiée ou créée en ligne (export recall-edits.json de l'écran Admin) reportée
  // dans recall/<courseId>.json, tracée, puis confirmable un par un dans sa version en ligne.
  test('adopt-recall reports online recall edits into the recall file, then the online version can be confirmed', () => withRepo((dir) => {
    const recallDir = join(dir, 'backend/src/main/resources/recall')
    mkdirSync(recallDir, { recursive: true })
    const recallFile = join(recallDir, 'intro.json')
    const shipped = [
      { id: 's1-a', section: 1, prompt: 'Recall prompt?', options: [{ id: 'a', label: 'Wrong' }, { id: 'b', label: 'Right' }], correctOptionId: 'b', explanation: 'Because.' },
      { id: 's1-b', section: 1, type: 'TRUE_FALSE', prompt: 'Recall statement.', correctOptionId: 'true', explanation: 'Indeed.' }
    ]
    writeFileSync(recallFile, JSON.stringify({ courseId: 'intro', questions: shipped }, null, 2) + '\n')
    assert.equal(run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'Pass.').status, 0)
    // forme stockée en base (AdminQuestion, nulls compris), comme l'API la sérialise
    const stored = (q) => ({ id: q.id, type: q.type ?? null, prompt: q.prompt, options: q.options ?? null, correctOptionId: q.correctOptionId,
      acceptedAnswers: null, explanation: q.explanation, section: q.section, formerIds: null })
    const fixed = { ...shipped[0], prompt: 'Recall prompt, fixed online?' }
    const created = { id: 's1-c', section: 1, type: 'TRUE_FALSE', prompt: 'Created online.', correctOptionId: 'false', explanation: 'Online.' }
    const exportFile = join(dir, 'recall-edits.json')
    const exported = (base) => JSON.stringify({
      fileName: 'recall-edits.json', format: 'learnai-recall-edits/1',
      edits: [{ courseId: 'intro', fingerprint: 'f'.repeat(64), fileFingerprint: 'e'.repeat(64), updatedAt: '2026-12-08T10:00:00Z',
        base: base.map(stored), edited: [fixed, shipped[1], created].map(stored) }]
    })
    // le fichier a changé depuis la version de base : refus, rien n'est écrit
    writeFileSync(exportFile, exported([{ ...shipped[0], prompt: 'Older?' }, shipped[1]]))
    const before = readFileSync(recallFile, 'utf8')
    const refused = run(dir, 'adopt-recall', '--edits', exportFile)
    assert.equal(refused.status, 1)
    assert.match(refused.stderr, /Nothing adopted:\nintro: the recall file no longer holds the version/)
    assert.equal(readFileSync(recallFile, 'utf8'), before)
    // export d'un autre outil : refusé
    assert.notEqual(run(dir, 'adopt-recall', '--edits', join(dir, 'backend/src/main/resources/course-reviews.json')).status, 0)

    writeFileSync(exportFile, exported(shipped))
    const adopted = run(dir, 'adopt-recall', '--edits', exportFile, '--date', '2026-12-08')
    assert.equal(adopted.status, 0, adopted.stderr)
    assert.match(adopted.stdout, /intro: online recall edits reported in recall\/intro\.json/)
    assert.match(adopted.stdout, /record intro --kind/)
    // format des fichiers : valeurs par défaut et nulls retirés, ordre des clés des fichiers
    assert.deepEqual(JSON.parse(readFileSync(recallFile, 'utf8')), { courseId: 'intro', questions: [fixed, shipped[1], created] })
    assert.deepEqual(Object.keys(JSON.parse(readFileSync(recallFile, 'utf8')).questions[2]),
      ['id', 'section', 'type', 'prompt', 'correctOptionId', 'explanation'])
    assert.deepEqual(register(dir).courses.intro.recallDatabaseEdits,
      [{ fingerprint: 'f'.repeat(64), questions: ['s1-a', 's1-b', 's1-c'], adoptedAt: '2026-12-08' }])
    // relancé : déjà reporté
    assert.match(run(dir, 'adopt-recall', '--edits', exportFile).stdout, /Nothing to adopt/)
    // le cours redevient à relire ; la trace est gardée par record
    assert.equal(run(dir, 'check').status, 1)
    assert.equal(run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'Recall edits reviewed.').status, 0)
    assert.equal(register(dir).courses.intro.recallDatabaseEdits.length, 1)
    assert.equal(run(dir, 'check').status, 0)
    // la question créée en ligne se confirme désormais une par une (jeton de l'écran Admin = empreinte de la version en ligne)
    const sha = createHash('sha256').update('recall-question\n1\nTRUE_FALSE\nCreated online.\n\nfalse\nOnline.').digest('hex')
    const sheet = join(dir, 'expert-confirmations.md')
    writeFileSync(sheet, `- [x] Recall question (edited online) checked: Created online. (false) {recall:intro:s1-c:${sha}}\n`)
    const confirmed = run(dir, 'confirm', '--sheet', sheet, '--reviewer', 'Dr Ada Lovelace')
    assert.equal(confirmed.status, 0, confirmed.stderr)
    assert.equal(register(dir).courses.intro.itemConfirmations.recallQuestions['s1-c'].sha256, sha)

    // cours créé en ligne (sans fichier de cours) ou banque vidée : refus explicite
    writeFileSync(exportFile, JSON.stringify({ format: 'learnai-recall-edits/1', edits: [{ courseId: 'online-only', base: null, edited: [stored(created)] }] }))
    assert.match(run(dir, 'adopt-recall', '--edits', exportFile).stderr, /online-only: unknown course/)
    writeFileSync(exportFile, JSON.stringify({ format: 'learnai-recall-edits/1', edits: [{ courseId: 'intro', base: null, edited: [] }] }))
    assert.match(run(dir, 'adopt-recall', '--edits', exportFile).stderr, /intro: the recall bank was emptied online/)
  }))

  // Story #101 : l'analyse automatique (approchée) ordonne la relecture des liens, l'expert tranche.
  test('sheet --items puts the most doubtful links first from the triage report, and --limit makes a batch', () => withRepo((dir) => {
    const examFile = join(dir, 'backend/src/main/resources/exams/intro.json')
    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'), '# Intro\n\n## One\n\nText.\n\n## Two\n\nMore.\n')
    writeFileSync(examFile, JSON.stringify({ courseId: 'intro', questions: [question('q1', 1), question('q2', 2), question('q3', 1), trueFalse('t1')] }))
    const linkSha = (id, order, title) => createHash('sha256').update(`section-link\nPrompt ${id}?\n${order}\n${title}`).digest('hex')
    const triage = join(dir, 'triage.json')
    writeFileSync(triage, JSON.stringify({
      minMeaningRatio: 0.5,
      links: [
        { courseId: 'intro', questionId: 'q1', section: 1, sha256: linkSha('q1', 1, 'One'), meaningRatio: 0.9, closestSection: 1, sharedTermsRatio: 1 },
        { courseId: 'intro', questionId: 'q2', section: 2, sha256: linkSha('q2', 2, 'Two'), meaningRatio: 0.55, closestSection: 1, sharedTermsRatio: 0.4 },
        // empreinte périmée (contenu changé depuis le rapport) : ignorée
        { courseId: 'intro', questionId: 'q3', section: 1, sha256: 'f'.repeat(64), meaningRatio: 0.1, closestSection: 2, sharedTermsRatio: 0 }
      ]
    }))
    const out = join(dir, 'items')
    assert.equal(run(dir, 'sheet', '--items', '--triage', triage, '--out', out).status, 0)
    const sheet = readFileSync(join(out, 'items.md'), 'utf8')
    const order = [...sheet.matchAll(/^### (?:Link|True\/false) `(\w+)`/gm)].map((m) => m[1])
    // story #102 : q3 (modifié depuis le rapport) est ESTIMÉ par les termes communs (aucun ici => le plus douteux)
    assert.deepEqual(order, ['q3', 'q2', 'q1', 't1'], 'doubtful links first (reported or estimated), then true/false')
    assert.match(sheet, /rough estimate, the triage report does not cover this link yet\): shared terms 0\.00/)
    assert.match(sheet, /closeness in meaning 0\.55 of the closest section, shared terms 0\.40; closest section: 1\. One\./)
    assert.match(sheet, /they do not understand the text/)
    assert.doesNotMatch(sheet, /closeness in meaning 0\.10/)

    assert.equal(run(dir, 'sheet', '--items', '--triage', triage, '--limit', '1', '--out', out).status, 0)
    const batch = readFileSync(join(out, 'items.md'), 'utf8')
    assert.match(batch, /1 item\(s\) awaiting a human confirmation in this sheet \(4 in total\)/)
    assert.match(batch, /### Link `q3`/)
    assert.doesNotMatch(batch, /### Link `q2`/)
    // sans rapport : la fiche reste complète, dans l'ordre du fichier
    assert.equal(run(dir, 'sheet', '--items', '--triage', join(dir, 'none.json'), '--out', out).status, 0)
    assert.match(readFileSync(join(out, 'items.md'), 'utf8'), /4 item\(s\) awaiting/)
  }))

  // Story #102 : le rapport de tri VERSIONNÉ sert sans build ; un lien qu'il ne couvre pas est estimé et signalé.
  test('sheet --items reads the shipped triage report without a build, estimates uncovered links, and check flags them', () => withRepo((dir) => {
    const examFile = join(dir, 'backend/src/main/resources/exams/intro.json')
    writeFileSync(join(dir, 'backend/src/main/resources/courses/intro.md'),
      '# Intro\n\n## Lists\n\nPrompt lists.\n\n## Loops\n\nBecause loops repeat, the right prompt loops.\n')
    writeFileSync(examFile, JSON.stringify({ courseId: 'intro', questions: [question('q1', 1), question('q2', 1)] }))
    const linkSha = (id, order, title) => createHash('sha256').update(`section-link\nPrompt ${id}?\n${order}\n${title}`).digest('hex')
    const shipped = join(dir, 'backend/src/test/resources/section-link-triage.json')
    writeFileSync(shipped, JSON.stringify({
      minMeaningRatio: 0.5,
      links: [{ courseId: 'intro', questionId: 'q1', section: 1, sha256: linkSha('q1', 1, 'Lists'), meaningRatio: 0.7, closestSection: 1, sharedTermsRatio: 1 }]
    }))
    const out = join(dir, 'items')
    assert.equal(run(dir, 'sheet', '--items', '--out', out).status, 0)
    const sheet = readFileSync(join(out, 'items.md'), 'utf8')
    assert.match(sheet, /### Link `q1`[\s\S]*closeness in meaning 0\.70/, 'the shipped report is read without --triage')
    // q2 : absent du rapport => estimé (« prompt » commun avec Lists, « prompt », « because », « right » avec Loops)
    assert.match(sheet, /### Link `q2`[\s\S]*rough estimate[^\n]*shared terms 0\.33 of the closest section; closest section: 2\. Loops\./)
    const order = [...sheet.matchAll(/^### Link `(\w+)`/gm)].map((m) => m[1])
    assert.deepEqual(order, ['q2', 'q1'])
    run(dir, 'record', 'intro', '--kind', 'ai-assisted', '--reviewer', 'James (IA)', '--notes', 'ok')
    // Story #103 : rapport périmé = simple avertissement (les tests du backend le régénèrent) ; échec en CI seulement
    const check = run(dir, 'check')
    assert.equal(check.status, 0, check.stderr)
    assert.match(check.stderr, /Warning: [^\n]*section-link-triage\.json does not cover 1 current link\(s\) \(intro\/q2\): run the backend tests/)
    const strict = run(dir, 'check', '--strict-triage')
    assert.equal(strict.status, 1)
    assert.match(strict.stderr, /section-link-triage\.json does not cover 1 current link\(s\) \(intro\/q2\)/)
  }))
})
