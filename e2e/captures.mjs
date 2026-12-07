// Captures de RÉFÉRENCE des écrans (story #120) : e2e/tests/__screenshots__/<groupe>/<nom>-<projet>.png, versionnées.
// - capture absente, ou E2E_UPDATE_SCREENSHOTS=1 : enregistrée (puis relue par un humain avant commit) ;
// - présente : comparée (toHaveScreenshot, tolérance MAX_DIFF_PIXEL_RATIO) SEULEMENT si la machine rend le texte
//   comme celle qui l'a enregistrée (empreinte de rendu dans rendering.json : navigateur, polices mesurées, densité) ;
//   sinon (autre système, autres polices : la CI) la capture du passage est jointe au rapport et le test continue
//   (annotation « capture-not-compared ») : une police différente déplacerait tout le texte sans être une régression.
// E2E_SCREENSHOTS=off : aucune capture.
import { expect } from '@playwright/test'
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

export const SCREENSHOTS = join(dirname(fileURLToPath(import.meta.url)), 'tests', '__screenshots__')
export const MAX_DIFF_PIXEL_RATIO = 0.02
const UPDATE = process.env.E2E_UPDATE_SCREENSHOTS === '1'
const OFF = process.env.E2E_SCREENSHOTS === 'off'

/** Empreinte du rendu : version du navigateur, largeur mesurée de textes dans les polices de la charte, densité. */
export async function renderingFingerprint(page) {
  const fonts = await page.evaluate(() => {
    const ctx = document.createElement('canvas').getContext('2d')
    const root = getComputedStyle(document.documentElement)
    const sample = 'learn AI — Charte 0123 ẋẋẋ Ŵ'
    return ['--font-family-base', '--font-family-mono'].map((v) => {
      ctx.font = `16px ${root.getPropertyValue(v).trim() || 'sans-serif'}`
      return Math.round(ctx.measureText(sample).width * 100) / 100
    }).concat(window.devicePixelRatio)
  })
  return { browser: page.context().browser()?.version() ?? 'unknown', fonts }
}

function readRendering(file) {
  return existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : null
}

/** Capture de référence `name` (groupe `group`) du projet courant ; voir l'en-tête pour la politique. */
export async function captureScreen(page, testInfo, name, { group = 'charter', mask = [], fullPage = true } = {}) {
  if (OFF) return 'off'
  const dir = join(SCREENSHOTS, group)
  const file = join(dir, `${name}-${testInfo.project.name}.png`)
  const renderingFile = join(dir, 'rendering.json')
  const current = await renderingFingerprint(page)
  const options = { mask, fullPage, animations: 'disabled', caret: 'hide' }
  if (UPDATE || !existsSync(file)) {
    mkdirSync(dirname(file), { recursive: true })
    await page.screenshot({ ...options, path: file })
    writeFileSync(renderingFile, `${JSON.stringify(current, null, 2)}\n`)
    testInfo.annotations.push({ type: 'capture-recorded', description: file })
    return 'recorded'
  }
  const recorded = readRendering(renderingFile)
  if (recorded && JSON.stringify(recorded) === JSON.stringify(current)) {
    await expect(page).toHaveScreenshot([group, `${name}-${testInfo.project.name}.png`], { ...options, maxDiffPixelRatio: MAX_DIFF_PIXEL_RATIO })
    return 'compared'
  }
  await testInfo.attach(`${name}-${testInfo.project.name}.png`, { body: await page.screenshot(options), contentType: 'image/png' })
  testInfo.annotations.push({ type: 'capture-not-compared', description: `${name} : rendu différent de la machine de référence` })
  return 'attached'
}
