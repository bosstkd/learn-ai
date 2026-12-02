// Vrai nginx (binaire de scripts/deploy-test-tools.py, même version que l'image web) lancé SANS root ni Docker :
// préfixe temporaire, nginx.conf calqué sur celui de l'image (http { include conf.d/*.conf; }), chemins des
// gabarits réécrits vers le préfixe. La configuration du site est produite par le VRAI 40-learnai-site.sh.
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, readdirSync, cpSync, chmodSync, rmSync, existsSync } from 'node:fs'
import { spawn, spawnSync } from 'node:child_process'
import { createServer } from 'node:net'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

export const ROOT = join(dirname(fileURLToPath(import.meta.url)), '../..')
export const NGINX_DIR = join(ROOT, 'frontend/nginx')
export const SITE_SCRIPT = join(NGINX_DIR, '40-learnai-site.sh')
export const WATCH_SCRIPT = join(NGINX_DIR, 'learnai-cert-watch.sh')
export const NGINX_BIN = process.env.LEARNAI_NGINX_BIN

/**
 * Raison de sauter un test faute d'outil réel (false s'il est présent). REQUIRE_REAL_TOOLS=1 (devpilot-verify.sh,
 * CI) : l'absence devient une erreur au lieu d'un saut silencieux.
 */
export function missingTool(...names) {
  const missing = names.filter((n) => !process.env[n] || !existsSync(process.env[n]))
  if (missing.length === 0) return false
  const reason = `${missing.join(', ')} absent : lancer eval "$(python3 scripts/deploy-test-tools.py --acme)"`
  if (process.env.REQUIRE_REAL_TOOLS === '1') throw new Error(reason)
  return reason
}

/** Port TCP libre sur 127.0.0.1. */
export function freePort() {
  return new Promise((resolve, reject) => {
    const server = createServer()
    server.unref()
    server.on('error', reject)
    server.listen(0, '127.0.0.1', () => {
      const { port } = server.address()
      server.close(() => resolve(port))
    })
  })
}

/**
 * Préfixe nginx : conf/nginx.conf, conf.d/, logs/, tmp/ ; `bin/nginx` = enveloppe (-p/-c/-e) pour les scripts.
 * imageDefaults=false : sans les directives http de l'image (mime, default_type) pour tester une
 * directive isolément.
 */
export function nginxPrefix({ imageDefaults = true } = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-real-nginx-'))
  for (const sub of ['conf', 'conf.d', 'logs', 'tmp', 'bin']) mkdirSync(join(dir, sub), { recursive: true })
  const mime = process.env.LEARNAI_NGINX_MIME
  const temp = ['client_body', 'proxy', 'fastcgi', 'uwsgi', 'scgi']
    .map((name) => `    ${name}_temp_path ${join(dir, 'tmp', name)};`).join('\n')
  writeFileSync(join(dir, 'conf/nginx.conf'), `# Calqué sur /etc/nginx/nginx.conf de l'image nginx (sans user : non root).
worker_processes 1;
pid ${join(dir, 'logs/nginx.pid')};
error_log ${join(dir, 'logs/error.log')} notice;
events { worker_connections 64; }
http {
${imageDefaults ? `    include ${mime};
    default_type application/octet-stream;
` : ''}    access_log ${join(dir, 'logs/access.log')};
${temp}
    include ${join(dir, 'conf.d')}/*.conf;
}
`)
  const wrapper = join(dir, 'bin/nginx')
  writeFileSync(wrapper, `#!/bin/sh\nexec "${NGINX_BIN}" -p "${dir}" -c conf/nginx.conf -e "${join(dir, 'logs/error.log')}" "$@"\n`)
  chmodSync(wrapper, 0o755)
  return {
    dir,
    bin: join(dir, 'bin'),
    confD: join(dir, 'conf.d'),
    test: () => spawnSync(wrapper, ['-t'], { encoding: 'utf8' }),
    cleanup: () => rmSync(dir, { recursive: true, force: true })
  }
}

/**
 * Site complet : gabarits du dépôt copiés avec chemins et ports réécrits, puis 40-learnai-site.sh exécuté pour de
 * vrai (openssl réel) avec `env`. Renvoie { prefix, env, run(env), watchOnce(env), start(), stop() }.
 */
export function renderSite({ ports = { http: 18080, https: 18443 }, backendPort = 9, env = {} } = {}) {
  const prefix = nginxPrefix()
  const dir = prefix.dir
  const templates = join(dir, 'templates')
  cpSync(NGINX_DIR, templates, { recursive: true })
  mkdirSync(join(dir, 'html/assets'), { recursive: true })
  mkdirSync(join(dir, 'acme/.well-known/acme-challenge'), { recursive: true })
  writeFileSync(join(dir, 'html/index.html'), '<!doctype html><div id="app"></div>\n')
  const rewrites = [
    ['/etc/nginx/learnai/', `${templates}/`],
    ['/etc/nginx/learnai-security-headers.conf', join(dir, 'security-headers.conf')],
    ['/etc/nginx/learnai-real-ip.conf', join(dir, 'real-ip.conf')],
    ['/etc/nginx/learnai-client-address.conf', join(dir, 'client-address.conf')],
    ['/usr/share/nginx/html', join(dir, 'html')],
    ['/var/www/acme', join(dir, 'acme')],
    ['http://backend:8080', `http://127.0.0.1:${backendPort}`],
    ['listen 8080;', `listen 127.0.0.1:${ports.http};`],
    ['listen 8443 ssl;', `listen 127.0.0.1:${ports.https} ssl;`]
  ]
  const used = new Set()
  for (const file of readdirSync(templates).filter((f) => f.endsWith('.conf'))) {
    let text = readFileSync(join(templates, file), 'utf8')
    for (const [from, to] of rewrites) {
      if (text.includes(from)) used.add(from)
      text = text.split(from).join(to)
    }
    writeFileSync(join(templates, file), text)
  }
  const unused = rewrites.map(([from]) => from).filter((from) => !used.has(from))
  if (unused.length) throw new Error(`gabarits modifiés : réécriture sans effet pour ${unused.join(', ')} (mettre à jour lib/real-nginx.mjs)`)

  const baseEnv = {
    PATH: `${prefix.bin}:${process.env.PATH}`,
    LEARNAI_NGINX_DIR: templates,
    NGINX_SITE_CONF: join(prefix.confD, 'default.conf'),
    LEARNAI_HEADERS_CONF: join(dir, 'security-headers.conf'),
    LEARNAI_REAL_IP_CONF: join(dir, 'real-ip.conf'),
    LEARNAI_CLIENT_ADDRESS_CONF: join(dir, 'client-address.conf'),
    LEARNAI_SITE_SCRIPT: SITE_SCRIPT,
    TLS_CERT_DIR: join(dir, 'certs'),
    TLS_WATCH_STATE: join(dir, 'cert.sum'),
    TLS_WATCH_INTERVAL: '0',
    TLS_CA_BUNDLE: join(dir, 'aucune-autorite.pem'),
    HTTPS_PUBLIC_PORT: String(ports.https),
    ...env
  }
  let child = null
  const site = {
    ...prefix,
    ports,
    certs: join(dir, 'certs'),
    acme: join(dir, 'acme'),
    env: baseEnv,
    run: (extra = {}) => spawnSync('sh', [SITE_SCRIPT], { encoding: 'utf8', env: { ...baseEnv, ...extra } }),
    watchOnce: (extra = {}) => spawnSync('sh', [WATCH_SCRIPT, '--once'], { encoding: 'utf8', env: { ...baseEnv, ...extra } }),
    /** Démarre nginx (premier plan, arrêté par stop()) et attend qu'il écoute. */
    async start() {
      child = spawn(join(prefix.bin, 'nginx'), ['-g', 'daemon off;'], { stdio: ['ignore', 'pipe', 'pipe'] })
      let output = ''
      child.stdout.on('data', (d) => { output += d })
      child.stderr.on('data', (d) => { output += d })
      const deadline = Date.now() + 10000
      while (Date.now() < deadline) {
        if (child.exitCode !== null) throw new Error(`nginx arrêté : ${output}`)
        if (existsSync(join(dir, 'logs/nginx.pid')) && await listening(ports.https ?? ports.http)) return
        await new Promise((r) => setTimeout(r, 50))
      }
      throw new Error(`nginx ne démarre pas : ${output}`)
    },
    async stop() {
      if (child && child.exitCode === null) {
        const exited = new Promise((r) => child.once('exit', r))
        child.kill('SIGQUIT')
        await exited
      }
      prefix.cleanup()
    }
  }
  return site
}

function listening(port) {
  return new Promise((resolve) => {
    const socket = createServer().listen(port, '127.0.0.1')
    socket.on('listening', () => socket.close(() => resolve(false)))
    socket.on('error', () => resolve(true))
  })
}

/** Exécution asynchrone (le processus de test garde la main : serveurs simulés en cours d'exécution). */
export function runAsync(command, args, options = {}) {
  return new Promise((resolve) => {
    const child = spawn(command, args, { ...options, stdio: ['ignore', 'pipe', 'pipe'] })
    let stdout = ''
    let stderr = ''
    child.stdout.on('data', (d) => { stdout += d })
    child.stderr.on('data', (d) => { stderr += d })
    child.on('close', (status) => resolve({ status, stdout, stderr }))
  })
}
