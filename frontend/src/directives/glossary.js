// Story #60 : directive `v-glossary="terms"` : met en évidence les termes du glossaire dans le texte de l'élément
// (src/glossaryHighlight.js) et ouvre l'infobulle partagée (src/glossaryTooltip.js) au survol, au focus ou au tap.
// Le contenu rendu plus tard (v-html du Markdown, blocs de code montés) est suivi par un MutationObserver ; nos
// propres modifications ne relancent rien (observateur coupé pendant la mise en évidence).
import { clearGlossary, glossaryMatcher, highlightGlossary, MARK_CLASS } from '../glossaryHighlight'
import { closeTooltip, openTooltip, scheduleClose, tooltip } from '../glossaryTooltip'

const STATE = Symbol('glossary')

function markOf(event) {
  return event.target?.closest?.(`.${MARK_CLASS}`) ?? null
}

function apply(el) {
  const state = el[STATE]
  state.observer?.disconnect()
  highlightGlossary(el, state.matcher)
  state.observer?.takeRecords?.()
  state.observer?.observe(el, { childList: true, subtree: true, characterData: true })
}

function setTerms(el, terms) {
  const state = el[STATE]
  state.terms = new Map((terms ?? []).filter((t) => t?.id).map((t) => [t.id, t]))
  state.matcher = glossaryMatcher(terms)
  state.key = (terms ?? []).map((t) => t?.id).join('|')
}

function listeners(el) {
  const termOf = (mark) => el[STATE].terms.get(mark.dataset.glossaryTerm)
  return {
    mouseover(event) {
      const mark = markOf(event)
      if (mark && termOf(mark)) openTooltip(termOf(mark), mark)
    },
    mouseout(event) {
      if (markOf(event)) scheduleClose()
    },
    focusin(event) {
      const mark = markOf(event)
      if (mark && termOf(mark) && !mark.dataset.glossaryRestoring) openTooltip(termOf(mark), mark)
    },
    focusout(event) {
      if (markOf(event)) scheduleClose()
    },
    click(event) {
      const mark = markOf(event)
      if (!mark || !termOf(mark)) return
      if (tooltip.anchor === mark && tooltip.pinned) closeTooltip()
      else openTooltip(termOf(mark), mark, { pinned: true })
    },
    keydown(event) {
      const mark = markOf(event)
      if (!mark || !termOf(mark)) return
      if (event.key === 'Enter' || event.key === ' ') {
        event.preventDefault()
        openTooltip(termOf(mark), mark, { pinned: true, focus: true })
      } else if (event.key === 'Escape' && tooltip.anchor === mark) {
        closeTooltip()
      }
    }
  }
}

export const vGlossary = {
  mounted(el, binding) {
    el[STATE] = { handlers: listeners(el) }
    setTerms(el, binding.value)
    for (const [name, handler] of Object.entries(el[STATE].handlers)) el.addEventListener(name, handler)
    if (typeof MutationObserver !== 'undefined') el[STATE].observer = new MutationObserver(() => apply(el))
    apply(el)
  },
  updated(el, binding) {
    const state = el[STATE]
    const key = (binding.value ?? []).map((t) => t?.id).join('|')
    if (key !== state.key) {
      state.observer?.disconnect()
      clearGlossary(el)
      setTerms(el, binding.value)
    }
    apply(el)
  },
  beforeUnmount(el) {
    const state = el[STATE]
    if (!state) return
    state.observer?.disconnect()
    for (const [name, handler] of Object.entries(state.handlers)) el.removeEventListener(name, handler)
    if (tooltip.anchor && el.contains(tooltip.anchor)) closeTooltip()
    delete el[STATE]
  }
}
