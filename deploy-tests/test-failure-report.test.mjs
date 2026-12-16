// Story #157 : diagnostic d'un échec des tests Java (scripts/test-failure-report.py) : un journal DevPilot tronqué
// doit suffire à confirmer ou écarter la piste mémoire. Faux dépôts (rapports surefire, /proc/meminfo, cgroup).
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync, utimesSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts', 'test-failure-report.py')

function box({ sources = 3, reports = [], dumpstream = null, available = 6000, oomKill = 0 } = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-failure-report-'))
  const module = join(dir, 'backend')
  mkdirSync(join(module, 'src', 'test', 'java', 'x'), { recursive: true })
  for (let i = 0; i < sources; i++) writeFileSync(join(module, 'src', 'test', 'java', 'x', `T${i}Test.java`), '')
  const sure = join(module, 'target', 'surefire-reports')
  mkdirSync(sure, { recursive: true })
  for (const [name, run, failures, errors, first] of reports) {
    writeFileSync(join(sure, `${name}.txt`), '-------------------------------------------------------------------------------\n'
      + `Test set: ${name}\n---\n`
      + `Tests run: ${run}, Failures: ${failures}, Errors: ${errors}, Skipped: 0, Time elapsed: 1 s -- in ${name}\n`
      + (first ? `${first}\n` : ''))
  }
  if (dumpstream) writeFileSync(join(sure, '2026-01-01T00-00-00_000-jvmRun1.dumpstream'), dumpstream)
  writeFileSync(join(dir, 'meminfo'), `MemTotal:       8000000 kB\nMemAvailable:   ${available * 1024} kB\n`)
  mkdirSync(join(dir, 'cgroup'))
  writeFileSync(join(dir, 'cgroup', 'memory.max'), '4294967296\n')
  writeFileSync(join(dir, 'cgroup', 'memory.events'), `low 0\nhigh 0\nmax 3\noom 0\noom_kill ${oomKill}\n`)
  return dir
}

function run(dir, ...extra) {
  const out = join(dir, 'report.txt')
  const r = spawnSync('python3', [SCRIPT, '--root', dir, '--modules', 'backend', '--meminfo', join(dir, 'meminfo'),
    '--cgroup', join(dir, 'cgroup'), '--out', out, ...extra], { encoding: 'utf8' })
  assert.equal(r.status, 0, r.stderr)
  assert.equal(readFileSync(out, 'utf8'), r.stdout)
  return r.stdout
}

describe('test failure report (story #157)', () => {
  test('a failed assertion is reported as such, with the failing class and its message', () => {
    const dir = box({ reports: [['a.OkTest', 4, 0, 0], ['a.BadTest', 2, 1, 0, 'a.BadTest.works -- expected 1 but was 2'],
      ['a.OtherTest', 1, 0, 0]] })
    try {
      const out = run(dir)
      assert.match(out, /VERDICT : TEST_FAILURES/)
      assert.match(out, /ÉCHEC a\.BadTest : a\.BadTest\.works -- expected 1 but was 2/)
      assert.match(out, /MemAvailable 6000 Mo/)
      assert.match(out, /limitMb=4096/)
    } finally { rmSync(dir, { recursive: true, force: true }) }
  })

  test('a test JVM killed by the kernel points to memory', () => {
    const dir = box({ reports: [['a.OkTest', 4, 0, 0]], oomKill: 1,
      dumpstream: '# Created\nTestSet has not finished before stream error has appeared >> EXIT\n' })
    try {
      const out = run(dir)
      assert.match(out, /VERDICT : MEMORY_SUSPECTED/)
      assert.match(out, /oom_kill=1/)
      assert.match(out, /JVM de test arrêté/)
      assert.match(out, /rapports partiels \(1\/3\)/)
      assert.match(out, /piste mémoire/)
    } finally { rmSync(dir, { recursive: true, force: true }) }
  })

  test('low available memory is a memory lead; no report at all is a test run that never started', () => {
    const low = box({ reports: [['a.OkTest', 1, 0, 0], ['a.B', 1, 0, 0], ['a.C', 1, 0, 0]], available: 900 })
    const none = box()
    try {
      assert.match(run(low), /VERDICT : MEMORY_SUSPECTED[\s\S]*mémoire disponible 900 Mo/)
      assert.match(run(none), /VERDICT : NO_TEST_RUN[\s\S]*compilation en échec/)
    } finally {
      rmSync(low, { recursive: true, force: true })
      rmSync(none, { recursive: true, force: true })
    }
  })

  test('reports of an earlier run are ignored with --since', () => {
    const dir = box({ reports: [['a.BadTest', 2, 1, 0, 'old failure']] })
    try {
      const old = new Date('2020-01-01T00:00:00Z')
      utimesSync(join(dir, 'backend', 'target', 'surefire-reports', 'a.BadTest.txt'), old, old)
      const out = run(dir, '--since', String(Math.floor(Date.now() / 1000) - 60))
      assert.doesNotMatch(out, /old failure/)
      assert.match(out, /VERDICT : NO_TEST_RUN/)
    } finally { rmSync(dir, { recursive: true, force: true }) }
  })

  test('devpilot-verify.sh and the CI print the diagnosis when the Java tests fail', () => {
    const verify = readFileSync(join(ROOT, 'devpilot-verify.sh'), 'utf8')
    assert.match(verify, /if ! \(cd "\$ROOT" && mvn -B -q -pl prose-markdown,backend,runner-service verify\); then\n\s+python3 "\$ROOT\/scripts\/test-failure-report\.py" --root "\$ROOT" --since "\$JAVA_TESTS_STARTED"/)
    const ci = readFileSync(join(ROOT, '.github', 'workflows', 'ci.yml'), 'utf8')
    assert.match(ci, /if: failure\(\)\n\s+run: python3 scripts\/test-failure-report\.py/)
  })
})
