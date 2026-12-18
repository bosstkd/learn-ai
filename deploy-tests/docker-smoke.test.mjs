// Tests du script de démarrage Docker (scripts/docker-smoke-test.sh) SANS Docker : `docker` et `curl` sont
// remplacés par des doubles (PATH) qui simulent une pile saine ou défaillante. Le script lui-même est exécuté
// pour de vrai par le job CI « images » ; ses contrôles HTTP (scripts/smoke-checks.sh) tournent aussi pour de vrai
// en local contre un vrai nginx (deploy-tests/real-nginx.test.mjs).
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, mkdtempSync, writeFileSync, chmodSync, rmSync, existsSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { currentUid, landlockAvailable, missingPython, startSandbox } from './lib/sandbox-server.mjs'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts/docker-smoke-test.sh')
const read = (path) => readFileSync(join(ROOT, path), 'utf8')

// Double de `docker` : journalise ses arguments ; `exec ... wget` renvoie les réponses du conteneur web.
const FAKE_DOCKER = `#!/usr/bin/env bash
echo "docker $*" >> "$FAKE_LOG"
# Story #156 : commandes dans les conteneurs backend/sandbox exécutées sur cette machine (vrai bac à sable local).
case " $* " in
  *" exec -T sandbox "*|*" exec -T backend "*)
    while [ "$1" != "-T" ]; do shift; done; shift 2; exec "$@" ;;
esac
[ "$1 $2" = "compose version" ] && [ "\${FAKE_NO_COMPOSE:-0}" = "1" ] && exit 1
# Story #281 : identité du moteur consignée dans le rapport compose-wait (exigée par --require-real-engine).
[ "$*" = "compose version --short" ] && { echo "\${FAKE_COMPOSE_VERSION-2.29.1}"; exit 0; }
[ "$1 $2" = "version --format" ] && { echo '{"Version":"27.3.1","ApiVersion":"1.47","Os":"linux","Arch":"amd64","KernelVersion":"6.8.0"}'; exit 0; }
# Story #265 : services de la pile et état réel des conteneurs après « up --wait ».
case " $* " in
  *" config --services "*) printf 'mongo\nbackend\nweb\nsandbox\npython-runner-image\ndocker-proxy\nrunner\n'; exit 0 ;;
  *" ps -a --format json "*)
    for s in mongo backend web sandbox docker-proxy runner; do
      printf '{"ID":"%s","Service":"%s","State":"running","Health":"healthy","ExitCode":0}\n' "$(printf '%s' "$s" | sha256sum | cut -c1-64)" "$s"
    done
    if [ "\${FAKE_SCENARIO:-ok}" = "runner-image-exited" ]; then
      echo '{"Service":"python-runner-image","State":"exited","Health":"","ExitCode":0,"Status":"Exited (0) 5 seconds ago"}'
    else
      echo '{"ID":"0123456789abcdef0123","Service":"python-runner-image","State":"running","Health":"","Status":"Up 20 seconds (healthy)"}'
    fi
    exit 0 ;;
esac
case " $* " in
  *" up "*) [ "\${FAKE_UP_FAILS:-0}" = "1" ] && exit 1 ;;
esac
case " $* " in
  *" exec "*"smoke-auth"*) [ "\${FAKE_SCENARIO:-ok}" = "auth-open" ] && echo 'smoke-auth: open' || echo 'smoke-auth: refused' ;;
  *" exec "*"replaceOne"*) echo 'smoke-persistence: written' ;;
  *" exec "*"countDocuments({_id: 'marker'"*) [ "\${FAKE_SCENARIO:-ok}" = "data-lost" ] && echo 'smoke-persistence: missing' || echo 'smoke-persistence: found' ;;
  *" exec "*" nginx -t "*) [ "\${FAKE_SCENARIO:-ok}" = "nginx-invalid" ] && exit 1 ;;
  *" exec "*"/api/health"*) echo '{"status":"UP"}' ;;
  *" exec "*"localhost:8080/ "*) echo '<script type="module" src="/test/learn-ai/assets/index-1.js"></script>' ;;
esac
exit 0
`

// Double de \`curl\` : réponses d'une pile saine, sauf scénario FAKE_SCENARIO.
const FAKE_CURL = `#!/usr/bin/env bash
echo "curl $*" >> "$FAKE_LOG"
method=GET; body=/dev/null; headers=/dev/null; has_token=0; url=""; verified=0
while [ $# -gt 0 ]; do
  case "$1" in
    -X) method="$2"; shift 2 ;;
    -o) body="$2"; shift 2 ;;
    -D) headers="$2"; shift 2 ;;
    -w|-d|-b) shift 2 ;;
    --cacert) verified=1; shift 2 ;;
    -H) case "$2" in X-XSRF-TOKEN:*) has_token=1 ;; esac; shift 2 ;;
    -*) shift ;;
    *) url="$1"; shift ;;
  esac
done
scenario="\${FAKE_SCENARIO:-ok}"
reply() { printf '%s' "$3" > "$body"; printf 'HTTP/1.1 %s\\r\\n%b\\r\\n' "$1" "$2" > "$headers"; printf '%s' "$1"; }
case "$method $url" in
  "GET https://localhost:18443/learnai-local-ca.crt")
    reply 200 "Content-Type: application/x-x509-ca-cert" '-----BEGIN CERTIFICATE-----' ;;
  "GET https://localhost:18443/api/health")
    if [ "$verified" = "1" ] && [ "$scenario" = "untrusted-local-ca" ]; then printf '000'; exit 60; fi
    hsts=""; [ "$scenario" = "hsts-self-signed" ] && hsts="\\r\\nStrict-Transport-Security: max-age=31536000"
    reply 200 "Content-Type: application/json$hsts" '{"status":"UP"}' ;;
  "GET https://localhost:18443/") reply 200 "Content-Type: text/html" '<div id="app"></div>' ;;
  "GET http://localhost:18080/roadmap?x=1")
    if [ "$scenario" = "no-redirect" ]; then reply 200 "Content-Type: text/html" 'plain http'
    else reply 301 "Location: https://localhost:18443/roadmap?x=1" ''; fi ;;
  "GET https://localhost:18443/api/auth/csrf")
    secure="; Secure"; [ "$scenario" = "insecure-cookie" ] && secure=""
    reply 200 "Set-Cookie: XSRF-TOKEN=abc; Path=/$secure; SameSite=Strict" '{"token":"abc"}' ;;
  "POST https://localhost:18443/api/auth/login")
    if [ "$has_token" = "1" ] || [ "$scenario" = "csrf-not-enforced" ]; then reply 401 "" '{}'
    else reply 403 "X-CSRF-Rejected: true" '{}'; fi ;;
  *) echo "unexpected request: $method $url" >&2; printf '000'; exit 7 ;;
esac
`

function run(env = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-smoke-'))
  try {
    for (const [name, content] of [['docker', FAKE_DOCKER], ['curl', FAKE_CURL]]) {
      writeFileSync(join(dir, name), content)
      chmodSync(join(dir, name), 0o755)
    }
    const log = join(dir, 'calls.log')
    writeFileSync(log, '')
    const result = spawnSync('bash', [SCRIPT], {
      encoding: 'utf8',
      env: { ...process.env, PATH: `${dir}:${process.env.PATH}`, FAKE_LOG: log, SMOKE_HTTP_PORT: '', SMOKE_HTTPS_PORT: '',
        SMOKE_SANDBOX: '0', SMOKE_RUNNER: '0', SMOKE_SANDBOX_REPORT: join(dir, 'sandbox-smoke-report.jsonl'),
        SMOKE_WAIT_REPORT: join(dir, 'compose-wait-report.jsonl'), ...env }
    })
    const waitFile = join(dir, 'compose-wait-report.jsonl')
    const waitReport = existsSync(waitFile) ? readFileSync(waitFile, 'utf8').trim().split('\n').filter(Boolean).map((l) => JSON.parse(l)) : []
    const reportFile = join(dir, 'sandbox-smoke-report.jsonl')
    const report = existsSync(reportFile) ? readFileSync(reportFile, 'utf8').trim().split('\n').filter(Boolean).map((l) => JSON.parse(l)) : []
    return { ...result, calls: readFileSync(log, 'utf8'), report, waitReport }
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

describe('scripts/docker-smoke-test.sh (Docker simulé)', () => {
  test('pile saine : démarre les deux compose, contrôle HTTPS, redirection, CSRF puis nettoie', () => {
    const r = run()
    assert.equal(r.status, 0, r.stdout + r.stderr)
    assert.match(r.stdout, /tous les contrôles de démarrage sont passés/)
    assert.match(r.calls, /docker compose -p learn-ai-smoke -f \S+docker-compose\.yml config --quiet/)
    assert.match(r.calls, /docker compose -p learn-ai-smoke -f \S+docker-compose\.yml up -d --build --wait --wait-timeout 300/)
    assert.match(r.calls, /docker compose -p learn-ai-smoke-devpilot -f \S+docker-compose\.devpilot\.yml up -d --build --wait/)
    assert.match(r.calls, /exec -T web wget -qO- http:\/\/localhost:8080\/api\/health/)
    assert.match(r.calls, /curl .*https:\/\/localhost:18443\/api\/health/)
    // Vraie validation Nginx dans les deux piles, profil acme validé et image acme construite.
    assert.match(r.calls, /-p learn-ai-smoke -f \S+docker-compose\.yml exec -T web nginx -t/)
    assert.match(r.calls, /-p learn-ai-smoke-devpilot -f \S+docker-compose\.devpilot\.yml exec -T web nginx -t/)
    assert.match(r.calls, /docker-compose\.yml --profile acme config --quiet/)
    assert.match(r.calls, /--profile acme build acme/)
    assert.match(r.calls, /--profile acme run --rm --no-deps --entrypoint certbot acme --version/)
    assert.match(r.stdout, /aucun en-tête HSTS avec le certificat de l'autorité locale/)
    assert.match(r.calls, /curl -s --cacert \S+local-ca\.crt .*https:\/\/localhost:18443\/api\/health/)
    // Volumes de test supprimés pour les deux projets.
    assert.match(r.calls, /-p learn-ai-smoke -f \S+docker-compose\.yml down -v/)
    assert.match(r.calls, /-p learn-ai-smoke-devpilot -f \S+docker-compose\.devpilot\.yml down -v/)
  })

  test('story #265 : après chaque « up --wait », état réel des conteneurs relu et consigné (image du moteur saine)', () => {
    const r = run()
    assert.equal(r.status, 0, r.stdout + r.stderr)
    assert.match(r.calls, /-p learn-ai-smoke -f \S+docker-compose\.yml ps -a --format json/)
    assert.match(r.calls, /-p learn-ai-smoke-devpilot -f \S+docker-compose\.devpilot\.yml ps -a --format json/)
    assert.deepEqual(r.waitReport.map((e) => e.label), ['recette', 'recette-restart', 'devpilot'])
    for (const e of r.waitReport) {
      assert.equal(e.ok, true)
      assert.deepEqual(e.services['python-runner-image'], { state: 'running', health: 'healthy', exitCode: null, id: '0123456789ab' })
    }
    assert.match(r.stdout, /every expected stack was running and healthy after up --wait/)
  })

  test('story #281 : chaque relevé porte le moteur Docker réel ; moteur non identifié => échec du contrôle final', () => {
    const r = run()
    assert.equal(r.status, 0, r.stdout + r.stderr)
    assert.match(r.calls, /docker version --format \{\{json \.Server\}\}/)
    for (const e of r.waitReport) {
      assert.deepEqual(e.engine, { server: '27.3.1', api: '1.47', os: 'linux', arch: 'amd64', kernel: '6.8.0', compose: '2.29.1' })
      for (const state of Object.values(e.services)) assert.match(state.id, /^[0-9a-f]{12}$/)
    }
    assert.match(r.stdout, /on a real Docker engine/)
    const unknown = run({ FAKE_COMPOSE_VERSION: '' })
    assert.notEqual(unknown.status, 0)
    assert.match(unknown.stderr, /Docker Compose version unknown/)
    assert.match(unknown.stderr, /rapport docker compose up --wait incomplet/)
  })

  test('story #265 : image du moteur arrêtée après « up --wait » => échec nommé, rien de plus démarré', () => {
    const r = run({ FAKE_SCENARIO: 'runner-image-exited' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /python-runner-image: exited/)
    assert.match(r.stderr, /recette : services pas tous démarrés et sains après docker compose up --wait/)
    assert.doesNotMatch(r.calls, /docker-compose\.devpilot\.yml up/)
    assert.equal(r.waitReport.length, 1)
    assert.equal(r.waitReport[0].ok, false)
  })

  test('story #265 : SMOKE_WAIT_CHECK=0 saute le contrôle', () => {
    const r = run({ SMOKE_WAIT_CHECK: '0' })
    assert.equal(r.status, 0, r.stdout + r.stderr)
    assert.doesNotMatch(r.calls, /ps -a --format json/)
  })

  test('story #31 : MongoDB authentifié par identifiants injectés, données conservées après redémarrage', () => {
    const r = run()
    assert.equal(r.status, 0, r.stdout + r.stderr)
    assert.match(r.stdout, /MongoDB exige les identifiants injectés/)
    assert.match(r.stdout, /données MongoDB conservées après redémarrage/)
    const lines = r.calls.split('\n')
    const write = lines.findIndex((l) => l.includes('replaceOne'))
    const down = lines.findIndex((l, i) => i > write && /docker-compose\.yml down$/.test(l))
    const up = lines.findIndex((l, i) => i > down && /docker-compose\.yml up -d --wait/.test(l))
    const reread = lines.findIndex((l, i) => i > up && l.includes("countDocuments({_id: 'marker'"))
    assert.ok(write >= 0 && down > write && up > down && reread > up, r.calls)
    // Identifiants lus dans le conteneur : aucun mot de passe sur la ligne de commande de l'hôte.
    assert.match(r.calls, /exec -T mongo sh -c [\s\S]*?-p "\$MONGO_INITDB_ROOT_PASSWORD"/)
    assert.match(read('scripts/docker-smoke-test.sh'), /MONGODB_PASSWORD="\$\(od -An -N24 -tx1 \/dev\/urandom/,
      'mot de passe aléatoire propre à chaque exécution, jamais écrit dans le dépôt')
  })

  test('échec si MongoDB accepte un accès sans identifiants', () => {
    const r = run({ FAKE_SCENARIO: 'auth-open' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /MongoDB accessible sans identifiants/)
  })

  test('échec si la donnée témoin a disparu après redémarrage', () => {
    const r = run({ FAKE_SCENARIO: 'data-lost' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /donnée MongoDB perdue après redémarrage/)
  })

  test('échec si nginx -t refuse la configuration', () => {
    const r = run({ FAKE_SCENARIO: 'nginx-invalid' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /nginx -t refuse la configuration/)
  })

  test('échec si HSTS est envoyé avec le certificat de l\'autorité locale', () => {
    const r = run({ FAKE_SCENARIO: 'hsts-self-signed' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /HSTS envoyé avec le certificat de l'autorité locale/)
  })

  test('échec si le certificat n\'est pas accepté une fois l\'autorité locale installée', () => {
    const r = run({ FAKE_SCENARIO: 'untrusted-local-ca' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /accepté sans -k une fois l'autorité locale installée : HTTP 000 au lieu de 200/)
  })

  test('préflight : Docker sans compose v2 => échec explicite avant tout démarrage', () => {
    const r = run({ FAKE_NO_COMPOSE: '1' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /plugin compose v2 est requis/)
    assert.doesNotMatch(r.calls, / up /)
  })

  test('échec si HTTP ne redirige pas vers HTTPS', () => {
    const r = run({ FAKE_SCENARIO: 'no-redirect' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /HTTP -> HTTPS : HTTP 200 au lieu de 301/)
    assert.match(r.calls, /down -v/)
    assert.match(r.calls, /logs --no-color/, 'journaux affichés en cas d\'échec')
  })

  test('échec si le cookie CSRF n\'est pas Secure derrière HTTPS', () => {
    const r = run({ FAKE_SCENARIO: 'insecure-cookie' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /sans Secure/)
  })

  test('échec si un POST sans jeton CSRF est accepté', () => {
    const r = run({ FAKE_SCENARIO: 'csrf-not-enforced' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /POST sans jeton CSRF refusé : HTTP 401 au lieu de 403/)
  })

  test('échec si un conteneur ne devient pas healthy', () => {
    const r = run({ FAKE_UP_FAILS: '1' })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /démarrage \(healthcheck\) en échec/)
    assert.doesNotMatch(r.calls, /curl/)
  })

  test('SMOKE_DEVPILOT=0 et SMOKE_KEEP=1 : recette seule, pile laissée démarrée', () => {
    const r = run({ SMOKE_DEVPILOT: '0', SMOKE_KEEP: '1' })
    assert.equal(r.status, 0, r.stderr)
    assert.doesNotMatch(r.calls, /docker-compose\.devpilot\.yml up/)
    assert.doesNotMatch(r.calls, /down -v/)
  })

  // Story #156 : bac à sable RÉELLEMENT lancé (ici : vrai serveur local derrière le faux docker).
  test('bac à sable : contrôles réels pour les deux piles (uid du serveur, travail du backend, file protégée)',
    { skip: missingPython() }, async () => {
      const landlock = landlockAvailable()
      const sandbox = await startSandbox(landlock ? 'required' : 'auto')
      try {
        const r = run({ SMOKE_SANDBOX: '1', SMOKE_SANDBOX_QUEUE: sandbox.queue, SMOKE_SANDBOX_UID: currentUid(),
          ...(landlock ? {} : { SMOKE_SANDBOX_ISOLATION: 'any' }) })
        assert.equal(r.status, 0, r.stdout + r.stderr)
        assert.match(r.stdout, /OK {2}recette sandbox : serveur vivant/)
        assert.match(r.stdout, /OK {2}devpilot sandbox : la file partagée est inaccessible/)
        assert.match(r.calls, /-p learn-ai-smoke -f \S+docker-compose\.yml exec -T backend sh -c/)
        assert.match(r.calls, /-p learn-ai-smoke-devpilot -f \S+docker-compose\.devpilot\.yml exec -T sandbox id -u/)
        // story #161 : chaque passage réel est consigné (uid, isolation, file protégée) pour la CI
        assert.deepEqual(r.report.map((p) => p.label), ['recette sandbox', 'devpilot sandbox'])
        for (const pass of r.report) {
          assert.equal(String(pass.uid), currentUid())
          assert.equal(pass.escapeBlocked, true)
        }
        assert.match(r.stdout, /bac à sable : \{.*"verdict"/) // diagnostic de l'hôte en tête
      } finally {
        await sandbox.stop()
      }
    })

  test('bac à sable : échec si le serveur ne tourne pas sous l\'uid 1001', { skip: missingPython() }, async () => {
    const sandbox = await startSandbox()
    try {
      const r = run({ SMOKE_SANDBOX: '1', SMOKE_SANDBOX_QUEUE: sandbox.queue, SMOKE_SANDBOX_ISOLATION: 'any',
        SMOKE_SANDBOX_UID: currentUid() === '1001' ? '1002' : '1001' })
      assert.notEqual(r.status, 0)
      assert.match(r.stderr, /recette sandbox : le serveur tourne sous l'uid/)
    } finally {
      await sandbox.stop()
    }
  })

  test('la CI (job images) exécute ce script et conserve sa sortie (trace des exécutions réelles)', () => {
    const ci = read('.github/workflows/ci.yml')
    assert.match(ci, /bash scripts\/docker-smoke-test\.sh 2>&1 \| tee smoke-report\.txt/)
    assert.match(ci, /sandbox-smoke-report\.jsonl/) // story #161 : passages réels du bac à sable gardés
    assert.match(ci, /name: smoke-report-/)
  })

  test('les contrôles HTTP sont ceux de scripts/smoke-checks.sh (exécutés aussi en local contre un vrai nginx)', () => {
    assert.match(read('scripts/docker-smoke-test.sh'), /scripts\/smoke-checks\.sh/)
    assert.match(read('deploy-tests/real-nginx.test.mjs'), /scripts\/smoke-checks\.sh/)
  })
})
