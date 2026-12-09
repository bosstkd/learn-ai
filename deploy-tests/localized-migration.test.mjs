// Story #128 : scripts/localized-migration-test.sh (migration 014-localized-content jouée deux fois sur une copie
// restaurée par mongorestore) testé SANS Docker : `docker` est un double (variable DOCKER) qui simule les conteneurs,
// les journaux du backend et les relevés (nombres et échéances) avant/après.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, writeFileSync, chmodSync, rmSync, readFileSync, existsSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts', 'localized-migration-test.sh')

const FAKE_DOCKER = `#!/usr/bin/env bash
echo "docker $*" >> "$FAKE_LOG"
state="$FAKE_LOG.state"
case "$*" in
  "run -d --name "*-backend*)
    n=$(( $(cat "$state.backend" 2>/dev/null || echo 0) + 1 )); echo "$n" > "$state.backend" ;;
  "logs "*-backend)
    n=$(cat "$state.backend" 2>/dev/null || echo 0)
    echo "Started LearnAiApplication in 12.3 seconds"
    if [ "$n" = "\${FAKE_PASS1_RUN:-2}" ]; then echo "Data migration 014-localized-content applied (42 document(s) changed)."; fi
    if [ "$n" -gt "\${FAKE_PASS1_RUN:-2}" ]; then
      echo "Data migration 014-localized-content applied (\${FAKE_SECOND_CHANGED:-0} document(s) changed)."
      [ "\${FAKE_OVERWRITTEN:-0}" = "1" ] && echo "WARN Exam question bank: 1 question(s) edited in the database conflict with a new version of their exam file, which wins"
    fi ;;
  exec*ping*) echo 1 ;;
  exec*"command -v mongosh"*) echo /usr/bin/mongosh ;;
  exec*LEGACY*) echo "LEGACY string" ;;
  exec*SNAPSHOT*)
    n=$(cat "$state.backend" 2>/dev/null || echo 0)
    if [ "$n" -gt 2 ] && [ -n "\${FAKE_AFTER:-}" ]; then echo "SNAPSHOT $FAKE_AFTER"
    else echo 'SNAPSHOT {"progress":1,"attempts":1,"flashcards":375,"learningDays":1,"reviewStates":["u1|python-basics:types=2027-01-15T00:00:00.000Z"],"examSchedules":["u1|python-basics=2027-01-15T00:00:00.000Z"]}'; fi ;;
  exec*REVISIONS*)
    n=$(cat "$state.backend" 2>/dev/null || echo 0)
    if [ "$n" -gt 2 ] && [ "\${FAKE_NEW_REVISION:-0}" = "1" ]; then echo "REVISIONS 376 CONFLICTS 0"; else echo "REVISIONS 375 CONFLICTS 0"; fi ;;
  exec*schema_migrations.deleteOne*) echo "RESET ok" ;;
  exec*mongodump*) echo "ARCHIVE-BYTES" ;;
  exec*mongorestore*) cat > /dev/null ;;
  info) [ "\${FAKE_DOCKER_DENIED:-0}" = "1" ] && { echo "permission denied" >&2; exit 1; } ;;
esac
exit 0
`

function withBox(fn) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-l10n-'))
  const docker = join(dir, 'docker')
  writeFileSync(docker, FAKE_DOCKER)
  chmodSync(docker, 0o755)
  const log = join(dir, 'docker.log')
  const run = (env = {}, args = []) => {
    const r = spawnSync('bash', [SCRIPT, ...args], {
      encoding: 'utf8',
      env: { PATH: process.env.PATH, DOCKER: docker, FAKE_LOG: log, MONGO_IMAGE: 'mongo:7',
        LOCALIZED_MIGRATION_WAIT_TRIES: '2', ...env },
    })
    return { ...r, calls: existsSync(log) ? readFileSync(log, 'utf8').trim().split('\n') : [] }
  }
  try {
    fn({ run, dir })
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

describe('scripts/localized-migration-test.sh', () => {
  test('restores a legacy copy with mongorestore, runs the migration twice and compares counts and due dates', () => {
    withBox(({ run }) => {
      const r = run()
      assert.equal(r.status, 0, r.stderr + r.stdout)
      assert.match(r.stdout, /OK : migration jouée deux fois/)
      assert.ok(r.calls.some((c) => /^docker build .*backend\/Dockerfile/.test(c)), 'backend image built')
      assert.ok(r.calls.some((c) => /mongodump --quiet --archive --db learnai/.test(c)), 'copy dumped')
      assert.ok(r.calls.some((c) => /exec -i learnai-l10n-migration-restored mongorestore --quiet --drop --archive/.test(c)))
      assert.equal(r.calls.filter((c) => /^docker run -d --name learnai-l10n-migration-backend/.test(c)).length, 3,
        'seed + two migration passes')
      assert.ok(r.calls.some((c) => /schema_migrations\.deleteOne\(\{_id: "014-localized-content"\}\)/.test(c)))
      assert.ok(r.calls.at(-1).startsWith('docker network rm'), 'cleaned up')
    })
  })

  test('uses a given mongodump archive without building a copy', () => {
    withBox(({ run, dir }) => {
      const archive = join(dir, 'backup.archive')
      writeFileSync(archive, 'BYTES')
      const r = run({ BACKEND_IMAGE: 'learnai-backend:ci', FAKE_PASS1_RUN: '1' }, ['--archive', archive])
      assert.equal(r.status, 0, r.stderr + r.stdout)
      assert.ok(!r.calls.some((c) => c.startsWith('docker build')))
      assert.ok(!r.calls.some((c) => /mongodump/.test(c)))
      assert.equal(r.calls.filter((c) => /^docker run -d --name learnai-l10n-migration-backend/.test(c)).length, 2)
    })
  })

  test('fails when the counts or due dates differ after the two passes', () => {
    withBox(({ run }) => {
      const r = run({ FAKE_AFTER: '{"progress":1,"attempts":1,"flashcards":374,"learningDays":1,"reviewStates":[],"examSchedules":[]}' })
      assert.notEqual(r.status, 0)
      assert.match(r.stderr, /différents après les deux passages/)
    })
  })

  test('fails when the second pass still changes documents, warns overwrittenEdits or adds revisions', () => {
    withBox(({ run }) => {
      assert.match(run({ FAKE_SECOND_CHANGED: '3' }).stderr, /2e passage a encore modifié/)
    })
    withBox(({ run }) => {
      assert.match(run({ FAKE_OVERWRITTEN: '1' }).stderr, /WARN overwrittenEdits/)
    })
    withBox(({ run }) => {
      assert.match(run({ FAKE_NEW_REVISION: '1' }).stderr, /journal des révisions modifié/)
    })
  })

  test('--supported tells whether Docker is usable, and an empty archive is refused', () => {
    withBox(({ run, dir }) => {
      assert.equal(run({}, ['--supported']).status, 0)
      const denied = run({ FAKE_DOCKER_DENIED: '1' }, ['--supported'])
      assert.notEqual(denied.status, 0)
      assert.match(denied.stderr, /Docker inaccessible/)
      const empty = join(dir, 'empty.archive')
      writeFileSync(empty, '')
      assert.match(run({}, ['--archive', empty]).stderr, /archive absente ou vide/)
    })
  })
})
