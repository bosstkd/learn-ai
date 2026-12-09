<!--
  Story #131 : saisie d'un texte de CONTENU dans les deux langues, côte à côte (anglais = référence, français =
  variante facultative ; empilées sur un écran étroit). `testId` = data-test du champ anglais (inchangé), `<testId>-fr`
  du champ français, `<testId>-localized` du groupe, `<testId>-fr-missing` de la mention « français manquant »
  (anglais saisi, français vide : l'anglais sera servi, rien n'est bloqué). Le français reprend les options du champ
  (multiline, code…) ; les identifiants, options, bonnes réponses et code ne passent JAMAIS par ce composant.
-->
<template>
  <fieldset class="localized-field" :data-test="testId ? `${testId}-localized` : undefined">
    <legend class="localized-field-legend">
      {{ label }}
      <UiBadge v-if="frenchMissing" tone="warning" :data-test="testId ? `${testId}-fr-missing` : undefined">{{ t('content.localized.frMissing') }}</UiBadge>
    </legend>
    <div class="localized-field-pair">
      <UiField :model-value="en" :label="t('content.localized.en')" :hint="hint" :required="required" :multiline="multiline"
               :rows="rows" :spellcheck="spellcheck" :code="code" :error="error" :test-id="testId" lang="en"
               @update:model-value="emit('update:en', $event)" />
      <UiField :model-value="fr" :label="t('content.localized.fr')" :multiline="multiline" :rows="rows"
               :spellcheck="spellcheck" :code="code" :error="frError" :test-id="testId ? `${testId}-fr` : ''" lang="fr"
               @update:model-value="emit('update:fr', $event)" />
    </div>
  </fieldset>
</template>

<script setup>
import { computed } from 'vue'
import { t } from '../i18n'
import '../adminMessages'
import UiBadge from './ui/UiBadge.vue'
import UiField from './ui/UiField.vue'

const props = defineProps({
  label: { type: String, required: true },
  en: { type: String, default: '' },
  fr: { type: String, default: '' },
  hint: { type: String, default: '' },
  required: { type: Boolean, default: false },
  multiline: { type: Boolean, default: false },
  rows: { type: Number, default: 4 },
  spellcheck: { type: Boolean, default: null },
  code: { type: Boolean, default: false },
  error: { type: String, default: '' },
  frError: { type: String, default: '' },
  testId: { type: String, default: '' }
})
const emit = defineEmits(['update:en', 'update:fr'])

/** Anglais saisi, français absent : signalé (jamais bloquant). */
const frenchMissing = computed(() => Boolean(props.en?.trim()) && !props.fr?.trim())
</script>

<style>
.localized-field { min-width: 0; margin: 0; padding: var(--space-3); border: var(--border-width-thin) solid var(--color-border); border-radius: var(--radius-sm); }
.localized-field-legend { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); padding: 0 var(--space-1); font-weight: var(--font-weight-semibold); }
.localized-field-pair { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-3); }
.localized-field-pair .ui-field { margin-bottom: 0; }
@media (max-width: 720px) {
  .localized-field-pair { grid-template-columns: minmax(0, 1fr); }
}
</style>
