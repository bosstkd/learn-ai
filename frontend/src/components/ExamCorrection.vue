<template>
  <div class="exam-correction" :class="correction.correct ? 'exam-correction--correct' : 'exam-correction--wrong'" :data-test="`correction-${question.id}`">
    <p class="exam-correction-status" :data-test="`correction-status-${question.id}`">
      {{ correction.correct ? t('exam.correct') : t('exam.incorrect') }}
    </p>
    <p :data-test="`given-${question.id}`">
      {{ t('exam.yourAnswer') }}
      <code v-if="isShortAnswer">{{ given }}</code>
      <InlineText v-else :text="given" />
    </p>
    <p :data-test="`expected-${question.id}`">
      {{ t('exam.correctAnswer') }}
      <code v-if="isShortAnswer">{{ expected }}</code>
      <InlineText v-else :text="expected" />
    </p>
    <p class="exam-explanation" :data-test="`explanation-${question.id}`">
      <span class="exam-explanation-label">{{ t('exam.why') }}</span> <InlineText :text="correction.explanation" />
    </p>
    <p v-if="!correction.correct && correction.section" :data-test="`review-section-${question.id}`">
      <RouterLink :to="{ name: 'course', params: { courseId }, query: { section: String(correction.section.order) } }">
        {{ t('exam.reviewSection', { order: correction.section.order, title: correction.section.title }) }}
      </RouterLink>
      <small v-if="correction.section.confirmed !== true" class="hint" :data-test="`section-suggested-${question.id}`">
        {{ t('exam.sectionSuggested') }}
      </small>
    </p>
  </div>
</template>

<script setup>
// Correction expliquée d'une question (story #39) : réponse donnée, bonne réponse, explication et, si la réponse
// est fausse, lien vers la section du cours qui enseigne la notion (`correction.section`, servie par l'API).
import { computed } from 'vue'
import { t } from '../i18n'
import InlineText from './InlineText.vue'
import { correctAnswer, givenAnswer } from './statuses'

const props = defineProps({
  question: { type: Object, required: true },
  // {questionId, answer, correctOptionId, expectedAnswer, correct, explanation,
  //  section: {order, title, confirmed} | null} ; confirmed (story #101) : lien confirmé par un expert humain,
  //  sinon proposition automatique signalée à l'apprenant.
  correction: { type: Object, required: true },
  courseId: { type: String, required: true }
})

const isShortAnswer = computed(() => props.question.type === 'SHORT_ANSWER')
const given = computed(() => givenAnswer(props.question, props.correction))
const expected = computed(() => correctAnswer(props.question, props.correction))
</script>
