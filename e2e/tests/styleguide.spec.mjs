// Story #119 : page de référence de la charte (/styleguide, environnements de test seulement : build STYLEGUIDE=true
// des piles e2e) dans un vrai Chromium, projets desktop (1280 px) et mobile (375 px) :
// - axe-core (WCAG 2.0/2.1 A et AA) : AUCUNE violation, contraste compris, en anglais et en français, en thème clair
//   et en thème sombre (story #149, ?theme=light|dark) ;
// - pseudo-langue allongée de 40 % : libellés passés à la ligne, sans troncature, sans chevauchement, sans défilement
//   horizontal ;
// - focus clavier visible sur chaque élément interactif atteint par Tab ;
// - zones tactiles des boutons >= 44 x 44 px (mobile).
import { test, expect } from '@playwright/test'
import AxeBuilder from '@axe-core/playwright'

const REMOTE = process.env.E2E_STACK === 'remote'
test.skip(REMOTE, 'page /styleguide absente des builds de production (STYLEGUIDE=false)')

const WCAG_AA = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']

/** Ouvre la page de référence dans une langue (en | fr | pseudo) et attend son rendu. */
async function openStyleguide(page, lang, theme = 'light') {
  await page.goto(`styleguide?lang=${lang}&theme=${theme}`)
  await expect(page.locator('html')).toHaveAttribute('data-theme', theme)
  const title = page.locator('[data-test="styleguide-title"]')
  await expect(title).toBeVisible()
  const expected = { en: 'Style guide', fr: 'Charte graphique' }[lang]
  if (expected) await expect(title).toHaveText(expected)
  else await expect(title).toHaveText(/^⟦.*⟧$/)
  await expect(page.locator('html')).toHaveAttribute('lang', { en: 'en', fr: 'fr', pseudo: 'en-XA' }[lang])
}

for (const theme of ['light', 'dark']) for (const lang of ['en', 'fr']) {
  test(`style guide (${lang}, ${theme} theme): no WCAG AA violation, colour contrast included (axe-core)`, async ({ page }) => {
    await page.emulateMedia({ reducedMotion: 'reduce' }) // animations d'apparition terminées avant l'analyse
    await openStyleguide(page, lang, theme)
    const results = await new AxeBuilder({ page }).withTags(WCAG_AA).analyze()
    const summary = results.violations.map((v) => `${v.id}: ${v.nodes.map((n) => `${n.target.join(' ')} — ${n.failureSummary}`).join(' | ')}`)
    expect(summary, 'violations axe-core').toEqual([])
    // la règle de contraste a bien été évaluée (et non ignorée) sur la page
    expect(results.passes.some((r) => r.id === 'color-contrast')).toBe(true)
  })
}

test('style guide in the pseudo-language (+40%): labels wrap, never truncated nor overlapping, no horizontal scroll', async ({ page }) => {
  await openStyleguide(page, 'pseudo')
  const report = await page.evaluate(() => {
    const width = document.documentElement.clientWidth
    const problems = []
    const name = (el) => `${el.tagName.toLowerCase()}${el.dataset.test ? `[data-test=${el.dataset.test}]` : ''}.${[...el.classList].join('.')} "${el.textContent.trim().slice(0, 40)}"`
    if (document.documentElement.scrollWidth > width) problems.push(`page scrolls horizontally: ${document.documentElement.scrollWidth} > ${width}`)
    // libellés : ni coupés (contenu plus large ou plus haut que la boîte), ni hors de l'écran, ni avec points de suspension
    const LABELS = '.ui-button, .ui-badge, .ui-badge-label, .ui-nav-link, .ui-field-label, .ui-field-hint, .ui-field-error, '
      + '.ui-progress-label, .ui-progress-value, .ui-alert-title, .ui-alert-message, .ui-card-title, .ui-card-body, '
      + '.ui-header-brand, .ui-header-status, h1, h2, h3, dt, dd, p, label, .topbar > *, .language-option, .styleguide-toc a'
    const labels = [...document.querySelectorAll(LABELS)].filter((el) => el.getClientRects().length && getComputedStyle(el).display !== 'inline')
    for (const el of labels) {
      const style = getComputedStyle(el)
      if (el.scrollWidth > el.clientWidth + 1) problems.push(`overflows its box horizontally: ${name(el)}`)
      if (style.overflowY !== 'visible' && el.scrollHeight > el.clientHeight + 1) problems.push(`cut vertically: ${name(el)}`)
      if (style.textOverflow === 'ellipsis') problems.push(`ellipsis: ${name(el)}`)
      const rect = el.getBoundingClientRect()
      if (rect.left < -1 || rect.right > width + 1) problems.push(`outside the screen: ${name(el)} (${Math.round(rect.left)}..${Math.round(rect.right)})`)
    }
    // voisins d'une même rangée (boutons, badges, liens, blocs) : aucune intersection
    const ROWS = '.styleguide-row, .styleguide-languages, .ui-nav-list, .ui-header-bar, .ui-header-actions, .topbar, '
      + '.topbar-nav, .styleguide-states, .styleguide-grid, .ui-alert, .ui-alert-actions, .ui-badge, .ui-card-footer, '
      + '.ui-progress-header, .styleguide-toc ul, .language-switcher, .styleguide-swatches'
    let pairs = 0
    for (const row of document.querySelectorAll(ROWS)) {
      const children = [...row.children].filter((c) => c.getClientRects().length && getComputedStyle(c).position !== 'absolute')
      for (let i = 0; i < children.length; i++) {
        for (let j = i + 1; j < children.length; j++) {
          const a = children[i].getBoundingClientRect()
          const b = children[j].getBoundingClientRect()
          const overlapX = Math.min(a.right, b.right) - Math.max(a.left, b.left)
          const overlapY = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top)
          pairs++
          if (overlapX > 1 && overlapY > 1) problems.push(`overlap in ${name(row)}: ${name(children[i])} / ${name(children[j])}`)
        }
      }
    }
    return { problems, labels: labels.length, pairs }
  })
  expect(report.problems).toEqual([])
  expect(report.labels).toBeGreaterThan(100)
  expect(report.pairs).toBeGreaterThan(50)
  // les libellés sont bien allongés d'au moins 40 % (par rapport à l'anglais) et passent à la ligne
  const start = page.locator('[data-test="sg-button-primary"]')
  expect((await start.textContent()).trim().length).toBeGreaterThanOrEqual(Math.ceil('Start the course'.length * 1.4))
  const nav = page.locator('[data-test="sg-section-nav"]')
  await expect(nav).toContainText('ẋẋẋẋẋ')
})

for (const theme of ['light', 'dark']) test(`style guide (${theme} theme): keyboard focus is visible on every interactive element`, async ({ page }) => {
  await openStyleguide(page, 'en', theme)
  await page.locator('body').click({ position: { x: 1, y: 1 } })
  const seen = []
  const invisible = []
  for (let i = 0; i < 500; i++) {
    await page.keyboard.press('Tab')
    const focused = await page.evaluate(() => {
      const el = document.activeElement
      if (!el || el === document.body) return null
      const visible = (node) => {
        if (!node) return false
        const s = getComputedStyle(node)
        const outline = s.outlineStyle !== 'none' && parseFloat(s.outlineWidth) > 0 && !/rgba\(\d+, \d+, \d+, 0\)|transparent/.test(s.outlineColor)
        return outline || (s.boxShadow && s.boxShadow !== 'none')
      }
      const key = `${el.tagName.toLowerCase()}.${[...el.classList].join('.')}#${el.id}|${el.textContent.trim().slice(0, 30)}|${el.getAttribute('aria-label') ?? ''}`
      return {
        key,
        id: el.dataset.focusProbe ?? (el.dataset.focusProbe = String(Math.random())),
        focusVisible: el.matches(':focus-visible'),
        indicator: visible(el) || visible(el.closest('.ui-card--link'))
      }
    })
    if (!focused) continue
    if (seen.includes(focused.id)) break
    seen.push(focused.id)
    if (!focused.focusVisible || !focused.indicator) invisible.push(focused.key)
  }
  expect(invisible).toEqual([])
  // tous les éléments interactifs activés de la page sont atteints au clavier
  const interactive = await page.locator('a[href], button:not([disabled]), input:not([disabled]), textarea:not([disabled])').count()
  expect(seen.length).toBe(interactive)
})

test('style guide: touch areas of buttons and links are at least 44 x 44 px', async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== 'mobile', 'zones tactiles : mesurées sur mobile (375 px)')
  await openStyleguide(page, 'en')
  const small = await page.evaluate(() => [...document.querySelectorAll('.ui-button, .ui-badge-remove, .ui-alert-dismiss, .ui-nav-link, .ui-header-brand, .language-option, .theme-option, .styleguide-toc a')]
    .filter((el) => el.getClientRects().length)
    .map((el) => ({ el: `${[...el.classList].join('.')} "${el.textContent.trim()}"`, box: el.getBoundingClientRect() }))
    .filter(({ box }) => box.width < 44 - 0.5 || box.height < 44 - 0.5)
    .map(({ el, box }) => `${el}: ${Math.round(box.width)}x${Math.round(box.height)}`))
  expect(small).toEqual([])
})
