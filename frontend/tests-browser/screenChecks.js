// Contrôles de mise en page communs aux matrices de la charte v2 (stories #150, #151), dans un vrai navigateur.

/** Vrai si un ancêtre (jusqu'à `root`) défile horizontalement (bloc de code, tableau) : débordement voulu. */
export function insideHorizontalScroller(el, root) {
  for (let p = el.parentElement; p && p !== root; p = p.parentElement) {
    const overflow = getComputedStyle(p).overflowX
    if (overflow === 'auto' || overflow === 'scroll') return true
  }
  return false
}

/** Libellés coupés ou débordants : scrollWidth > clientWidth (hors zone qui défile, comme un bloc de code). */
export function clippedTexts(root) {
  const selector = 'button, a, label, legend, h1, h2, h3, p, li, .ui-badge, [data-test="step-status"], [data-test="course-status"], [role="img"]'
  const out = []
  for (const el of root.querySelectorAll(selector)) {
    if (el.clientWidth === 0 || insideHorizontalScroller(el, root) || el.matches('pre, pre *')) continue
    const overflow = getComputedStyle(el).overflowX
    if (overflow === 'auto' || overflow === 'scroll') continue
    if (el.scrollWidth > el.clientWidth + 1) out.push(`${el.tagName.toLowerCase()}[${el.dataset.test ?? el.className}] « ${el.textContent.trim().slice(0, 50)} »`)
  }
  return out
}

/** Éléments visibles qui sortent de l'écran (hors zone qui défile). */
export function offscreen(root) {
  const out = []
  for (const el of root.querySelectorAll('*')) {
    const r = el.getBoundingClientRect()
    if (r.width === 0 || r.height === 0 || insideHorizontalScroller(el, root)) continue
    if (r.right > window.innerWidth + 1 || r.left < -1) out.push(`${el.tagName.toLowerCase()}[${el.dataset.test ?? el.className}]`)
  }
  return out
}

/** Fond réellement peint derrière un élément (premier ancêtre au fond opaque). */
export function backgroundBehind(el) {
  for (let p = el; p; p = p.parentElement) {
    const bg = getComputedStyle(p).backgroundColor
    if (bg && bg !== 'transparent' && !/rgba\(.*,\s*0\)$/.test(bg)) return bg
  }
  return getComputedStyle(document.body).backgroundColor
}
