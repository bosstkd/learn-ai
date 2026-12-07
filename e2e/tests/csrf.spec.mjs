// Story #122 : aucun jeton CSRF refusé autour de la connexion. Avant, après une déconnexion, le cookie XSRF-TOKEN
// restait lié à la session fermée : la connexion suivante (première écriture) recevait un 403 « X-CSRF-Rejected »
// puis était rejouée par le client (src/services/api.js). Ce scénario enregistre TOUTES les réponses de l'API, de
// la connexion à la reconnexion après déconnexion, en passant par la première écriture, et n'en accepte aucune
// refusée pour jeton CSRF.
import { test, expect } from '@playwright/test'
import { registerAccount, logIn } from '../support.mjs'

test.skip(process.env.E2E_STACK === 'remote', 'needs a fresh account')

test('no CSRF token is rejected around logging in: first write after login, then logging in again after logout',
  async ({ page, request }) => {
    const rejected = []
    page.on('response', (response) => {
      if (response.status() === 403 && response.headers()['x-csrf-rejected']) {
        rejected.push(`${response.request().method()} ${new URL(response.url()).pathname}`)
      }
    })
    const email = await registerAccount(request)
    await logIn(page, email)
    // première écriture après la connexion : langue enregistrée sur le compte (PATCH /api/me/locale)
    const saved = page.waitForResponse((r) => r.url().includes('api/me/locale') && r.request().method() === 'PATCH')
    await page.locator('[data-test="language-fr"]').click()
    expect((await saved).status()).toBe(200)

    // déconnexion puis reconnexion dans le même navigateur
    const loggedOut = page.waitForResponse((r) => r.url().includes('api/auth/logout'))
    await page.locator('[data-test="logout"]').click()
    expect((await loggedOut).status()).toBe(204)
    await logIn(page, email)
    expect(rejected).toEqual([])
  })
