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
import { execSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { median } from '../stats.mjs'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '../..')
const LOGS_CMD = process.env.E2E_LOGS_CMD
  ?? 'docker compose -f docker-compose.yml -f e2e/docker-compose.e2e.yml logs --no-color backend'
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
const PASSWORD = 'e2e-password-' + Date.now()
// Recette de livraison (E2E_STACK=remote, scripts/e2e.sh) : application DÉJÀ déployée (E2E_BASE_URL), compte actif
// existant fourni par l'opérateur (E2E_EMAIL/E2E_PASSWORD, jamais écrits dans le dépôt) ; seul le test de copie
// tourne (pas de journal du backend pour lire un lien de vérification, pas de roadmap de 100 modules).
const REMOTE = process.env.E2E_STACK === 'remote'

/** Preuve de travail d'inscription (comme le navigateur) : SHA-256(challenge:nonce) avec `difficulty` bits à zéro. */
function solve(challenge, difficulty) {
  for (let nonce = 0; ; nonce++) {
    const hash = createHash('sha256').update(`${challenge}:${nonce}`).digest()
    let bits = 0
    for (const byte of hash) {
      if (byte === 0) { bits += 8; continue }
      bits += Math.clz32(byte) - 24
      break
    }
    if (bits >= difficulty) return String(nonce)
  }
}

/** Jeton du lien de vérification écrit dans le journal du backend (MAIL_HOST vide). */
function verificationToken(email) {
  for (let attempt = 0; attempt < 20; attempt++) {
    const logs = execSync(LOGS_CMD, { cwd: ROOT, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 })
    const line = logs.split('\n').reverse().find((l) => l.includes(email) && l.includes('token='))
    const token = line && /token=([A-Za-z0-9_-]+)/.exec(line)?.[1]
    if (token) return token
    execSync('sleep 0.5')
  }
  throw new Error(`verification link for ${email} not found in the backend logs`)
}

/** Compte actif créé par l'API (inscription avec preuve de travail puis vérification de l'email). */
async function registerAccount(request) {
  const email = `e2e-${Date.now()}-${Math.floor(Math.random() * 1e6)}@example.com`
  // Jeton CSRF exigé sur toute requête POST : cookie XSRF-TOKEN (conservé par le contexte) + en-tête X-XSRF-TOKEN.
  const csrf = await (await request.get('api/auth/csrf')).json()
  const headers = { [csrf.headerName]: csrf.token }
  const { challenge, difficulty } = await (await request.get('api/auth/register-challenge')).json()
  const proof = { challenge, nonce: solve(challenge, difficulty) }
  const register = await request.post('api/auth/register', { data: { email, password: PASSWORD, proof }, headers })
  expect(register.status()).toBe(201)
  const verify = await request.post('api/auth/verify-email', { data: { token: verificationToken(email) }, headers })
  expect(verify.ok()).toBeTruthy()
  return email
}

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
  async ({ browser, request, baseURL }) => {
    test.skip(REMOTE, 'mesure sur la pile de test uniquement (roadmap de 100 modules)')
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
  async ({ browser, request, baseURL }) => {
    const email = REMOTE ? process.env.E2E_EMAIL : await registerAccount(request)
    const password = REMOTE ? process.env.E2E_PASSWORD : PASSWORD
    const context = await browser.newContext({ baseURL, ignoreHTTPSErrors: true })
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
