<template>
  <fieldset class="exam-question" :data-test="`question-${question.id}`" :disabled="disabled">
    <legend>{{ number }}. <InlineText :text="question.prompt" /></legend>
    <label class="exam-short-answer">
      <span class="hint">{{ t('exam.shortAnswerLabel') }}</span>
      <input
        type="text"
        class="exam-answer"
        :class="answerClass"
        :value="modelValue"
        :maxlength="question.maxAnswerLength || 200"
        autocomplete="off"
        autocapitalize="off"
        spellcheck="false"
        :data-test="`answer-${question.id}`"
        @input="$emit('update:modelValue', $event.target.value)"
      />
    </label>
    <p v-if="correction" class="hint" :data-test="`correction-${question.id}`">
      {{ correction.correct ? t('exam.correct') : t('exam.incorrect') }}
      <span v-if="!correction.correct" :data-test="`expected-${question.id}`">{{ t('exam.expectedAnswer') }} <code>{{ correction.expectedAnswer }}</code>.</span>
      <InlineText :text="correction.explanation" />
    </p>
  </fieldset>
</template>

<script setup>
// Question à réponse courte : l'apprenant tape quelques mots (rappel actif, sans options à reconnaître) ;
// la comparaison (casse, guillemets, point final ignorés) et la correction sont faites par le serveur.
import { computed } from 'vue'
import { t } from '../i18n'
import InlineText from './InlineText.vue'

const props = defineProps({
  question: { type: Object, required: true },
  number: { type: Number, required: true },
  modelValue: { type: String, default: '' },
  // Correction renvoyée par le serveur après l'envoi (null avant) : {correct, answer, expectedAnswer, explanation}.
  correction: { type: Object, default: null },
  disabled: { type: Boolean, default: false }
})
defineEmits(['update:modelValue'])

const answerClass = computed(() => {
  if (!props.correction) return null
  return props.correction.correct ? 'exam-answer--correct' : 'exam-answer--wrong'
})
</script>
