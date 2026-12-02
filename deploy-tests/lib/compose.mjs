// Lecture structurée des fichiers docker compose : vrai parseur YAML (paquet `yaml`) puis interpolation des
// variables comme `docker compose config` (${VAR}, ${VAR:-défaut}, ${VAR-défaut}, ${VAR:?erreur},
// ${VAR:+alt}, $$). Les tests raisonnent ainsi sur la configuration effective et non sur le texte.
import { readFileSync } from 'node:fs'
import { parse } from 'yaml'

const VARIABLE = /\$(\$|\{([A-Za-z_][A-Za-z0-9_]*)(?:(:?[-?+])((?:[^{}]|\{[^{}]*\})*))?\}|([A-Za-z_][A-Za-z0-9_]*))/g

/** Interpole une chaîne selon les règles de compose ; `env` = variables de l'environnement / du .env. */
export function interpolate(value, env = {}) {
  return value.replace(VARIABLE, (match, body, braced, operator, argument = '', bare) => {
    if (body === '$') return '$'
    const name = braced ?? bare
    const set = Object.prototype.hasOwnProperty.call(env, name)
    const current = set ? String(env[name]) : undefined
    const nonEmpty = set && current !== ''
    switch (operator) {
      case undefined: return current ?? ''
      case ':-': return nonEmpty ? current : interpolate(argument, env)
      case '-': return set ? current : interpolate(argument, env)
      case ':+': return nonEmpty ? interpolate(argument, env) : ''
      case '+': return set ? interpolate(argument, env) : ''
      case ':?':
      case '?':
        if (operator === ':?' ? nonEmpty : set) return current
        throw new Error(`variable ${name} requise : ${argument}`)
      default: throw new Error(`syntaxe inconnue : ${match}`)
    }
  })
}

function interpolateTree(node, env) {
  if (typeof node === 'string') return interpolate(node, env)
  if (Array.isArray(node)) return node.map((item) => interpolateTree(item, env))
  if (node && typeof node === 'object') {
    return Object.fromEntries(Object.entries(node).map(([k, v]) => [k, interpolateTree(v, env)]))
  }
  return node
}

/** Variables d'environnement d'un service, sous forme d'objet (formes liste et dictionnaire). */
export function environmentOf(service) {
  const env = service.environment ?? {}
  if (!Array.isArray(env)) {
    return Object.fromEntries(Object.entries(env).map(([k, v]) => [k, v === null ? '' : String(v)]))
  }
  return Object.fromEntries(env.map((entry) => {
    const i = entry.indexOf('=')
    return i < 0 ? [entry, ''] : [entry.slice(0, i), entry.slice(i + 1)]
  }))
}

/** Volumes d'un service : [{ source, target, readOnly }] (syntaxes courte et longue). */
export function volumesOf(service) {
  return (service.volumes ?? []).map((v) => {
    if (typeof v === 'object') return { source: v.source, target: v.target, readOnly: Boolean(v.read_only) }
    const [source, target, mode] = v.split(':')
    return { source, target, readOnly: mode === 'ro' }
  })
}

/** Fichier compose parsé puis interpolé (`env` : variables fournies, aucune par défaut). */
export function loadCompose(path, env = {}) {
  const raw = parse(readFileSync(path, 'utf8'), { strict: true, uniqueKeys: true })
  return { raw, config: interpolateTree(raw, env) }
}
