<!-- Story #60 (nom accessible = libellé visible + terme, WCAG 2.5.3) : ajout d'un terme du glossaire aux flashcards de l'apprenant, en UN clic (écran Glossaire et infobulle
     des cours). Déjà ajouté => mention « dans mes flashcards » à la place du bouton ; échec => message + bouton
     gardé pour réessayer. data-test `<testPrefix>-<id>` (bouton), `<testPrefix>ed-<id>` (ajouté), `-error-<id>`.
     Story #145 : terme ajouté => bouton « Retirer » `<testPrefix>-remove-<id>` (échec : `-remove-error-<id>`). -->
<template>
  <span class="glossary-add">
    <template v-if="added">
      <span class="glossary-add-done" role="status" :data-test="`${testPrefix}ed-${termId}`">✓ {{ t('glossary.added') }}</span>
      <UiButton variant="ghost" :disabled="removing" :aria-label="removing ? undefined : t('glossary.removeLabel', { term })"
                :data-test="`${testPrefix}-remove-${termId}`" @click="remove">
        {{ removing ? t('glossary.removing') : t('glossary.remove') }}
      </UiButton>
      <span v-if="removeFailed" class="glossary-add-error" role="alert" :data-test="`${testPrefix}-remove-error-${termId}`">{{ t('glossary.removeFailed') }}</span>
    </template>
    <template v-else>
      <UiButton ref="button" variant="secondary" :disabled="adding" :aria-label="adding ? undefined : t('glossary.addLabel', { term })"
                :data-test="`${testPrefix}-${termId}`" @click="add">
        {{ adding ? t('glossary.adding') : t('glossary.add') }}
      </UiButton>
      <span v-if="failed" class="glossary-add-error" role="alert" :data-test="`${testPrefix}-error-${termId}`">{{ t('glossary.addFailed') }}</span>
    </template>
  </span>
</template>

<script setup>
import { computed, ref } from 'vue'
import UiButton from './ui/UiButton.vue'
import { t } from '../i18n'
import '../learningMessages'
import { addTermToFlashcards, glossaryCards, removeTermFromFlashcards } from '../glossaryTooltip'

const props = defineProps({
  termId: { type: String, required: true },
  term: { type: String, required: true },
  testPrefix: { type: String, default: 'glossary-add' }
})

const button = ref(null)
const added = computed(() => glossaryCards.added.has(props.termId))
const adding = computed(() => glossaryCards.adding.has(props.termId))
const failed = computed(() => glossaryCards.failed.has(props.termId))
const removing = computed(() => glossaryCards.removing.has(props.termId))
const removeFailed = computed(() => glossaryCards.removeFailed.has(props.termId))

function add() {
  return addTermToFlashcards(props.termId)
}

function remove() {
  return removeTermFromFlashcards(props.termId)
}

defineExpose({ focus: () => button.value?.$el?.focus?.() })
</script>
