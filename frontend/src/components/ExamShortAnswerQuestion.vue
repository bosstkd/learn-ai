<!-- Story #151 : champs désactivés UN PAR UN après la correction (pas le fieldset : il désactiverait aussi le
     bouton Copier des blocs de code de la correction). -->
<template>
  <fieldset class="exam-question" :data-test="`question-${question.id}`">
    <legend>{{ number }}. <InlineText :text="question.prompt" :lang="contentLang(localization, `question:${question.id}.prompt`)" /></legend>
    <ContentFallbackNotice :localization="localization" :field="[`question:${question.id}.prompt`, `question:${question.id}.options`]" />
    <label class="exam-short-answer">
      <span class="hint">{{ t('exam.shortAnswerLabel') }}</span>
      <input
        type="text"
        :disabled="disabled"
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
    <ExamCorrection v-if="correction" :question="question" :correction="correction" :course-id="courseId" :localization="correctionLocalization" />
  </fieldset>
</template>

<script setup>
// Question à réponse courte : l'apprenant tape quelques mots (rappel actif, sans options à reconnaître) ;
// la comparaison (casse, guillemets, point final ignorés) et la correction sont faites par le serveur.
import { computed } from 'vue'
import { t } from '../i18n'
import '../examMessages'
import InlineText from './InlineText.vue'
import ContentFallbackNotice from './ContentFallbackNotice.vue'
import { contentLang } from '../contentLanguage'
import ExamCorrection from './ExamCorrection.vue'

const props = defineProps({
  question: { type: Object, required: true },
  number: { type: Number, required: true },
  modelValue: { type: String, default: '' },
  // Correction renvoyée par le serveur après l'envoi (null avant) : {correct, answer, expectedAnswer, explanation, section}.
  correction: { type: Object, default: null },
  disabled: { type: Boolean, default: false },
  // Cours de l'examen : lien de la correction vers la section à relire (story #39).
  courseId: { type: String, default: '' },
  // Story #130 : rapport de langue de l'examen (énoncés, options) et de la correction (explications)
  localization: { type: Object, default: null },
  correctionLocalization: { type: Object, default: null }
})
defineEmits(['update:modelValue'])

const answerClass = computed(() => {
  if (!props.correction) return null
  return props.correction.correct ? 'exam-answer--correct' : 'exam-answer--wrong'
})
</script>
