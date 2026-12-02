// Module virtuel des règles KaTeX (frontend/mathRules.mjs) : la détection des formules exécute le code du plugin
// INSTALLÉ, sans copie : une mise à jour du plugin s'applique d'elle-même (story #88).
import { describe, expect, it } from 'vitest'
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import MarkdownIt from 'markdown-it'
import { moduleSource, pluginFile } from '../mathRules.mjs'
import { katexPlugin } from 'virtual:markdown-it-katex-rules'
import { containsMath } from '../src/mathDetection'

const TMP = join(process.cwd(), 'node_modules', '.learnai-math-tests')

async function importSource(source) {
  // Sous le projet (Vitest ne charge pas un module de /tmp) ; node_modules/ est ignoré par git.
  mkdirSync(TMP, { recursive: true })
  const dir = mkdtempSync(join(TMP, 'rules-'))
  try {
    const file = join(dir, 'rules.mjs')
    writeFileSync(file, source)
    return await import(/* @vite-ignore */ pathToFileURL(file).href)
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

describe('virtual:markdown-it-katex-rules', () => {
  it('embeds the installed plugin file verbatim', () => {
    expect(pluginFile()).toMatch(/@vscode[/\\]markdown-it-katex[/\\]/)
    expect(moduleSource()).toContain(readFileSync(pluginFile(), 'utf8'))
  })

  it('runs the plugin rules with an inert KaTeX engine (no rendering)', () => {
    const tokens = new MarkdownIt().use(katexPlugin, { katex: { renderToString: () => '' } }).parse('Cost $J(w)$', {})
    expect(tokens.some((t) => (t.children || []).some((c) => c.type === 'math_inline'))).toBe(true)
  })

  it('follows a changed plugin without any edit (simulated update)', async () => {
    const updated = `"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
const katex_1 = require("katex");
function default_1(md) {
  md.inline.ruler.after('escape', 'math_inline', (state, silent) => {
    if (state.src[state.pos] !== '%') return false;
    if (!silent) state.push('math_inline', 'math', 0);
    state.pos += 1;
    return true;
  });
}
exports.default = default_1;`
    const { katexPlugin: plugin } = await importSource(moduleSource(updated))
    const md = new MarkdownIt().use(plugin)
    expect(md.parse('50 % off', {})[1].children.some((t) => t.type === 'math_inline')).toBe(true)
  })

  it('fails loudly if the plugin needs another module', async () => {
    await expect(importSource(moduleSource('require("left-pad"); exports.default = () => {}')))
      .rejects.toThrow(/unexpected module: left-pad/)
  })

  it('is what containsMath uses', () => {
    expect(containsMath('Loss $L$')).toBe(true)
    expect(containsMath('Pay $5 and $10')).toBe(false)
  })
})
