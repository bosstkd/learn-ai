// Story #120 : npm run lint:style — règle de la charte (stylelint.config.mjs) sur les fichiers migrés (CHARTER_FILES).
// Échoue si une couleur ou une taille est codée en dur, ou si une entrée de la liste ne correspond à aucun fichier.
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'
import stylelint from 'stylelint'
import config, { CHARTER_FILES } from '../stylelint.config.mjs'

const root = join(dirname(fileURLToPath(import.meta.url)), '..')

/** Lance stylelint sur `files` (relatifs à frontend/) ; renvoie {errors: [texte], files: nombre}. */
export async function lintCharter(files = CHARTER_FILES, cwd = root) {
  const result = await stylelint.lint({ files, cwd, config, allowEmptyInput: false })
  const errors = []
  for (const r of result.results) {
    for (const w of r.warnings) errors.push(`${r.source.replace(`${cwd}/`, '')}:${w.line}:${w.column} ${w.text}`)
    if (r.parseErrors?.length) errors.push(...r.parseErrors.map((e) => `${r.source}: ${e.text}`))
  }
  return { errors, files: result.results.length }
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const { errors, files } = await lintCharter()
  if (errors.length) {
    console.error(`Charte (story #120) : ${errors.length} valeur(s) codée(s) en dur :\n${errors.join('\n')}`)
    process.exit(1)
  }
  console.log(`Charte (story #120) : ${files} fichier(s) migré(s), aucune couleur ni taille en dur.`)
}
