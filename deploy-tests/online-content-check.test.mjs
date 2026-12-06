// Story #114 : contrôle rédactionnel (LanguageTool) des cours gérés EN LIGNE : scripts/online-content-check.py écrit
// l'export de l'administration au format des fichiers livrés puis lance content-check (OnlineContentGrammarTest)
// sur ce dossier. Testé sans Maven réel : --write-only, et une fausse commande MVN qui enregistre ses arguments.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, writeFileSync, readFileSync, existsSync, chmodSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts', 'online-content-check.py')

const exportOf = (courseId, extra = {}) => ({
  courseId,
  markdown: '## Title\n\nSome text.\n\n### Key takeaways\n\n- One.\n- Two.\n- Three.\n',
  exam: { courseId, questions: [{ id: 'q1', prompt: 'Why?', options: [{ id: 'a', label: 'Because' }], correctOptionId: 'a', explanation: 'So.' }] },
  ...extra
})

function run(exports, args = [], env = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-online-'))
  const files = exports.map((e, i) => {
    const file = join(dir, `export-${i}.json`)
    writeFileSync(file, typeof e === 'string' ? e : JSON.stringify(e))
    return file
  })
  const out = join(dir, 'out')
  const result = spawnSync('python3', ['-I', SCRIPT, ...files, '--out', out, ...args], {
    encoding: 'utf8', env: { ...process.env, ...env }
  })
  return { result, out, dir }
}

describe('scripts/online-content-check.py', () => {
  test('writes each export in the layout of the delivered files', () => {
    const { result, out } = run([exportOf('vector-db'), exportOf('no-exam', { exam: { questions: [] } })], ['--write-only'])
    assert.equal(result.status, 0, result.stdout + result.stderr)
    assert.match(readFileSync(join(out, 'courses', 'vector-db.md'), 'utf8'), /^## Title/)
    const exam = JSON.parse(readFileSync(join(out, 'exams', 'vector-db.json'), 'utf8'))
    assert.equal(exam.courseId, 'vector-db')
    assert.equal(exam.questions[0].prompt, 'Why?')
    assert.ok(existsSync(join(out, 'courses', 'no-exam.md')))
    assert.ok(!existsSync(join(out, 'exams', 'no-exam.json')))
  })

  test('runs the content-check test on that folder and reports its result', () => {
    const fakeDir = mkdtempSync(join(tmpdir(), 'learnai-fake-mvn-'))
    const log = join(fakeDir, 'args.txt')
    const fake = join(fakeDir, 'mvn')
    writeFileSync(fake, `#!/bin/sh\necho "$@" > "${log}"\nexit \${FAKE_STATUS:-0}\n`)
    chmodSync(fake, 0o755)
    let { result, out } = run([exportOf('vector-db')], [], { MVN: fake })
    assert.equal(result.status, 0, result.stdout + result.stderr)
    const args = readFileSync(log, 'utf8')
    assert.match(args, /-pl content-check -am test -Dtest=OnlineContentGrammarTest/)
    assert.ok(args.includes(`-Dlearnai.online.dir=${out}`))
    assert.match(result.stdout, /Language check OK/);
    ({ result } = run([exportOf('vector-db')], [], { MVN: fake, FAKE_STATUS: '1' }))
    assert.equal(result.status, 1)
    assert.match(result.stdout, /Language check FAILED/)
  })

  test('refuses an invalid export', () => {
    for (const bad of ['{not json', { markdown: 'x' }, exportOf('Bad Id'), exportOf('empty', { markdown: ' ' })]) {
      const { result } = run([bad], ['--write-only'])
      assert.equal(result.status, 2, JSON.stringify(bad))
      assert.match(result.stderr, /ERROR/)
    }
    const { result } = run([exportOf('twice'), exportOf('twice')], ['--write-only'])
    assert.equal(result.status, 2)
  })
})
