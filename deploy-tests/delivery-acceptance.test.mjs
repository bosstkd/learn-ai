// Story #111 : recette de livraison en une commande (scripts/delivery-acceptance.sh) et registre des vérifications
// manuelles par lecteurs d'écran (scripts/screen-reader-check.py), testés sans réseau : `curl` et le test de copie
// (scripts/e2e.sh) sont des doubles.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, readdirSync, rmSync, chmodSync, copyFileSync, existsSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')

function withBox(fn) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-delivery-'))
  try {
    const curl = join(dir, 'curl')
    writeFileSync(curl, '#!/usr/bin/env bash\necho "curl $*" >> "$FAKE_LOG"\n[ "${FAKE_DOWN:-0}" = "1" ] && exit 7\necho \'{"status":"UP"}\'\n')
    chmodSync(curl, 0o755)
    const e2e = join(dir, 'e2e.sh')
    writeFileSync(e2e, '#!/usr/bin/env bash\necho "e2e stack=$E2E_STACK url=$E2E_BASE_URL email=$E2E_EMAIL password=${E2E_PASSWORD:+set}" >> "$FAKE_LOG"\n[ "$E2E_PASSWORD" = "a-strong-pass-123" ] || [ "$E2E_PASSWORD" = "from-file-pass-123" ] || exit 9\nexit "${FAKE_E2E_EXIT:-0}"\n')
    const log = join(dir, 'log')
    const reports = join(dir, 'reports')
    const run = (args, env = {}) => {
      const r = spawnSync('bash', [join(ROOT, 'scripts', 'delivery-acceptance.sh'), ...args], {
        encoding: 'utf8',
        env: { PATH: process.env.PATH, CURL: curl, E2E_SCRIPT: e2e, FAKE_LOG: log, DELIVERY_REPORT_DIR: reports, ENV_FILE: join(dir, 'absent.env'), ...env }
      })
      const calls = existsSync(log) ? readFileSync(log, 'utf8').trim().split('\n') : []
      const files = existsSync(reports) ? readdirSync(reports) : []
      return { ...r, calls, report: files.length ? JSON.parse(readFileSync(join(reports, files.at(-1)), 'utf8')) : null }
    }
    fn({ dir, run, log })
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

describe('scripts/delivery-acceptance.sh', () => {
  test('replays the copy test against the deployed application with the acceptance account of .env, and reports', () => withBox(({ dir, run }) => {
    const envFile = join(dir, '.env')
    writeFileSync(envFile, 'ACCEPTANCE_ACCOUNT_EMAIL=recette@example.org\nACCEPTANCE_ACCOUNT_PASSWORD=a-strong-pass-123\n')
    const r = run(['https://test.example.org/test/learn-ai/'], { ENV_FILE: envFile })
    assert.equal(r.status, 0, r.stderr)
    assert.ok(r.calls.includes('curl -fsS --max-time 20 https://test.example.org/test/learn-ai/api/health'))
    assert.ok(r.calls.includes('e2e stack=remote url=https://test.example.org/test/learn-ai/ email=recette@example.org password=set'))
    assert.doesNotMatch(r.stdout + r.stderr, /a-strong-pass/, 'password never printed')
    assert.equal(r.report.copyTest.result, 'passed')
    assert.equal(r.report.acceptanceAccount, 'recette@example.org')
    assert.equal(r.report.baseUrl, 'https://test.example.org/test/learn-ai/')
    assert.match(r.report.screenReaders, /screen reader combination\(s\) verified/)
    assert.doesNotMatch(JSON.stringify(r.report), /a-strong-pass/)
    assert.match(r.stdout, /recette automatique RÉUSSIE/)
  }))

  test('reads the password file and reports a failed copy test with its exit code', () => withBox(({ dir, run }) => {
    const secret = join(dir, 'secret')
    writeFileSync(secret, 'from-file-pass-123')
    const r = run([], { E2E_BASE_URL: 'http://web:8080/', ACCEPTANCE_ACCOUNT_EMAIL: 'r@example.org', ACCEPTANCE_ACCOUNT_PASSWORD_FILE: secret, FAKE_E2E_EXIT: '1' })
    assert.equal(r.status, 1)
    assert.equal(r.report.copyTest.result, 'failed')
    assert.equal(r.report.copyTest.exitCode, 1)
  }))

  test('refuses without a valid URL, without an acceptance account, or when the application is down', () => withBox(({ run }) => {
    assert.equal(run(['test.example.org']).status, 2)
    const noAccount = run(['https://test.example.org/'])
    assert.equal(noAccount.status, 4)
    assert.match(noAccount.stderr, /ACCEPTANCE_ACCOUNT_EMAIL et ACCEPTANCE_ACCOUNT_PASSWORD/)
    const down = run(['https://test.example.org/'], { E2E_EMAIL: 'e@example.org', E2E_PASSWORD: 'a-strong-pass-123', FAKE_DOWN: '1' })
    assert.equal(down.status, 3)
    assert.match(down.stderr, /injoignable/)
    assert.ok(!down.calls.some((c) => c.startsWith('e2e')), 'nothing tested')
  }))
})

describe('scripts/screen-reader-check.py', () => {
  function withRepo(fn) {
    const dir = mkdtempSync(join(tmpdir(), 'learnai-readers-'))
    try {
      mkdirSync(join(dir, 'frontend/src/components'), { recursive: true })
      writeFileSync(join(dir, 'frontend/src/components/CodeBlock.vue'), '<template>v1</template>\r\n')
      const run = (...args) => spawnSync('python3', [join(ROOT, 'scripts', 'screen-reader-check.py'), '--root', dir, ...args], { encoding: 'utf8' })
      fn({ dir, run })
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  }
  const register = (dir) => JSON.parse(readFileSync(join(dir, 'acceptance/screen-reader-checks.json'), 'utf8'))
  const record = (run, combo, extra = []) => run('record', '--reader', combo[0], '--platform', combo[1], '--browser', combo[2], '--reader-version', '2026.1', '--tester', 'Grace Hopper', '--result', 'ok', '--date', '2026-12-06', ...extra)
  const ALL = [['NVDA', 'Windows', 'Firefox'], ['nvda', 'windows', 'chrome'], ['JAWS', 'Windows', 'Chrome'], ['VoiceOver', 'macOS', 'Safari'], ['VoiceOver', 'iOS', 'Safari']]

  test('a manual check is recorded per combination for the current component, and the release requires all of them', () => withRepo(({ dir, run }) => {
    assert.match(run('--today', '2026-12-06', 'status').stdout, /0\/5 screen reader combination/)
    assert.equal(run('check').status, 0, 'warning only outside a release')
    assert.equal(run('check', '--strict').status, 1)
    for (const combo of ALL) assert.equal(record(run, combo).status, 0)
    const entry = register(dir).checks[1]
    assert.equal(entry.reader, 'NVDA')
    assert.equal(entry.browser, 'Chrome')
    assert.equal(entry.componentSha256, createHash('sha256').update('<template>v1</template>\n').digest('hex'))
    assert.equal(run('--today', '2026-12-07', 'check', '--strict').status, 0)
    assert.match(run('--today', '2026-12-07', 'status').stdout, /5\/5/)
    // plus d'un an après : à refaire
    assert.equal(run('--today', '2028-01-01', 'check', '--strict').status, 1)
    // composant modifié : toutes les vérifications sont périmées
    writeFileSync(join(dir, 'frontend/src/components/CodeBlock.vue'), '<template>v2</template>\n')
    const stale = run('--today', '2026-12-07', 'status')
    assert.match(stale.stdout, /NVDA \/ Windows \/ Firefox +stale/)
    assert.match(stale.stdout, /record --reader NVDA/)
  }))

  test('a KO names its failed step, a check is made by a person, on a known combination', () => withRepo(({ dir, run }) => {
    assert.notEqual(run('record', '--reader', 'Narrator', '--platform', 'Windows', '--browser', 'Edge', '--reader-version', '1', '--tester', 'Grace Hopper', '--result', 'ok').status, 0)
    const ai = run('record', '--reader', 'JAWS', '--platform', 'Windows', '--browser', 'Chrome', '--reader-version', '1', '--tester', 'Claude', '--result', 'ok')
    assert.notEqual(ai.status, 0)
    assert.match(ai.stderr, /no AI mention/)
    assert.notEqual(record(run, ALL[2], ['--result', 'ko']).status, 0)
    assert.equal(record(run, ALL[2], ['--result', 'ko', '--failed-step', '4', '--notes', 'Copied! said once']).status, 0)
    assert.equal(register(dir).checks[0].failedStep, 4)
    assert.match(run('--today', '2026-12-06', 'status').stdout, /JAWS \/ Windows \/ Chrome +ko .*failed at step 4/)
  }))

  test('the shipped register is valid and lists the five combinations of the procedure', () => {
    const shipped = JSON.parse(readFileSync(join(ROOT, 'acceptance/screen-reader-checks.json'), 'utf8'))
    assert.equal(shipped.component, 'frontend/src/components/CodeBlock.vue')
    assert.equal(shipped.required.length, 5)
    const doc = readFileSync(join(ROOT, 'docs/06-recette-de-livraison.md'), 'utf8')
    for (const c of shipped.required) assert.ok(doc.includes(c.reader) && doc.includes(c.platform), `${c.reader} in the procedure`)
    const r = spawnSync('python3', [join(ROOT, 'scripts', 'screen-reader-check.py'), 'check'], { encoding: 'utf8' })
    assert.equal(r.status, 0, r.stderr)
  })
})
