// Story #139 : registre de relecture des TRADUCTIONS françaises (scripts/translation-review.py) sur un dépôt
// factice : inscription de la version actuelle, « à relire » quand la traduction OU sa source anglaise change,
// fiche de l'expert (termes techniques, réponses acceptées) et barrière de diffusion publique (relecture humaine).
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts', 'translation-review.py')
const RES = 'backend/src/main/resources'

const exam = (answers) => JSON.stringify({
  courseId: 'intro',
  questions: [{ id: 's1', type: 'SHORT_ANSWER', prompt: 'Which?', acceptedAnswers: answers, explanation: 'Since.' }]
})

function withRepo(fn) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-translation-review-'))
  try {
    for (const d of ['courses', 'exams', 'roadmap', 'i18n/fr/courses', 'i18n/fr/exams', 'i18n/fr/roadmap']) {
      mkdirSync(join(dir, RES, d), { recursive: true })
    }
    writeFileSync(join(dir, RES, 'courses/intro.md'), '# Intro\n\n## One\n\nA neural network learns.\n')
    writeFileSync(join(dir, RES, 'i18n/fr/courses/intro.md'),
      '# Intro\n\n## Un\n\nUn **réseau de neurones (neural network)** apprend.\n')
    writeFileSync(join(dir, RES, 'exams/intro.json'), exam(['answer']))
    writeFileSync(join(dir, RES, 'i18n/fr/exams/intro.json'), exam(['réponse', 'answer']))
    writeFileSync(join(dir, RES, 'roadmap/r.json'), '{"title":"Title"}\n')
    writeFileSync(join(dir, RES, 'i18n/fr/roadmap/r.json'), '{"title":"Titre"}\n')
    fn(dir)
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

const run = (dir, ...args) => spawnSync('python3', [SCRIPT, '--root', dir, ...args], { encoding: 'utf8' })
const register = (dir) => JSON.parse(readFileSync(join(dir, RES, 'translation-reviews.json'), 'utf8')).translations
const sha = (text) => createHash('sha256').update(text).digest('hex')
const AI = ['record', 'all', '--kind', 'ai-assisted', '--reviewer', 'Bot (IA)', '--notes', 'auto', '--date', '2026-12-09']

describe('translation-review.py', () => {
  test('a shipped translation without review fails the check, then is recorded with both fingerprints', () => withRepo((dir) => {
    const before = run(dir, 'check')
    assert.equal(before.status, 1)
    assert.match(before.stderr, /course:intro: review missing/)
    assert.match(before.stderr, /roadmap:r: review missing/)

    assert.equal(run(dir, ...AI).status, 0)
    assert.equal(run(dir, 'check').status, 0)
    const roadmap = register(dir)['roadmap:r']
    assert.deepEqual(roadmap.files, ['i18n/fr/roadmap/r.json', 'roadmap/r.json'])
    // même calcul que TranslationReviewRegisterTest (Java)
    const expected = sha(`i18n/fr/roadmap/r.json:${sha('{"title":"Titre"}\n')}\nroadmap/r.json:${sha('{"title":"Title"}\n')}`)
    assert.equal(roadmap.translationSha256, expected)
    assert.equal(roadmap.reviewerKind, 'ai-assisted')
  }))

  test('changing the English source makes the translation to be reviewed again', () => withRepo((dir) => {
    run(dir, ...AI)
    writeFileSync(join(dir, RES, 'exams/intro.json'), exam(['answer', 'another']))
    const r = run(dir, 'check')
    assert.equal(r.status, 1)
    assert.match(r.stderr, /course:intro: review outdated/)
    assert.doesNotMatch(r.stderr, /roadmap:r/)
  }))

  test('a public release requires a human review whose sheet confirms every term and accepted answers', () => withRepo((dir) => {
    run(dir, ...AI)
    assert.equal(run(dir, 'check', '--require-human').status, 1)
    const out = join(dir, 'sheets')
    assert.equal(run(dir, 'sheet', 'course:intro', '--out', out).status, 0)
    const sheetFile = join(out, 'course_intro.md')
    const sheet = readFileSync(sheetFile, 'utf8')
    assert.match(sheet, /\{term:neural-network\} « Un réseau de neurones \(neural network\) »/)
    assert.match(sheet, /\{answers:exam:s1\} Which\? — FR: réponse \| answer — EN: answer/)

    const human = ['record', 'course:intro', '--kind', 'human', '--reviewer', 'Dr Expert', '--notes', 'ok']
    assert.match(run(dir, ...human).stderr, /requires --sheet/)
    const partial = run(dir, ...human, '--sheet', sheetFile)
    assert.equal(partial.status, 1)
    assert.match(partial.stderr, /not ticked/)
    writeFileSync(sheetFile, sheet.replaceAll('- [ ]', '- [x]'))
    assert.match(run(dir, 'record', 'course:intro', '--kind', 'human', '--reviewer', 'AI helper', '--notes', 'x',
      '--sheet', sheetFile).stderr, /human expert/)
    assert.equal(run(dir, ...human, '--sheet', sheetFile).status, 0)
    assert.deepEqual(register(dir)['course:intro'].humanConfirmations, ['answers:exam:s1', 'term:neural-network'])

    // la roadmap n'est toujours pas relue par un humain
    const r = run(dir, 'check', '--require-human')
    assert.equal(r.status, 1)
    assert.doesNotMatch(r.stderr, /course:intro/)
    assert.match(r.stderr, /roadmap:r: not reviewed and confirmed by a human/)

    // fiche d'une version précédente refusée
    writeFileSync(join(dir, RES, 'i18n/fr/courses/intro.md'), '# Intro\n\n## Un\n\nTexte.\n')
    assert.match(run(dir, ...human, '--sheet', sheetFile).stderr, /not the one of the current version/)
  }))

  // Story #142 : les définitions du glossaire (EN + FR) et ses équivalences forment l'unité glossary:definitions.
  test('the glossary definitions are a unit whose human review confirms every definition', () => withRepo((dir) => {
    mkdirSync(join(dir, RES, 'glossary'), { recursive: true })
    const defs = { terms: [{ term: 'neural network', definition: { en: 'A model made of layers.', fr: 'Modèle en couches.' } },
      { term: 'token', definition: { en: 'A piece of text.', fr: 'Morceau de texte.' } }] }
    writeFileSync(join(dir, RES, 'glossary/definitions.json'), JSON.stringify(defs))
    writeFileSync(join(dir, RES, 'i18n/glossary-fr.txt'), '# commentaire\n!statistique = statistic\nréseau de neurones = neural network\njeton|jetons = token\n'
      // Story #154 : décisions de sens par leçon (!<id>: autre sens, =<id>: même sens) : jamais des définitions
      + '!intro: réseau = neural network\n=intro: jetons = token\n')
    const before = run(dir, 'check')
    assert.match(before.stderr, /glossary:definitions: review missing/)
    assert.equal(run(dir, ...AI).status, 0)
    const entry = register(dir)['glossary:definitions']
    assert.deepEqual(entry.files, ['glossary/definitions.json', 'i18n/glossary-fr.txt'])
    assert.deepEqual(entry.checked, ['french', 'meaning', 'technical-terms', 'english'])
    assert.equal(run(dir, 'check').status, 0)

    const out = join(dir, 'sheets')
    assert.equal(run(dir, 'sheet', 'glossary:definitions', '--out', out).status, 0)
    const sheetFile = join(out, 'glossary_definitions.md')
    const sheet = readFileSync(sheetFile, 'utf8')
    assert.match(sheet, /\{definition:neural-network\} neural network = réseau de neurones — EN: A model made of layers\. — FR: Modèle en couches\./)
    assert.match(sheet, /\{definition:token\} token = jeton/)
    assert.equal((sheet.match(/\{definition:/g) || []).length, 2)
    // Story #160 : chaque décision de sens est une case à confirmer (jamais une définition)
    assert.match(sheet, /\{sense:intro:neural-network\} !intro: réseau = neural network — other sense/)
    assert.match(sheet, /\{sense:intro:token\} =intro: jetons = token — same sense/)
    assert.doesNotMatch(sheet, /\{definition:intro/)
    assert.doesNotMatch(sheet, /accepted-answers/)
    // une case retirée (définition non confirmée) est refusée
    writeFileSync(sheetFile, sheet.replaceAll('- [ ]', '- [x]').replace(/^.*\{definition:token\}.*$/m, ''))
    const human = ['record', 'glossary:definitions', '--kind', 'human', '--reviewer', 'Dr Expert', '--notes', 'ok', '--sheet', sheetFile]
    assert.match(run(dir, ...human).stderr, /removed from the sheet, e\.g\. definition:token/)
    writeFileSync(sheetFile, sheet.replaceAll('- [ ]', '- [x]'))
    assert.equal(run(dir, ...human).status, 0)
    assert.deepEqual(register(dir)['glossary:definitions'].humanConfirmations,
      ['definition:neural-network', 'definition:token', 'sense:intro:neural-network', 'sense:intro:token'])

    // une équivalence modifiée rend le glossaire « à relire »
    writeFileSync(join(dir, RES, 'i18n/glossary-fr.txt'), 'réseau neuronal = neural network\njeton = token\n')
    assert.match(run(dir, 'check').stderr, /glossary:definitions: review outdated/)
  }))

  test('an entry left for a removed translation fails the check', () => withRepo((dir) => {
    run(dir, ...AI)
    rmSync(join(dir, RES, 'i18n/fr/roadmap/r.json'))
    const r = run(dir, 'check')
    assert.equal(r.status, 1)
    assert.match(r.stderr, /roadmap:r: entry without any shipped translation/)
  }))
  // Story #162 : l'expert remplit les fiches au fil de l'eau ; « progress » mesure l'avancement et
  // « record --ready » inscrit d'un coup les unités dont la fiche est entièrement cochée (les autres restent).
  test('progress follows the filled sheets and record --ready records only the fully ticked ones', () => withRepo((dir) => {
    run(dir, ...AI)
    const out = join(dir, 'sheets')
    const none = JSON.parse(run(dir, 'progress', '--sheets', out, '--json').stdout).units
    assert.deepEqual(none['roadmap:r'], { state: 'no-sheet', ticked: 0, total: 5 })
    assert.equal(run(dir, 'sheet', '--pending', '--out', out).status, 0)
    const courseSheet = join(out, 'course_intro.md')
    const roadmapSheet = join(out, 'roadmap_r.md')
    const course = readFileSync(courseSheet, 'utf8')
    writeFileSync(courseSheet, course.replace('- [ ]', '- [x]'))
    writeFileSync(roadmapSheet, readFileSync(roadmapSheet, 'utf8').replaceAll('- [ ]', '- [x]'))
    const partial = JSON.parse(run(dir, 'progress', '--sheets', out, '--json').stdout).units
    assert.deepEqual(partial['course:intro'], { state: 'in-progress', ticked: 1, total: 7 })
    assert.deepEqual(partial['roadmap:r'], { state: 'ready', ticked: 5, total: 5 })
    const text = run(dir, 'progress', '--sheets', out)
    assert.match(text.stdout, /2 unit\(s\) awaiting a human review, 1 ready to record : .*record --ready/)

    const ready = ['record', '--ready', '--kind', 'human', '--reviewer', 'Dr Expert', '--notes', 'ok', '--sheet', out]
    assert.match(run(dir, 'record', '--ready', '--kind', 'ai-assisted', '--reviewer', 'x', '--notes', 'x').stderr, /--ready/)
    assert.match(run(dir, 'record', '--kind', 'human', '--reviewer', 'x', '--notes', 'x', '--sheet', out).stderr, /name the unit/)
    const r = run(dir, ...ready)
    assert.equal(r.status, 0, r.stderr)
    assert.match(r.stdout, /course:intro: not recorded \(in-progress, 1\/7/)
    assert.match(r.stdout, /roadmap:r: human review recorded/)
    assert.equal(register(dir)['roadmap:r'].reviewerKind, 'human')
    assert.equal(register(dir)['course:intro'].reviewerKind, 'ai-assisted')
    // relue par un humain : l'unité disparaît de l'avancement ; une fiche périmée est signalée
    writeFileSync(join(dir, RES, 'i18n/fr/courses/intro.md'), '# Intro\n\n## Un\n\nTexte.\n')
    const after = JSON.parse(run(dir, 'progress', '--sheets', out, '--json').stdout).units
    assert.deepEqual(Object.keys(after), ['course:intro'])
    assert.equal(after['course:intro'].state, 'stale')
    assert.match(run(dir, ...ready).stderr, /no fully ticked sheet/)
  }))
})
