/**
 * Story #156 : défilement vers une ANCRE (`/profile#reminders`). Sans `scrollBehavior`, vue-router ne défile pas :
 * le lien ouvrait le profil en haut de page. La page visée est paresseuse et sa section peut apparaître après le
 * montage : l'élément est attendu (MutationObserver) au plus HASH_SCROLL_TIMEOUT_MS. Sans ancre (ou ancre
 * introuvable), rien ne change : aucune autre navigation ne défile (les écrans gèrent leur propre position, ex.
 * reprise de lecture d'un cours).
 */
export const HASH_SCROLL_TIMEOUT_MS = 3000

const HASH_PATTERN = /^#[A-Za-z][\w-]*$/

/** Ancre utilisable comme identifiant d'élément (`#reminders`), sinon null (pur). */
export function hashTarget(hash) {
  return typeof hash === 'string' && HASH_PATTERN.test(hash) ? hash.slice(1) : null
}

/** Élément d'identifiant `id`, attendu au plus `timeout` ms (null s'il n'apparaît pas). */
export function waitForElement(id, { timeout = HASH_SCROLL_TIMEOUT_MS, doc = globalThis.document } = {}) {
  if (!doc) return Promise.resolve(null)
  const found = doc.getElementById(id)
  if (found || typeof MutationObserver === 'undefined') return Promise.resolve(found ?? null)
  return new Promise((resolve) => {
    let timer = null
    const observer = new MutationObserver(() => {
      const el = doc.getElementById(id)
      if (!el) return
      observer.disconnect()
      clearTimeout(timer)
      resolve(el)
    })
    observer.observe(doc.documentElement ?? doc, { childList: true, subtree: true })
    timer = setTimeout(() => {
      observer.disconnect()
      resolve(doc.getElementById(id))
    }, timeout)
  })
}

function prefersReducedMotion() {
  return typeof window !== 'undefined' && typeof window.matchMedia === 'function'
    && window.matchMedia('(prefers-reduced-motion: reduce)').matches
}

/**
 * `scrollBehavior` du routeur : ancre => défilement vers son élément (doux sauf mouvement réduit) une fois
 * présent, avec le focus déplacé sur lui (lecteurs d'écran, clavier) ; sinon `false` (pas de défilement).
 */
export async function scrollBehavior(to) {
  const id = hashTarget(to?.hash)
  if (!id) return false
  const el = await waitForElement(id)
  if (!el) return false
  if (!el.hasAttribute('tabindex')) el.setAttribute('tabindex', '-1')
  el.focus?.({ preventScroll: true })
  return { el: `#${id}`, behavior: prefersReducedMotion() ? 'auto' : 'smooth' }
}
