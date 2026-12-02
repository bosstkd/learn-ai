// Tests de la configuration de déploiement (sans Docker) : fichiers compose, Dockerfiles, Nginx et TLS.
// Lancement : node --test deploy-tests/*.test.mjs
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, existsSync, mkdtempSync, mkdirSync, writeFileSync, rmSync, cpSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const read = (path) => readFileSync(join(ROOT, path), 'utf8')
const NGINX_DIR = join(ROOT, 'frontend/nginx')
const SITE_SCRIPT = join(NGINX_DIR, '40-learnai-site.sh')

/** Blocs indentés directement sous la clé `key:` (de premier niveau) : { nom: texte du bloc }. */
function children(yaml, key) {
  const lines = yaml.split('\n')
  const start = lines.findIndex((l) => l === `${key}:`)
  assert.notEqual(start, -1, `clé ${key} absente`)
  const blocks = {}
  let current = null
  for (const line of lines.slice(start + 1)) {
    if (/^\S/.test(line)) break
    const m = /^ {2}([\w-]+):\s*$/.exec(line)
    if (m) {
      current = m[1]
      blocks[current] = ''
    } else if (current) {
      blocks[current] += `${line}\n`
    }
  }
  return blocks
}

function commonComposeChecks(file) {
  const yaml = read(file)
  const services = children(yaml, 'services')
  assert.deepEqual(Object.keys(services).sort(), ['backend', 'mongo', 'web'])
  assert.doesNotMatch(yaml, /privileged/)
  assert.doesNotMatch(yaml, /network_mode/)
  // Volumes nommés uniquement : aucune source relative ou absolue (dossier de l'hôte).
  const volumeSources = [...yaml.matchAll(/^\s+- ([^\s:"]+):\/[^\s]*\s*$/gm)].map((m) => m[1])
  const declared = Object.keys(children(yaml, 'volumes'))
  assert.ok(volumeSources.length > 0)
  for (const source of volumeSources) {
    assert.match(source, /^[\w-]+$/, `${file} : volume ${source} non nommé`)
    assert.ok(declared.includes(source), `${file} : volume ${source} non déclaré`)
  }
  assert.match(services.mongo, /- mongo-data:\/data\/db/, 'MongoDB sur volume persistant')
  assert.match(services.mongo, /healthcheck:/)
  assert.match(services.backend, /context: \.\/backend/)
  assert.match(services.backend, /MONGODB_HOST: mongo/)
  assert.match(services.backend, /mongo:\s+condition: service_healthy/)
  assert.match(services.web, /context: \.\/frontend/)
  assert.match(services.web, /BASE_HREF:/)
  assert.match(services.web, /backend:\s+condition: service_healthy/)
  assert.doesNotMatch(yaml, /JWT_SECRET: \$\{JWT_SECRET:-[^}]/, 'aucun secret par défaut')
  // Secret JWT persistant : généré dans un fichier sur un volume nommé si JWT_SECRET est vide.
  assert.match(services.backend, /JWT_SECRET_FILE: \$\{JWT_SECRET_FILE-\/var\/lib\/learnai\/jwt-secret\}/)
  assert.match(services.backend, /- backend-secrets:\/var\/lib\/learnai/)
  // Limitation de débit de l'inscription configurable.
  assert.match(services.backend, /REGISTER_MAX_ATTEMPTS: \$\{REGISTER_MAX_ATTEMPTS:-\d+\}/)
  assert.match(services.backend, /REGISTER_RATE_WINDOW: \$\{REGISTER_RATE_WINDOW:-PT1H\}/)
  // MongoDB : image surchargeable (cible mongo:7), contrôle de santé valable pour mongo (4.4) et mongosh (>= 6).
  assert.match(services.mongo, /image: \$\{MONGO_IMAGE:-mongo:4\.4\}/)
  assert.match(services.mongo, /command -v mongosh/)
  assert.match(services.mongo, /mongo --quiet/)
  // Vérification d'email : SMTP configuré, mot de passe jamais versionné.
  for (const name of ['MAIL_HOST', 'MAIL_PORT', 'MAIL_USERNAME', 'MAIL_PASSWORD', 'MAIL_ADDRESS', 'APP_PUBLIC_URL']) {
    assert.match(services.backend, new RegExp(`${name}: \\$\\{${name}:-`), `${name} transmis au backend`)
  }
  assert.match(services.backend, /MAIL_PASSWORD: \$\{MAIL_PASSWORD:-\}/, 'aucun mot de passe SMTP par défaut')
  return services
}

describe('docker compose', () => {
  test('docker-compose.yml (recette) démarre mongo, backend et web en HTTPS', () => {
    const services = commonComposeChecks('docker-compose.yml')
    assert.match(services.web, /TLS_ENABLED: "true"/)
    assert.match(services.web, /:8443"/, 'port HTTPS publié vers 8443')
    assert.match(services.web, /:8080"/, 'port HTTP publié (redirection)')
    assert.match(services.web, /- web-certs:\/etc\/nginx\/certs/)
  })

  test('le lien de vérification d\'email suit le préfixe de chaque environnement', () => {
    assert.match(read('docker-compose.yml'), /APP_PUBLIC_URL: \$\{APP_PUBLIC_URL:-\/\}/)
    assert.match(read('docker-compose.devpilot.yml'), /APP_PUBLIC_URL: \$\{APP_PUBLIC_URL:-\/test\/learn-ai\/\}/)
  })

  test('docker-compose.devpilot.yml : web en HTTP sur 8080 (expose), aucun port publié', () => {
    const yaml = read('docker-compose.devpilot.yml')
    const services = commonComposeChecks('docker-compose.devpilot.yml')
    assert.doesNotMatch(yaml, /^\s+ports:/m)
    assert.match(services.web, /expose:\s+- "8080"/)
    assert.match(services.web, /TLS_ENABLED: "false"/)
    assert.match(services.web, /BASE_HREF: \$\{BASE_HREF:-\/test\/learn-ai\/\}/)
  })
})

describe('Dockerfiles multi-stage', () => {
  for (const dir of ['backend', 'frontend']) {
    test(`${dir}/Dockerfile`, () => {
      const dockerfile = read(`${dir}/Dockerfile`)
      const froms = dockerfile.match(/^FROM /gm) ?? []
      assert.ok(froms.length >= 2, 'au moins deux étapes')
      assert.match(dockerfile, /^FROM \S+ AS build$/m)
      assert.match(dockerfile, /COPY --from=build /)
      assert.match(dockerfile, /^HEALTHCHECK /m)
      const ignore = read(`${dir}/.dockerignore`)
      assert.match(ignore, dir === 'backend' ? /target/ : /node_modules/)
    })
  }

  test('le backend se déclare sain via /api/health', () => {
    assert.match(read('backend/Dockerfile'), /GET \/api\/health/)
  })

  test("l'image web embarque la configuration Nginx et le script TLS", () => {
    const dockerfile = read('frontend/Dockerfile')
    assert.match(dockerfile, /COPY nginx\/locations\.conf nginx\/http\.conf nginx\/https\.conf \/etc\/nginx\/learnai\//)
    assert.match(dockerfile, /\/docker-entrypoint\.d\/40-learnai-site\.sh/)
    assert.match(dockerfile, /apk add --no-cache openssl/)
    assert.match(dockerfile, /ARG BASE_HREF=\//)
  })
})

describe('image backend', () => {
  test('exige un secret JWT en production et prépare le dossier du secret généré', () => {
    const dockerfile = read('backend/Dockerfile')
    assert.match(dockerfile, /ENV JWT_SECRET_REQUIRED=true/)
    assert.match(dockerfile, /mkdir -p \/var\/lib\/learnai && chown app \/var\/lib\/learnai/)
    assert.doesNotMatch(dockerfile, /JWT_SECRET=/, 'aucun secret dans l\'image')
  })
})

describe('Nginx', () => {
  const locations = readFileSync(join(NGINX_DIR, 'locations.conf'), 'utf8')

  test('sert le frontend (fallback SPA) et relaie /api vers le backend', () => {
    assert.match(locations, /root \/usr\/share\/nginx\/html;/)
    assert.match(locations, /location \/api\/ \{\s+proxy_pass http:\/\/backend:8080;/)
    assert.match(locations, /proxy_set_header X-Forwarded-Proto \$forwarded_proto;/)
    // Adresse cliente non falsifiable (limite d'inscription par IP) : jamais $proxy_add_x_forwarded_for.
    assert.match(locations, /proxy_set_header X-Forwarded-For \$remote_addr;/)
    assert.doesNotMatch(locations, /\$proxy_add_x_forwarded_for/)
    assert.match(locations, /try_files \$uri \$uri\/ \/index\.html;/)
  })

  test('mode HTTP : écoute 8080 avec les emplacements communs', () => {
    const http = readFileSync(join(NGINX_DIR, 'http.conf'), 'utf8')
    assert.match(http, /listen 8080;/)
    assert.match(http, /include \/etc\/nginx\/learnai\/locations\.conf;/)
    assert.doesNotMatch(http, /ssl/)
  })

  test('mode HTTPS : TLS sur 8443, 8080 redirige vers HTTPS', () => {
    const https = readFileSync(join(NGINX_DIR, 'https.conf'), 'utf8')
    assert.match(https, /listen 8443 ssl;/)
    assert.match(https, /ssl_protocols TLSv1\.2 TLSv1\.3;/)
    assert.match(https, /return 301 https:\/\/\$host__HTTPS_PORT_SUFFIX__\$request_uri;/)
    assert.equal(https.match(/include \/etc\/nginx\/learnai\/locations\.conf;/g).length, 1)
  })
})

describe('script de démarrage 40-learnai-site.sh', () => {
  const hasOpenssl = spawnSync('openssl', ['version']).status === 0

  function sandbox() {
    const dir = mkdtempSync(join(tmpdir(), 'learnai-nginx-'))
    const templates = join(dir, 'templates')
    mkdirSync(templates)
    cpSync(NGINX_DIR, templates, { recursive: true })
    return { dir, templates, target: join(dir, 'default.conf'), certs: join(dir, 'certs') }
  }

  function run(box, env) {
    return spawnSync('sh', [SITE_SCRIPT], {
      encoding: 'utf8',
      env: {
        PATH: process.env.PATH,
        LEARNAI_NGINX_DIR: box.templates,
        NGINX_SITE_CONF: box.target,
        TLS_CERT_DIR: box.certs,
        ...env
      }
    })
  }

  test('par défaut : configuration HTTP', () => {
    const box = sandbox()
    try {
      const result = run(box, {})
      assert.equal(result.status, 0, result.stderr)
      assert.equal(readFileSync(box.target, 'utf8'), readFileSync(join(NGINX_DIR, 'http.conf'), 'utf8'))
      assert.ok(!existsSync(box.certs), 'aucun certificat généré en HTTP')
    } finally {
      rmSync(box.dir, { recursive: true, force: true })
    }
  })

  test('TLS sans certificat : certificat autosigné généré et configuration HTTPS complète', { skip: !hasOpenssl && 'openssl absent' }, () => {
    const box = sandbox()
    try {
      const result = run(box, { TLS_ENABLED: 'true', TLS_SERVER_NAME: 'recette.example', HTTPS_PUBLIC_PORT: '8443' })
      assert.equal(result.status, 0, result.stderr)
      const conf = readFileSync(box.target, 'utf8')
      assert.doesNotMatch(conf, /__\w+__/, 'aucun marqueur restant')
      assert.match(conf, new RegExp(`ssl_certificate ${join(box.certs, 'tls.crt')};`))
      assert.match(conf, new RegExp(`ssl_certificate_key ${join(box.certs, 'tls.key')};`))
      assert.match(conf, /return 301 https:\/\/\$host:8443\$request_uri;/)
      const subject = spawnSync('openssl', ['x509', '-noout', '-subject', '-in', join(box.certs, 'tls.crt')], { encoding: 'utf8' })
      assert.equal(subject.status, 0)
      assert.match(subject.stdout, /CN\s*=\s*recette\.example/)
    } finally {
      rmSync(box.dir, { recursive: true, force: true })
    }
  })

  test('TLS avec certificat fourni : conservé tel quel, redirection vers le port 443 sans suffixe', () => {
    const box = sandbox()
    try {
      mkdirSync(box.certs)
      writeFileSync(join(box.certs, 'tls.crt'), 'CERTIFICAT FOURNI')
      writeFileSync(join(box.certs, 'tls.key'), 'CLE FOURNIE')
      const result = run(box, { TLS_ENABLED: 'true' })
      assert.equal(result.status, 0, result.stderr)
      assert.equal(readFileSync(join(box.certs, 'tls.crt'), 'utf8'), 'CERTIFICAT FOURNI')
      assert.match(readFileSync(box.target, 'utf8'), /return 301 https:\/\/\$host\$request_uri;/)
    } finally {
      rmSync(box.dir, { recursive: true, force: true })
    }
  })

  test('valeur TLS_ENABLED invalide : échec du démarrage', () => {
    const box = sandbox()
    try {
      const result = run(box, { TLS_ENABLED: 'peut-etre' })
      assert.notEqual(result.status, 0)
      assert.ok(!existsSync(box.target))
    } finally {
      rmSync(box.dir, { recursive: true, force: true })
    }
  })
})
