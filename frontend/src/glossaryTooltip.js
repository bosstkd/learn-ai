// Story #60 : état PARTAGÉ de l'infobulle du glossaire (une seule à l'écran) et des termes déjà ajoutés aux
// flashcards (écran Glossaire et infobulle des cours). Ouverte au survol, au focus ou au tap d'un terme mis en
// évidence (directive v-glossary) ; fermée en quittant le terme et l'infobulle (délai CLOSE_DELAY_MS pour passer de
// l'un à l'autre), par Échap ou par un tap ailleurs.
import { reactive } from 'vue'
import * as api from './services/api'

export const CLOSE_DELAY_MS = 200

/**
 * Story #47 : le survol ou le clic d'un terme affiche sa définition en moins de 300 ms. Garanti par construction :
 * ouverture SANS délai ni requête (les définitions arrivent avec le cours, `CourseResponse.glossary`) ; vérifié par
 * tests/glossaryHighlight.test.js.
 */
export const OPEN_BUDGET_MS = 300

export const tooltip = reactive({ term: null, anchor: null, pinned: false, focusRequest: 0 })

let closeTimer = null

export function cancelClose() {
  clearTimeout(closeTimer)
  closeTimer = null
}

function setExpanded(anchor, value) {
  anchor?.setAttribute?.('aria-expanded', value ? 'true' : 'false')
}

/** Ouvre l'infobulle de `term` sous `anchor` ; `pinned` : ouverte par un tap/clic/clavier (reste ouverte). */
export function openTooltip(term, anchor, { pinned = false, focus = false } = {}) {
  cancelClose()
  const sameAnchor = tooltip.anchor === anchor
  if (tooltip.anchor && !sameAnchor) setExpanded(tooltip.anchor, false)
  tooltip.pinned = pinned || (tooltip.pinned && sameAnchor)
  tooltip.term = term
  tooltip.anchor = anchor
  setExpanded(anchor, true)
  if (focus) tooltip.focusRequest++
}

export function closeTooltip({ restoreFocus = false } = {}) {
  cancelClose()
  const anchor = tooltip.anchor
  setExpanded(anchor, false)
  tooltip.term = null
  tooltip.anchor = null
  tooltip.pinned = false
  if (restoreFocus && anchor?.focus) {
    // focus rendu au terme SANS rouvrir l'infobulle (focusin de la directive)
    anchor.dataset.glossaryRestoring = '1'
    anchor.focus()
    delete anchor.dataset.glossaryRestoring
  }
}

/** Fermeture différée (survol quitté), sauf si l'infobulle a été épinglée. */
export function scheduleClose() {
  if (tooltip.pinned) return
  cancelClose()
  closeTimer = setTimeout(() => closeTooltip(), CLOSE_DELAY_MS)
}

// Termes ajoutés aux flashcards : lus une fois par session d'écran, mis à jour à chaque ajout.
export const glossaryCards = reactive({
  added: new Set(), adding: new Set(), failed: new Set(), removing: new Set(), removeFailed: new Set(), loaded: false
})

export async function loadAddedTerms() {
  try {
    const response = await api.getGlossaryFlashcards()
    glossaryCards.added = new Set([...glossaryCards.added, ...(response?.termIds ?? [])])
    glossaryCards.loaded = true
  } catch {
    // jamais bloquant : le bouton reste proposé, l'ajout est idempotent côté serveur
  }
}

/** Ajoute le terme `id` aux flashcards (un clic) ; true si c'est fait. */
export async function addTermToFlashcards(id) {
  if (glossaryCards.added.has(id) || glossaryCards.adding.has(id)) return glossaryCards.added.has(id)
  glossaryCards.adding = new Set([...glossaryCards.adding, id])
  glossaryCards.failed = new Set([...glossaryCards.failed].filter((x) => x !== id))
  try {
    await api.addGlossaryFlashcard(id)
    glossaryCards.added = new Set([...glossaryCards.added, id])
    return true
  } catch {
    glossaryCards.failed = new Set([...glossaryCards.failed, id])
    return false
  } finally {
    glossaryCards.adding = new Set([...glossaryCards.adding].filter((x) => x !== id))
  }
}

const without = (set, id) => new Set([...set].filter((x) => x !== id))

/** Story #145 : retire le terme `id` des flashcards (un clic) ; true si c'est fait. */
export async function removeTermFromFlashcards(id) {
  if (!glossaryCards.added.has(id) || glossaryCards.removing.has(id)) return !glossaryCards.added.has(id)
  glossaryCards.removing = new Set([...glossaryCards.removing, id])
  glossaryCards.removeFailed = without(glossaryCards.removeFailed, id)
  try {
    await api.removeGlossaryFlashcard(id)
    glossaryCards.added = without(glossaryCards.added, id)
    return true
  } catch {
    glossaryCards.removeFailed = new Set([...glossaryCards.removeFailed, id])
    return false
  } finally {
    glossaryCards.removing = without(glossaryCards.removing, id)
  }
}

/** Remise à zéro (tests, fin de session). */
export function resetGlossaryState() {
  closeTooltip()
  glossaryCards.added = new Set()
  glossaryCards.adding = new Set()
  glossaryCards.failed = new Set()
  glossaryCards.removing = new Set()
  glossaryCards.removeFailed = new Set()
  glossaryCards.loaded = false
}
