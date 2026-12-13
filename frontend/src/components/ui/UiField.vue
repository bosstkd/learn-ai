<!--
  Champ de saisie de la charte (story #119) : libellé TOUJOURS visible (lié par for/id), aide (hint) et message
  d'erreur reliés par aria-describedby, aria-invalid en erreur, marque « obligatoire » lue aussi par les aides
  techniques. Une ligne (input, `type`) ou plusieurs (`multiline` => textarea). États : normal, survol, focus
  clavier (anneau), désactivé, erreur (`error` = message affiché sous le champ). Hauteur >= 44 px. `testId` : data-test
  du champ et de son message d'erreur ; événement blur (validation à la sortie du champ).
  Story #124 : `options` [{value, label}] => liste déroulante (select) ; `spellcheck` transmis aussi à la zone de
  texte ; `code` => police à chasse fixe (JSON, Markdown collés tels quels) : plus aucun champ natif dans les écrans.
  Story #61 : événement `keydown` de la zone de texte (éditeur de code : tabulation, indentation).
-->
<template>
  <div class="ui-field" :class="{ 'ui-field--error': !!error, 'ui-field--disabled': disabled }">
    <label :for="fieldId" class="ui-field-label">
      {{ label }}<span v-if="required" class="ui-field-required">{{ ' ' + t('ui.required') }}</span>
    </label>
    <select
      v-if="options"
      :id="fieldId"
      class="ui-field-control"
      :value="modelValue"
      :name="name || undefined"
      :disabled="disabled"
      :required="required"
      :aria-invalid="error ? 'true' : undefined"
      :aria-describedby="describedBy"
      :data-test="testId || undefined"
      @change="emit('update:modelValue', $event.target.value); emit('change', $event)"
      @blur="emit('blur', $event)"
    >
      <option v-for="option in options" :key="option.value" :value="option.value">{{ option.label }}</option>
    </select>
    <textarea
      v-else-if="multiline"
      :id="fieldId"
      class="ui-field-control"
      :class="{ 'ui-field-control--code': code }"
      :value="modelValue"
      :name="name || undefined"
      :rows="rows"
      :disabled="disabled"
      :required="required"
      :aria-invalid="error ? 'true' : undefined"
      :aria-describedby="describedBy"
      :spellcheck="spellcheck === null ? undefined : String(spellcheck)"
      :data-test="testId || undefined"
      @input="emit('update:modelValue', $event.target.value)"
      @keydown="emit('keydown', $event)"
      @blur="emit('blur', $event)"
    ></textarea>
    <input
      v-else
      :id="fieldId"
      class="ui-field-control"
      :class="{ 'ui-field-control--code': code }"
      :type="type"
      :value="modelValue"
      :name="name || undefined"
      :autocomplete="autocomplete || undefined"
      :disabled="disabled"
      :required="required"
      :aria-invalid="error ? 'true' : undefined"
      :aria-describedby="describedBy"
      :spellcheck="spellcheck === null ? undefined : String(spellcheck)"
      :data-test="testId || undefined"
      @input="emit('update:modelValue', $event.target.value)"
      @blur="emit('blur', $event)"
    />
    <p v-if="hint" :id="`${fieldId}-hint`" class="ui-field-hint">{{ hint }}</p>
    <p v-if="error" :id="`${fieldId}-error`" class="ui-field-error" :data-test="testId ? `${testId}-error` : undefined">{{ error }}</p>
  </div>
</template>

<script setup>
import { computed, useId } from 'vue'
import { t } from '../../i18n'

const props = defineProps({
  label: { type: String, required: true },
  modelValue: { type: [String, Number], default: '' },
  id: { type: String, default: '' },
  name: { type: String, default: '' },
  type: { type: String, default: 'text' },
  autocomplete: { type: String, default: '' },
  hint: { type: String, default: '' },
  /** Message d'erreur (vide = pas d'erreur). */
  error: { type: String, default: '' },
  disabled: { type: Boolean, default: false },
  required: { type: Boolean, default: false },
  multiline: { type: Boolean, default: false },
  rows: { type: Number, default: 4 },
  /** Correcteur orthographique du navigateur (null = défaut). */
  spellcheck: { type: Boolean, default: null },
  /** Story #124 : liste déroulante [{value, label}] (null = champ de saisie). */
  options: { type: Array, default: null },
  /** Story #124 : police à chasse fixe (code, JSON, Markdown). */
  code: { type: Boolean, default: false },
  /** Story #120 : data-test du champ (et `<testId>-error` du message d'erreur), pour les tests des écrans. */
  testId: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue', 'blur', 'change', 'keydown'])

const generated = useId()
const fieldId = computed(() => props.id || `ui-field-${generated}`)
const describedBy = computed(() => [props.hint && `${fieldId.value}-hint`, props.error && `${fieldId.value}-error`]
  .filter(Boolean).join(' ') || undefined)
</script>

<style>
.ui-field { display: flex; flex-direction: column; gap: var(--space-1); margin-bottom: var(--space-4); min-width: 0; }
.ui-field-label { font-weight: var(--font-weight-semibold); color: var(--color-text); overflow-wrap: anywhere; }
.ui-field-required { font-weight: var(--font-weight-regular); color: var(--color-text-muted); }
.ui-field-control {
  width: 100%; min-height: var(--touch-target); padding: var(--space-2) var(--space-3);
  border: var(--border-width-thin) solid var(--color-border-strong); border-radius: var(--radius-sm); background: var(--color-surface);
  color: var(--color-text); font-size: var(--font-size-md); line-height: var(--line-height-base);
  transition: border-color var(--transition-fast), box-shadow var(--transition-fast);
}
textarea.ui-field-control { resize: vertical; }
.ui-field-control--code { font-family: var(--font-family-mono); font-size: var(--font-size-sm); }
.ui-field-control:hover:not(:disabled), .ui-field.is-hover .ui-field-control { border-color: var(--color-neutral-800); }
.ui-field-control:focus-visible, .ui-field.is-focus .ui-field-control { outline: var(--border-width-medium) solid transparent; border-color: var(--color-focus); box-shadow: var(--focus-ring); }
.ui-field--error .ui-field-control, .ui-field--error .ui-field-control:hover { border-color: var(--color-error); border-width: var(--border-width-medium); }
.ui-field-control:disabled { background: var(--color-disabled-bg); color: var(--color-disabled-text); border-color: var(--color-border); cursor: not-allowed; }
.ui-field-hint { margin: 0; font-size: var(--font-size-sm); color: var(--color-text-muted); overflow-wrap: anywhere; }
.ui-field-error { margin: 0; font-size: var(--font-size-sm); color: var(--color-error); font-weight: var(--font-weight-semibold); overflow-wrap: anywhere; }
.ui-field-error::before { content: '\26A0\FE0E  '; }
</style>
