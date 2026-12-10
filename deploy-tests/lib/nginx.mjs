// Parseur de configuration Nginx (sans dépendance) : découpage lexical (chaînes, commentaires, blocs), arbre
// de directives, résolution des `include`, et contrôle des contextes autorisés pour chaque directive utilisée
// par le projet. Sert aux assertions structurées des tests ; la validation de référence est le VRAI `nginx -t`
// (deploy-tests/real-nginx.test.mjs, binaire fourni par scripts/deploy-test-tools.py), qui vérifie aussi RULES.
import { readFileSync } from 'node:fs'

export class NginxSyntaxError extends Error {}

function tokenize(text, file) {
  const tokens = []
  let i = 0
  let line = 1
  while (i < text.length) {
    const c = text[i]
    if (c === '\n') { line++; i++; continue }
    if (/\s/.test(c)) { i++; continue }
    if (c === '#') { while (i < text.length && text[i] !== '\n') i++; continue }
    if (c === '{' || c === '}' || c === ';') { tokens.push({ type: c, line }); i++; continue }
    if (c === '"' || c === "'") {
      let j = i + 1
      let value = ''
      while (j < text.length && text[j] !== c) {
        if (text[j] === '\\' && j + 1 < text.length) {
          const next = text[j + 1]
          value += { n: '\n', r: '\r', t: '\t' }[next] ?? next // échappements reconnus par Nginx
          j += 2
          continue
        }
        if (text[j] === '\n') line++
        value += text[j++]
      }
      if (j >= text.length) throw new NginxSyntaxError(`${file}:${line} : chaîne non terminée`)
      tokens.push({ type: 'word', value, quoted: true, line })
      i = j + 1
      continue
    }
    let j = i
    while (j < text.length && !/[\s;{}#"']/.test(text[j])) {
      // `${var}` : accolades d'une variable, pas un bloc.
      if (text[j] === '$' && text[j + 1] === '{') { j = text.indexOf('}', j) + 1; if (j === 0) break; continue }
      j++
    }
    tokens.push({ type: 'word', value: text.slice(i, j), line })
    i = j
  }
  return tokens
}

/** Arbre de directives : [{ name, args, line, file, block? }]. Lève NginxSyntaxError. */
export function parseNginx(text, file = '<texte>') {
  const tokens = tokenize(text, file)
  let pos = 0
  function parseBlock(depth) {
    const directives = []
    while (pos < tokens.length) {
      const t = tokens[pos]
      if (t.type === '}') {
        if (depth === 0) throw new NginxSyntaxError(`${file}:${t.line} : « } » inattendue`)
        pos++
        return directives
      }
      if (t.type !== 'word') throw new NginxSyntaxError(`${file}:${t.line} : « ${t.type} » inattendu`)
      const words = []
      while (pos < tokens.length && tokens[pos].type === 'word') words.push(tokens[pos++])
      const end = tokens[pos]
      if (!end) throw new NginxSyntaxError(`${file}:${t.line} : directive « ${t.value} » sans « ; »`)
      const node = { name: words[0].value, args: words.slice(1).map((w) => w.value), line: t.line, file }
      pos++
      if (end.type === '{') node.block = parseBlock(depth + 1)
      directives.push(node)
    }
    if (depth > 0) throw new NginxSyntaxError(`${file} : bloc non fermé (« } » manquante)`)
    return directives
  }
  return parseBlock(0)
}

/** Remplace chaque `include` par le contenu parsé du fichier renvoyé par `resolve(chemin)` (null = laissé). */
export function resolveIncludes(directives, resolve) {
  return directives.flatMap((d) => {
    if (d.name === 'include') {
      const local = resolve(d.args[0])
      if (local == null) return [d]
      return resolveIncludes(parseNginx(readFileSync(local, 'utf8'), local), resolve)
    }
    return d.block ? [{ ...d, block: resolveIncludes(d.block, resolve) }] : [d]
  })
}

// Contextes autorisés (documentation Nginx) et nombre d'arguments [min, max] des directives du projet.
// `example` : occurrence valide, utilisée par deploy-tests/real-nginx.test.mjs pour vérifier CHAQUE règle contre le
// vrai binaire nginx (même version que l'image) : acceptée dans chacun de ses contextes, refusée dans les autres.
// Nouvelle directive dans la configuration => l'ajouter ici avec un exemple ; une règle fausse fait échouer ce test.
// Marqueurs des exemples : __CERT__, __KEY__ (certificat de test), __FILE__ (fichier vide existant).
export const RULES = {
  map: { contexts: ['http'], args: [2, 2], block: true, opaque: true, example: 'map $uri $learnai_example { default 1; }' },
  geo: { contexts: ['http'], args: [1, 2], block: true, opaque: true, example: 'geo $realip_remote_addr $learnai_geo_example { default 0; 10.0.0.0/8 1; }' },
  server: { contexts: ['http'], args: [0, 0], block: true, example: 'server { listen 127.0.0.1:18999; }' },
  location: { contexts: ['server', 'location'], args: [1, 2], block: true, example: 'location /learnai-test/inner { }' },
  listen: { contexts: ['server'], args: [1, 4], example: 'listen 127.0.0.1:18998;' },
  server_name: { contexts: ['server'], args: [1, 10], example: 'server_name learnai.test;' },
  http2: { contexts: ['http', 'server'], args: [1, 1], values: ['on', 'off'], example: 'http2 on;' },
  ssl_certificate: { contexts: ['http', 'server'], args: [1, 1], example: 'ssl_certificate __CERT__; ssl_certificate_key __KEY__;' },
  ssl_certificate_key: { contexts: ['http', 'server'], args: [1, 1], example: 'ssl_certificate_key __KEY__;' },
  ssl_protocols: { contexts: ['http', 'server'], args: [1, 4], values: ['TLSv1', 'TLSv1.1', 'TLSv1.2', 'TLSv1.3'], example: 'ssl_protocols TLSv1.2 TLSv1.3;' },
  ssl_prefer_server_ciphers: { contexts: ['http', 'server'], args: [1, 1], values: ['on', 'off'], example: 'ssl_prefer_server_ciphers off;' },
  ssl_session_cache: { contexts: ['http', 'server'], args: [1, 2], example: 'ssl_session_cache shared:LEARNAI:1m;' },
  ssl_session_timeout: { contexts: ['http', 'server'], args: [1, 1], example: 'ssl_session_timeout 1d;' },
  root: { contexts: ['http', 'server', 'location'], args: [1, 1], example: 'root /tmp;' },
  alias: { contexts: ['location'], args: [1, 1], example: 'alias __FILE__;' },
  try_files: { contexts: ['server', 'location'], args: [2, 10], example: 'try_files $uri =404;' },
  expires: { contexts: ['http', 'server', 'location'], args: [1, 2], example: 'expires 1y;' },
  add_header: { contexts: ['http', 'server', 'location'], args: [2, 3], example: 'add_header X-Learnai "1" always;' },
  access_log: { contexts: ['http', 'server', 'location'], args: [1, 4], example: 'access_log off;' },
  default_type: { contexts: ['http', 'server', 'location'], args: [1, 1], example: 'default_type text/plain;' },
  return: { contexts: ['server', 'location'], args: [1, 2], example: 'return 200 "ok";' },
  proxy_pass: { contexts: ['location'], args: [1, 1], example: 'proxy_pass http://127.0.0.1:9;' },
  proxy_set_header: { contexts: ['http', 'server', 'location'], args: [2, 2], example: 'proxy_set_header Host $host;' },
  include: { contexts: ['http', 'server', 'location'], args: [1, 1], example: 'include __FILE__;' },
  set_real_ip_from: { contexts: ['http', 'server', 'location'], args: [1, 1], example: 'set_real_ip_from 10.0.0.0/8;' },
  real_ip_header: { contexts: ['http', 'server', 'location'], args: [1, 1], example: 'real_ip_header X-Forwarded-For;' },
  gzip: { contexts: ['http', 'server', 'location'], args: [1, 1], values: ['on', 'off'], example: 'gzip on;' },
  gzip_vary: { contexts: ['http', 'server', 'location'], args: [1, 1], values: ['on', 'off'], example: 'gzip_vary on;' },
  gzip_proxied: { contexts: ['http', 'server', 'location'], args: [1, 9], example: 'gzip_proxied any;' },
  gzip_comp_level: { contexts: ['http', 'server', 'location'], args: [1, 1], example: 'gzip_comp_level 5;' },
  gzip_min_length: { contexts: ['http', 'server', 'location'], args: [1, 1], example: 'gzip_min_length 1024;' },
  gzip_types: { contexts: ['http', 'server', 'location'], args: [1, 20], example: 'gzip_types text/css application/json;' },
  real_ip_recursive: { contexts: ['http', 'server', 'location'], args: [1, 1], values: ['on', 'off'], example: 'real_ip_recursive on;' }
}

/** Erreurs de contexte / d'arité / de valeur (liste vide si la configuration est cohérente). */
export function lint(directives, context = 'http') {
  const errors = []
  for (const d of directives) {
    const where = `${d.file}:${d.line} ${d.name}`
    const rule = RULES[d.name]
    if (!rule) {
      errors.push(`${where} : directive inconnue (l'ajouter à RULES de deploy-tests/lib/nginx.mjs, avec un exemple vérifié par le vrai nginx)`)
      continue
    }
    if (!rule.contexts.includes(context)) errors.push(`${where} : interdite dans le contexte ${context}`)
    if (d.args.length < rule.args[0] || d.args.length > rule.args[1]) errors.push(`${where} : nombre d'arguments ${d.args.length}`)
    if (rule.values) d.args.filter((a) => !rule.values.includes(a)).forEach((a) => errors.push(`${where} : valeur ${a}`))
    if (d.name === 'add_header' && d.args.length === 3 && d.args[2] !== 'always') errors.push(`${where} : 3e argument ≠ always`)
    if (Boolean(rule.block) !== Boolean(d.block)) errors.push(`${where} : bloc ${rule.block ? 'attendu' : 'inattendu'}`)
    if (d.block && !rule.opaque) errors.push(...lint(d.block, d.name))
  }
  return errors
}

/** Directives `name` directement dans `block`. */
export const all = (block, name) => block.filter((d) => d.name === name)
/** Arguments de l'unique directive `name` de `block` (undefined si absente). */
export function args(block, name) {
  const found = all(block, name)
  if (found.length > 1) throw new Error(`directive ${name} répétée`)
  return found[0]?.args
}
/** Bloc `server` qui écoute sur `port` (premier argument de listen). */
export const serverOn = (directives, port) =>
  all(directives, 'server').find((s) => all(s.block, 'listen').some((l) => l.args[0] === String(port)))?.block
/** Bloc `location` dont les arguments joints valent `path` (ex. « = /nginx-health », « /api/ »). */
export const location = (block, path) => all(block, 'location').find((l) => l.args.join(' ') === path)?.block
