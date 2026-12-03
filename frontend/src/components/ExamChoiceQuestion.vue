<template>
  <fieldset class="exam-question" :data-test="`question-${question.id}`" :disabled="disabled">
    <legend>{{ number }}. <InlineText :text="question.prompt" /></legend>
    <p v-if="question.type === 'TRUE_FALSE'" class="hint" :data-test="`true-false-${question.id}`">{{ t('exam.trueFalseHint') }}</p>
    <label v-for="o in question.options" :key="o.id" class="exam-option" :class="optionClass(o.id)">
      <input
        type="radio"
        :name="question.id"
        :value="o.id"
        :checked="modelValue === o.id"
        :data-test="`option-${question.id}-${o.id}`"
        @change="$emit('update:modelValue', o.id)"
      />
      <InlineText :text="o.label" />
    </label>
    <p v-if="correction" class="hint" :data-test="`correction-${question.id}`">
      {{ correction.correct ? t('exam.correct') : t('exam.incorrect') }} <InlineText :text="correction.explanation" />
    </p>
  </fieldset>
</template>

<script setup>
// Question à choix unique (CHOICE) ou vrai/faux (TRUE_FALSE, options True/False servies par l'API, story #38) :
// la réponse envoyée est l'identifiant de l'option choisie.
import { t } from '../i18n'
import InlineText from './InlineText.vue'

const props = defineProps({
  question: { type: Object, required: true },
  number: { type: Number, required: true },
  modelValue: { type: String, default: '' },
  // Correction renvoyée par le serveur après l'envoi (null avant) : {correct, correctOptionId, answer, explanation}.
  correction: { type: Object, default: null },
  disabled: { type: Boolean, default: false }
})
defineEmits(['update:modelValue'])

function optionClass(optionId) {
  const c = props.correction
  if (!c) return null
  if (optionId === c.correctOptionId) return 'exam-option--correct'
  return optionId === c.answer ? 'exam-option--wrong' : null
}
</script>
