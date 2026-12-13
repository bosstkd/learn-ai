// Story #155 : simulation d'un contexte de construction Docker et d'un Dockerfile multi-étapes, sans Docker.
// - .dockerignore : règles de moby/patternmatcher (chemin nettoyé, « * » = un segment, « ** » = plusieurs, « ? » = un
//   caractère ; une règle s'applique au chemin OU à un dossier parent ; « ! » = exception ; la DERNIÈRE règle qui
//   s'applique l'emporte).
// - Dockerfile : ARG globaux, étapes (FROM … AS nom, FROM ${ARG}), instructions COPY (sources du contexte ou
//   --from=étape), étapes réellement construites par BuildKit (celles atteintes depuis la dernière).
import { execFileSync } from 'node:child_process'

function clean(path) {
  if (path.trim() === '.') return ''
  return path.trim().replace(/^\/+/, '').replace(/\/+$/, '').replace(/^\.\//, '').replace(/\/\.\//g, '/')
}

function globToRegExp(pattern) {
  let re = ''
  for (let i = 0; i < pattern.length; i++) {
    const c = pattern[i]
    if (c === '*' && pattern[i + 1] === '*') {
      i++
      if (pattern[i + 1] === '/') { i++; re += '(?:.*/)?' } else re += '.*'
    } else if (c === '*') re += '[^/]*'
    else if (c === '?') re += '[^/]'
    else re += c.replace(/[.+^${}()|[\]\\]/g, '\\$&')
  }
  return new RegExp(`^${re}$`)
}

/** Règles d'un .dockerignore : [{ exclude, pattern, regexp }]. */
export function parseDockerignore(text) {
  return text.split('\n').map((l) => l.trim()).filter((l) => l && !l.startsWith('#')).map((line) => {
    const exception = line.startsWith('!')
    const pattern = clean(exception ? line.slice(1) : line)
    return { exclude: !exception, pattern, regexp: globToRegExp(pattern) }
  })
}

/** Vrai si le chemin (relatif au contexte) est envoyé au démon. */
export function inContext(rules, path) {
  const p = clean(path)
  const prefixes = p.split('/').map((_, i, parts) => parts.slice(0, i + 1).join('/'))
  let excluded = false
  for (const rule of rules) {
    if (prefixes.some((prefix) => rule.regexp.test(prefix))) excluded = rule.exclude
  }
  return !excluded
}

/** Fichiers du dépôt (suivis + non suivis non ignorés par git) sous un dossier de contexte. */
export function repositoryFiles(root, context = '.') {
  const out = execFileSync('git', ['ls-files', '--cached', '--others', '--exclude-standard', '--', context],
    { cwd: root, encoding: 'utf8' })
  const prefix = clean(context) ? clean(context) + '/' : ''
  return out.split('\n').filter(Boolean).map((f) => f.slice(prefix.length))
}

/** Fichiers envoyés pour une source COPY (chemin exact, dossier, ou motif). */
export function filesForSource(files, rules, source) {
  const s = clean(source)
  const re = /[*?]/.test(s) ? globToRegExp(s) : null
  return files.filter((f) => inContext(rules, f) && (re ? re.test(f) : f === s || f.startsWith(s + '/') || s === ''))
}

/** Dockerfile simulé : { args (globaux), stages [{ name, base, index, args, instructions }] }. */
export function parseDockerfile(text) {
  const lines = text.replace(/\\\n/g, ' ').split('\n').map((l) => l.trim()).filter((l) => l && !l.startsWith('#'))
  const args = {}
  const stages = []
  for (const line of lines) {
    const [keyword, ...rest] = line.split(/\s+/)
    const instruction = keyword.toUpperCase()
    if (instruction === 'FROM') {
      const m = /^FROM\s+(?:--platform=\S+\s+)?(\S+)(?:\s+AS\s+(\S+))?$/i.exec(line)
      stages.push({ base: m[1], name: m[2] ?? String(stages.length), index: stages.length, args: [], instructions: [] })
    } else if (instruction === 'ARG' && stages.length === 0) {
      const [name, value] = rest.join(' ').split('=')
      args[name] = value ?? ''
    } else if (stages.length > 0) {
      const stage = stages.at(-1)
      if (instruction === 'ARG') stage.args.push(rest.join(' ').split('=')[0])
      stage.instructions.push({ instruction, line, rest })
    }
  }
  return { args, stages }
}

/** Remplace ${NOM} / $NOM par les valeurs des arguments globaux. */
export function substitute(value, values) {
  return value.replace(/\$\{(\w+)\}|\$(\w+)/g, (_, a, b) => values[a ?? b] ?? '')
}

/** COPY d'une étape : [{ from|null, sources, dest }]. */
export function copiesOf(stage) {
  return stage.instructions.filter((i) => i.instruction === 'COPY').map(({ rest }) => {
    const flags = rest.filter((r) => r.startsWith('--'))
    const paths = rest.filter((r) => !r.startsWith('--'))
    const from = flags.find((f) => f.startsWith('--from='))?.slice('--from='.length) ?? null
    return { from, sources: paths.slice(0, -1), dest: paths.at(-1) }
  })
}

/**
 * Étapes construites par BuildKit pour ces arguments de build : la DERNIÈRE étape et celles qu'elle atteint (FROM
 * d'une étape, COPY --from). Renvoie aussi les images externes à télécharger.
 */
export function builtStages(dockerfile, buildArgs = {}) {
  const values = { ...dockerfile.args, ...buildArgs }
  const byName = new Map(dockerfile.stages.map((s) => [s.name, s]))
  const built = new Set()
  const images = new Set()
  const visit = (ref) => {
    const name = substitute(ref, values)
    const stage = byName.get(name)
    if (!stage) { images.add(name); return }
    if (built.has(stage.name)) return
    built.add(stage.name)
    visit(stage.base)
    for (const copy of copiesOf(stage)) if (copy.from) visit(copy.from)
  }
  visit(dockerfile.stages.at(-1).name)
  return { stages: [...built], images: [...images] }
}
