// Service acme exécuté pour de vrai, sans Docker ni Internet : le VRAI certbot (version de l'image acme) lancé par
// acme/learnai-acme.sh obtient un certificat auprès de Pebble (autorité ACME de test de Let's Encrypt, même
// protocole RFC 8555) ; le défi HTTP-01 est servi par le VRAI nginx avec la configuration de 40-learnai-site.sh
// (emplacement /.well-known/acme-challenge/ du port HTTP) ; le crochet copie le certificat, la surveillance le
// valide (nginx -t) et recharge nginx, qui le sert ensuite. Le DNS est fourni par pebble-challtestsrv.
// Reste propre à la recette : DNS public, port 80 ouvert depuis Internet, limites de Let's Encrypt.
// Outils : eval "$(python3 scripts/deploy-test-tools.py --acme)" ; absents => sautés (échec si REQUIRE_REAL_TOOLS=1).
import { test, describe, before, after } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, writeFileSync, mkdtempSync, mkdirSync, rmSync, chmodSync } from 'node:fs'
import { spawn, spawnSync } from 'node:child_process'
import { connect } from 'node:net'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { ROOT, missingTool, freePort, renderSite, runAsync } from './lib/real-nginx.mjs'

const skip = missingTool('LEARNAI_NGINX_BIN', 'LEARNAI_NGINX_MIME', 'LEARNAI_PEBBLE_BIN', 'LEARNAI_CHALLTESTSRV_BIN', 'LEARNAI_CERTBOT_BIN')
const DOMAIN = 'learnai.test'

function ok(result, message = '') {
  assert.equal(result.status, 0, `${message}\n${result.stdout ?? ''}${result.stderr ?? ''}`)
}

function waitForPort(port, child, name) {
  const deadline = Date.now() + 15000
  return new Promise((resolve, reject) => {
    const attempt = () => {
      if (child.exitCode !== null) return reject(new Error(`${name} arrêté (${child.exitCode}) : ${child.output}`))
      const socket = connect(port, '127.0.0.1')
      socket.on('connect', () => { socket.end(); resolve() })
      socket.on('error', () => (Date.now() > deadline ? reject(new Error(`${name} injoignable : ${child.output}`)) : setTimeout(attempt, 100)))
    }
    attempt()
  })
}

function startProcess(command, args, env = {}) {
  const child = spawn(command, args, { env: { ...process.env, ...env }, stdio: ['ignore', 'pipe', 'pipe'] })
  child.output = ''
  child.stdout.on('data', (d) => { child.output += d })
  child.stderr.on('data', (d) => { child.output += d })
  return child
}

describe('service acme réel : certbot + Pebble + nginx (défi HTTP-01)', { skip }, () => {
  let work
  let site
  let pebble
  let dns
  let ports
  let pebbleCa
  let acmeRoot

  before(async () => {
    work = mkdtempSync(join(tmpdir(), 'learnai-acme-real-'))
    ports = { acme: await freePort(), acmeAdmin: await freePort(), dns: await freePort(), dnsAdmin: await freePort(),
      http: await freePort(), https: await freePort() }
    // Certificat HTTPS de l'annuaire ACME (Pebble) : autorité de test que certbot reconnaît (REQUESTS_CA_BUNDLE).
    const ssl = (...a) => ok(spawnSync('openssl', a, { cwd: work, encoding: 'utf8' }), `openssl ${a[0]}`)
    writeFileSync(join(work, 'leaf.cnf'), '[leaf]\nsubjectAltName = DNS:localhost, IP:127.0.0.1\n')
    ssl('req', '-x509', '-nodes', '-newkey', 'rsa:2048', '-days', '2', '-subj', '/CN=Pebble API CA', '-keyout', 'api-ca.key', '-out', 'api-ca.crt')
    ssl('req', '-new', '-nodes', '-newkey', 'rsa:2048', '-subj', '/CN=localhost', '-keyout', 'api.key', '-out', 'api.csr')
    ssl('x509', '-req', '-in', 'api.csr', '-CA', 'api-ca.crt', '-CAkey', 'api-ca.key', '-set_serial', '1', '-days', '2',
      '-extfile', 'leaf.cnf', '-extensions', 'leaf', '-out', 'api.crt')
    pebbleCa = join(work, 'api-ca.crt')
    writeFileSync(join(work, 'pebble.json'), JSON.stringify({
      pebble: {
        listenAddress: `127.0.0.1:${ports.acme}`,
        managementListenAddress: `127.0.0.1:${ports.acmeAdmin}`,
        certificate: join(work, 'api.crt'),
        privateKey: join(work, 'api.key'),
        httpPort: ports.http, // le défi HTTP-01 est vérifié sur le port HTTP de NOTRE nginx
        tlsPort: ports.https,
        ocspResponderURL: '',
        externalAccountBindingRequired: false
      }
    }))
    dns = startProcess(process.env.LEARNAI_CHALLTESTSRV_BIN, ['-defaultIPv4', '127.0.0.1', '-defaultIPv6', '',
      '-dnsserver', `127.0.0.1:${ports.dns}`, '-management', `127.0.0.1:${ports.dnsAdmin}`,
      '-http01', '', '-https01', '', '-tlsalpn01', '', '-doh', ''])
    await waitForPort(ports.dnsAdmin, dns, 'pebble-challtestsrv')
    pebble = startProcess(process.env.LEARNAI_PEBBLE_BIN, ['-config', join(work, 'pebble.json'), '-dnsserver', `127.0.0.1:${ports.dns}`],
      { PEBBLE_VA_NOSLEEP: '1', PEBBLE_WFE_NONCEREJECT: '0' })
    await waitForPort(ports.acme, pebble, 'pebble')

    site = renderSite({ ports, env: { TLS_ENABLED: 'true', TLS_SERVER_NAME: DOMAIN } })
    ok(site.run(), '40-learnai-site.sh')
    await site.start()
    // Racine des certificats émis par Pebble (= « autorité interne » pour le contrôle HSTS).
    acmeRoot = join(work, 'pebble-root.pem')
    const root = await runAsync('curl', ['-s', '--cacert', pebbleCa, `https://localhost:${ports.acmeAdmin}/roots/0`])
    ok(root, 'racine Pebble')
    writeFileSync(acmeRoot, root.stdout)
  })

  after(async () => {
    await site?.stop()
    for (const child of [pebble, dns]) if (child && child.exitCode === null) child.kill()
    if (work) rmSync(work, { recursive: true, force: true })
  })

  function acmeService(extra = {}) {
    // certbot hors root : dossiers de travail et journaux dans le dossier de test.
    const certbot = join(work, 'certbot')
    writeFileSync(certbot, `#!/bin/sh\nexec "${process.env.LEARNAI_CERTBOT_BIN}" --work-dir "${join(work, 'work')}" ` +
      `--logs-dir "${join(work, 'logs')}" "$@"\n`)
    chmodSync(certbot, 0o755)
    return runAsync('sh', [join(ROOT, 'acme/learnai-acme.sh')], {
      env: {
        ...process.env,
        CERTBOT: certbot,
        REQUESTS_CA_BUNDLE: pebbleCa,
        ACME_ONCE: '1',
        ACME_SERVER: `https://localhost:${ports.acme}/dir`,
        ACME_EMAIL: 'admin@learnai.test',
        TLS_SERVER_NAME: DOMAIN,
        ACME_WEBROOT: site.acme,
        ACME_CONFIG_DIR: join(work, 'letsencrypt'),
        ACME_DEPLOY_HOOK: join(ROOT, 'acme/learnai-acme-deploy-hook.sh'),
        TLS_CERT_DIR: site.certs,
        ...extra
      }
    })
  }

  test('certificat obtenu, installé, validé par nginx -t, rechargé puis servi (reconnu sans -k)', async () => {
    const localCert = readFileSync(join(site.certs, 'tls.crt'), 'utf8')
    const result = await acmeService()
    assert.equal(result.status, 0, result.stdout + result.stderr)
    assert.match(result.stdout, /certificat installé dans/)
    const installed = readFileSync(join(site.certs, 'tls.crt'), 'utf8')
    assert.notEqual(installed, localCert, 'certificat de l\'autorité locale remplacé')
    assert.match(spawnSync('openssl', ['x509', '-noout', '-text', '-in', join(site.certs, 'tls.crt')], { encoding: 'utf8' }).stdout,
      new RegExp(`DNS:${DOMAIN.replace('.', '\\.')}`))

    // Surveillance : régénère (HSTS : la racine de l'autorité est déclarée « autorité interne »), nginx -t, reload.
    const watch = site.watchOnce({ TLS_SERVER_NAME: DOMAIN, TLS_TRUSTED_CA_FILE: acmeRoot })
    ok(watch, 'surveillance')
    assert.match(watch.stdout, /HSTS activé/)
    assert.match(watch.stdout, /Nginx rechargé avec le nouveau certificat/)

    let served = { status: -1 }
    for (let i = 0; i < 50 && served.status !== 0; i++) {
      await new Promise((r) => setTimeout(r, 100))
      served = await runAsync('curl', ['-s', '-o', '/dev/null', '-D', '-', '--cacert', acmeRoot,
        '--resolve', `${DOMAIN}:${ports.https}:127.0.0.1`, `https://${DOMAIN}:${ports.https}/`])
    }
    ok(served, 'certificat ACME servi et reconnu')
    assert.match(served.stdout, /^HTTP\/[\d.]+ 200/m)
    assert.match(served.stdout, /strict-transport-security: max-age=31536000/i)
  })

  test('redémarrage du service : certificat existant recopié, aucune nouvelle émission (keep-until-expiring)', async () => {
    const before = readFileSync(join(site.certs, 'tls.crt'), 'utf8')
    rmSync(join(site.certs, 'tls.crt'))
    const result = await acmeService()
    assert.equal(result.status, 0, result.stdout + result.stderr)
    assert.equal(readFileSync(join(site.certs, 'tls.crt'), 'utf8'), before, 'même certificat (volume web-certs recréé)')
    assert.match(result.stdout + result.stderr, /not yet due for renewal|Certificate not yet due/i)
  })

  test('domaine injoignable (défi HTTP-01 en échec) : journalisé, service maintenu, certificat inchangé', async () => {
    const before = readFileSync(join(site.certs, 'tls.crt'), 'utf8')
    // Jeton déposé hors du dossier servi par nginx : Pebble obtient un 404 (comme un DNS ou un port 80 erronés).
    mkdirSync(join(work, 'mauvais-webroot'), { recursive: true })
    const result = await acmeService({ TLS_SERVER_NAME: 'injoignable.test', ACME_WEBROOT: join(work, 'mauvais-webroot') })
    assert.equal(result.status, 0, result.stdout + result.stderr)
    assert.match(result.stdout, /échec de l'obtention \(DNS, port 80, limite de l'autorité \?\)/)
    assert.match(result.stderr, /Some challenges have failed/, 'refus de l\'autorité après le vrai défi')
    assert.equal(readFileSync(join(site.certs, 'tls.crt'), 'utf8'), before)
  })
})
