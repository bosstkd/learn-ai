// Captures de RÉFÉRENCE des écrans (story #120) : e2e/tests/__screenshots__/<groupe>/<nom>-<projet>.png, versionnées.
// - capture absente, ou E2E_UPDATE_SCREENSHOTS=1 : enregistrée (puis relue par un humain avant commit) ;
// - présente : comparée (toHaveScreenshot, tolérance MAX_DIFF_PIXEL_RATIO) SEULEMENT si la machine rend le texte
//   comme celle qui l'a enregistrée (empreinte de rendu dans rendering.json : navigateur, polices mesurées, densité) ;
//   sinon (autre système, autres polices : la CI) la capture du passage est jointe au rapport et le test continue
//   (annotation « capture-not-compared ») : une police différente déplacerait tout le texte sans être une régression.
// E2E_SCREENSHOTS=off : aucune capture.
// Story #123 : un jeu de références PAR ENVIRONNEMENT (E2E_SCREENSHOT_SET : `local` par défaut, `ci` en CI, chacun
// avec son rendering.json) et mode strict (E2E_SCREENSHOTS_STRICT=1, CI) : voir capturePolicy.mjs.
// Story #124 : en mode strict, capture absente => enregistrée puis échec (jeu à committer), plus jamais en silence.
import { expect } from '@playwright/test'
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { captureAction, missingReferenceMessage, pendingAcceptance, referenceSegments, renderingMismatchMessage, screenshotSet } from './capturePolicy.mjs'

export const SCREENSHOTS = join(dirname(fileURLToPath(import.meta.url)), 'tests', '__screenshots__')
export const MAX_DIFF_PIXEL_RATIO = 0.02
const UPDATE = process.env.E2E_UPDATE_SCREENSHOTS === '1'
const OFF = process.env.E2E_SCREENSHOTS === 'off'
const STRICT = process.env.E2E_SCREENSHOTS_STRICT === '1'
/** Jeu de références de cet environnement (story #123). */
export const SCREENSHOT_SET = screenshotSet(process.env.E2E_SCREENSHOT_SET)

/** Empreinte du rendu : version du navigateur, largeur mesurée de textes dans les polices de la charte, densité. */
export async function renderingFingerprint(page) {
  // story #149 : polices de la charte auto-hébergées (titres, code) : mesurées une fois chargées
  const fonts = await page.evaluate(async () => {
    await document.fonts.ready
    const ctx = document.createElement('canvas').getContext('2d')
    const root = getComputedStyle(document.documentElement)
    const sample = 'learn AI — Charte 0123 ẋẋẋ Ŵ'
    return ['--font-family-base', '--font-family-heading', '--font-family-mono'].map((v) => {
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
  const segments = referenceSegments(SCREENSHOT_SET, group)
  const dir = join(SCREENSHOTS, ...segments)
  const fileName = `${name}-${testInfo.project.name}.png`
  const file = join(dir, fileName)
  const renderingFile = join(dir, 'rendering.json')
  const current = await renderingFingerprint(page)
  const recorded = readRendering(renderingFile)
  const options = { mask, fullPage, animations: 'disabled', caret: 'hide' }
  const action = captureAction({ update: UPDATE, referenceExists: existsSync(file), recorded, current, strict: STRICT })
  if (action === 'record' || action === 'record-and-fail') {
    mkdirSync(dirname(file), { recursive: true })
    await page.screenshot({ ...options, path: file })
    writeFileSync(renderingFile, `${JSON.stringify(current, null, 2)}\n`)
    testInfo.annotations.push({ type: 'capture-recorded', description: `${SCREENSHOT_SET}: ${file}` })
    if (action === 'record-and-fail') throw new Error(missingReferenceMessage(SCREENSHOT_SET, [...segments, fileName].join('/')))
    return 'recorded'
  }
  if (action === 'compare') {
    await expect(page).toHaveScreenshot([...segments, fileName], { ...options, maxDiffPixelRatio: MAX_DIFF_PIXEL_RATIO })
    return 'compared'
  }
  await testInfo.attach(fileName, { body: await page.screenshot(options), contentType: 'image/png' })
  if (action === 'fail') throw new Error(renderingMismatchMessage(SCREENSHOT_SET, recorded, current))
  const pending = pendingAcceptance(recorded)
  testInfo.annotations.push({
    type: 'capture-not-compared',
    description: pending ? `${name} : jeu ${SCREENSHOT_SET} en attente d'acceptation (${pending})` : `${name} : rendu différent du jeu ${SCREENSHOT_SET}`
  })
  return 'attached'
}
