// Plugin Vite : module virtuel « virtual:highlight-languages » généré au build (et dans Vitest) depuis le
// highlight.js installé. Il expose TOUS ses langages (un import dynamique = un morceau chacun, chargé à la
// demande) et leurs alias : aucun langage n'est à ajouter à la main (story #82).
import hljs from 'highlight.js'

export const VIRTUAL_ID = 'virtual:highlight-languages'
const RESOLVED_ID = '\0' + VIRTUAL_ID

/** Langages ({ nom: [alias] }) du highlight.js installé ; en cas d'alias partagé, le dernier l'emporte (comme highlight.js). */
export function highlightLanguages() {
  const languages = {}
  for (const name of hljs.listLanguages().sort()) {
    languages[name] = [...(hljs.getLanguage(name).aliases || [])].map((a) => a.toLowerCase())
  }
  return languages
}

export function moduleSource(languages = highlightLanguages()) {
  const names = Object.keys(languages)
  if (!/^[a-z0-9_-]+$/i.test(names.join(''))) throw new Error('Unexpected highlight.js language name')
  const loaders = names
    .map((name) => `  ${JSON.stringify(name)}: () => import(${JSON.stringify(`highlight.js/lib/languages/${name}`)})`)
    .join(',\n')
  const aliases = {}
  for (const name of names) for (const alias of languages[name]) if (!Object.hasOwn(languages, alias)) aliases[alias] = name
  return `export const LOADERS = {\n${loaders}\n}\nexport const ALIASES = ${JSON.stringify(aliases)}\n`
}

export default function highlightLanguagesPlugin() {
  return {
    name: 'learnai-highlight-languages',
    resolveId(id) {
      return id === VIRTUAL_ID ? RESOLVED_ID : null
    },
    load(id) {
      return id === RESOLVED_ID ? moduleSource() : null
    }
  }
}
