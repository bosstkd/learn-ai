// Tests de la configuration de déploiement (sans Docker) : fichiers compose (parseur YAML + interpolation des
// variables comme `docker compose config`), Dockerfiles, Nginx (arbre de directives, includes résolus,
// contextes contrôlés), scripts TLS/HSTS/ACME exécutés dans des dossiers temporaires.
// Lancement : npm ci --prefix deploy-tests && node --test deploy-tests/*.test.mjs
// La validation complète (docker compose config, nginx -t dans le conteneur) est faite par
// scripts/docker-smoke-test.sh (CI, job « images »).
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, existsSync, mkdtempSync, mkdirSync, writeFileSync, rmSync, cpSync, statSync, chmodSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadCompose, interpolate, environmentOf, volumesOf } from './lib/compose.mjs'
import { parseNginx, resolveIncludes, lint, all, args, serverOn, location, NginxSyntaxError } from './lib/nginx.mjs'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const read = (path) => readFileSync(join(ROOT, path), 'utf8')
const NGINX_DIR = join(ROOT, 'frontend/nginx')
const SITE_SCRIPT = join(NGINX_DIR, '40-learnai-site.sh')
const WATCH_SCRIPT = join(NGINX_DIR, 'learnai-cert-watch.sh')
const ACME_SCRIPT = join(ROOT, 'acme/learnai-acme.sh')
const ACME_HOOK = join(ROOT, 'acme/learnai-acme-deploy-hook.sh')
const HEADERS_PATH = '/etc/nginx/learnai-security-headers.conf'
const REAL_IP_PATH = '/etc/nginx/learnai-real-ip.conf'
const CLIENT_ADDRESS_PATH = '/etc/nginx/learnai-client-address.conf'
const hasOpenssl = spawnSync('openssl', ['version']).status === 0

const compose = (file, env = {}) => loadCompose(join(ROOT, file), env)

// --- docker compose ---------------------------------------------------------------------------------------

describe('interpolation des variables (règles de docker compose)', () => {
  test(':- remplace une valeur vide, - seulement une variable absente, $$ échappe', () => {
    assert.equal(interpolate('${A:-x}', {}), 'x')
    assert.equal(interpolate('${A:-x}', { A: '' }), 'x')
    assert.equal(interpolate('${A-x}', { A: '' }), '')
    assert.equal(interpolate('${A-x}', {}), 'x')
    assert.equal(interpolate('${A:-x}', { A: 'y' }), 'y')
    assert.equal(interpolate('$A/${B}', { A: 'a' }), 'a/')
    assert.equal(interpolate('$$HOME', {}), '$HOME')
    assert.equal(interpolate('${A:+set}', { A: '1' }), 'set')
    assert.throws(() => interpolate('${A:?requis}', { A: '' }), /requis/)
  })
})

function commonComposeChecks(file) {
  const { raw, config } = compose(file)
  const services = config.services
  for (const name of ['mongo', 'backend', 'web']) assert.ok(services[name], `${file} : service ${name}`)
  const declared = Object.keys(config.volumes ?? {})
  for (const [name, service] of Object.entries(services)) {
    assert.equal(service.privileged, undefined, `${file} : ${name} privileged`)
    assert.equal(service.network_mode, undefined, `${file} : ${name} network_mode`)
    // Volumes nommés uniquement : aucune source relative ou absolue (dossier de l'hôte).
    for (const v of volumesOf(service)) {
      // Story #248 : SEULE exception, la recette : le proxy restreint du socket Docker (jamais devpilot).
      if (file === 'docker-compose.yml' && name === 'docker-proxy' && v.source === '/var/run/docker.sock') {
        assert.equal(v.target, '/var/run/docker.sock')
        continue
      }
      assert.match(v.source, /^[\w-]+$/, `${file} : ${name} monte ${v.source} (volume non nommé)`)
      assert.ok(declared.includes(v.source), `${file} : volume ${v.source} non déclaré`)
      assert.match(v.target, /^\//)
    }
  }
  const { mongo, backend, web } = services
  assert.deepEqual(volumesOf(mongo), [{ source: 'mongo-data', target: '/data/db', readOnly: false }])
  assert.equal(mongo.image, 'mongo:4.4', 'MongoDB 4.4 par défaut (machines sans AVX)')
  assert.equal(compose(file, { MONGO_IMAGE: 'mongo:7' }).config.services.mongo.image, 'mongo:7')
  const healthcheck = mongo.healthcheck.test.join(' ')
  assert.match(healthcheck, /command -v mongosh/)
  assert.match(healthcheck, /mongo --quiet/)
  // story #115 : contexte = racine (bibliothèque prose-markdown + backend, .dockerignore en liste blanche)
  assert.equal(backend.build.context, '.')
  assert.equal(backend.build.dockerfile, 'backend/Dockerfile')
  // story #155 : contexte racine aussi pour l'interface (tests de l'image qui lisent les cours du backend)
  assert.equal(web.build.context, '.')
  assert.equal(web.build.dockerfile, 'frontend/Dockerfile')
  assert.ok('BASE_HREF' in web.build.args)
  assert.ok('STYLEGUIDE' in web.build.args, 'page de référence /styleguide : choix explicite (story #119)')
  // Ordre de démarrage : mongo sain -> backend sain -> web.
  assert.equal(backend.depends_on.mongo.condition, 'service_healthy')
  assert.equal(web.depends_on.backend.condition, 'service_healthy')

  const env = environmentOf(backend)
  assert.equal(env.MONGODB_HOST, 'mongo')
  // Aucun secret par défaut (valeurs brutes du fichier).
  const rawEnv = environmentOf(raw.services.backend)
  assert.equal(rawEnv.JWT_SECRET, '${JWT_SECRET:-}')
  assert.equal(rawEnv.MAIL_PASSWORD, '${MAIL_PASSWORD:-}')
  // Story #31 : accès MongoDB injecté par l'environnement, mêmes variables pour le serveur et le backend, sans
  // valeur par défaut (vide = sans authentification) ; jamais de mot de passe écrit dans le fichier.
  assert.equal(rawEnv.MONGODB_USERNAME, '${MONGODB_USERNAME:-}')
  assert.equal(rawEnv.MONGODB_PASSWORD, '${MONGODB_PASSWORD:-}')
  assert.equal(env.MONGODB_AUTH_DATABASE, 'admin')
  const rawMongoEnv = environmentOf(raw.services.mongo)
  assert.equal(rawMongoEnv.MONGO_INITDB_ROOT_USERNAME, '${MONGODB_USERNAME:-}')
  assert.equal(rawMongoEnv.MONGO_INITDB_ROOT_PASSWORD, '${MONGODB_PASSWORD:-}')
  const secured = compose(file, { MONGODB_USERNAME: 'learnai', MONGODB_PASSWORD: 'from-env' }).config.services
  assert.equal(environmentOf(secured.mongo).MONGO_INITDB_ROOT_USERNAME, 'learnai')
  assert.equal(environmentOf(secured.mongo).MONGO_INITDB_ROOT_PASSWORD, 'from-env')
  assert.equal(environmentOf(secured.backend).MONGODB_USERNAME, 'learnai')
  assert.equal(environmentOf(secured.backend).MONGODB_PASSWORD, 'from-env')
  for (const name of ['MAIL_HOST', 'MAIL_PORT', 'MAIL_USERNAME', 'MAIL_PASSWORD', 'MAIL_ADDRESS', 'APP_PUBLIC_URL']) {
    assert.match(rawEnv[name], new RegExp(`^\\$\\{${name}:-`), `${name} transmis au backend et surchargeable`)
  }
  assert.match(env.REGISTER_MAX_ATTEMPTS, /^\d+$/)
  assert.equal(env.REGISTER_RATE_WINDOW, 'PT1H')
  // Adresse partagée (proxy sans X-Forwarded-For) : en-tête de Nginx cru seulement s'il porte le secret partagé
  // (fichier généré par le backend sur le volume proxy-secret, lu en lecture seule par web), limite distincte.
  assert.equal(env.TRUST_SHARED_ADDRESS_HEADER, 'true')
  assert.equal(env.SHARED_ADDRESS_SECRET_FILE, '/var/lib/learnai-proxy/shared-address-secret')
  assert.equal(rawEnv.SHARED_ADDRESS_SECRET, '${SHARED_ADDRESS_SECRET:-}')
  assert.ok(volumesOf(backend).some((v) => v.source === 'proxy-secret' && v.target === "/var/lib/learnai-proxy" && !v.readOnly),
    'backend écrit le secret sur le volume proxy-secret')
  const webEnv = environmentOf(config.services.web)
  assert.equal(webEnv.SHARED_ADDRESS_SECRET_FILE, '/run/learnai-proxy/shared-address-secret')
  assert.equal(environmentOf(raw.services.web).SHARED_ADDRESS_SECRET, '${SHARED_ADDRESS_SECRET:-}')
  assert.ok(volumesOf(config.services.web).some((v) => v.source === 'proxy-secret' && v.target === "/run/learnai-proxy" && v.readOnly),
    'web lit le secret en lecture seule')
  assert.ok('proxy-secret' in config.volumes)
  assert.equal(backend.ports, undefined, 'backend joignable seulement par Nginx')
  assert.equal(env.REGISTER_SHARED_MAX_ATTEMPTS, '200')
  assert.equal(env.REGISTER_NEW_VISITORS_MAX_ATTEMPTS, '30')
  assert.equal(env.REGISTER_POW_ADAPTIVE_THRESHOLD, '50')
  return config
}

describe('docker compose', () => {
  test('docker-compose.yml (recette) démarre mongo, backend et web en HTTPS', () => {
    const { services } = commonComposeChecks('docker-compose.yml')
    const env = environmentOf(services.web)
    assert.equal(env.TLS_ENABLED, 'true')
    // story #119 : la page de référence de la charte n'est jamais construite pour la recette/production
    assert.equal(services.web.build.args.STYLEGUIDE, 'false')
    assert.equal(env.TLS_HSTS, 'auto', 'HSTS seulement avec un certificat de confiance')
    assert.equal(env.TLS_HSTS_MAX_AGE, '31536000')
    assert.equal(env.TLS_WATCH_INTERVAL, '60', 'certificat remplacé => rechargement automatique')
    assert.equal(env.TLS_HSTS_INCLUDE_SUBDOMAINS, 'false')
    assert.equal(env.TLS_HSTS_PRELOAD, 'false')
    assert.equal(env.TLS_RENEW_BEFORE_DAYS, '30')
    assert.ok(env.TLS_TRUSTED_CA_FILE.startsWith('/etc/nginx/certs/'), 'autorité interne déposée dans le volume web-certs')
    assert.deepEqual(services.web.ports, ['80:8080', '443:8443'])
    assert.deepEqual(compose('docker-compose.yml', { HTTP_PORT: '8081', HTTPS_PORT: '8444' }).config.services.web.ports,
      ['8081:8080', '8444:8443'])
    assert.equal(environmentOf(compose('docker-compose.yml', { HTTPS_PORT: '8444' }).config.services.web).HTTPS_PUBLIC_PORT, '8444')
    assert.deepEqual(volumesOf(services.web), [
      { source: 'web-certs', target: '/etc/nginx/certs', readOnly: false },
      { source: 'acme-webroot', target: '/var/www/acme', readOnly: true },
      { source: 'proxy-secret', target: '/run/learnai-proxy', readOnly: true }
    ])
  })

  test('JWT_SECRET vide : secret généré une fois dans un fichier du volume backend-secrets (sessions conservées)', () => {
    const { services } = compose('docker-compose.yml').config
    const env = environmentOf(services.backend)
    assert.equal(env.JWT_SECRET, '', 'JWT_SECRET facultatif (démarrage en une commande)')
    const secretFile = env.JWT_SECRET_FILE
    assert.equal(secretFile, '/var/lib/learnai/jwt-secret')
    const mount = volumesOf(services.backend).find((v) => secretFile.startsWith(`${v.target}/`))
    assert.ok(mount, 'le fichier du secret est sur un volume')
    assert.equal(mount.source, 'backend-secrets')
    assert.equal(mount.readOnly, false, 'le backend doit pouvoir y générer le secret')
    // Un secret fourni dans .env est transmis ; il reste prioritaire sur le fichier (JwtSecrets).
    assert.equal(environmentOf(compose('docker-compose.yml', { JWT_SECRET: 'x'.repeat(48) }).config.services.backend).JWT_SECRET,
      'x'.repeat(48))
    // Même garantie dans l'environnement de test.
    const devpilot = compose('docker-compose.devpilot.yml').config.services.backend
    assert.equal(environmentOf(devpilot).JWT_SECRET_FILE, secretFile)
    assert.ok(volumesOf(devpilot).some((v) => v.source === 'backend-secrets' && secretFile.startsWith(`${v.target}/`)))
  })

  test('service acme (profil) : certificat Let\'s Encrypt obtenu et renouvelé dans le volume web-certs', () => {
    const { services, volumes } = compose('docker-compose.yml').config
    const acme = services.acme
    assert.deepEqual(acme.profiles, ['acme'], 'désactivé par défaut (localhost : aucun certificat public possible)')
    assert.equal(acme.build.context, './acme')
    const env = environmentOf(acme)
    assert.equal(env.ACME_EMAIL, '')
    assert.equal(env.ACME_STAGING, 'false')
    assert.equal(env.ACME_RENEW_INTERVAL, '43200')
    assert.equal(env.TLS_CERT_DIR, '/certs')
    assert.equal(env.TLS_SERVER_NAME, environmentOf(services.web).TLS_SERVER_NAME)
    assert.equal(environmentOf(compose('docker-compose.yml', { TLS_SERVER_NAME: 'learn.example.org' }).config.services.acme)
      .TLS_SERVER_NAME, 'learn.example.org')
    assert.deepEqual(volumesOf(acme), [
      { source: 'web-certs', target: '/certs', readOnly: false },
      { source: 'acme-webroot', target: '/var/www/acme', readOnly: false },
      { source: 'acme-state', target: '/etc/letsencrypt', readOnly: false }
    ])
    assert.equal(acme.depends_on.web.condition, 'service_healthy', 'le défi HTTP-01 est servi par web')
    for (const v of ['web-certs', 'acme-webroot', 'acme-state']) assert.ok(v in volumes)
  })

  test('le lien de vérification d\'email suit le préfixe de chaque environnement', () => {
    // URL absolue partout (le backend refuse un chemin seul) : jamais déduite de l'en-tête Host.
    // Recette : déduite du nom public.
    const recette = (env) => environmentOf(compose('docker-compose.yml', env).config.services.backend)
    assert.equal(recette().APP_PUBLIC_URL, 'https://localhost:443/')
    assert.equal(recette({ TLS_SERVER_NAME: 'learn.example.org', HTTPS_PORT: '8443', BASE_HREF: '/app/' }).APP_PUBLIC_URL,
      'https://learn.example.org:8443/app/')
    assert.equal(recette({ APP_PUBLIC_URL: 'https://x.org/' }).APP_PUBLIC_URL, 'https://x.org/')
    assert.equal(recette().APP_PUBLIC_URL_REQUIRED, undefined, 'variable retirée')
    // devpilot : URL absolue fixe elle aussi (préfixe /test/learn-ai/), surchargeable par l'adresse publique.
    const devpilot = (env) => environmentOf(compose('docker-compose.devpilot.yml', env).config.services.backend)
    assert.equal(devpilot().APP_PUBLIC_URL, 'http://localhost:8080/test/learn-ai/')
    assert.equal(devpilot({ APP_PUBLIC_URL: 'https://tests.example.org/test/learn-ai/' }).APP_PUBLIC_URL,
      'https://tests.example.org/test/learn-ai/')
    assert.equal(devpilot().APP_PUBLIC_URL_REQUIRED, undefined, 'plus aucun mode « chemin + en-tête Host »')
    for (const env of [recette(), devpilot()]) assert.match(env.APP_PUBLIC_URL, /^https?:\/\/[^/]+\//)
    // Plafond global d'emails et alertes à l'exploitant transmis dans les deux environnements.
    for (const env of [recette(), devpilot()]) {
      assert.equal(env.MAIL_VOLUME_MAX, '500')
      assert.equal(env.MAIL_VOLUME_WINDOW, 'PT1H')
      assert.equal(env.MAIL_ALERT_TO, '')
      assert.equal(env.MAIL_ALERT_WEBHOOK_URL, '', 'canal indépendant du SMTP, vide par défaut (aucun secret)')
      assert.equal(env.MAIL_ALERT_WEBHOOK_MAX_ATTEMPTS, '8', 'alerte webhook renvoyée (story #96)')
      assert.equal(env.MAIL_ALERT_WEBHOOK_RETRY_DELAY, 'PT1M')
      assert.equal(env.UNVERIFIED_ACCOUNTS_MAX, '1000', 'plafond global des comptes en attente (story #96)')
      assert.equal(env.UNVERIFIED_ACCOUNTS_EVICTION_MIN_AGE, 'PT1H', 'plus ancien compte en attente remplacé (story #104)')
    }
    assert.equal(devpilot({ MAIL_ALERT_TO: 'ops@example.org' }).MAIL_ALERT_TO, 'ops@example.org')
    for (const env of [recette, devpilot]) {
      assert.equal(env({ MAIL_ALERT_WEBHOOK_URL: 'https://hooks.example.org/x' }).MAIL_ALERT_WEBHOOK_URL,
        'https://hooks.example.org/x')
    }
  })

  test('docker-compose.devpilot.yml : web en HTTP sur 8080 (expose), aucun port publié', () => {
    const { services } = commonComposeChecks('docker-compose.devpilot.yml')
    for (const [name, service] of Object.entries(services)) assert.equal(service.ports, undefined, `${name} publie des ports`)
    assert.equal(services.acme, undefined)
    assert.deepEqual(services.web.expose, ['8080'])
    assert.equal(environmentOf(services.web).TLS_ENABLED, 'false')
    assert.equal(services.web.build.args.BASE_HREF, '/test/learn-ai/')
    // story #119 : page de référence de la charte servie sur l'environnement de test
    assert.equal(services.web.build.args.STYLEGUIDE, 'true')
    // Derrière le proxy amont de l'environnement de test (web n'est joignable que par lui) : adresse réelle
    // lue dans X-Forwarded-For, donc limite d'inscription par visiteur, à sa valeur normale.
    assert.equal(environmentOf(services.web).TRUSTED_PROXIES, '10.0.0.0/8 172.16.0.0/12 192.168.0.0/16')
    assert.equal(environmentOf(services.backend).REGISTER_MAX_ATTEMPTS, '10')
    assert.equal(environmentOf(services.backend).REGISTER_POW_DIFFICULTY, '17')
  })
})

// --- Dockerfiles ------------------------------------------------------------------------------------------

describe('Dockerfiles multi-stage', () => {
  for (const dir of ['backend', 'frontend']) {
    test(`${dir}/Dockerfile`, () => {
      const dockerfile = read(`${dir}/Dockerfile`)
      const froms = dockerfile.match(/^FROM /gm) ?? []
      assert.ok(froms.length >= 2, 'au moins deux étapes')
      assert.match(dockerfile, /^FROM \S+ AS build$/m)
      assert.match(dockerfile, /COPY --from=(build|tested) /)
      assert.match(dockerfile, /^HEALTHCHECK /m)
      // contexte = racine du dépôt (story #115 backend, #155 web), .dockerignore racine en liste blanche
      const ignore = read('.dockerignore')
      assert.match(ignore, /^\*$/m)
      assert.match(ignore, /^frontend\/node_modules$/m)
    })
  }

  test('le backend se déclare sain via /api/health', () => {
    assert.match(read('backend/Dockerfile'), /GET \/api\/health/)
  })

  test("l'image web embarque la configuration Nginx, le script TLS et la surveillance du certificat", () => {
    const dockerfile = read('frontend/Dockerfile')
    assert.match(dockerfile, /COPY frontend\/nginx\/locations\.conf frontend\/nginx\/http\.conf frontend\/nginx\/https\.conf \/etc\/nginx\/learnai\//)
    assert.match(dockerfile, /\/docker-entrypoint\.d\/40-learnai-site\.sh/)
    assert.match(dockerfile, /COPY --chmod=755 frontend\/nginx\/learnai-cert-watch\.sh \/usr\/local\/bin\/learnai-cert-watch\.sh/)
    assert.match(dockerfile, /apk add --no-cache openssl ca-certificates/)
    assert.match(dockerfile, /\/var\/www\/acme/)
    assert.match(dockerfile, /ARG BASE_HREF=\//)
    // story #119 : /styleguide absente par défaut (production), incluse seulement si STYLEGUIDE=true
    assert.match(dockerfile, /ARG STYLEGUIDE=false/)
    assert.match(dockerfile, /STYLEGUIDE="\$STYLEGUIDE" npm run build/)
  })

  test("l'image acme part d'une version épinglée de certbot et lance le script de renouvellement", () => {
    const dockerfile = read('acme/Dockerfile')
    assert.match(dockerfile, /^FROM certbot\/certbot:v\d+\.\d+\.\d+$/m)
    assert.match(dockerfile, /COPY --chmod=755 learnai-acme\.sh learnai-acme-deploy-hook\.sh \/usr\/local\/bin\//)
    assert.match(dockerfile, /ENTRYPOINT \["\/usr\/local\/bin\/learnai-acme\.sh"\]/)
  })
})

describe('image backend', () => {
  test('exige un secret JWT en production et prépare le dossier du secret généré', () => {
    const dockerfile = read('backend/Dockerfile')
    assert.match(dockerfile, /ENV JWT_SECRET_REQUIRED=true/)
    assert.match(dockerfile, /mkdir -p \/var\/lib\/learnai && chown app \/var\/lib\/learnai/)
    assert.doesNotMatch(dockerfile, /JWT_SECRET=/, 'aucun secret dans l\'image')
  })

  test('APP_PUBLIC_URL absolue exigée par le backend lui-même (plus de bascule dans l\'image)', () => {
    assert.doesNotMatch(read('backend/Dockerfile'), /APP_PUBLIC_URL_REQUIRED/)
    assert.doesNotMatch(read('backend/src/main/resources/application.yml'), /public-url-required/)
  })
})

// --- Nginx ------------------------------------------------------------------------------------------------

/** Configuration de site parsée, includes résolus (gabarits du dépôt + fichier d'en-têtes donné). */
/** Fichier généré par 40-learnai-site.sh sans proxy de confiance (TRUSTED_PROXIES vide). */
const NO_REAL_IP = join(mkdtempSync(join(tmpdir(), 'learnai-real-ip-')), 'real-ip.conf')
writeFileSync(NO_REAL_IP, '# aucun proxy de confiance\n')
const NO_CLIENT_ADDRESS = join(dirname(NO_REAL_IP), 'client-address.conf')
writeFileSync(NO_CLIENT_ADDRESS, 'geo $realip_remote_addr $learnai_trusted_peer { default 0; }\n' +
  'map "$learnai_trusted_peer:$http_x_forwarded_for" $learnai_shared_address { default ""; }\n')

function loadSite(text, file, headersFile, realIpFile = NO_REAL_IP, clientAddressFile = NO_CLIENT_ADDRESS) {
  const resolve = (path) => {
    if (path === HEADERS_PATH) return headersFile
    if (path === REAL_IP_PATH) return realIpFile
    if (path === CLIENT_ADDRESS_PATH) return clientAddressFile
    if (path.startsWith('/etc/nginx/learnai/')) return join(NGINX_DIR, path.slice('/etc/nginx/learnai/'.length))
    return null
  }
  const site = resolveIncludes(parseNginx(text, file), resolve)
  assert.deepEqual(lint(site, 'http'), [], 'directives connues, dans leur contexte')
  assert.equal(JSON.stringify(site).includes('"include"'), false, 'tous les includes sont résolus')
  return site
}

const hstsOf = (block) => all(block, 'add_header').filter((d) => d.args[0] === 'Strict-Transport-Security')

/** HSTS présent au niveau du serveur ET dans chaque location qui redéfinit ses en-têtes (héritage Nginx). */
function assertHstsEverywhere(server, expected) {
  assert.deepEqual(hstsOf(server).map((d) => d.args), [expected])
  for (const loc of all(server, 'location')) {
    if (all(loc.block, 'add_header').length > 0) {
      assert.deepEqual(hstsOf(loc.block).map((d) => d.args), [expected], `location ${loc.args.join(' ')}`)
    }
  }
}

function assertNoHsts(site) {
  assert.equal(JSON.stringify(site).includes('Strict-Transport-Security'), false, 'aucun HSTS')
}

describe('analyseur Nginx (tests du parseur)', () => {
  test('signale accolade manquante ou en trop, point-virgule manquant et chaîne non terminée', () => {
    assert.throws(() => parseNginx('server { listen 8080;'), NginxSyntaxError)
    assert.throws(() => parseNginx('listen 8080; }'), NginxSyntaxError)
    assert.throws(() => parseNginx('server { listen 8080 }'), NginxSyntaxError)
    assert.throws(() => parseNginx('add_header X "abc;'), NginxSyntaxError)
  })

  test('signale directive inconnue, contexte interdit et nombre d\'arguments', () => {
    const errors = lint(parseNginx('server { proxy_pas http://x; proxy_pass http://y; location / { listen 80; } return; }'))
    assert.equal(errors.length, 4, errors.join('\n'))
    assert.match(errors.join('\n'), /proxy_pas : directive inconnue/)
    assert.match(errors.join('\n'), /proxy_pass : interdite dans le contexte server/)
    assert.match(errors.join('\n'), /listen : interdite dans le contexte location/)
    assert.match(errors.join('\n'), /return : nombre d'arguments 0/)
  })

  test('chaînes, commentaires et variables ${…} sont lus correctement', () => {
    const [d] = parseNginx('# commentaire\nadd_header Cache-Control "public, immutable" always; # fin')
    assert.deepEqual(d.args, ['Cache-Control', 'public, immutable', 'always'])
    assert.deepEqual(parseNginx('return 301 https://${host}$request_uri;')[0].args, ['301', 'https://${host}$request_uri'])
  })
})

describe('Nginx (gabarits)', () => {
  const emptyHeaders = join(mkdtempSync(join(tmpdir(), 'learnai-headers-')), 'headers.conf')
  writeFileSync(emptyHeaders, '# vide\n')
  const http = loadSite(readFileSync(join(NGINX_DIR, 'http.conf'), 'utf8'), 'http.conf', emptyHeaders)
  const https = loadSite(readFileSync(join(NGINX_DIR, 'https.conf'), 'utf8'), 'https.conf', emptyHeaders)

  test('sert le frontend (fallback SPA) et relaie /api vers le backend', () => {
    const server = serverOn(http, 8080)
    assert.deepEqual(args(server, 'root'), ['/usr/share/nginx/html'])
    const api = location(server, '/api/')
    assert.deepEqual(args(api, 'proxy_pass'), ['http://backend:8080'])
    const headers = Object.fromEntries(all(api, 'proxy_set_header').map((d) => d.args))
    assert.equal(headers['X-Forwarded-Proto'], '$forwarded_proto')
    // Adresse cliente non falsifiable (limite d'inscription par IP) : jamais $proxy_add_x_forwarded_for.
    assert.equal(headers['X-Forwarded-For'], '$remote_addr')
    assert.equal(JSON.stringify(http).includes('$proxy_add_x_forwarded_for'), false)
    assert.deepEqual(args(location(server, '/'), 'try_files'), ['$uri', '$uri/', '/index.html'])
    assert.deepEqual(args(location(server, '/'), 'add_header'), ['Cache-Control', 'no-store'])
    assert.deepEqual(args(location(server, '/assets/'), 'expires'), ['1y'])
    // story #149 : polices de la charte servies avec un cache immutable explicite
    assert.deepEqual(args(location(server, '/assets/fonts/'), 'add_header'), ['Cache-Control', 'public, max-age=31536000, immutable'])
    assert.deepEqual(args(location(server, '/assets/fonts/'), 'try_files'), ['$uri', '=404'])
    assert.deepEqual(args(location(server, '= /nginx-health'), 'return'), ['200', 'ok\n'])
  })

  test('compression gzip des fichiers statiques et des réponses de l\'API relayées (story #31)', () => {
    for (const server of [serverOn(http, 8080), serverOn(https, 8443)]) {
      assert.deepEqual(args(server, 'gzip'), ['on'])
      assert.deepEqual(args(server, 'gzip_vary'), ['on'])
      assert.deepEqual(args(server, 'gzip_proxied'), ['any'], 'réponses de /api (relayées) compressées aussi')
      const types = args(server, 'gzip_types')
      for (const type of ['text/css', 'application/javascript', 'application/json', 'image/svg+xml']) {
        assert.ok(types.includes(type), `${type} non compressé`)
      }
      assert.ok(!types.some((t) => t.startsWith('image/png') || t.startsWith('font/')), 'formats déjà compressés')
    }
  })

  test('mode HTTP : un seul serveur sur 8080 avec les emplacements communs, sans TLS', () => {
    assert.equal(all(http, 'server').length, 1)
    assert.deepEqual(all(serverOn(http, 8080), 'listen').map((d) => d.args), [['8080']])
    assert.equal(JSON.stringify(http).includes('ssl'), false)
    assertNoHsts(http)
  })

  test('mode HTTPS : TLS sur 8443, 8080 redirige vers HTTPS et sert les défis ACME', () => {
    const tls = serverOn(https, 8443)
    assert.deepEqual(all(tls, 'listen').map((d) => d.args), [['8443', 'ssl']])
    assert.deepEqual(args(tls, 'http2'), ['on'])
    assert.deepEqual(args(tls, 'ssl_protocols'), ['TLSv1.2', 'TLSv1.3'])
    assert.deepEqual(args(tls, 'ssl_certificate'), ['__TLS_CERT_FILE__'])
    assert.ok(location(tls, '/api/'), 'emplacements communs inclus')
    const plain = serverOn(https, 8080)
    assert.deepEqual(args(location(plain, '/'), 'return'), ['301', 'https://$host__HTTPS_PORT_SUFFIX__$request_uri'])
    assert.equal(location(plain, '/api/'), undefined, 'aucune API en clair')
    const challenge = location(plain, '^~ /.well-known/acme-challenge/')
    assert.deepEqual(args(challenge, 'root'), ['/var/www/acme'])
    assert.deepEqual(args(challenge, 'try_files'), ['$uri', '=404'])
    assertNoHsts(https)
  })
})

// --- Script de démarrage 40-learnai-site.sh et surveillance du certificat ---------------------------------

function sandbox() {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-nginx-'))
  const templates = join(dir, 'templates')
  mkdirSync(templates)
  cpSync(NGINX_DIR, templates, { recursive: true })
  const bin = join(dir, 'bin')
  mkdirSync(bin)
  // Faux nginx : journalise ses appels ; `-t` échoue si FAKE_NGINX_T_FAILS=1.
  writeFileSync(join(bin, 'nginx'), `#!/bin/sh\necho "nginx $*" >> "${join(dir, 'nginx.log')}"\n` +
    `[ "$1" = "-t" ] && [ "\${FAKE_NGINX_T_FAILS:-0}" = "1" ] && { echo "key values mismatch" >&2; exit 1; }\nexit 0\n`)
  chmodSync(join(bin, 'nginx'), 0o755)
  return {
    dir,
    bin,
    templates,
    target: join(dir, 'default.conf'),
    headers: join(dir, 'security-headers.conf'),
    realIp: join(dir, 'real-ip.conf'),
    clientAddress: join(dir, 'client-address.conf'),
    certs: join(dir, 'certs'),
    state: join(dir, 'cert.sum'),
    nginxLog: () => (existsSync(join(dir, 'nginx.log')) ? readFileSync(join(dir, 'nginx.log'), 'utf8') : '')
  }
}

function boxEnv(box, env) {
  return {
    PATH: `${box.bin}:${process.env.PATH}`,
    LEARNAI_NGINX_DIR: box.templates,
    NGINX_SITE_CONF: box.target,
    LEARNAI_HEADERS_CONF: box.headers,
    LEARNAI_REAL_IP_CONF: box.realIp,
    LEARNAI_CLIENT_ADDRESS_CONF: box.clientAddress,
    TLS_CERT_DIR: box.certs,
    TLS_WATCH_STATE: box.state,
    TLS_WATCH_INTERVAL: '0',
    TLS_CA_BUNDLE: join(box.dir, 'aucune-autorite.pem'),
    LEARNAI_SITE_SCRIPT: SITE_SCRIPT,
    ...env
  }
}

const run = (box, env) => spawnSync('sh', [SITE_SCRIPT], { encoding: 'utf8', env: boxEnv(box, env) })
const watchOnce = (box, env) => spawnSync('sh', [WATCH_SCRIPT, '--once'], { encoding: 'utf8', env: boxEnv(box, env) })
const site = (box) => loadSite(readFileSync(box.target, 'utf8'), box.target, box.headers, box.realIp, box.clientAddress)

function withBox(fn) {
  const box = sandbox()
  try {
    fn(box)
  } finally {
    rmSync(box.dir, { recursive: true, force: true })
  }
}

/** Autorité de test + certificat qu'elle signe (= certificat « reconnu » si TLS_CA_BUNDLE pointe sur ca.crt). */
function trustedCertificate(dir) {
  const ssl = (...a) => {
    const r = spawnSync('openssl', a, { cwd: dir, encoding: 'utf8' })
    assert.equal(r.status, 0, r.stderr)
  }
  ssl('req', '-x509', '-nodes', '-newkey', 'rsa:2048', '-days', '30', '-subj', '/CN=Test CA', '-keyout', 'ca.key', '-out', 'ca.crt')
  ssl('req', '-new', '-nodes', '-newkey', 'rsa:2048', '-subj', '/CN=recette.example', '-keyout', 'leaf.key', '-out', 'leaf.csr')
  ssl('x509', '-req', '-in', 'leaf.csr', '-CA', 'ca.crt', '-CAkey', 'ca.key', '-CAcreateserial', '-days', '30', '-out', 'leaf.crt')
  return { ca: join(dir, 'ca.crt'), crt: join(dir, 'leaf.crt'), key: join(dir, 'leaf.key') }
}

function installCertificate(box, { crt, key }) {
  mkdirSync(box.certs, { recursive: true })
  cpSync(crt, join(box.certs, 'tls.crt'))
  cpSync(key, join(box.certs, 'tls.key'))
}

const HSTS = ['Strict-Transport-Security', 'max-age=31536000', 'always']

describe('adresse cliente réelle derrière un proxy de confiance (TRUSTED_PROXIES)', () => {
  test('par défaut : aucun proxy de confiance, $remote_addr = pair TCP', () => withBox((box) => {
    const result = run(box, {})
    assert.equal(result.status, 0, result.stderr)
    const server = serverOn(site(box), 8080)
    assert.equal(all(server, 'set_real_ip_from').length, 0)
    assert.equal(all(server, 'real_ip_header').length, 0)
    // Sans proxy de confiance, aucune adresse n'est jamais signalée partagée.
    assert.doesNotMatch(readFileSync(box.clientAddress, 'utf8'), / 1;\n(?!})/)
    assert.match(readFileSync(box.clientAddress, 'utf8'), /default 0;\n\}/)
  }))

  test('plages listées : X-Forwarded-For lu seulement depuis ces proxys, récursivement (HTTP et HTTPS)', { skip: !hasOpenssl && 'openssl absent' }, () => {
    for (const tls of ['false', 'true']) {
      withBox((box) => {
        const result = run(box, { TLS_ENABLED: tls, TRUSTED_PROXIES: '10.0.0.0/8, 172.16.0.0/12 192.168.0.0/16 fd00::/8' })
        assert.equal(result.status, 0, result.stderr)
        const server = serverOn(site(box), tls === 'true' ? 8443 : 8080)
        assert.deepEqual(all(server, 'set_real_ip_from').map((d) => d.args[0]),
          ['10.0.0.0/8', '172.16.0.0/12', '192.168.0.0/16', 'fd00::/8'])
        assert.deepEqual(args(server, 'real_ip_header'), ['X-Forwarded-For'])
        assert.deepEqual(args(server, 'real_ip_recursive'), ['on'])
        // Le backend reçoit toujours l'adresse calculée par Nginx, jamais la liste fournie par le client.
        const headers = Object.fromEntries(all(location(server, '/api/'), 'proxy_set_header').map((d) => d.args))
        assert.equal(headers['X-Forwarded-For'], '$remote_addr')
        // Proxy de confiance sans X-Forwarded-For : adresse partagée signalée au backend (geo + map, niveau http).
        assert.equal(headers['X-LearnAI-Shared-Address'], '$learnai_shared_address')
        const geo = all(site(box), 'geo')
        assert.deepEqual(geo.map((d) => d.args), [['$realip_remote_addr', '$learnai_trusted_peer']])
        assert.match(readFileSync(box.clientAddress, 'utf8'), /10\.0\.0\.0\/8 1;\n    172\.16\.0\.0\/12 1;\n    192\.168\.0\.0\/16 1;\n    fd00::\/8 1;/)
        const map = all(site(box), 'map').find((d) => d.args[1] === '$learnai_shared_address')
        assert.ok(map, 'map $learnai_shared_address')
        // Sans secret partagé avec le backend : l'adresse partagée n'est pas signalée (avertissement).
        assert.doesNotMatch(readFileSync(box.clientAddress, 'utf8'), /"1:"/)
        assert.match(result.stdout, /SHARED_ADDRESS_SECRET/)
      })
    }
  })

  test('adresse partagée signalée par le SECRET partagé avec le backend (fichier du volume, ou variable)', () => withBox((box) => {
    const secretFile = join(box.dir, 'shared-address-secret')
    const secret = 'Abc_def-0123456789abcdefghijklmnopqrstuv'
    writeFileSync(secretFile, secret + '\n')
    let result = run(box, { TRUSTED_PROXIES: '10.0.0.0/8', SHARED_ADDRESS_SECRET_FILE: secretFile })
    assert.equal(result.status, 0, result.stderr)
    const conf = readFileSync(box.clientAddress, 'utf8')
    assert.match(conf, new RegExp(`default "";\\n    "1:" "${secret}";`))
    assert.doesNotMatch(result.stdout, /ATTENTION/)
    const map = all(site(box), 'map').find((d) => d.args[1] === '$learnai_shared_address')
    assert.ok(map, 'map $learnai_shared_address')
    // La variable l'emporte sur le fichier.
    result = run(box, { TRUSTED_PROXIES: '10.0.0.0/8', SHARED_ADDRESS_SECRET_FILE: secretFile,
      SHARED_ADDRESS_SECRET: 'x'.repeat(40) })
    assert.equal(result.status, 0, result.stderr)
    assert.match(readFileSync(box.clientAddress, 'utf8'), new RegExp(`"1:" "${'x'.repeat(40)}";`))
  }))

  test('secret d\'adresse partagée invalide (injection, trop court) : démarrage refusé', () => withBox((box) => {
    for (const bad of ['short-secret', 'a'.repeat(40) + '"; return 200; "']) {
      const result = run(box, { TRUSTED_PROXIES: '10.0.0.0/8', SHARED_ADDRESS_SECRET: bad })
      assert.notEqual(result.status, 0)
      assert.match(result.stderr, /secret d'adresse partagée/)
    }
  }))

  test('valeur invalide (injection de directive) : démarrage refusé', () => withBox((box) => {
    const result = run(box, { TRUSTED_PROXIES: '10.0.0.0/8; return 200' })
    assert.notEqual(result.status, 0)
    assert.match(result.stderr, /TRUSTED_PROXIES/)
  }))
})

describe('script de démarrage 40-learnai-site.sh', () => {
  test('par défaut : configuration HTTP, aucun HSTS (assuré par le proxy amont)', () => withBox((box) => {
    const result = run(box, {})
    assert.equal(result.status, 0, result.stderr)
    assert.equal(readFileSync(box.target, 'utf8'), readFileSync(join(NGINX_DIR, 'http.conf'), 'utf8'))
    assert.ok(!existsSync(box.certs), 'aucun certificat généré en HTTP')
    assertNoHsts(site(box))
  }))

  test('TLS sans certificat : certificat de l\'autorité locale, configuration HTTPS complète, SANS HSTS', { skip: !hasOpenssl && 'openssl absent' }, () => withBox((box) => {
    const result = run(box, { TLS_ENABLED: 'true', TLS_SERVER_NAME: 'recette.example', HTTPS_PUBLIC_PORT: '8443' })
    assert.equal(result.status, 0, result.stderr)
    const conf = readFileSync(box.target, 'utf8')
    assert.doesNotMatch(conf, /__\w+__/, 'aucun marqueur restant')
    const parsed = site(box)
    const tls = serverOn(parsed, 8443)
    assert.deepEqual(args(tls, 'ssl_certificate'), [join(box.certs, 'tls.crt')])
    assert.deepEqual(args(tls, 'ssl_certificate_key'), [join(box.certs, 'tls.key')])
    assert.deepEqual(args(location(serverOn(parsed, 8080), '/'), 'return'), ['301', 'https://$host:8443$request_uri'])
    // Autorité locale non installée : HSTS empêcherait d'accepter l'avertissement du navigateur.
    assertNoHsts(parsed)
    assert.match(result.stdout, /HSTS désactivé/)
    const subject = spawnSync('openssl', ['x509', '-noout', '-subject', '-in', join(box.certs, 'tls.crt')], { encoding: 'utf8' })
    assert.equal(subject.status, 0)
    assert.match(subject.stdout, /CN\s*=\s*recette\.example/)
    assert.equal((statSync(join(box.certs, 'tls.key')).mode & 0o777), 0o600)
    assert.ok(readFileSync(box.state, 'utf8').trim().length > 0, 'empreinte initiale pour la surveillance')
  }))

  test('certificat reconnu par une autorité : HSTS dans le serveur 8443 et dans chaque location', { skip: !hasOpenssl && 'openssl absent' }, () => withBox((box) => {
    const cert = trustedCertificate(box.dir)
    installCertificate(box, cert)
    const result = run(box, { TLS_ENABLED: 'true', TLS_CA_BUNDLE: cert.ca })
    assert.equal(result.status, 0, result.stderr)
    const parsed = site(box)
    assertHstsEverywhere(serverOn(parsed, 8443), HSTS)
    assert.deepEqual(hstsOf(serverOn(parsed, 8080)), [], 'pas de HSTS sur HTTP (ignoré par les navigateurs)')
    assert.equal(readFileSync(join(box.certs, 'tls.crt'), 'utf8'), readFileSync(cert.crt, 'utf8'), 'certificat conservé')
  }))

  test('TLS_HSTS_MAX_AGE personnalisé et TLS_HSTS=false respectés', { skip: !hasOpenssl && 'openssl absent' }, () => withBox((box) => {
    const cert = trustedCertificate(box.dir)
    installCertificate(box, cert)
    assert.equal(run(box, { TLS_ENABLED: 'true', TLS_CA_BUNDLE: cert.ca, TLS_HSTS_MAX_AGE: '600' }).status, 0)
    assertHstsEverywhere(serverOn(site(box), 8443), ['Strict-Transport-Security', 'max-age=600', 'always'])
    assert.equal(run(box, { TLS_ENABLED: 'true', TLS_CA_BUNDLE: cert.ca, TLS_HSTS: 'false' }).status, 0)
    assertNoHsts(site(box))
  }))

  test('TLS_HSTS=true force HSTS même avec un certificat non reconnu (avec avertissement)', { skip: !hasOpenssl && 'openssl absent' }, () => withBox((box) => {
    const result = run(box, { TLS_ENABLED: 'true', TLS_HSTS: 'true' })
    assert.equal(result.status, 0, result.stderr)
    assertHstsEverywhere(serverOn(site(box), 8443), HSTS)
    assert.match(result.stdout, /HSTS forcé avec un certificat non reconnu/)
  }))

  test('TLS avec certificat fourni : conservé tel quel, redirection vers le port 443 sans suffixe', () => withBox((box) => {
    mkdirSync(box.certs)
    writeFileSync(join(box.certs, 'tls.crt'), 'CERTIFICAT FOURNI')
    writeFileSync(join(box.certs, 'tls.key'), 'CLE FOURNIE')
    const result = run(box, { TLS_ENABLED: 'true' })
    assert.equal(result.status, 0, result.stderr)
    assert.equal(readFileSync(join(box.certs, 'tls.crt'), 'utf8'), 'CERTIFICAT FOURNI')
    const parsed = site(box)
    assert.deepEqual(args(location(serverOn(parsed, 8080), '/'), 'return'), ['301', 'https://$host$request_uri'])
    assertNoHsts(parsed)
  }))

  for (const [name, env, message] of [
    ['TLS_ENABLED invalide', { TLS_ENABLED: 'peut-etre' }, /TLS_ENABLED/],
    ['TLS_HSTS invalide', { TLS_ENABLED: 'true', TLS_HSTS: 'oui' }, /TLS_HSTS/],
    ['TLS_HSTS_MAX_AGE invalide', { TLS_ENABLED: 'true', TLS_HSTS_MAX_AGE: '1an' }, /TLS_HSTS_MAX_AGE/],
    ['TLS_WATCH_INTERVAL invalide', { TLS_ENABLED: 'true', TLS_WATCH_INTERVAL: '-1' }, /TLS_WATCH_INTERVAL/]
  ]) {
    test(`${name} : échec du démarrage`, () => withBox((box) => {
      const result = run(box, env)
      assert.notEqual(result.status, 0)
      assert.match(result.stderr, message)
      assert.ok(!existsSync(box.target))
    }))
  }
})

const openssl = (...a) => spawnSync('openssl', a, { encoding: 'utf8' })
const certText = (file) => openssl('x509', '-noout', '-text', '-in', file).stdout
const verifies = (ca, crt) => openssl('verify', '-CAfile', ca, crt).status === 0

/** Certificat autosigné quelconque (émetteur = sujet = /CN=<cn>), valable <days> jours. */
function selfSigned(box, cn, days = 30) {
  mkdirSync(box.certs, { recursive: true })
  const r = openssl('req', '-x509', '-nodes', '-newkey', 'rsa:2048', '-days', String(days), '-subj', `/CN=${cn}`,
    '-keyout', join(box.certs, 'tls.key'), '-out', join(box.certs, 'tls.crt'))
  assert.equal(r.status, 0, r.stderr)
  return readFileSync(join(box.certs, 'tls.crt'), 'utf8')
}

describe('autorité locale (aucun nom de domaine public)', { skip: !hasOpenssl && 'openssl absent' }, () => {
  test('autorité persistante limitée au nom servi, certificat du site signé par elle, autorité servie en HTTPS', () => withBox((box) => {
    const env = { TLS_ENABLED: 'true', TLS_SERVER_NAME: 'recette.example' }
    const first = run(box, env)
    assert.equal(first.status, 0, first.stderr)
    const ca = join(box.certs, 'learnai-local-ca.crt')
    const crt = join(box.certs, 'tls.crt')
    assert.ok(verifies(ca, crt), 'certificat du site reconnu une fois l\'autorité installée')
    const caText = certText(ca)
    assert.match(caText, /CA:TRUE, pathlen:0/)
    assert.match(caText, /Name Constraints: critical\s+Permitted:\s+DNS:recette\.example/)
    const leaf = certText(crt)
    assert.match(leaf, /DNS:recette\.example/)
    assert.match(leaf, /TLS Web Server Authentication/)
    assert.match(leaf, /CA:FALSE/)
    assert.equal(statSync(join(box.certs, 'local-ca')).mode & 0o777, 0o700, 'clé de l\'autorité protégée')
    assert.equal(statSync(join(box.certs, 'local-ca/ca.key')).mode & 0o777, 0o600)
    assert.equal(statSync(ca).mode & 0o777, 0o644, 'copie publique lisible par les processus de Nginx')
    assert.match(first.stdout, /installez https:\/\/recette\.example\/learnai-local-ca\.crt .*empreinte SHA-256 [0-9A-F:]{95}/)
    const served = location(serverOn(site(box), 8443), '= /learnai-local-ca.crt')
    assert.deepEqual(args(served, 'alias'), [ca])
    assert.deepEqual(args(served, 'default_type'), ['application/x-x509-ca-cert'])
    assert.equal(location(serverOn(site(box), 8080), '= /learnai-local-ca.crt'), undefined, 'jamais en clair')
    // Redémarrage : rien n'est régénéré (autorité déjà installée par les utilisateurs).
    const [caBefore, crtBefore] = [readFileSync(ca, 'utf8'), readFileSync(crt, 'utf8')]
    assert.equal(run(box, env).status, 0)
    assert.equal(readFileSync(ca, 'utf8'), caBefore)
    assert.equal(readFileSync(crt, 'utf8'), crtBefore)
  }))

  test('localhost : 127.0.0.1 couvert ; l\'autorité ne peut pas certifier un autre nom (nameConstraints)', () => withBox((box) => {
    assert.equal(run(box, { TLS_ENABLED: 'true' }).status, 0)
    assert.match(certText(join(box.certs, 'tls.crt')), /DNS:localhost, IP Address:127\.0\.0\.1/)
    assert.match(certText(join(box.certs, 'learnai-local-ca.crt')), /IP:127\.0\.0\.1\/255\.255\.255\.255/)
    // Clé de l'autorité volée : un certificat pour un autre site est refusé par la vérification.
    const dir = box.dir
    writeFileSync(join(dir, 'other.cnf'), '[leaf]\nsubjectAltName = DNS:bank.example\n')
    assert.equal(openssl('req', '-new', '-nodes', '-newkey', 'rsa:2048', '-subj', '/CN=bank.example',
      '-keyout', join(dir, 'other.key'), '-out', join(dir, 'other.csr')).status, 0)
    assert.equal(openssl('x509', '-req', '-in', join(dir, 'other.csr'), '-CA', join(box.certs, 'local-ca/ca.crt'),
      '-CAkey', join(box.certs, 'local-ca/ca.key'), '-set_serial', '7', '-days', '5', '-extfile', join(dir, 'other.cnf'),
      '-extensions', 'leaf', '-out', join(dir, 'other.crt')).status, 0)
    const refused = openssl('verify', '-CAfile', join(box.certs, 'learnai-local-ca.crt'), join(dir, 'other.crt'))
    assert.notEqual(refused.status, 0)
    assert.match(refused.stdout + refused.stderr, /permitted subtree violation/)
  }))

  test('TLS_SERVER_NAME modifié : nouvelle autorité et nouveau certificat pour ce nom', () => withBox((box) => {
    assert.equal(run(box, { TLS_ENABLED: 'true' }).status, 0)
    const before = readFileSync(join(box.certs, 'learnai-local-ca.crt'), 'utf8')
    const result = run(box, { TLS_ENABLED: 'true', TLS_SERVER_NAME: 'recette.example' })
    assert.equal(result.status, 0, result.stderr)
    assert.match(result.stdout, /TLS_SERVER_NAME modifié/)
    assert.notEqual(readFileSync(join(box.certs, 'learnai-local-ca.crt'), 'utf8'), before)
    assert.match(certText(join(box.certs, 'tls.crt')), /DNS:recette\.example/)
    assert.ok(verifies(join(box.certs, 'learnai-local-ca.crt'), join(box.certs, 'tls.crt')))
  }))

  test('ancien autosigné généré (émetteur = sujet = CN du site) remplacé ; autosigné fourni pour un autre nom conservé', () => withBox((box) => {
    selfSigned(box, 'localhost')
    const replaced = run(box, { TLS_ENABLED: 'true' })
    assert.equal(replaced.status, 0, replaced.stderr)
    assert.match(replaced.stdout, /ancien certificat autosigné généré : remplacé/)
    assert.ok(verifies(join(box.certs, 'learnai-local-ca.crt'), join(box.certs, 'tls.crt')))

    rmSync(box.certs, { recursive: true })
    const provided = selfSigned(box, 'autre.example')
    assert.equal(run(box, { TLS_ENABLED: 'true' }).status, 0)
    assert.equal(readFileSync(join(box.certs, 'tls.crt'), 'utf8'), provided)
  }))

  test('certificat fourni proche de l\'expiration : jamais remplacé, avertissement au démarrage puis une fois par jour', () => withBox((box) => {
    const provided = selfSigned(box, 'fourni.example', 10)
    const env = { TLS_ENABLED: 'true', TLS_RENEW_BEFORE_DAYS: '30' }
    const start = run(box, env)
    assert.equal(start.status, 0, start.stderr)
    assert.match(start.stdout, /ATTENTION : le certificat fourni expire le .* n'est PAS\s+renouvelé automatiquement/)
    const sameDay = watchOnce(box, env)
    assert.equal(sameDay.status, 0)
    assert.doesNotMatch(sameDay.stdout, /ATTENTION/, 'une seule alerte par jour')
    writeFileSync(`${box.state}.expiry-warning`, '2000-01-01\n') // lendemain simulé
    assert.match(watchOnce(box, env).stdout, /ATTENTION : le certificat fourni expire/)
    assert.doesNotMatch(watchOnce(box, env).stdout, /ATTENTION/)
    assert.equal(readFileSync(join(box.certs, 'tls.crt'), 'utf8'), provided)
    assert.equal(box.nginxLog(), '', 'rien à recharger')
  }))

  test('surveillance : certificat local renouvelé avant expiration, validé (nginx -t) puis rechargé', () => withBox((box) => {
    assert.equal(run(box, { TLS_ENABLED: 'true', TLS_LOCAL_CERT_DAYS: '2', TLS_RENEW_BEFORE_DAYS: '1' }).status, 0)
    const before = readFileSync(join(box.certs, 'tls.crt'), 'utf8')
    const result = watchOnce(box, { TLS_ENABLED: 'true' })
    assert.equal(result.status, 0, result.stdout + result.stderr)
    assert.match(result.stdout, /renouvellement/)
    assert.notEqual(readFileSync(join(box.certs, 'tls.crt'), 'utf8'), before)
    assert.equal(box.nginxLog(), 'nginx -t\nnginx -s reload\n')
  }))

  test('surveillance : clé et certificat incohérents (copie en cours) => aucun renouvellement', () => withBox((box) => {
    assert.equal(run(box, { TLS_ENABLED: 'true', TLS_LOCAL_CERT_DAYS: '2', TLS_RENEW_BEFORE_DAYS: '1' }).status, 0)
    const before = readFileSync(join(box.certs, 'tls.crt'), 'utf8')
    assert.equal(openssl('genpkey', '-algorithm', 'RSA', '-out', join(box.certs, 'tls.key')).status, 0)
    const result = watchOnce(box, { TLS_ENABLED: 'true', FAKE_NGINX_T_FAILS: '1' })
    assert.match(result.stdout, /incohérents/)
    assert.equal(readFileSync(join(box.certs, 'tls.crt'), 'utf8'), before)
  }))

  for (const [name, env, message] of [
    ['TLS_LOCAL_CERT_DAYS invalide', { TLS_LOCAL_CERT_DAYS: '0' }, /TLS_LOCAL_CERT_DAYS/],
    ['TLS_RENEW_BEFORE_DAYS >= durée du certificat', { TLS_RENEW_BEFORE_DAYS: '365' }, /TLS_RENEW_BEFORE_DAYS doit être inférieur/],
    ['certificat plus long que l\'autorité', { TLS_LOCAL_CERT_DAYS: '4000' }, /TLS_LOCAL_CERT_DAYS doit être inférieur/]
  ]) {
    test(`${name} : échec du démarrage`, () => withBox((box) => {
      const result = run(box, { TLS_ENABLED: 'true', ...env })
      assert.notEqual(result.status, 0)
      assert.match(result.stderr, message)
    }))
  }
})

describe('HSTS : autorité interne et options de l\'en-tête', { skip: !hasOpenssl && 'openssl absent' }, () => {
  test('auto : certificat d\'une autorité interne déclarée (certs/trusted-ca.pem) => HSTS', () => withBox((box) => {
    const cert = trustedCertificate(box.dir)
    installCertificate(box, cert)
    assert.equal(run(box, { TLS_ENABLED: 'true' }).status, 0)
    assertNoHsts(site(box))
    cpSync(cert.ca, join(box.certs, 'trusted-ca.pem'))
    const result = run(box, { TLS_ENABLED: 'true' })
    assert.equal(result.status, 0, result.stderr)
    assertHstsEverywhere(serverOn(site(box), 8443), HSTS)
    // Chemin explicite.
    const elsewhere = join(box.dir, 'entreprise.pem')
    cpSync(cert.ca, elsewhere)
    rmSync(join(box.certs, 'trusted-ca.pem'))
    assert.equal(run(box, { TLS_ENABLED: 'true', TLS_TRUSTED_CA_FILE: elsewhere }).status, 0)
    assertHstsEverywhere(serverOn(site(box), 8443), HSTS)
  }))

  test('auto : jamais avec l\'autorité locale, même déclarée comme autorité interne', () => withBox((box) => {
    assert.equal(run(box, { TLS_ENABLED: 'true' }).status, 0)
    cpSync(join(box.certs, 'learnai-local-ca.crt'), join(box.certs, 'trusted-ca.pem'))
    assert.equal(run(box, { TLS_ENABLED: 'true', TLS_CA_BUNDLE: join(box.certs, 'learnai-local-ca.crt') }).status, 0)
    assertNoHsts(site(box))
  }))

  test('includeSubDomains et preload sur demande', () => withBox((box) => {
    const cert = trustedCertificate(box.dir)
    installCertificate(box, cert)
    const env = { TLS_ENABLED: 'true', TLS_CA_BUNDLE: cert.ca }
    assert.equal(run(box, { ...env, TLS_HSTS_INCLUDE_SUBDOMAINS: 'true' }).status, 0)
    assertHstsEverywhere(serverOn(site(box), 8443), ['Strict-Transport-Security', 'max-age=31536000; includeSubDomains', 'always'])
    assert.equal(run(box, { ...env, TLS_HSTS_INCLUDE_SUBDOMAINS: 'true', TLS_HSTS_PRELOAD: 'true' }).status, 0)
    assertHstsEverywhere(serverOn(site(box), 8443),
      ['Strict-Transport-Security', 'max-age=31536000; includeSubDomains; preload', 'always'])
  }))

  for (const [name, env, message] of [
    ['preload sans includeSubDomains', { TLS_HSTS_PRELOAD: 'true' }, /TLS_HSTS_PRELOAD=true exige/],
    ['preload avec max-age trop court', { TLS_HSTS_PRELOAD: 'true', TLS_HSTS_INCLUDE_SUBDOMAINS: 'true', TLS_HSTS_MAX_AGE: '600' }, /TLS_HSTS_PRELOAD=true exige/],
    ['TLS_HSTS_INCLUDE_SUBDOMAINS invalide', { TLS_HSTS_INCLUDE_SUBDOMAINS: 'oui' }, /TLS_HSTS_INCLUDE_SUBDOMAINS/],
    ['TLS_HSTS_PRELOAD invalide', { TLS_HSTS_PRELOAD: '1' }, /TLS_HSTS_PRELOAD/]
  ]) {
    test(`${name} : échec du démarrage`, () => withBox((box) => {
      const result = run(box, { TLS_ENABLED: 'true', ...env })
      assert.notEqual(result.status, 0)
      assert.match(result.stderr, message)
      assert.ok(!existsSync(box.target))
    }))
  }
})

describe('surveillance du certificat (learnai-cert-watch.sh)', { skip: !hasOpenssl && 'openssl absent' }, () => {
  test('certificat inchangé : rien n\'est rechargé', () => withBox((box) => {
    assert.equal(run(box, { TLS_ENABLED: 'true' }).status, 0)
    const result = watchOnce(box, { TLS_ENABLED: 'true' })
    assert.equal(result.status, 0, result.stderr)
    assert.equal(box.nginxLog(), '')
  }))

  test('vrai certificat copié dans le volume : configuration régénérée avec HSTS, validée puis rechargée', () => withBox((box) => {
    const cert = trustedCertificate(box.dir)
    const env = { TLS_ENABLED: 'true', TLS_CA_BUNDLE: cert.ca }
    assert.equal(run(box, env).status, 0)
    assertNoHsts(site(box))
    installCertificate(box, cert)

    const result = watchOnce(box, env)
    assert.equal(result.status, 0, result.stdout + result.stderr)
    assert.equal(box.nginxLog(), 'nginx -t\nnginx -s reload\n')
    assertHstsEverywhere(serverOn(site(box), 8443), HSTS)
    assert.match(result.stdout, /Nginx rechargé avec le nouveau certificat/)
    // Contrôle suivant : plus rien à faire.
    assert.equal(watchOnce(box, env).status, 0)
    assert.equal(box.nginxLog(), 'nginx -t\nnginx -s reload\n')
  }))

  test('paire refusée par nginx -t (copie en cours) : pas de rechargement, nouvel essai au contrôle suivant', () => withBox((box) => {
    const cert = trustedCertificate(box.dir)
    const env = { TLS_ENABLED: 'true', TLS_CA_BUNDLE: cert.ca }
    assert.equal(run(box, env).status, 0)
    const before = readFileSync(box.state, 'utf8')
    installCertificate(box, cert)
    const refused = watchOnce(box, { ...env, FAKE_NGINX_T_FAILS: '1' })
    assert.notEqual(refused.status, 0)
    assert.match(refused.stdout, /refusée par nginx -t/)
    assert.equal(box.nginxLog(), 'nginx -t\n')
    assert.equal(readFileSync(box.state, 'utf8'), before, 'empreinte inchangée => nouvel essai')
    assert.equal(watchOnce(box, env).status, 0)
    assert.equal(box.nginxLog(), 'nginx -t\nnginx -t\nnginx -s reload\n')
  }))

  test('certificat supprimé : configuration conservée, aucune émission (copie manuelle en cours)', () => withBox((box) => {
    assert.equal(run(box, { TLS_ENABLED: 'true' }).status, 0)
    rmSync(join(box.certs, 'tls.crt'))
    const result = watchOnce(box, { TLS_ENABLED: 'true' })
    assert.equal(result.status, 0)
    assert.equal(box.nginxLog(), '')
    assert.ok(!existsSync(join(box.certs, 'tls.crt')), 'la surveillance n\'émet jamais de certificat')
  }))
})

// --- Service acme -----------------------------------------------------------------------------------------

describe('service acme (learnai-acme.sh, certbot simulé)', () => {
  // Faux certbot : journalise ses arguments ; `certonly` crée la lignée puis appelle le crochet comme certbot.
  const FAKE_CERTBOT = `#!/bin/sh
echo "certbot $*" >> "$FAKE_LOG"
[ "\${FAKE_CERTBOT_FAILS:-0}" = "1" ] && exit 1
config=""; hook=""; name=""
while [ $# -gt 0 ]; do
  case "$1" in
    --config-dir) config="$2"; shift 2 ;;
    --deploy-hook) hook="$2"; shift 2 ;;
    --cert-name) name="$2"; shift 2 ;;
    *) shift ;;
  esac
done
lineage="$config/live/$name"
mkdir -p "$lineage"
echo "CHAINE OBTENUE" > "$lineage/fullchain.pem"
echo "CLE OBTENUE" > "$lineage/privkey.pem"
RENEWED_LINEAGE="$lineage" "$hook"
`

  function acme(env) {
    const dir = mkdtempSync(join(tmpdir(), 'learnai-acme-'))
    const certbot = join(dir, 'certbot')
    writeFileSync(certbot, FAKE_CERTBOT)
    chmodSync(certbot, 0o755)
    const log = join(dir, 'certbot.log')
    writeFileSync(log, '')
    const paths = { dir, config: join(dir, 'letsencrypt'), certs: join(dir, 'certs'), webroot: join(dir, 'webroot') }
    const result = spawnSync('sh', [ACME_SCRIPT], {
      encoding: 'utf8',
      env: {
        PATH: process.env.PATH,
        CERTBOT: certbot,
        FAKE_LOG: log,
        ACME_ONCE: '1',
        ACME_CONFIG_DIR: paths.config,
        ACME_WEBROOT: paths.webroot,
        ACME_DEPLOY_HOOK: ACME_HOOK,
        TLS_CERT_DIR: paths.certs,
        TLS_SERVER_NAME: 'learn.example.org',
        ACME_EMAIL: 'admin@example.org',
        ...(typeof env === 'function' ? env(paths) : env)
      }
    })
    return { ...result, paths, calls: readFileSync(log, 'utf8'), cleanup: () => rmSync(dir, { recursive: true, force: true }) }
  }

  test('obtient le certificat par défi HTTP-01 (webroot) et l\'installe dans le volume web-certs', () => {
    const r = acme({})
    try {
      assert.equal(r.status, 0, r.stdout + r.stderr)
      assert.match(r.calls, /^certbot certonly --non-interactive --config-dir \S+ --webroot -w \S+webroot --deploy-hook \S+learnai-acme-deploy-hook\.sh --agree-tos --email admin@example\.org --no-eff-email --keep-until-expiring --cert-name learnai -d learn\.example\.org$/m)
      assert.doesNotMatch(r.calls, /--test-cert/)
      assert.equal(readFileSync(join(r.paths.certs, 'tls.crt'), 'utf8'), 'CHAINE OBTENUE\n')
      assert.equal(readFileSync(join(r.paths.certs, 'tls.key'), 'utf8'), 'CLE OBTENUE\n')
      assert.equal(statSync(join(r.paths.certs, 'tls.key')).mode & 0o777, 0o600)
      assert.equal(existsSync(join(r.paths.certs, '.tls.crt.new')), false, 'aucun fichier temporaire restant')
    } finally {
      r.cleanup()
    }
  })

  test('ACME_STAGING et ACME_SERVER sont transmis à certbot', () => {
    const r = acme({ ACME_STAGING: 'true', ACME_SERVER: 'https://acme.example.org/directory' })
    try {
      assert.equal(r.status, 0, r.stderr)
      assert.match(r.calls, /--test-cert --server https:\/\/acme\.example\.org\/directory/)
    } finally {
      r.cleanup()
    }
  })

  test('certificat déjà obtenu : recopié au démarrage (volume web-certs recréé)', () => {
    const r = acme((paths) => {
      mkdirSync(join(paths.config, 'live/learnai'), { recursive: true })
      writeFileSync(join(paths.config, 'live/learnai/fullchain.pem'), 'ANCIENNE CHAINE\n')
      writeFileSync(join(paths.config, 'live/learnai/privkey.pem'), 'ANCIENNE CLE\n')
      return { FAKE_CERTBOT_FAILS: '1' }
    })
    try {
      assert.equal(r.status, 0, r.stderr)
      assert.equal(readFileSync(join(r.paths.certs, 'tls.crt'), 'utf8'), 'ANCIENNE CHAINE\n')
      assert.match(r.stdout, /échec de l'obtention/, 'échec de certbot journalisé, service maintenu')
    } finally {
      r.cleanup()
    }
  })

  for (const [name, env, message] of [
    ['ACME_EMAIL absent', { ACME_EMAIL: '' }, /ACME_EMAIL est requis/],
    ['ACME_EMAIL invalide', { ACME_EMAIL: 'admin' }, /ACME_EMAIL invalide/],
    ['localhost', { TLS_SERVER_NAME: 'localhost' }, /nom de domaine public/],
    ['nom sans domaine', { TLS_SERVER_NAME: 'recette' }, /nom de domaine public/],
    ['adresse IP', { TLS_SERVER_NAME: '203.0.113.10' }, /pas une adresse IP/],
    ['ACME_STAGING invalide', { ACME_STAGING: 'oui' }, /ACME_STAGING/],
    ['ACME_RENEW_INTERVAL nul', { ACME_RENEW_INTERVAL: '0' }, /ACME_RENEW_INTERVAL/]
  ]) {
    test(`${name} : refus explicite, aucun appel à l'autorité`, () => {
      const r = acme(env)
      try {
        assert.notEqual(r.status, 0)
        assert.match(r.stderr, message)
        assert.equal(r.calls, '')
      } finally {
        r.cleanup()
      }
    })
  }
})

// --- Intégration continue ---------------------------------------------------------------------------------

describe('CI et vérification locale', () => {
  test('les dépendances des tests de déploiement sont installées avant leur exécution', () => {
    const { config } = loadCompose(join(ROOT, '.github/workflows/ci.yml'))
    const runs = config.jobs.deployment.steps.map((s) => s.run).filter(Boolean)
    const install = runs.findIndex((r) => r.includes('npm ci --prefix deploy-tests'))
    const tests = runs.findIndex((r) => r.includes('node --test deploy-tests/*.test.mjs'))
    assert.ok(install >= 0 && tests > install, runs.join('\n'))
    const verify = read('devpilot-verify.sh')
    assert.ok(verify.indexOf('npm ci --prefix "$ROOT/deploy-tests"') < verify.indexOf('node --test "$ROOT"/deploy-tests'))
  })

  test('outils réels (nginx, certbot, Pebble) fournis et exigés en local comme en CI', () => {
    const verify = read('devpilot-verify.sh')
    assert.match(verify, /scripts\/deploy-test-tools\.py" --acme/)
    assert.match(verify, /REQUIRE_REAL_TOOLS=1/)
    const deployment = loadCompose(join(ROOT, '.github/workflows/ci.yml')).config.jobs.deployment.steps.map((s) => s.run ?? '').join('\n')
    assert.match(deployment, /eval "\$\(python3 scripts\/deploy-test-tools\.py --acme\)"\n\s*REQUIRE_REAL_TOOLS=1 node --test/)
    // Mêmes versions que les images.
    const tools = read('scripts/deploy-test-tools.py')
    assert.match(read('frontend/Dockerfile'), new RegExp(`FROM nginx:${/NGINX_VERSION = "(\d+\.\d+)/.exec(tools)[1].replace('.', '\\.')}-alpine`))
    assert.match(read('acme/Dockerfile'), new RegExp(`certbot/certbot:v${/CERTBOT_VERSION = "([\d.]+)"/.exec(tools)[1].replaceAll('.', '\\.')}`))
  })
})
