// Story #159 : les tests lents sous forte charge (CourseView, AdminContentView) se préchauffent hors du délai de leur
// premier test, et la configuration laisse une marge pour une machine saturée.
import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'
import { HEAVY_TEST_FILES, WARM_UP_TIMEOUT_MS, loadRouteModules, warmUp } from './warmUp'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
// vite.config.js importe Vite (incompatible avec jsdom) : valeurs lues dans sa source
const viteSource = readFileSync(join(ROOT, 'vite.config.js'), 'utf8')
const option = (name) => {
  const match = viteSource.match(new RegExp(`\\b${name}: ([0-9_]+)`))
  return match ? Number(match[1].replaceAll('_', '')) : undefined
}
const testConfig = { testTimeout: option('testTimeout'), hookTimeout: option('hookTimeout') }

describe('warm-up of the heavy test files (story #159)', () => {
  it('leaves room for a saturated machine in the Vitest configuration', () => {
    expect(testConfig.testTimeout).toBeGreaterThanOrEqual(15_000)
    expect(testConfig.hookTimeout).toBeGreaterThanOrEqual(testConfig.testTimeout)
    expect(WARM_UP_TIMEOUT_MS).toBeGreaterThan(testConfig.hookTimeout)
  })

  it.each(HEAVY_TEST_FILES)('%s warms its screens up in a beforeAll with the long warm-up timeout', (file) => {
    const source = readFileSync(join(ROOT, file), 'utf8')
    expect(source).toMatch(/import \{ WARM_UP_TIMEOUT_MS, warmUp \} from '\.\/warmUp'/)
    expect(source).toMatch(/beforeAll\(\(\) => warmUp\(\{[\s\S]*?routes: \[[^\]]+\][\s\S]*?\}\), WARM_UP_TIMEOUT_MS\)/)
  })

  it('loads the lazy screens of the given routes and the Markdown features they need', async () => {
    expect(await loadRouteModules(['/courses/python-basics', '/admin/content'])).toBe(2)
    expect(await warmUp({ routes: ['/courses/python-basics'], markdown: ['```python\nprint(1)\n```'], modules: [() => import('../src/glossaryHighlight.js')] })).toBe(2)
    const { isReady } = await import('../src/markdown')
    expect(isReady('```python\nprint(1)\n```')).toBe(true)
  })

  it('refuses a route that does not exist instead of warming nothing', async () => {
    await expect(loadRouteModules(['/no/such/screen'])).rejects.toThrow('warmUp: no route for /no/such/screen')
  })
})
