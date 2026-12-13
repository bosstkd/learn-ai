<!--
  Barre de progression de la charte (story #119) : rôle progressbar nommé par son libellé (toujours visible),
  valeur lue en pourcentage dans la langue active (formatPercent). Tons : primary, success, warning, error.
  États : normal, erreur (`error` : barre et texte d'erreur, ex. progression bloquée, message du slot error),
  désactivé (`disabled` : grisée, ex. module verrouillé). Élément non interactif : ni survol ni focus.
  Story #152 : `valueText` = valeur lue par les aides techniques (aria-valuetext, ex. « 2 cours validés sur 5, 40 % »),
  `displayValue` = valeur affichée à la place du pourcentage (ex. « Pas encore d'examen »), `labelHidden` = libellé
  réservé aux aides techniques (la carte qui contient la jauge le montre déjà), `fillTest` = data-test du remplissage.
-->
<template>
  <div class="ui-progress" :class="[`ui-progress--${error ? 'error' : tone}`, { 'ui-progress--disabled': disabled }]">
    <div class="ui-progress-header">
      <span :id="labelId" class="ui-progress-label" :class="{ 'visually-hidden': labelHidden }" :lang="labelLang || undefined">{{ label }}</span>
      <span v-if="showValue" class="ui-progress-value" aria-hidden="true" :data-test="valueTest || undefined">{{ shownValue }}</span>
    </div>
    <div
      class="ui-progress-track"
      role="progressbar"
      :aria-labelledby="labelId"
      aria-valuemin="0"
      :aria-valuemax="max"
      :aria-valuenow="clamped"
      :aria-valuetext="valueText || percentText"
      :aria-disabled="disabled ? 'true' : undefined"
      :aria-describedby="error && $slots.error ? `${labelId}-error` : undefined"
      :data-test="trackTest || undefined"
    >
      <div class="ui-progress-fill" :data-test="fillTest || undefined" :style="{ width: `${percent}%` }"></div>
    </div>
    <p v-if="error && $slots.error" :id="`${labelId}-error`" class="ui-progress-error"><slot name="error" /></p>
  </div>
</template>

<script setup>
import { computed, useId } from 'vue'
import { formatPercent } from '../../i18n'

const props = defineProps({
  label: { type: String, required: true },
  value: { type: Number, default: 0 },
  max: { type: Number, default: 100 },
  tone: { type: String, default: 'primary', validator: (v) => ['primary', 'success', 'warning', 'error'].includes(v) },
  showValue: { type: Boolean, default: true },
  disabled: { type: Boolean, default: false },
  error: { type: Boolean, default: false },
  /** Story #120 : data-test de la barre (role=progressbar) et de la valeur affichée. */
  trackTest: { type: String, default: '' },
  valueTest: { type: String, default: '' },
  /** Story #152 : texte accessible de la valeur, valeur affichée, libellé masqué visuellement, data-test du remplissage. */
  valueText: { type: String, default: '' },
  displayValue: { type: String, default: '' },
  labelHidden: { type: Boolean, default: false },
  labelLang: { type: String, default: '' },
  fillTest: { type: String, default: '' }
})

const labelId = `ui-progress-${useId()}`
const clamped = computed(() => Math.min(Math.max(Number(props.value) || 0, 0), props.max))
/** Pourcentage entier (arrondi inférieur, comme la progression de la roadmap). */
const percent = computed(() => (props.max > 0 ? Math.floor((clamped.value * 100) / props.max) : 0))
const percentText = computed(() => formatPercent(percent.value))
const shownValue = computed(() => props.displayValue || percentText.value)
</script>

<style>
.ui-progress { min-width: 0; }
.ui-progress-header:has(> .visually-hidden:only-child) { margin-bottom: 0; }
.ui-progress-header { display: flex; flex-wrap: wrap; justify-content: space-between; gap: var(--space-1) var(--space-3); margin-bottom: var(--space-1); }
.ui-progress-label { min-width: 0; overflow-wrap: anywhere; font-weight: var(--font-weight-semibold); }
.ui-progress-value { font-variant-numeric: tabular-nums; color: var(--color-text-muted); }
.ui-progress-track { height: var(--size-progress-track); background: var(--color-neutral-200); border-radius: var(--radius-pill); overflow: hidden; border: var(--border-width-thin) solid var(--color-neutral-500); }
.ui-progress-fill { height: 100%; background: var(--color-primary); transition: var(--transition-progress); }
.ui-progress--success .ui-progress-fill { background: var(--color-success); }
.ui-progress--warning .ui-progress-fill { background: var(--color-warning); }
.ui-progress--error .ui-progress-fill { background: var(--color-error); }
.ui-progress--error .ui-progress-track { border-color: var(--color-error); }
.ui-progress-error { margin: var(--space-1) 0 0; color: var(--color-error); font-size: var(--font-size-sm); font-weight: var(--font-weight-semibold); }
.ui-progress--disabled .ui-progress-label, .ui-progress--disabled .ui-progress-value { color: var(--color-disabled-text); }
.ui-progress--disabled .ui-progress-fill { background: var(--color-neutral-500); }
</style>
