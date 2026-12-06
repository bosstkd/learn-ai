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
    <ExamCorrection v-if="correction" :question="question" :correction="correction" :course-id="courseId" />
  </fieldset>
</template>

<script setup>
// Question à choix unique (CHOICE) ou vrai/faux (TRUE_FALSE, options True/False servies par l'API, story #38) :
// la réponse envoyée est l'identifiant de l'option choisie.
import { t } from '../i18n'
import '../examMessages'
import InlineText from './InlineText.vue'
import ExamCorrection from './ExamCorrection.vue'

const props = defineProps({
  question: { type: Object, required: true },
  number: { type: Number, required: true },
  modelValue: { type: String, default: '' },
  // Correction renvoyée par le serveur après l'envoi (null avant) : {correct, correctOptionId, answer, explanation, section}.
  correction: { type: Object, default: null },
  disabled: { type: Boolean, default: false },
  // Cours de l'examen : lien de la correction vers la section à relire (story #39).
  courseId: { type: String, default: '' }
})
defineEmits(['update:modelValue'])

function optionClass(optionId) {
  const c = props.correction
  if (!c) return null
  if (optionId === c.correctOptionId) return 'exam-option--correct'
  return optionId === c.answer ? 'exam-option--wrong' : null
}
</script>
