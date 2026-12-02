// Critère « tableau de bord en moins de 2 s avec 100 modules » mesuré dans un vrai navigateur (Chromium),
// relié par Nginx (HTTPS) au backend et à un vrai MongoDB (pile docker compose + e2e/docker-compose.e2e.yml).
import { test, expect } from '@playwright/test'
import { execSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '../..')
const LOGS_CMD = process.env.E2E_LOGS_CMD
  ?? 'docker compose -f docker-compose.yml -f e2e/docker-compose.e2e.yml logs --no-color backend'
const MODULES = 100
const MAX_MS = 2000
const PASSWORD = 'e2e-password-' + Date.now()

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

test('login then dashboard with 100 modules in under 2 seconds (real browser, real MongoDB)', async ({ page, request }) => {
  const email = `e2e-${Date.now()}@example.com`
  // Jeton CSRF exigé sur toute requête POST : cookie XSRF-TOKEN (conservé par le contexte) + en-tête X-XSRF-TOKEN.
  const csrf = await (await request.get('api/auth/csrf')).json()
  const headers = { [csrf.headerName]: csrf.token }
  const { challenge, difficulty } = await (await request.get('api/auth/register-challenge')).json()
  const proof = { challenge, nonce: solve(challenge, difficulty) }
  const register = await request.post('api/auth/register', { data: { email, password: PASSWORD, proof }, headers })
  expect(register.status()).toBe(201)
  const verify = await request.post('api/auth/verify-email', { data: { token: verificationToken(email) }, headers })
  expect(verify.ok()).toBeTruthy()

  await page.goto('login')
  await page.locator('[data-test="email"]').fill(email)
  await page.locator('[data-test="password"]').fill(PASSWORD)

  const start = Date.now()
  await page.locator('[data-test="submit"]').click()
  await expect(page.locator('[data-test="course-status"]')).toHaveCount(MODULES, { timeout: 10_000 })
  const elapsed = Date.now() - start

  await expect(page).toHaveURL(/\/roadmap$/)
  console.log(`dashboard with ${MODULES} modules displayed in ${elapsed} ms`)
  expect(elapsed).toBeLessThan(MAX_MS)
})
