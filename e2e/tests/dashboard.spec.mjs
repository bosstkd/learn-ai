// Critère « tableau de bord en moins de 2 s avec 100 modules » mesuré dans un vrai navigateur (Chromium) relié au
// backend et à un vrai MongoDB : pile Docker (Nginx HTTPS, CI) ou pile locale sans Docker (scripts/e2e.sh).
//
// Mesure représentative d'un client DISTANT et stable sur une machine chargée :
// - réseau d'un client distant simulé par Chromium (CDP Network.emulateNetworkConditions) : latence ajoutée à
//   chaque requête et débit limité (E2E_LATENCY_MS, E2E_DOWNLOAD_KBPS, E2E_UPLOAD_KBPS) ;
// - chaque mesure dans un contexte neuf (cache HTTP vide, comme une première visite) ;
// - E2E_WARMUP mesure(s) d'échauffement écartée(s) (JIT, caches du backend), puis E2E_RUNS mesures : c'est la
//   MÉDIANE qui doit rester sous 2 s (une mesure isolée ralentie par un runner chargé ne fait pas échouer).
import { test, expect } from '@playwright/test'
import { median } from '../stats.mjs'
import { PASSWORD, registerAccount } from '../support.mjs'

const MODULES = 100
const MAX_MS = 2000
const RUNS = Number(process.env.E2E_RUNS ?? 5)
const WARMUP = Number(process.env.E2E_WARMUP ?? 1)
// Profil réseau par défaut : client distant correct (fibre/4G lointaine) = 80 ms de latence, 10/5 Mbit/s.
const NETWORK = {
  latencyMs: Number(process.env.E2E_LATENCY_MS ?? 80),
  downloadKbps: Number(process.env.E2E_DOWNLOAD_KBPS ?? 10_000),
  uploadKbps: Number(process.env.E2E_UPLOAD_KBPS ?? 5_000)
}
// Recette de livraison (E2E_STACK=remote, scripts/e2e.sh) : application DÉJÀ déployée (E2E_BASE_URL), compte actif
// existant fourni par l'opérateur (E2E_EMAIL/E2E_PASSWORD, jamais écrits dans le dépôt) ; seul le test de copie
// tourne (pas de journal du backend pour lire un lien de vérification, pas de roadmap de 100 modules).
const REMOTE = process.env.E2E_STACK === 'remote'
/** Projet Playwright 1280 px (playwright.config.mjs) ; le projet « mobile » (375 px) couvre le sélecteur de langue. */
const DESKTOP = 'desktop'

/** Une mesure : nouveau contexte (cache vide), réseau distant simulé, connexion puis 100 modules affichés. */
async function measure(browser, baseURL, email) {
  const context = await browser.newContext({ baseURL, ignoreHTTPSErrors: true })
  try {
    const page = await context.newPage()
    const cdp = await context.newCDPSession(page)
    await cdp.send('Network.enable')
    await cdp.send('Network.emulateNetworkConditions', {
      offline: false,
      latency: NETWORK.latencyMs,
      downloadThroughput: (NETWORK.downloadKbps * 1000) / 8,
      uploadThroughput: (NETWORK.uploadKbps * 1000) / 8
    })
    await page.goto('login')
    await page.locator('[data-test="email"]').fill(email)
    await page.locator('[data-test="password"]').fill(PASSWORD)

    const start = Date.now()
    await page.locator('[data-test="submit"]').click()
    // Page d'accueil = tableau de bord (story #29), calculé sur les 100 modules de la roadmap.
    await expect(page.locator('[data-test="dashboard-courses-count"]')).toHaveText(/^\d+ \/ [1-9]\d*$/, { timeout: 15_000 })
    const elapsed = Date.now() - start
    await expect(page).toHaveURL(/\/dashboard$/)
    await page.locator('[data-test="nav-roadmap"]').click()
    await expect(page.locator('[data-test="course-status"]')).toHaveCount(MODULES, { timeout: 15_000 })
    return elapsed
  } finally {
    await context.close()
  }
}

test('login then dashboard with 100 modules in under 2 seconds for a remote client (median, real MongoDB)',
  async ({ browser, request, baseURL }, testInfo) => {
    test.skip(REMOTE, 'mesure sur la pile de test uniquement (roadmap de 100 modules)')
    test.skip(testInfo.project.name !== DESKTOP, 'mesure faite une fois, sur le projet desktop')
    test.setTimeout(60_000 + (RUNS + WARMUP) * 20_000)
    const email = await registerAccount(request)

    const timings = []
    for (let run = 0; run < WARMUP + RUNS; run++) {
      const elapsed = await measure(browser, baseURL, email)
      if (run >= WARMUP) timings.push(elapsed)
      console.log(`${run < WARMUP ? 'warm-up' : `run ${run - WARMUP + 1}/${RUNS}`}: ${elapsed} ms`)
    }
    const result = median(timings)
    console.log(`dashboard with ${MODULES} modules, remote client (${NETWORK.latencyMs} ms, ` +
      `${NETWORK.downloadKbps}/${NETWORK.uploadKbps} kbit/s): median ${result} ms over ${RUNS} runs ` +
      `(min ${Math.min(...timings)}, max ${Math.max(...timings)})`)
    expect(result).toBeLessThan(MAX_MS)
  })

/**
 * Région aria-live du premier bloc de code telle que l'expose l'ARBRE D'ACCESSIBILITÉ de Chromium (CDP), c'est-à-dire
 * ce que le navigateur transmet aux lecteurs d'écran (NVDA, JAWS, VoiceOver lisent cet arbre via les API
 * d'accessibilité du système) : rôle, propriétés live/atomic, texte exposé (nœuds StaticText de la région).
 */
async function liveRegionInAccessibilityTree(cdp) {
  const { root } = await cdp.send('DOM.getDocument', { depth: 0 })
  const { nodeId } = await cdp.send('DOM.querySelector', { nodeId: root.nodeId, selector: '[data-test="code-copy-status"]' })
  const { nodes } = await cdp.send('Accessibility.getPartialAXTree', { nodeId, fetchRelatives: false })
  const region = nodes[0]
  const property = (name) => region.properties?.find((p) => p.name === name)?.value?.value
  const { nodes: texts } = await cdp.send('Accessibility.queryAXTree', { nodeId, role: 'StaticText' })
  return {
    role: region.role?.value,
    ignored: region.ignored,
    live: property('live'),
    atomic: property('atomic'),
    text: texts.map((t) => t.name?.value ?? '').join('')
  }
}

// Copie d'un exemple de code dans un VRAI navigateur (Chromium) : vrai clic sur le bouton « Copy » d'un cours
// rédigé, vraie API Clipboard (permissions accordées au contexte), puis relecture du presse-papiers.
test('the Copy button of a course code example puts the raw code in the real clipboard',
  async ({ browser, request, baseURL }, testInfo) => {
    // Story #120 : aux DEUX tailles (projets desktop 1280 px et mobile 375 px tactile) sur les écrans refondus.
    const { viewport, isMobile, hasTouch } = testInfo.project.use
    const email = REMOTE ? process.env.E2E_EMAIL : await registerAccount(request)
    const password = REMOTE ? process.env.E2E_PASSWORD : PASSWORD
    const context = await browser.newContext({ baseURL, ignoreHTTPSErrors: true, viewport, isMobile, hasTouch })
    try {
      await context.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: new URL(baseURL).origin })
      const page = await context.newPage()
      // Horloge de la page contrôlée (story #109) : la réannonce est observée ENTRE l'effacement de la région et sa
      // réécriture (100 ms), sans dépendre de la vitesse de la machine ni du réseau de la recette.
      await page.clock.install()
      await page.goto('login')
      await page.locator('[data-test="email"]').fill(email)
      await page.locator('[data-test="password"]').fill(password)
      await page.locator('[data-test="submit"]').click()
      await expect(page).toHaveURL(/\/dashboard$/)

      await page.goto('courses/python-basics?section=1')
      const block = page.locator('[data-test="code-block"]').first()
      const button = block.locator('[data-test="code-copy"]')
      await expect(button).toHaveText('Copy', { timeout: 15_000 })
      const expected = await block.locator('pre code').textContent()
      expect(expected.trim().length).toBeGreaterThan(0)

      await page.evaluate(() => navigator.clipboard.writeText('nothing copied yet'))
      await expect(button).toHaveAttribute('aria-label', 'Copy code')
      const status = block.locator('[data-test="code-copy-status"]')
      await expect(status).toHaveAttribute('aria-live', 'polite')
      const cdp = await context.newCDPSession(page)
      await cdp.send('Accessibility.enable')
      // arbre d'accessibilité : région de statut polie et atomique, vide avant toute copie
      expect(await liveRegionInAccessibilityTree(cdp))
        .toEqual({ role: 'status', ignored: false, live: 'polite', atomic: true, text: '' })
      // temps de la page figé : les messages restent affichés tant que le test ne fait pas avancer l'horloge
      await page.clock.pauseAt(await page.evaluate(() => Date.now() + 1000))
      await button.click()
      await expect(status).toHaveText('Copied!')
      await expect(status).toHaveAttribute('data-state', 'copied')
      await expect.poll(async () => (await liveRegionInAccessibilityTree(cdp)).text).toBe('Copied!')
      // seconde copie d'affilée (story #108) : région vidée puis réécrite => annoncée de nouveau
      await status.evaluate((region) => {
        window.__learnaiAnnounced = []
        new MutationObserver(() => window.__learnaiAnnounced.push(region.textContent))
          .observe(region, { childList: true, characterData: true, subtree: true })
      })
      await button.click()
      // 1) région VIDÉE : plus aucun texte exposé aux lecteurs d'écran (arbre d'accessibilité, pas seulement le DOM)
      await expect(status).toHaveText('')
      await expect.poll(() => liveRegionInAccessibilityTree(cdp))
        .toEqual({ role: 'status', ignored: false, live: 'polite', atomic: true, text: '' })
      // 2) 100 ms plus tard : message RÉÉCRIT, de nouveau exposé dans la même région live
      await page.clock.runFor(100)
      await expect(status).toHaveText('Copied!')
      await expect.poll(() => liveRegionInAccessibilityTree(cdp))
        .toEqual({ role: 'status', ignored: false, live: 'polite', atomic: true, text: 'Copied!' })
      expect(await page.evaluate(() => window.__learnaiAnnounced.filter((t, i, all) => t !== all[i - 1])))
        .toEqual(['', 'Copied!'])
      expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(expected)
      // message effacé après 2 s, le bouton garde son libellé
      await page.clock.runFor(2000)
      await expect(status).toHaveText('')
      expect((await liveRegionInAccessibilityTree(cdp)).text).toBe('')
      await expect(button).toHaveText('Copy')
    } finally {
      await context.close()
    }
  })
