// Outils communs des scénarios Playwright (e2e/tests/*.spec.mjs) : compte actif créé par l'API comme le ferait un
// apprenant (inscription avec preuve de travail, puis lien de vérification lu dans le journal du backend).
import { expect } from '@playwright/test'
import { execSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const LOGS_CMD = process.env.E2E_LOGS_CMD
  ?? 'docker compose -f docker-compose.yml -f e2e/docker-compose.e2e.yml logs --no-color backend'
export const PASSWORD = 'e2e-password-' + Date.now()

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
export async function registerAccount(request, { email: fixedEmail = null, password = PASSWORD } = {}) {
  // Longueur FIXE (aléa sur 6 chiffres) : l'email s'affiche dans la barre du haut, masquée dans les captures ;
  // une longueur variable la faisait passer sur 1 ou 2 lignes et décalait toute la capture de référence.
  const email = fixedEmail ?? `e2e-${Date.now()}-${String(Math.floor(Math.random() * 1e6)).padStart(6, '0')}@example.com`
  // Jeton CSRF exigé sur toute requête POST : cookie XSRF-TOKEN (conservé par le contexte) + en-tête X-XSRF-TOKEN.
  const csrf = await (await request.get('api/auth/csrf')).json()
  const headers = { [csrf.headerName]: csrf.token }
  const { challenge, difficulty } = await (await request.get('api/auth/register-challenge')).json()
  const proof = { challenge, nonce: solve(challenge, difficulty) }
  const register = await request.post('api/auth/register', { data: { email, password, proof }, headers })
  expect(register.status()).toBe(201)
  const verify = await request.post('api/auth/verify-email', { data: { token: verificationToken(email) }, headers })
  expect(verify.ok()).toBeTruthy()
  return email
}

/** Connexion par l'écran de connexion (sélecteurs réels de l'interface). */
export async function logIn(page, email, password = PASSWORD) {
  await page.goto('login')
  await page.locator('[data-test="email"]').fill(email)
  await page.locator('[data-test="password"]').fill(password)
  await page.locator('[data-test="submit"]').click()
  await expect(page).toHaveURL(/\/dashboard$/)
}

