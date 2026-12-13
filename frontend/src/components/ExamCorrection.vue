<template>
  <div class="exam-correction" :class="correction.correct ? 'exam-correction--correct' : 'exam-correction--wrong'" :data-test="`correction-${question.id}`">
    <p class="exam-correction-status" :data-test="`correction-status-${question.id}`">
      <CorrectionMark :correct="correction.correct">{{ correction.correct ? t('exam.correct') : t('exam.incorrect') }}</CorrectionMark>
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
    <ContentFallbackNotice :localization="localization" :field="[`question:${question.id}.explanation`, `question:${question.id}.acceptedAnswers`]" />
    <div class="exam-explanation" :data-test="`explanation-${question.id}`">
      <span class="exam-explanation-label">{{ t('exam.why') }}</span>
      <template v-for="(part, i) in explanationParts" :key="i">
        <CodeBlock v-if="part.block" :code="part.code" :language="part.language" />
        <template v-else>{{ ' ' }}<InlineText :text="part.text" :lang="explanationLang" /></template>
      </template>
    </div>
    <p v-if="!correction.correct && correction.section" :data-test="`review-section-${question.id}`">
      <RouterLink :to="correctionSectionRoute(courseId, correction.section.order)">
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
import '../examMessages'
import CodeBlock from './CodeBlock.vue'
import CorrectionMark from './CorrectionMark.vue'
import InlineText from './InlineText.vue'
import ContentFallbackNotice from './ContentFallbackNotice.vue'
import { contentLang } from '../contentLanguage'
import { codeBlockParts, correctAnswer, correctionSectionRoute, givenAnswer } from './statuses'

const props = defineProps({
  question: { type: Object, required: true },
  // {questionId, answer, correctOptionId, expectedAnswer, correct, explanation,
  //  section: {order, title, confirmed} | null} ; confirmed (story #101) : lien confirmé par un expert humain,
  //  sinon proposition automatique signalée à l'apprenant.
  correction: { type: Object, required: true },
  courseId: { type: String, required: true },
  // Story #130 : rapport de langue de la correction (mention « disponible en anglais uniquement » si repli)
  localization: { type: Object, default: null }
})

const isShortAnswer = computed(() => props.question.type === 'SHORT_ANSWER')
const given = computed(() => givenAnswer(props.question, props.correction))
const expected = computed(() => correctAnswer(props.question, props.correction))
// Explication : prose (code en ligne via InlineText) et blocs de code ``` éventuels (composant CodeBlock).
const explanationLang = computed(() => contentLang(props.localization, `question:${props.question.id}.explanation`))
const explanationParts = computed(() => codeBlockParts(props.correction.explanation))
</script>
