// Rendu Markdown des cours : markdown-it + coloration syntaxique (highlight.js) + formules (KaTeX).
//
// Taille du bundle : la page de cours n'embarque que markdown-it et le cœur de highlight.js. Chaque langage
// de coloration et KaTeX (JS + CSS + polices) sont des morceaux séparés, chargés à la demande par
// prepareMarkdown() : KaTeX seulement si la section contient une formule, un langage seulement s'il est utilisé.
import MarkdownIt from 'markdown-it'
import hljs from 'highlight.js/lib/core'
import { apiUrl } from './services/api'

// Langages de coloration disponibles (chargés à la demande, un morceau chacun).
const LANGUAGE_LOADERS = {
  bash: () => import('highlight.js/lib/languages/bash'),
  c: () => import('highlight.js/lib/languages/c'),
  cpp: () => import('highlight.js/lib/languages/cpp'),
  csharp: () => import('highlight.js/lib/languages/csharp'),
  css: () => import('highlight.js/lib/languages/css'),
  diff: () => import('highlight.js/lib/languages/diff'),
  dockerfile: () => import('highlight.js/lib/languages/dockerfile'),
  go: () => import('highlight.js/lib/languages/go'),
  ini: () => import('highlight.js/lib/languages/ini'),
  java: () => import('highlight.js/lib/languages/java'),
  javascript: () => import('highlight.js/lib/languages/javascript'),
  json: () => import('highlight.js/lib/languages/json'),
  julia: () => import('highlight.js/lib/languages/julia'),
  kotlin: () => import('highlight.js/lib/languages/kotlin'),
  latex: () => import('highlight.js/lib/languages/latex'),
  makefile: () => import('highlight.js/lib/languages/makefile'),
  markdown: () => import('highlight.js/lib/languages/markdown'),
  nginx: () => import('highlight.js/lib/languages/nginx'),
  php: () => import('highlight.js/lib/languages/php'),
  plaintext: () => import('highlight.js/lib/languages/plaintext'),
  powershell: () => import('highlight.js/lib/languages/powershell'),
  protobuf: () => import('highlight.js/lib/languages/protobuf'),
  python: () => import('highlight.js/lib/languages/python'),
  r: () => import('highlight.js/lib/languages/r'),
  ruby: () => import('highlight.js/lib/languages/ruby'),
  rust: () => import('highlight.js/lib/languages/rust'),
  scala: () => import('highlight.js/lib/languages/scala'),
  shell: () => import('highlight.js/lib/languages/shell'),
  sql: () => import('highlight.js/lib/languages/sql'),
  swift: () => import('highlight.js/lib/languages/swift'),
  typescript: () => import('highlight.js/lib/languages/typescript'),
  xml: () => import('highlight.js/lib/languages/xml'),
  yaml: () => import('highlight.js/lib/languages/yaml')
}

// Noms usuels des blocs de code (```py) -> langage highlight.js.
const LANGUAGE_ALIASES = {
  py: 'python', python3: 'python', sh: 'bash', zsh: 'bash', console: 'shell', js: 'javascript',
  mjs: 'javascript', ts: 'typescript', yml: 'yaml', html: 'xml', svg: 'xml', docker: 'dockerfile',
  toml: 'ini', 'c++': 'cpp', cs: 'csharp', golang: 'go', rs: 'rust', kt: 'kotlin', md: 'markdown',
  tex: 'latex', ps1: 'powershell', rb: 'ruby', jl: 'julia', proto: 'protobuf', text: 'plaintext',
  txt: 'plaintext', jsonc: 'json', make: 'makefile', patch: 'diff'
}

/** Langages de coloration pris en charge (noms canoniques). */
export const SUPPORTED_LANGUAGES = Object.freeze(Object.keys(LANGUAGE_LOADERS))

/** Nom canonique du langage d'un bloc de code, ou null s'il n'est pas pris en charge. */
export function canonicalLanguage(lang) {
  const name = String(lang || '').trim().toLowerCase()
  const canonical = LANGUAGE_ALIASES[name] ?? name
  return Object.hasOwn(LANGUAGE_LOADERS, canonical) ? canonical : null
}

const FENCE = /^ {0,3}(`{3,}|~{3,})[ \t]*([^\s`{]*)/gm
const FENCED_BLOCK = /^ {0,3}(`{3,}|~{3,})[^\n]*\n[\s\S]*?(?:^ {0,3}\1[ \t]*$|(?![\s\S]))/gm
const INLINE_CODE = /(`+)[\s\S]*?\1/g

/** Langages (canoniques, pris en charge) des blocs de code de la source. */
export function languagesOf(source) {
  const found = new Set()
  for (const match of String(source || '').matchAll(FENCE)) {
    const language = canonicalLanguage(match[2])
    if (language) found.add(language)
  }
  return [...found]
}

/** Vrai si la source peut contenir une formule ($…$ ou $$…$$) hors code : KaTeX est alors nécessaire. */
export function needsMath(source) {
  return String(source || '').replace(FENCED_BLOCK, '').replace(INLINE_CODE, '').includes('$')
}

const ABSOLUTE_URL = /^([a-z][a-z0-9+.-]*:|\/|#)/i

/** Chemin d'image relatif du Markdown (« assets/x.svg ») -> URL servie par l'API (/api/courses/assets/x.svg). */
export function resolveAssetUrl(src) {
  if (!src || ABSOLUTE_URL.test(src)) return src
  return apiUrl(`courses/${src.replace(/^\.\//, '')}`)
}

function highlight(code, lang) {
  const canonical = canonicalLanguage(lang)
  const language = canonical && hljs.getLanguage(canonical) ? canonical : null
  const html = language ? hljs.highlight(code, { language, ignoreIllegals: true }).value : escapeHtml(code)
  return `<pre class="hljs"><code class="language-${escapeHtml(lang || 'text')}">${html}</code></pre>`
}

function escapeHtml(text) {
  return text.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c])
}

function createRenderer() {
  // html: false => le HTML brut du Markdown est échappé (pas d'injection via v-html).
  const md = new MarkdownIt({ html: false, linkify: true, typographer: false, highlight })

  const defaultImage = md.renderer.rules.image
  md.renderer.rules.image = (tokens, idx, options, env, self) => {
    const token = tokens[idx]
    token.attrSet('src', resolveAssetUrl(token.attrGet('src')))
    token.attrSet('loading', 'lazy')
    return defaultImage(tokens, idx, options, env, self)
  }

  const defaultLink = md.renderer.rules.link_open || ((tokens, idx, options, env, self) => self.renderToken(tokens, idx, options))
  md.renderer.rules.link_open = (tokens, idx, options, env, self) => {
    const token = tokens[idx]
    if (/^https?:/i.test(token.attrGet('href') || '')) {
      token.attrSet('target', '_blank')
      token.attrSet('rel', 'noopener noreferrer')
    }
    return defaultLink(tokens, idx, options, env, self)
  }
  return md
}

const plain = createRenderer()
let withMath = null
let mathLoading = null
const languageLoading = new Map()

function loadMath() {
  if (!mathLoading) {
    mathLoading = Promise.all([import('@vscode/markdown-it-katex'), import('katex/dist/katex.min.css')])
      .then(([module]) => {
        // Paquet CommonJS : selon l'outil (Vite ou Node), le plugin est l'export par défaut ou son champ « default ».
        const plugin = module.default?.default ?? module.default ?? module
        withMath = createRenderer().use(plugin, { throwOnError: false })
      })
      .catch((e) => {
        mathLoading = null // nouvel essai au prochain rendu
        throw e
      })
  }
  return mathLoading
}

function loadLanguage(name) {
  if (!languageLoading.has(name)) {
    const loading = LANGUAGE_LOADERS[name]()
      .then((module) => hljs.registerLanguage(name, module.default))
      .catch((e) => {
        languageLoading.delete(name)
        throw e
      })
    languageLoading.set(name, loading)
  }
  return languageLoading.get(name)
}

/** Fonctionnalités déjà chargées (diagnostic et tests). */
export function loadedFeatures() {
  return { math: withMath !== null, languages: SUPPORTED_LANGUAGES.filter((l) => hljs.getLanguage(l)) }
}

/** Vrai si tout ce dont la source a besoin (KaTeX, langages) est déjà chargé : renderMarkdown suffit. */
export function isReady(source) {
  return (!needsMath(source) || withMath !== null) && languagesOf(source).every((l) => hljs.getLanguage(l))
}

/**
 * Rendu synchrone avec ce qui est déjà chargé : une formule s'affiche telle quelle et un code sans couleur
 * tant que KaTeX ou le langage n'ont pas été chargés par {@link prepareMarkdown}.
 */
export function renderMarkdown(source) {
  const text = source || ''
  return (withMath && needsMath(text) ? withMath : plain).render(text)
}

/**
 * Charge ce dont la source a besoin (KaTeX si elle contient une formule, langages de ses blocs de code) puis
 * renvoie son rendu HTML. Si un morceau ne peut pas être chargé (réseau), le contenu est rendu sans lui.
 */
export async function prepareMarkdown(source) {
  const text = source || ''
  const loads = languagesOf(text).map(loadLanguage)
  if (needsMath(text)) loads.push(loadMath())
  await Promise.allSettled(loads)
  return renderMarkdown(text)
}
