// Rendu Markdown des cours : markdown-it + coloration syntaxique (highlight.js) + formules (KaTeX).
//
// Taille du bundle : la page de cours n'embarque que markdown-it. Le cœur de highlight.js (story #123, ~8 kB gzip
// rendus à la page de cours), chaque langage de coloration (tous ceux de highlight.js) et KaTeX (JS + CSS + polices)
// sont des morceaux séparés, chargés à la demande par prepareMarkdown() : KaTeX seulement si la section contient une
// formule (au sens du plugin, voir mathDetection.js), le cœur et un langage seulement si un bloc l'utilise.
import MarkdownIt from 'markdown-it'
import { LOADERS, ALIASES } from 'virtual:highlight-languages'
import { apiUrl } from './services/api'
import { containsMath, KATEX_OPTIONS } from './mathDetection'

// Langages de coloration : TOUS ceux du highlight.js installé (module virtuel généré par highlightLanguages.mjs),
// chargés à la demande, un morceau chacun.
const LANGUAGE_LOADERS = LOADERS

// Noms usuels des blocs de code (```py) -> langage highlight.js : alias déclarés par highlight.js, complétés
// (et, en cas de conflit, remplacés) par ces quelques noms courants.
const LANGUAGE_ALIASES = { ...ALIASES,
  py: 'python', python3: 'python', sh: 'bash', zsh: 'bash', console: 'shell', js: 'javascript',
  mjs: 'javascript', ts: 'typescript', yml: 'yaml', html: 'xml', svg: 'xml', docker: 'dockerfile',
  toml: 'ini', 'c++': 'cpp', cs: 'csharp', golang: 'go', rs: 'rust', kt: 'kotlin', md: 'markdown',
  tex: 'latex', ps1: 'powershell', rb: 'ruby', jl: 'julia', proto: 'protobuf', text: 'plaintext',
  txt: 'plaintext', output: 'plaintext', jsonc: 'json', make: 'makefile', patch: 'diff'
}

/** Langages de coloration pris en charge (noms canoniques). */
export const SUPPORTED_LANGUAGES = Object.freeze(Object.keys(LANGUAGE_LOADERS))

/** Nom canonique du langage d'un bloc de code, ou null s'il n'est pas pris en charge. */
export function canonicalLanguage(lang) {
  const name = String(lang || '').trim().toLowerCase()
  const canonical = Object.hasOwn(LANGUAGE_ALIASES, name) ? LANGUAGE_ALIASES[name] : name
  return Object.hasOwn(LANGUAGE_LOADERS, canonical) ? canonical : null
}

const FENCE = /^ {0,3}(`{3,}|~{3,})[ \t]*([^\s`{]*)/gm

/** Langages (canoniques, pris en charge) des blocs de code de la source. */
export function languagesOf(source) {
  const found = new Set()
  for (const match of String(source || '').matchAll(FENCE)) {
    const language = canonicalLanguage(match[2])
    if (language) found.add(language)
  }
  return [...found]
}

/**
 * Vrai si la source contient une formule ($…$ ou $$…$$ hors code) au sens du plugin KaTeX : KaTeX est alors
 * nécessaire. Un « $ » isolé (prix, variable d'environnement hors code) ne le déclenche pas.
 */
export function needsMath(source) {
  return containsMath(source)
}

const ABSOLUTE_URL = /^([a-z][a-z0-9+.-]*:|\/|#)/i

/** Chemin d'image relatif du Markdown (« assets/x.svg ») -> URL servie par l'API (/api/courses/assets/x.svg). */
export function resolveAssetUrl(src) {
  if (!src || ABSOLUTE_URL.test(src)) return src
  return apiUrl(`courses/${src.replace(/^\.\//, '')}`)
}

/**
 * Propriétés du composant CodeBlock pour un emplacement de bloc de code (data-code-block) du HTML rendu :
 * texte brut (textContent : HTML échappé restitué, tabulations et espaces conservés), HTML coloré, langage.
 */
export function codeBlockOfSlot(slot) {
  const code = slot.querySelector('pre code')
  const language = /(?:^|\s)language-(\S+)/.exec(code?.className || '')?.[1] || 'text'
  return { code: code?.textContent ?? '', highlighted: code?.innerHTML ?? '', language }
}

/** Cœur de highlight.js, une fois chargé (null avant : code rendu sans couleur). */
let hljs = null
let coreLoading = null

function hasLanguage(name) {
  return Boolean(hljs?.getLanguage(name))
}

function highlight(code, lang) {
  const canonical = canonicalLanguage(lang)
  const language = canonical && hasLanguage(canonical) ? canonical : null
  const html = language ? hljs.highlight(code, { language, ignoreIllegals: true }).value : escapeHtml(code)
  return `<pre class="hljs"><code class="language-${escapeHtml(lang || 'text')}">${html}</code></pre>`
}

function escapeHtml(text) {
  return text.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c])
}

function createRenderer() {
  // html: false => le HTML brut du Markdown est échappé (pas d'injection via v-html).
  const md = new MarkdownIt({ html: false, linkify: true, typographer: false, highlight })

  // Chaque bloc de code, délimité (```) ou indenté de 4 espaces, est rendu dans un EMPLACEMENT
  // (data-code-block) qui contient déjà le <pre> coloré : MarkdownContent.vue y monte ensuite le composant
  // unique components/CodeBlock.vue (même <pre> + bouton « Copy », seuls styles du bloc). Sans ce montage
  // (HTML lu directement), le code reste lisible, sans bouton.
  const inSlot = (html) => `<div class="code-block-slot" data-code-block>${html.replace(/\n$/, '')}</div>\n`
  const defaultFence = md.renderer.rules.fence
  md.renderer.rules.fence = (tokens, idx, options, env, self) => inSlot(defaultFence(tokens, idx, options, env, self))
  // Bloc indenté : même présentation qu'un bloc délimité sans langage (texte échappé, sans coloration).
  md.renderer.rules.code_block = (tokens, idx) =>
    inSlot(`<pre class="hljs"><code class="language-text">${escapeHtml(tokens[idx].content)}</code></pre>`)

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
        withMath = createRenderer().use(plugin, { ...KATEX_OPTIONS })
      })
      .catch((e) => {
        mathLoading = null // nouvel essai au prochain rendu
        throw e
      })
  }
  return mathLoading
}

/** Charge le cœur de highlight.js (morceau séparé, story #123), une seule fois. */
function loadCore() {
  if (!coreLoading) {
    coreLoading = import('highlight.js/lib/core')
      .then((module) => {
        hljs = module.default ?? module
      })
      .catch((e) => {
        coreLoading = null // nouvel essai au prochain rendu
        throw e
      })
  }
  return coreLoading
}

function loadLanguage(name) {
  if (!languageLoading.has(name)) {
    const loading = Promise.all([loadCore(), LANGUAGE_LOADERS[name]()])
      .then(([, module]) => hljs.registerLanguage(name, module.default))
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
  return { math: withMath !== null, highlighter: hljs !== null, languages: SUPPORTED_LANGUAGES.filter(hasLanguage) }
}

/** Vrai si tout ce dont la source a besoin (KaTeX, langages) est déjà chargé : renderMarkdown suffit. */
export function isReady(source) {
  return (!needsMath(source) || withMath !== null) && languagesOf(source).every(hasLanguage)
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
