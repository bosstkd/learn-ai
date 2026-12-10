<!-- Story #60 : infobulle UNIQUE du glossaire dans un cours (état partagé src/glossaryTooltip.js, ouverte par la
     directive v-glossary). Terme anglais, équivalent français, définition courte EN ANGLAIS (lang="en"), ajout aux
     flashcards en un clic, lien vers l'écran Glossaire. Position fixe sous le terme (au-dessus s'il n'y a pas la
     place), dans la fenêtre. Échap ferme et rend le focus au terme ; un tap ailleurs ferme. -->
<template>
  <div v-if="term" id="glossary-tooltip" ref="panel" class="glossary-popover" role="dialog"
       :aria-label="t('glossary.tooltipLabel', { term: term.term })" data-test="glossary-tooltip" :style="position"
       @mouseenter="cancelClose" @mouseleave="scheduleClose" @focusin="cancelClose" @focusout="onFocusOut"
       @keydown.esc.stop="closeTooltip({ restoreFocus: true })">
    <p class="glossary-popover-term">
      <strong lang="en" data-test="glossary-tooltip-term">{{ term.term }}</strong>
      <span v-if="term.frenchTerm" class="glossary-popover-french" data-test="glossary-tooltip-french">{{ t('glossary.frenchEquivalent', { term: term.frenchTerm }) }}</span>
    </p>
    <p class="glossary-popover-definition" lang="en" data-test="glossary-tooltip-definition">{{ term.definition }}</p>
    <div class="glossary-popover-actions">
      <GlossaryAddButton ref="addButton" :term-id="term.id" :term="term.term" test-prefix="glossary-tooltip-add" />
      <RouterLink :to="{ name: 'glossary', query: { q: term.term } }" class="course-link" data-test="glossary-tooltip-open">{{ t('glossary.open') }}</RouterLink>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import GlossaryAddButton from './GlossaryAddButton.vue'
import { t } from '../i18n'
import '../learningMessages'
import { cancelClose, closeTooltip, glossaryCards, loadAddedTerms, scheduleClose, tooltip } from '../glossaryTooltip'

const panel = ref(null)
const addButton = ref(null)
const term = computed(() => tooltip.term)
const rect = ref(null)

const GAP = 8
const position = computed(() => {
  const r = rect.value
  if (!r || typeof window === 'undefined') return {}
  const below = r.bottom + GAP
  const fitsBelow = below + (panel.value?.offsetHeight ?? 0) <= window.innerHeight || r.top < window.innerHeight / 2
  const style = { left: `${Math.max(GAP, Math.min(r.left, window.innerWidth - (panel.value?.offsetWidth ?? 0) - GAP))}px` }
  if (fitsBelow) style.top = `${below}px`
  else style.bottom = `${window.innerHeight - r.top + GAP}px`
  return style
})

function measure() {
  rect.value = tooltip.anchor?.getBoundingClientRect?.() ?? null
}

watch(() => tooltip.anchor, async (anchor) => {
  measure()
  if (anchor && !glossaryCards.loaded) loadAddedTerms()
  await nextTick()
  measure() // taille réelle de l'infobulle connue après rendu
})

watch(() => tooltip.focusRequest, async () => {
  await nextTick()
  addButton.value?.focus()
  if (!panel.value?.contains(document.activeElement)) panel.value?.querySelector('a')?.focus()
})

function onFocusOut(event) {
  if (!panel.value?.contains(event.relatedTarget) && event.relatedTarget !== tooltip.anchor) scheduleClose()
}

function onPointerDown(event) {
  if (!tooltip.term) return
  if (panel.value?.contains(event.target) || tooltip.anchor?.contains(event.target)) return
  closeTooltip()
}
function onKeydown(event) {
  if (event.key === 'Escape' && tooltip.term) closeTooltip({ restoreFocus: true })
}
function onViewportChange() {
  if (tooltip.term) measure()
}

onMounted(() => {
  document.addEventListener('pointerdown', onPointerDown)
  document.addEventListener('keydown', onKeydown)
  window.addEventListener('scroll', onViewportChange, true)
  window.addEventListener('resize', onViewportChange)
})
onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', onPointerDown)
  document.removeEventListener('keydown', onKeydown)
  window.removeEventListener('scroll', onViewportChange, true)
  window.removeEventListener('resize', onViewportChange)
  closeTooltip()
})
</script>
