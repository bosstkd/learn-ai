// Parseur de configuration Nginx (sans dépendance) : découpage lexical (chaînes, commentaires, blocs), arbre
// de directives, résolution des `include`, et contrôle des contextes autorisés pour chaque directive utilisée
// par le projet (approximation de `nginx -t`, qui est lui exécuté dans le conteneur par la CI).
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
const RULES = {
  map: { contexts: ['http'], args: [2, 2], block: true, opaque: true },
  server: { contexts: ['http'], args: [0, 0], block: true },
  location: { contexts: ['server', 'location'], args: [1, 2], block: true },
  listen: { contexts: ['server'], args: [1, 4] },
  server_name: { contexts: ['server'], args: [1, 10] },
  http2: { contexts: ['http', 'server'], args: [1, 1], values: ['on', 'off'] },
  ssl_certificate: { contexts: ['http', 'server'], args: [1, 1] },
  ssl_certificate_key: { contexts: ['http', 'server'], args: [1, 1] },
  ssl_protocols: { contexts: ['http', 'server'], args: [1, 4], values: ['TLSv1', 'TLSv1.1', 'TLSv1.2', 'TLSv1.3'] },
  ssl_prefer_server_ciphers: { contexts: ['http', 'server'], args: [1, 1], values: ['on', 'off'] },
  ssl_session_cache: { contexts: ['http', 'server'], args: [1, 2] },
  ssl_session_timeout: { contexts: ['http', 'server'], args: [1, 1] },
  root: { contexts: ['http', 'server', 'location'], args: [1, 1] },
  try_files: { contexts: ['server', 'location'], args: [2, 10] },
  expires: { contexts: ['http', 'server', 'location'], args: [1, 2] },
  add_header: { contexts: ['http', 'server', 'location'], args: [2, 3] },
  access_log: { contexts: ['http', 'server', 'location'], args: [1, 4] },
  default_type: { contexts: ['http', 'server', 'location'], args: [1, 1] },
  return: { contexts: ['server', 'location'], args: [1, 2] },
  proxy_pass: { contexts: ['location'], args: [1, 1] },
  proxy_set_header: { contexts: ['http', 'server', 'location'], args: [2, 2] },
  include: { contexts: ['http', 'server', 'location'], args: [1, 1] },
  set_real_ip_from: { contexts: ['http', 'server', 'location'], args: [1, 1] },
  real_ip_header: { contexts: ['http', 'server', 'location'], args: [1, 1] },
  real_ip_recursive: { contexts: ['http', 'server', 'location'], args: [1, 1], values: ['on', 'off'] }
}

/** Erreurs de contexte / d'arité / de valeur (liste vide si la configuration est cohérente). */
export function lint(directives, context = 'http') {
  const errors = []
  for (const d of directives) {
    const where = `${d.file}:${d.line} ${d.name}`
    const rule = RULES[d.name]
    if (!rule) { errors.push(`${where} : directive inconnue`); continue }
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
