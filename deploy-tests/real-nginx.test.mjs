// Tests avec le VRAI nginx (même version que l'image web) et le vrai openssl, sans Docker ni root :
//   - `nginx -t` sur les configurations produites par le vrai 40-learnai-site.sh (HTTP, HTTPS autorité locale,
//     HTTPS + HSTS + proxys de confiance) : validation de référence, plus seulement en CI ;
//   - chaque règle de RULES (deploy-tests/lib/nginx.mjs) confrontée au vrai nginx : l'analyseur ne peut plus
//     diverger silencieusement ;
//   - site servi pour de vrai (backend simulé) et contrôlé par scripts/smoke-checks.sh, le même script que le
//     démarrage Docker (scripts/docker-smoke-test.sh) ;
//   - renouvellement du certificat local par la surveillance, avec vrai `nginx -t` et vrai rechargement.
// Binaire : LEARNAI_NGINX_BIN (eval "$(python3 scripts/deploy-test-tools.py)") ; absent => tests sautés, sauf
// REQUIRE_REAL_TOOLS=1 (devpilot-verify.sh, CI) => échec.
import { test, describe, before, after } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, writeFileSync, mkdirSync, mkdtempSync, rmSync } from 'node:fs'
import { createServer } from 'node:http'
import { connect } from 'node:tls'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { RULES } from './lib/nginx.mjs'
import { ROOT, missingTool, freePort, nginxPrefix, renderSite, runAsync } from './lib/real-nginx.mjs'

const skip = missingTool('LEARNAI_NGINX_BIN', 'LEARNAI_NGINX_MIME')

function ok(result, message = '') {
  assert.equal(result.status, 0, `${message}\n${result.stdout ?? ''}${result.stderr ?? ''}`)
}

/** Autorité « interne » + certificat qu'elle signe pour `name`. */
function internalCertificate(dir, name = 'localhost') {
  const ssl = (...a) => ok(spawnSync('openssl', a, { cwd: dir, encoding: 'utf8' }), `openssl ${a[0]}`)
  writeFileSync(join(dir, 'leaf.cnf'), `[leaf]\nsubjectAltName = DNS:${name}\n`)
  ssl('req', '-x509', '-nodes', '-newkey', 'rsa:2048', '-days', '30', '-subj', '/CN=Internal CA', '-keyout', 'ica.key', '-out', 'ica.crt')
  ssl('req', '-new', '-nodes', '-newkey', 'rsa:2048', '-subj', `/CN=${name}`, '-keyout', 'leaf.key', '-out', 'leaf.csr')
  ssl('x509', '-req', '-in', 'leaf.csr', '-CA', 'ica.crt', '-CAkey', 'ica.key', '-CAcreateserial', '-days', '30',
    '-extfile', 'leaf.cnf', '-extensions', 'leaf', '-out', 'leaf.crt')
  return { ca: join(dir, 'ica.crt'), crt: join(dir, 'leaf.crt'), key: join(dir, 'leaf.key') }
}

describe('vrai nginx : nginx -t sur les configurations générées', { skip }, () => {
  test('mode HTTP (environnement devpilot), proxys de confiance compris', () => {
    const site = renderSite({ env: { TLS_ENABLED: 'false', TRUSTED_PROXIES: '10.0.0.0/8 fd00::/8' } })
    try {
      ok(site.run())
      ok(site.test(), 'nginx -t')
    } finally {
      site.cleanup()
    }
  })

  test('mode HTTPS sans certificat : autorité locale, configuration acceptée', () => {
    const site = renderSite({ env: { TLS_ENABLED: 'true' } })
    try {
      ok(site.run())
      ok(site.test(), 'nginx -t')
    } finally {
      site.cleanup()
    }
  })

  test('mode HTTPS, autorité interne déclarée : HSTS includeSubDomains + preload accepté par nginx', () => {
    const work = mkdtempSync(join(tmpdir(), 'learnai-ica-'))
    const site = renderSite({ env: { TLS_ENABLED: 'true' } })
    try {
      const cert = internalCertificate(work)
      mkdirSync(site.certs, { recursive: true })
      writeFileSync(join(site.certs, 'tls.crt'), readFileSync(cert.crt))
      writeFileSync(join(site.certs, 'tls.key'), readFileSync(cert.key))
      writeFileSync(join(site.certs, 'trusted-ca.pem'), readFileSync(cert.ca))
      const result = site.run({ TLS_HSTS_INCLUDE_SUBDOMAINS: 'true', TLS_HSTS_PRELOAD: 'true', TRUSTED_PROXIES: '172.16.0.0/12' })
      ok(result)
      assert.match(result.stdout, /HSTS activé \(max-age=31536000; includeSubDomains; preload\)/)
      ok(site.test(), 'nginx -t')
    } finally {
      site.cleanup()
      rmSync(work, { recursive: true, force: true })
    }
  })
})

describe('vrai nginx : chaque règle de l\'analyseur (RULES) correspond au comportement de nginx', { skip }, () => {
  let prefix
  let fixtures
  before(() => {
    prefix = nginxPrefix({ imageDefaults: false })
    fixtures = mkdtempSync(join(tmpdir(), 'learnai-rules-'))
    const cert = internalCertificate(fixtures)
    writeFileSync(join(fixtures, 'empty.conf'), '# vide\n')
    fixtures = { dir: fixtures, cert: cert.crt, key: cert.key, file: join(fixtures, 'empty.conf') }
  })
  after(() => {
    prefix.cleanup()
    rmSync(fixtures.dir, { recursive: true, force: true })
  })

  const wrap = {
    http: (d) => d,
    server: (d) => `server { listen 127.0.0.1:18997; ${d} }`,
    location: (d) => `server { listen 127.0.0.1:18997; location /learnai-test/ { ${d} } }`
  }

  function nginxAccepts(directive, context) {
    const text = directive.replaceAll('__CERT__', fixtures.cert).replaceAll('__KEY__', fixtures.key)
      .replaceAll('__FILE__', fixtures.file)
    writeFileSync(join(prefix.confD, 'rule.conf'), wrap[context](text) + '\n')
    return prefix.test()
  }

  for (const [name, rule] of Object.entries(RULES)) {
    test(`${name} : accepté dans ${rule.contexts.join(', ')}, refusé ailleurs`, () => {
      assert.ok(rule.example, `exemple manquant pour ${name}`)
      for (const context of ['http', 'server', 'location']) {
        const result = nginxAccepts(rule.example, context)
        if (rule.contexts.includes(context)) {
          assert.equal(result.status, 0, `${name} devrait être accepté dans ${context} : ${result.stderr}`)
        } else {
          assert.notEqual(result.status, 0, `${name} accepté par nginx dans ${context} : corriger RULES`)
          assert.match(result.stderr, /is not allowed here|directive is not allowed/, result.stderr)
        }
      }
    })
  }
})

describe('vrai nginx : site HTTPS servi, contrôles de scripts/smoke-checks.sh', { skip }, () => {
  let site
  let backend
  const seen = []
  before(async () => {
    // Backend simulé : seules les réponses utiles aux contrôles (le vrai backend est couvert par Maven).
    backend = createServer((req, res) => {
      seen.push({ url: req.url, headers: req.headers })
      const json = (status, body, headers = {}) => {
        res.writeHead(status, { 'Content-Type': 'application/json', ...headers })
        res.end(JSON.stringify(body))
      }
      if (req.url === '/api/health') return json(200, { status: 'UP' })
      if (req.url === '/api/auth/csrf') {
        const secure = req.headers['x-forwarded-proto'] === 'https' ? '; Secure' : ''
        return json(200, {}, { 'Set-Cookie': `XSRF-TOKEN=tok; Path=/${secure}; SameSite=Strict` })
      }
      if (req.url === '/api/auth/login' && req.method === 'POST') {
        return req.headers['x-xsrf-token'] === 'tok' ? json(401, {}) : json(403, {}, { 'X-CSRF-Rejected': 'true' })
      }
      json(404, {})
    })
    await new Promise((r) => backend.listen(0, '127.0.0.1', r))
    const ports = { http: await freePort(), https: await freePort() }
    site = renderSite({ ports, backendPort: backend.address().port, env: { TLS_ENABLED: 'true' } })
    ok(site.run())
    await site.start()
  })
  after(async () => {
    await site?.stop()
    backend?.close()
  })

  test('scripts/smoke-checks.sh passe contre le vrai nginx (autorité locale acceptée sans -k, redirection, CSRF)', async () => {
    const result = await runAsync('bash', [join(ROOT, 'scripts/smoke-checks.sh')], {
      env: {
        ...process.env,
        SMOKE_HTTPS_BASE: `https://localhost:${site.ports.https}`,
        SMOKE_HTTP_BASE: `http://localhost:${site.ports.http}`,
        SMOKE_LABEL: 'nginx local'
      }
    })
    assert.equal(result.status, 0, result.stdout + result.stderr)
    assert.match(result.stdout, /certificat du site accepté sans -k une fois l'autorité locale installée/)
    assert.match(result.stdout, /nginx local : contrôles HTTP passés/)
  })

  test('story #31 : fichiers statiques compressés en gzip si le navigateur l\'accepte, jamais sinon', async () => {
    writeFileSync(join(site.dir, 'html/assets/app-learnai.js'), 'export const learnai = "' + 'x'.repeat(8000) + '"\n')
    const url = `https://localhost:${site.ports.https}/assets/app-learnai.js`
    const gz = await runAsync('curl', ['-sk', '-o', '/dev/null', '-D', '-', '-H', 'Accept-Encoding: gzip', url])
    ok(gz)
    assert.match(gz.stdout, /^content-encoding: gzip\r?$/im, gz.stdout)
    assert.match(gz.stdout, /^vary: Accept-Encoding\r?$/im, gz.stdout)
    const plain = await runAsync('curl', ['-sk', '-o', '/dev/null', '-D', '-', url])
    ok(plain)
    assert.doesNotMatch(plain.stdout, /content-encoding/i, plain.stdout)
  })

  test('story #149 : polices de la charte servies avec Cache-Control immutable, non recompressées', async () => {
    mkdirSync(join(site.dir, 'html/assets/fonts'), { recursive: true })
    writeFileSync(join(site.dir, 'html/assets/fonts/space-grotesk-latin-wght-normal-abc12345.woff2'), Buffer.from('wOF2' + 'x'.repeat(4000)))
    const url = `https://localhost:${site.ports.https}/assets/fonts/space-grotesk-latin-wght-normal-abc12345.woff2`
    const res = await runAsync('curl', ['-sk', '-o', '/dev/null', '-D', '-', '-H', 'Accept-Encoding: gzip', url])
    ok(res)
    assert.match(res.stdout, /^HTTP\/[\d.]+ 200/m, res.stdout)
    assert.match(res.stdout, /^cache-control: public, max-age=31536000, immutable\r?$/im, res.stdout)
    assert.match(res.stdout, /^content-type: font\/woff2\r?$/im, res.stdout)
    assert.doesNotMatch(res.stdout, /content-encoding/i, res.stdout)
  })

  test('X-Forwarded-For forgé par le client ignoré ; défi ACME servi en HTTP', async () => {
    const api = await runAsync('curl', ['-sk', '-H', 'X-Forwarded-For: 203.0.113.7', '-H', 'X-LearnAI-Shared-Address: 1',
      `https://localhost:${site.ports.https}/api/health`])
    ok(api)
    assert.equal(seen.at(-1).headers['x-forwarded-for'], '127.0.0.1')
    // Sans proxy de confiance, l'adresse n'est jamais signalée partagée (en-tête du client retiré).
    assert.equal(seen.at(-1).headers['x-learnai-shared-address'], undefined)
    assert.equal(seen.at(-1).headers['x-forwarded-proto'], 'https')
    writeFileSync(join(site.acme, '.well-known/acme-challenge/jeton'), 'preuve')
    const challenge = await runAsync('curl', ['-s', `http://localhost:${site.ports.http}/.well-known/acme-challenge/jeton`])
    assert.equal(challenge.stdout, 'preuve')
  })
})

const SHARED_SECRET = 'real-nginx-shared-secret_0123456789abcdef'

describe('vrai nginx : proxy de confiance sans X-Forwarded-For signalé au backend (adresse partagée)', { skip }, () => {
  test('pair de confiance sans X-Forwarded-For => secret partagé ; avec => en-tête retiré et adresse du visiteur', async () => {
    const seen = []
    const backend = createServer((req, res) => {
      seen.push(req.headers)
      res.writeHead(200, { 'Content-Type': 'application/json' })
      res.end('{"status":"UP"}')
    })
    await new Promise((r) => backend.listen(0, '127.0.0.1', r))
    const ports = { http: await freePort() } // HTTP seul : start() attend ce port
    // curl se connecte depuis 127.0.0.1 : il joue le proxy amont de confiance.
    const site = renderSite({ ports, backendPort: backend.address().port,
      env: { TLS_ENABLED: 'false', TRUSTED_PROXIES: '127.0.0.1', SHARED_ADDRESS_SECRET: SHARED_SECRET } })
    try {
      ok(site.run())
      await site.start()
      const url = `http://127.0.0.1:${ports.http}/api/health`
      ok(await runAsync('curl', ['-s', url]))
      assert.equal(seen.at(-1)['x-learnai-shared-address'], SHARED_SECRET)
      assert.equal(seen.at(-1)['x-forwarded-for'], '127.0.0.1')
      ok(await runAsync('curl', ['-s', '-H', 'X-Forwarded-For: 203.0.113.7', '-H', `X-LearnAI-Shared-Address: ${SHARED_SECRET}`, url]))
      assert.equal(seen.at(-1)['x-learnai-shared-address'], undefined)
      assert.equal(seen.at(-1)['x-forwarded-for'], '203.0.113.7')
    } finally {
      await site.stop()
      backend.close()
    }
  })
})

/** Numéro de série du certificat présenté par le serveur. */
function servedSerial(port) {
  return new Promise((resolve, reject) => {
    const socket = connect({ host: '127.0.0.1', port, servername: 'localhost', rejectUnauthorized: false }, () => {
      const serial = socket.getPeerCertificate().serialNumber
      socket.end()
      resolve(serial)
    })
    socket.on('error', reject)
  })
}

describe('vrai nginx : renouvellement automatique du certificat local par la surveillance', { skip }, () => {
  test('certificat local proche de l\'expiration : réémis, validé par nginx -t et servi après rechargement', async () => {
    const ports = { http: await freePort(), https: await freePort() }
    const site = renderSite({ ports, env: { TLS_ENABLED: 'true', TLS_LOCAL_CERT_DAYS: '2', TLS_RENEW_BEFORE_DAYS: '1' } })
    try {
      ok(site.run())
      await site.start()
      const ca = readFileSync(join(site.certs, 'learnai-local-ca.crt'), 'utf8')
      const before = await servedSerial(ports.https)
      // Réglages par défaut (365 j, renouvellement à 30 j) : le certificat de 2 jours doit être renouvelé.
      const result = site.watchOnce({ TLS_LOCAL_CERT_DAYS: '365', TLS_RENEW_BEFORE_DAYS: '30' })
      ok(result, 'surveillance')
      assert.match(result.stdout, /certificat local expirant dans moins de 30 jours : renouvellement/)
      assert.match(result.stdout, /Nginx rechargé avec le nouveau certificat/)
      let after = before
      for (let i = 0; i < 100 && after === before; i++) {
        await new Promise((r) => setTimeout(r, 50))
        after = await servedSerial(ports.https)
      }
      assert.notEqual(after, before, 'nouveau certificat servi')
      assert.equal(readFileSync(join(site.certs, 'learnai-local-ca.crt'), 'utf8'), ca, 'autorité inchangée : rien à réinstaller')
      ok(spawnSync('openssl', ['verify', '-CAfile', join(site.certs, 'learnai-local-ca.crt'), join(site.certs, 'tls.crt')], { encoding: 'utf8' }))
      ok(spawnSync('openssl', ['x509', '-checkend', String(300 * 86400), '-noout', '-in', join(site.certs, 'tls.crt')]), 'valable un an')
    } finally {
      await site.stop()
    }
  })
})
