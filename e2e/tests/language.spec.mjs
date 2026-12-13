// Story #116 : sélecteur de langue « FR | EN » dans un vrai navigateur (Chromium), projets desktop (1280 px) et
// mobile (375 px) : place dans l'en-tête, clavier, nom annoncé (arbre d'accessibilité), aucun rechargement, focus
// conservé, état de la page conservé (position dans la leçon, réponses d'examen), mémoire locale du visiteur,
// enregistrement sur le compte retrouvé sur un AUTRE navigateur (deux contextes), échec simulé puis relance.
import { test, expect } from '@playwright/test'
import { logIn, registerAccount } from '../support.mjs'

const REMOTE = process.env.E2E_STACK === 'remote'
const COURSE = 'python-basics'

test.skip(REMOTE, 'scénarios de la pile de test (comptes créés par l\'API, journal du backend)')

const switcher = (page) => page.locator('[data-test="language-switcher"]')
const option = (page, code) => page.locator(`[data-test="language-${code}"]`)

/** Marque posée dans la page : elle disparaît si la page est rechargée. */
async function markPage(page) {
  await page.evaluate(() => { window.__learnaiNotReloaded = true })
}

async function expectNotReloaded(page) {
  expect(await page.evaluate(() => window.__learnaiNotReloaded === true)).toBe(true)
}

test('the FR | EN switcher sits at the top right of the header, works with the keyboard and keeps the focus',
  async ({ page }, testInfo) => {
    for (const path of ['register', 'login']) {
      await page.goto(path)
      const header = await page.locator('header').boundingBox()
      const box = await switcher(page).boundingBox()
      const viewport = page.viewportSize()
      expect(viewport.width).toBe(testInfo.project.name === 'mobile' ? 375 : 1280)
      // dans l'en-tête (pas dans un menu replié), en haut à droite, entièrement visible
      expect(box.y).toBeGreaterThanOrEqual(header.y)
      expect(box.y + box.height).toBeLessThanOrEqual(header.y + header.height + 0.5)
      expect(box.x + box.width).toBeLessThanOrEqual(viewport.width)
      expect(box.x + box.width).toBeGreaterThan(viewport.width - 48)
      expect(box.y - header.y).toBeLessThan(16) // première ligne de l'en-tête (padding de la barre)
      await expect(switcher(page)).toHaveText('FR|EN')
      await expect(switcher(page).locator('img')).toHaveCount(0)
    }

    // nom annoncé par les lecteurs d'écran = nom accessible du groupe (arbre d'accessibilité de Chromium)
    await expect(page.getByRole('group', { name: 'Language: English' })).toBeVisible()
    await page.locator('[data-test="email"]').fill('kept@example.com')
    await markPage(page)

    // Tab depuis le haut de la page : story #149, la bascule de thème (3 boutons) précède « FR » ; Entrée l'active
    // point de départ de la navigation au clavier : la marque (non focalisable) en haut à gauche
    await page.locator('header .brand').click()
    for (const theme of ['system', 'light', 'dark']) {
      await page.keyboard.press('Tab')
      await expect(page.locator(`[data-test="theme-${theme}"]`)).toBeFocused()
    }
    await page.keyboard.press('Tab')
    await expect(option(page, 'fr')).toBeFocused()
    await page.keyboard.press('Enter')
    await expect(page.locator('html')).toHaveAttribute('lang', 'fr')
    await expect(page.getByRole('group', { name: 'Langue : Français' })).toBeVisible()
    await expect(page.locator('h1')).toHaveText('Connexion')
    await expect(option(page, 'fr')).toBeFocused()
    await expect(option(page, 'fr')).toHaveAttribute('aria-pressed', 'true')

    // Tab vers « EN », Espace l'active
    await page.keyboard.press('Tab')
    await expect(option(page, 'en')).toBeFocused()
    await page.keyboard.press('Space')
    await expect(page.locator('html')).toHaveAttribute('lang', 'en')
    await expect(page.getByRole('group', { name: 'Language: English' })).toBeVisible()
    await expect(option(page, 'en')).toBeFocused()

    // ni rechargement ni perte de saisie
    await expectNotReloaded(page)
    await expect(page.locator('[data-test="email"]')).toHaveValue('kept@example.com')
  })

test('a visitor gets the browser language first, then finds their own choice again after closing the browser',
  async ({ browser, baseURL }) => {
    const french = await browser.newContext({ baseURL, ignoreHTTPSErrors: true, locale: 'fr-FR' })
    const frenchPage = await french.newPage()
    await frenchPage.goto('login')
    await expect(frenchPage.locator('html')).toHaveAttribute('lang', 'fr')
    await expect(frenchPage.locator('h1')).toHaveText('Connexion')
    await french.close()

    const first = await browser.newContext({ baseURL, ignoreHTTPSErrors: true, locale: 'en-GB' })
    const page = await first.newPage()
    await page.goto('login')
    await expect(page.locator('h1')).toHaveText('Log in')
    await option(page, 'fr').click()
    await expect(page.locator('h1')).toHaveText('Connexion')
    const saved = await first.storageState()
    await first.close()

    // navigateur rouvert : même profil de navigateur (stockage local conservé), langue anglaise du navigateur
    const reopened = await browser.newContext({ baseURL, ignoreHTTPSErrors: true, locale: 'en-GB', storageState: saved })
    const again = await reopened.newPage()
    await again.goto('register')
    await expect(again.locator('html')).toHaveAttribute('lang', 'fr')
    await expect(again.locator('h1')).toHaveText('Créez votre compte')
    await reopened.close()
  })

test('the language chosen by a logged-in user is saved on the account and applied on another browser',
  async ({ browser, baseURL, request }) => {
    const email = await registerAccount(request)
    const laptop = await browser.newContext({ baseURL, ignoreHTTPSErrors: true, locale: 'en-US' })
    const page = await laptop.newPage()
    await logIn(page, email)
    const saved = page.waitForResponse((r) => r.url().endsWith('/api/me/locale') && r.request().method() === 'PATCH')
    await option(page, 'fr').click()
    expect((await saved).status()).toBe(200)
    await expect(page.locator('[data-test="nav-dashboard"]')).toHaveText('Tableau de bord')
    await expect(page.locator('[data-test="language-save-failed"]')).toHaveCount(0)

    // autre navigateur (autre contexte, navigateur en anglais, aucun choix local) : la langue du compte s'applique
    const phone = await browser.newContext({ baseURL, ignoreHTTPSErrors: true, locale: 'en-US' })
    const other = await phone.newPage()
    await logIn(other, email)
    await expect(other.locator('html')).toHaveAttribute('lang', 'fr')
    await expect(other.locator('[data-test="nav-dashboard"]')).toHaveText('Tableau de bord')
    // message écrit dans la langue que lisait l'utilisateur (anglais), avec le lien « Change »
    await expect(other.locator('[data-test="language-account-applied"]'))
      .toHaveText('Your account language was applied: Français. Change')
    await laptop.close()
    await phone.close()
  })

test('if saving the language fails, the local choice is kept and Retry saves it again', async ({ page, request }) => {
  const email = await registerAccount(request)
  await logIn(page, email)
  await page.route('**/api/me/locale', (route) => route.fulfill({
    status: 503, contentType: 'application/json', body: JSON.stringify({ message: 'Unavailable', errors: {} })
  }))
  await option(page, 'fr').click()
  const banner = page.locator('[data-test="language-save-failed"]')
  await expect(banner).toHaveText('Langue non enregistrée sur votre compte. Réessayer')
  await expect(page.locator('html')).toHaveAttribute('lang', 'fr')
  expect(await page.evaluate(() => localStorage.getItem('learnai.locale'))).toBe('fr')

  await page.unroute('**/api/me/locale')
  const retried = page.waitForResponse((r) => r.url().endsWith('/api/me/locale') && r.request().method() === 'PATCH')
  await page.locator('[data-test="language-save-retry"]').click()
  expect((await retried).status()).toBe(200)
  await expect(banner).toHaveCount(0)
})

test('changing the language keeps the position in the lesson and the exam answers typed so far',
  async ({ page, request }) => {
    const email = await registerAccount(request)
    await logIn(page, email)
    // toutes les sections lues (condition de l'examen), par l'API, depuis la page (cookie de session et jeton CSRF
    // lus comme le fait l'application)
    const course = await page.evaluate(async (id) => {
      const cookie = () => decodeURIComponent(document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))?.slice(11) ?? '')
      // comme src/services/api.js : cookie XSRF-TOKEN, et sur 403 « X-CSRF-Rejected » nouveau jeton puis un essai
      const put = (url, body, token) => fetch(url, {
        method: 'PUT', headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': token }, body: JSON.stringify(body)
      })
      const data = await (await fetch(`api/courses/${id}`)).json()
      for (const { order } of data.sections) {
        let read = await put(`api/progress/${id}`, { section: order }, cookie())
        if (read.status === 403 && read.headers.get('X-CSRF-Rejected')) {
          const { token } = await (await fetch('api/auth/csrf')).json()
          read = await put(`api/progress/${id}`, { section: order }, token)
        }
        if (!read.ok) throw new Error(`section ${order}: ${read.status} ${await read.text()}`)
      }
      return data
    }, COURSE)
    expect(course.sections.length).toBeGreaterThan(2)
    // le contenu est livré traduit : après le passage en français, la même section s'affiche dans sa variante FR
    const frenchTitle = await page.evaluate(async (id) => {
      const data = await (await fetch(`api/courses/${id}`, { headers: { 'X-Content-Language': 'fr' } })).json()
      return data.sections[1].title
    }, COURSE)
    expect(frenchTitle).not.toBe(course.sections[1].title)

    await page.goto(`courses/${COURSE}?section=2`)
    const title = page.locator('[data-test="section-title"]')
    await expect(title).toHaveText(course.sections[1].title)
    await page.evaluate(() => window.scrollTo(0, 400))
    await markPage(page)
    await option(page, 'fr').click()
    await expect(page.locator('[data-test="section-position"]')).toContainText(`Section 2 sur ${course.sections.length}`)
    await expect(title).toHaveText(frenchTitle)
    expect(new URL(page.url()).searchParams.get('section')).toBe('2')
    await expect(option(page, 'fr')).toBeFocused()
    await expectNotReloaded(page)

    await page.goto(`courses/${COURSE}/exam`)
    const slide = page.locator('[data-test="exam-slide-1"]')
    await expect(slide).toBeVisible({ timeout: 15_000 })
    const radio = slide.locator('input[type="radio"]').first()
    const typed = slide.locator('input.exam-answer')
    const isChoice = await radio.count() > 0
    if (isChoice) await radio.check()
    else await typed.fill('my answer')
    await markPage(page)

    await option(page, 'en').click()
    await expect(page.locator('html')).toHaveAttribute('lang', 'en')
    await expect(option(page, 'en')).toBeFocused()
    if (isChoice) await expect(radio).toBeChecked()
    else await expect(typed).toHaveValue('my answer')
    await expect(page.locator('[data-test="exam-answered"]')).toContainText('1/')
    await expectNotReloaded(page)
  })
