<!--
  Story #61 : éditeur de code Python intégré (exercice de code d'un examen). Zone de texte de la charte (UiField,
  police à chasse fixe, sans correcteur orthographique) + édition pure de src/codeEditing.js : Tab indente de 4
  espaces (sélection comprise), Maj+Tab désindente, Entrée garde l'indentation (+1 niveau après « : »), Retour
  arrière dans une indentation revient au niveau précédent. Pas de piège au clavier (WCAG 2.1.2) : Échap puis Tab
  quitte l'éditeur. Le nombre de lignes et de caractères est affiché.
-->
<template>
  <div class="code-editor" data-test="code-editor-wrapper">
    <UiField
      :model-value="modelValue"
      :label="label"
      multiline
      code
      :spellcheck="false"
      :rows="rows"
      :hint="hint"
      :error="error"
      :disabled="disabled"
      :test-id="testId"
      @update:model-value="emit('update:modelValue', $event)"
      @keydown="onKeydown"
    />
    <p class="code-editor-status hint" data-test="code-editor-status">
      {{ t('exercise.editor.status', { lines: lineCount(modelValue), characters: modelValue.length, max: maxLength }) }}
      <span v-if="escaped" data-test="code-editor-escaped"> · {{ t('exercise.editor.escaped') }}</span>
    </p>
  </div>
</template>

<script setup>
import { computed, nextTick, ref } from 'vue'
import { t } from '../i18n'
import '../examMessages'
import { editForKey, lineCount } from '../codeEditing'
import UiField from './ui/UiField.vue'

const props = defineProps({
  modelValue: { type: String, default: '' },
  label: { type: String, required: true },
  error: { type: String, default: '' },
  disabled: { type: Boolean, default: false },
  maxLength: { type: Number, default: 20000 },
  testId: { type: String, default: 'code-editor' },
})
const emit = defineEmits(['update:modelValue'])

const escaped = ref(false)
const rows = computed(() => Math.min(30, Math.max(10, lineCount(props.modelValue) + 2)))
const hint = computed(() => t('exercise.editor.hint'))

function onKeydown(event) {
  if (event.key === 'Escape') {
    escaped.value = true
    return
  }
  const el = event.target
  const edit = editForKey(event.key, event, el.value, el.selectionStart, el.selectionEnd, escaped.value)
  escaped.value = false
  if (!edit) return
  event.preventDefault()
  emit('update:modelValue', edit.value)
  // la zone de texte reçoit la nouvelle valeur au prochain rendu : la sélection est replacée ensuite
  el.value = edit.value
  el.setSelectionRange(edit.start, edit.end)
  nextTick(() => {
    if (el.value === edit.value) el.setSelectionRange(edit.start, edit.end)
  })
}
</script>

<style>
.code-editor .ui-field { margin-bottom: var(--space-1); }
.code-editor .ui-field-control--code { tab-size: 4; white-space: pre; overflow-x: auto; overflow-wrap: normal; }
.code-editor-status { margin: 0 0 var(--space-3); font-size: var(--font-size-xs); }
</style>
