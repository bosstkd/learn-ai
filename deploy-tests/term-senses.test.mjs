// Story #160 : décisions de sens des termes partagés (scripts/term-senses.py) sur un dépôt factice : le rapport de
// TechnicalTermsTest est lu, la décision choisie est ÉCRITE dans le glossaire (plus de ligne recopiée à la main),
// un rapport périmé ou une décision inconnue sont refusés.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync, readdirSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts', 'term-senses.py')
const RES = 'backend/src/main/resources'
const GLOSSARY = join(RES, 'i18n/glossary-fr.txt')

const sha = (data) => createHash('sha256').update(data).digest('hex')

// Même calcul que TechnicalTermsTest.inputsSha256 (glossaire + leçons FR et EN, chemins relatifs aux ressources).
function inputsSha (dir) {
  const files = ['i18n/glossary-fr.txt']
  for (const folder of ['i18n/fr/courses', 'courses']) {
    for (const f of readdirSync(join(dir, RES, folder))) if (f.endsWith('.md')) files.push(`${folder}/${f}`)
  }
  const lines = files.map((f) => `${f}:${sha(readFileSync(join(dir, RES, f)))}`).sort()
  return sha(lines.join('\n') + '\n')
}

const OTHER = {
  courseId: 'gym', english: 'weights', french: ['poids'], presumption: 'OTHER_SENSE', similarity: 0.01,
  comparable: true, annotatedIn: ['a', 'b'], otherSenseLine: '!gym: poids = weights', sameSenseLine: '=gym: poids = weights'
}
const SAME = {
  courseId: 'cnn', english: 'weights', french: ['poids'], presumption: 'SAME_SENSE', similarity: 0.2,
  comparable: true, annotatedIn: ['a', 'b'], otherSenseLine: '!cnn: poids = weights', sameSenseLine: null
}

function withRepo (fn) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-term-senses-'))
  try {
    mkdirSync(join(dir, RES, 'i18n/fr/courses'), { recursive: true })
    mkdirSync(join(dir, RES, 'courses'), { recursive: true })
    mkdirSync(join(dir, 'backend/target'), { recursive: true })
    writeFileSync(join(dir, GLOSSARY), '# Glossaire\n# Format…\n!llm: paramètres = parameters\npoids = weights\n')
    writeFileSync(join(dir, RES, 'courses/gym.md'), '# Gym\n\n## S\n\nLift weights.\n')
    writeFileSync(join(dir, RES, 'i18n/fr/courses/gym.md'), '# Gym\n\n## S\n\nSoulever des poids.\n')
    const report = (decisions) => writeFileSync(join(dir, 'backend/target/shared-term-decisions.json'),
      JSON.stringify({ format: 'learnai-shared-term-decisions/1', inputsSha256: inputsSha(dir), decisions }))
    fn(dir, report)
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

const run = (dir, ...args) => spawnSync('python3', [SCRIPT, '--root', dir, ...args], { encoding: 'utf8' })
const glossary = (dir) => readFileSync(join(dir, GLOSSARY), 'utf8')

describe('term-senses.py', () => {
  test('lists the pending decisions with both possible lines', () => withRepo((dir, report) => {
    report([OTHER, SAME])
    const out = run(dir, 'list')
    assert.equal(out.status, 0, out.stderr)
    assert.match(out.stdout, /gym \| weights \| presumed other sense/)
    assert.match(out.stdout, /other sense: !gym: poids = weights/)
    assert.match(out.stdout, /same sense: {2}=gym: poids = weights/)
    assert.match(out.stdout, /cnn \| weights \| presumed same sense/)
    assert.match(out.stdout, /annotate the first French occurrence with \(weights\)/)
  }))

  test('writes the other-sense exclusion after the last lesson decision, with the reason above it', () => withRepo((dir, report) => {
    report([OTHER])
    const out = run(dir, 'decide', 'gym', 'weights', 'other', '--reason', 'gym weights are dumbbells, not parameters')
    assert.equal(out.status, 0, out.stderr)
    assert.match(out.stdout, /translation-review\.py record glossary:definitions/)
    const lines = glossary(dir).split('\n')
    const at = lines.indexOf('!gym: poids = weights')
    assert.equal(lines.indexOf('!llm: paramètres = parameters'), at - 2)
    assert.match(lines[at - 1], /^# Story #160 décision : gym \/ weights = autre sens ; gym weights are dumbbells/)
    assert.equal(lines[at + 1], 'poids = weights')
  }))

  test('a missed other sense (same sense presumed) gets its exclusion written too', () => withRepo((dir, report) => {
    report([SAME])
    const out = run(dir, 'decide', 'cnn', 'weights', 'other', '--reason', 'the lesson speaks of luggage weights')
    assert.equal(out.status, 0, out.stderr)
    assert.ok(glossary(dir).includes('\n!cnn: poids = weights\n'))
  }))

  test('a same-sense decision writes the confirmation, or asks to annotate when already presumed', () => withRepo((dir, report) => {
    report([OTHER, SAME])
    const presumed = run(dir, 'decide', 'cnn', 'weights', 'same', '--reason', 'learned weights of the network')
    assert.equal(presumed.status, 1)
    assert.match(presumed.stderr, /annotate the first French occurrence in i18n\/fr\/courses\/cnn\.md/)
    const out = run(dir, 'decide', 'gym', 'weights', 'same', '--reason', 'the model weights, same as elsewhere')
    assert.equal(out.status, 0, out.stderr)
    assert.ok(glossary(dir).includes('\n=gym: poids = weights\n'))
  }))

  test('refuses a stale report, an unknown decision, a missing reason and a duplicate line', () => withRepo((dir, report) => {
    report([OTHER])
    assert.match(run(dir, 'decide', 'gym', 'weights', 'other').stderr, /--reason is required/)
    assert.match(run(dir, 'decide', 'nope', 'weights', 'other', '--reason', 'long enough reason').stderr,
      /no pending decision for nope \/ weights \(pending: gym\/weights\)/)
    assert.equal(run(dir, 'decide', 'gym', 'weights', 'other', '--reason', 'long enough reason').status, 0)
    // Le glossaire a changé : le rapport est périmé.
    const stale = run(dir, 'decide', 'gym', 'weights', 'other', '--reason', 'long enough reason')
    assert.equal(stale.status, 1)
    assert.match(stale.stderr, /out of date/)
    report([OTHER])
    assert.match(run(dir, 'decide', 'gym', 'weights', 'other', '--reason', 'long enough reason').stderr,
      /already in the glossary/)
  }))

  test('without a report, says how to produce it', () => withRepo((dir) => {
    const out = run(dir, 'list')
    assert.equal(out.status, 1)
    assert.match(out.stderr, /run TechnicalTermsTest first/)
  }))
})
