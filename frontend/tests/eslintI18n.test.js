// Story #118 : la règle ESLint @intlify/vue-i18n/no-raw-text (et no-missing-keys) est active sur les écrans de
// l'apprenant : un texte d'interface écrit en dur ou une clé absente des catalogues fait échouer `npm run lint:i18n`
// (CI et devpilot-verify). Ce test vérifie la configuration elle-même (eslint.config.js) sur des gabarits d'exemple.
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { ESLint } from 'eslint'

const ROOT = join(__dirname, '..')
const eslint = new ESLint({ cwd: ROOT })

async function problems(source, file = 'src/views/Sample.vue') {
  const [result] = await eslint.lintText(source, { filePath: join(ROOT, file) })
  return result.messages.map((m) => `${m.ruleId}: ${m.message}`)
}

describe('ESLint i18n rules (story #118)', () => {
  it('rejects hard-coded text and attributes in a template of a learner screen', async () => {
    const found = await problems(`<template>
  <p title="Some tip">Next lesson {{ t('common.retry') }}</p>
  <button>{{ 'Copy code' }} →</button>
</template>
<script setup>
import { t } from '../i18n'
</script>`)
    expect(found).toEqual(expect.arrayContaining([
      expect.stringMatching(/no-raw-text: raw text 'Some tip'/),
      expect.stringMatching(/no-raw-text: raw text 'Next lesson'/),
      expect.stringMatching(/no-raw-text: raw text 'Copy code'/)
    ]))
    expect(found.some((m) => m.includes("'→'"))).toBe(false) // symbole toléré
  })

  it('rejects a key that no catalog defines, and accepts flat keys of the entry and lazy catalogs', async () => {
    const found = await problems(`<template>
  <p>{{ t('common.retry') }} {{ t('exam.submit') }} {{ t('dashboard.nothingHere') }}</p>
</template>
<script setup>
import { t } from '../i18n'
</script>`)
    expect(found).toHaveLength(1)
    expect(found[0]).toMatch(/no-missing-keys/)
  })

  it('every screen of the application passes the rules', async () => {
    const results = await eslint.lintFiles(['src'])
    const errors = results.flatMap((r) => r.messages.map((m) => `${r.filePath.slice(ROOT.length + 1)}:${m.line} ${m.message}`))
    expect(results.length).toBeGreaterThan(30)
    expect(errors).toEqual([])
  }, 60_000)
})
