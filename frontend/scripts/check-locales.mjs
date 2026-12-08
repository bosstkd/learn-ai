// Contrôle des catalogues de traduction (story #116, exécuté par la CI et devpilot-verify : npm run check:locales).
// Dans src/locales/ et chacun de ses sous-dossiers, fr.json et en.json doivent exister, être des objets JSON PLATS
// (clé -> texte), avoir EXACTEMENT le même ensemble de clés et aucune valeur vide (ou faite d'espaces).
// Story #117 : codes d'erreur et de succès DÉCLARÉS PAR LE BACKEND (export versionné src/locales/error-codes.json,
// régénéré par le test backend ErrorCodeExportTest) : chacun exige sa traduction `errors.<CODE>` (`success.<CODE>`)
// dans fr.json ET en.json (catalogue d'entrée, ou admin/ pour les codes de l'administration), avec seulement des
// paramètres {nom} déclarés par le code ; une clé errors.*/success.* sans code déclaré est refusée (hors
// errors.generic, message affiché pour un code inconnu).
// Usage : node scripts/check-locales.mjs [dossier des catalogues]   — code de sortie 1 au moindre écart.
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { fileURLToPath } from 'node:url'

export const LOCALES = ['fr', 'en']

function readCatalog(file, errors) {
  try {
    const data = JSON.parse(readFileSync(file, 'utf8'))
    if (data === null || typeof data !== 'object' || Array.isArray(data)) {
      errors.push(`${file}: not a JSON object`)
      return null
    }
    return data
  } catch (e) {
    errors.push(`${file}: invalid JSON (${e.message})`)
    return null
  }
}

/** Dossiers contenant au moins un catalogue (racine comprise). */
function catalogDirs(root) {
  const dirs = []
  const visit = (dir) => {
    const entries = readdirSync(dir)
    if (entries.some((e) => /^[a-z]{2}\.json$/.test(e))) dirs.push(dir)
    for (const e of entries) if (statSync(join(dir, e)).isDirectory()) visit(join(dir, e))
  }
  visit(root)
  return dirs
}

export const CODES_FILE = 'error-codes.json'
/** Clés errors.* admises sans code du backend. */
export const GENERIC_KEYS = ['errors.generic']

/** Paramètres {nom} d'un texte. */
function placeholders(text) {
  return [...String(text).matchAll(/\{(\w+)\}/g)].map((m) => m[1])
}

/**
 * Story #117 : chaque code déclaré par le backend a sa traduction dans chaque langue (fusion des catalogues de tous
 * les dossiers), sans paramètre inconnu ; aucune traduction de code non déclaré. Liste des écarts.
 */
export function checkApiCodes(root, dirs) {
  const errors = []
  const file = join(root, CODES_FILE)
  if (!existsSync(file)) return [`${CODES_FILE}: not found (run the backend tests: ErrorCodeExportTest writes it)`]
  let declared
  try {
    declared = JSON.parse(readFileSync(file, 'utf8'))
  } catch (e) {
    return [`${CODES_FILE}: invalid JSON (${e.message})`]
  }
  const expected = new Map()
  for (const [namespace, list] of [['errors', declared.errors], ['success', declared.successes]]) {
    if (!Array.isArray(list)) {
      errors.push(`${CODES_FILE}: "${namespace === 'errors' ? 'errors' : 'successes'}" must be a list`)
      continue
    }
    for (const entry of list) expected.set(`${namespace}.${entry.code}`, entry.params ?? [])
  }
  for (const locale of LOCALES) {
    const merged = {}
    for (const dir of dirs) {
      const catalogFile = join(dir, `${locale}.json`)
      if (!existsSync(catalogFile)) continue
      try {
        Object.assign(merged, JSON.parse(readFileSync(catalogFile, 'utf8')))
      } catch {
        // JSON invalide : déjà signalé par checkLocales
      }
    }
    for (const [key, params] of expected) {
      if (!(key in merged)) {
        errors.push(`${locale}.json: no translation for the backend code ${key}`)
        continue
      }
      const unknown = placeholders(merged[key]).filter((p) => !params.includes(p))
      if (unknown.length) errors.push(`${locale}.json: "${key}" uses unknown parameter(s) ${unknown.join(', ')}`)
    }
    for (const key of Object.keys(merged)) {
      if (/^(errors|success)\./.test(key) && !expected.has(key) && !GENERIC_KEYS.includes(key)) {
        errors.push(`${locale}.json: "${key}" translates a code the backend does not declare`)
      }
    }
  }
  return errors
}

/** Écarts trouvés (liste vide = conforme). */
export function checkLocales(root) {
  const errors = []
  if (!existsSync(root)) return [`${root}: not found`]
  const dirs = catalogDirs(root)
  if (!dirs.length) errors.push(`${root}: no catalog found`)
  for (const dir of dirs) {
    const name = relative(root, dir) || '.'
    const extra = readdirSync(dir).filter((e) => /^[a-z]{2}\.json$/.test(e) && !LOCALES.includes(e.slice(0, 2)))
    if (extra.length) errors.push(`${name}: unsupported catalog(s) ${extra.join(', ')}`)
    const catalogs = {}
    for (const locale of LOCALES) {
      const file = join(dir, `${locale}.json`)
      if (!existsSync(file)) {
        errors.push(`${name}: ${locale}.json is missing`)
        continue
      }
      catalogs[locale] = readCatalog(file, errors)
    }
    for (const [locale, catalog] of Object.entries(catalogs)) {
      if (!catalog) continue
      for (const [key, value] of Object.entries(catalog)) {
        if (typeof value !== 'string') errors.push(`${name}/${locale}.json: "${key}" is not a text`)
        else if (!value.trim()) errors.push(`${name}/${locale}.json: "${key}" is empty`)
      }
    }
    const [fr, en] = [catalogs.fr, catalogs.en]
    if (fr && en) {
      for (const key of Object.keys(en)) if (!(key in fr)) errors.push(`${name}: "${key}" is in en.json but not in fr.json`)
      for (const key of Object.keys(fr)) if (!(key in en)) errors.push(`${name}: "${key}" is in fr.json but not in en.json`)
    }
  }
  if (dirs.length) errors.push(...checkApiCodes(root, dirs))
  return errors
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const root = process.argv[2] || fileURLToPath(new URL('../src/locales', import.meta.url))
  const errors = checkLocales(root)
  if (errors.length) {
    console.error(`check-locales: ${errors.length} problem(s) in ${root}`)
    for (const error of errors) console.error(`  - ${error}`)
    process.exit(1)
  }
  const count = catalogDirs(root).length
  console.log(`check-locales: ${count} catalog pair(s) (fr/en) with identical keys and no empty value`)
}
