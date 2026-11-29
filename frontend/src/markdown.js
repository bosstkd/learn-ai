// Rendu Markdown des cours : markdown-it + coloration syntaxique (highlight.js) + formules (KaTeX).
import MarkdownIt from 'markdown-it'
import katexPluginModule from '@vscode/markdown-it-katex'
import hljs from 'highlight.js/lib/core'
import bash from 'highlight.js/lib/languages/bash'
import javascript from 'highlight.js/lib/languages/javascript'
import json from 'highlight.js/lib/languages/json'
import python from 'highlight.js/lib/languages/python'
import yaml from 'highlight.js/lib/languages/yaml'
import { apiUrl } from './services/api'

// Seuls les langages utiles aux cours sont embarqués (taille du bundle).
hljs.registerLanguage('python', python)
hljs.registerLanguage('bash', bash)
hljs.registerLanguage('javascript', javascript)
hljs.registerLanguage('json', json)
hljs.registerLanguage('yaml', yaml)
hljs.registerAliases(['py'], { languageName: 'python' })
hljs.registerAliases(['sh', 'shell'], { languageName: 'bash' })
hljs.registerAliases(['js'], { languageName: 'javascript' })

// Paquet CommonJS : selon l'outil (Vite ou Node), le plugin est l'export par défaut ou son champ « default ».
const katexPlugin = katexPluginModule.default ?? katexPluginModule

const ABSOLUTE_URL = /^([a-z][a-z0-9+.-]*:|\/|#)/i

/** Chemin d'image relatif du Markdown (« assets/x.svg ») -> URL servie par l'API (/api/courses/assets/x.svg). */
export function resolveAssetUrl(src) {
  if (!src || ABSOLUTE_URL.test(src)) return src
  return apiUrl(`courses/${src.replace(/^\.\//, '')}`)
}

function highlight(code, lang) {
  const language = lang && hljs.getLanguage(lang) ? lang : null
  const html = language ? hljs.highlight(code, { language, ignoreIllegals: true }).value : md.utils.escapeHtml(code)
  return `<pre class="hljs"><code class="language-${md.utils.escapeHtml(lang || 'text')}">${html}</code></pre>`
}

// html: false => le HTML brut du Markdown est échappé (pas d'injection via v-html).
const md = new MarkdownIt({ html: false, linkify: true, typographer: false, highlight })
md.use(katexPlugin, { throwOnError: false })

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

export function renderMarkdown(source) {
  return md.render(source || '')
}
