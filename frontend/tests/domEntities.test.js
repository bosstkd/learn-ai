// Story #138 : le décodeur d'entités allégé de markdown-it (src/domEntities.js, sans table) doit donner EXACTEMENT
// le résultat du vrai `decodeHTMLStrict` du paquet « entities » qu'il remplace dans le build.
import { describe, expect, it } from 'vitest'
import { createRequire } from 'node:module'
import { pathToFileURL } from 'node:url'
import { decodeHTMLStrict } from '../src/domEntities'
import { markdownItEntities } from '../domEntities.mjs'

const require = createRequire(import.meta.url)
const markdownItDir = require.resolve('markdown-it').replace(/[\\/]dist[\\/].*$|[\\/]index\.c?js$/, '')
const entitiesRoot = `${markdownItDir}/node_modules/entities/dist`

async function realEntities() {
  return import(pathToFileURL(`${entitiesRoot}/index.js`).href)
}

/** Une référence nommée par caractère encodable (noms tirés de l'encodeur du paquet réel). */
function namedReferences(encodeHTML) {
  const names = new Set()
  for (let code = 0x20; code < 0x2fff; code += 1) {
    for (const m of encodeHTML(String.fromCodePoint(code)).matchAll(/&([a-z][a-z0-9]{1,31});/gi)) names.add(m[0])
  }
  return [...names]
}

describe('markdown-it entity decoding without the entities table', () => {
  it('decodes every named reference exactly like the entities package', async () => {
    const real = await realEntities()
    const references = namedReferences(real.encodeHTML)
    expect(references.length).toBeGreaterThan(1000)
    const different = references.filter((ref) => decodeHTMLStrict(ref) !== real.decodeHTMLStrict(ref))
    expect(different).toEqual([])
  })

  it('leaves unknown names and historical prefixes untouched, like the strict decoder', async () => {
    const real = await realEntities()
    const samples = ['&ampfoo;', '&ltx;', '&copyright;', '&notanentity;', '&nbsp;', '&semi;', '&NotEqualTilde;',
      '&Afr;', '&AMP;', '&amp', 'plain', '&x;']
    // (markdown-it décode lui-même les références numériques « &#65; » : jamais passées à ce décodeur.)
    for (const sample of samples) expect(decodeHTMLStrict(sample), sample).toBe(real.decodeHTMLStrict(sample))
  })

  it('never interprets markup', () => {
    expect(decodeHTMLStrict('<img src=x onerror=alert(1)>')).toBe('<img src=x onerror=alert(1)>')
  })

  it('is used for markdown-it only', () => {
    const plugin = markdownItEntities()
    expect(plugin.resolveId('entities', '/x/node_modules/markdown-it/dist/markdown-it.mjs')).toMatch(/src[\\/]domEntities\.js$/)
    expect(plugin.resolveId('entities', '/x/node_modules/parse5/dist/tokenizer/index.js')).toBeNull()
    expect(plugin.resolveId('markdown-it', '/x/src/markdown.js')).toBeNull()
  })
})
