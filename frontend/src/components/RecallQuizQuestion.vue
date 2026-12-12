<template>
  <!-- Une question du mini-quiz de fin de section (story #28) : réponse puis correction et explication immédiates. -->
  <div class="recall-question" :data-test="`recall-question-${question.id}`">
    <form :data-test="`recall-form-${question.id}`" @submit.prevent="submit">
      <fieldset class="exam-question" :disabled="busy || !!result || disabled">
        <legend :data-test="`recall-prompt-${question.id}`">
          <span class="recall-question-number">{{ t('recall.questionLabel', { n: index + 1, total }) }}</span>{{ ' ' }}<InlineText :text="question.prompt" :lang="contentLang(localization, `question:${question.id}.prompt`)" />
        </legend>
        <ContentFallbackNotice :localization="localization" :field="`question:${question.id}`" />
        <p v-if="question.type === 'TRUE_FALSE'" class="recall-hint" :data-test="`recall-true-false-${question.id}`">{{ t('recall.trueFalseHint') }}</p>
        <template v-if="isShortAnswer">
          <label class="exam-short-answer">
            <span class="recall-hint">{{ t('recall.shortAnswerLabel') }}</span>
            <input
              v-model="answer"
              type="text"
              class="exam-answer"
              :class="answerClass"
              :maxlength="question.maxAnswerLength || 200"
              autocomplete="off"
              autocapitalize="off"
              spellcheck="false"
              :data-test="`recall-answer-${question.id}`"
            />
          </label>
        </template>
        <template v-else>
          <label v-for="o in question.options" :key="o.id" class="exam-option" :class="optionClass(o.id)">
            <input v-model="answer" type="radio" :name="`recall-${question.id}`" :value="o.id" :data-test="`recall-option-${question.id}-${o.id}`" />
            <InlineText :text="o.label" :lang="contentLang(localization, `question:${question.id}.options.${o.id}`)" />
            <CorrectionMark v-if="optionMark(o.id) !== null" :correct="optionMark(o.id)" class="exam-option-mark" :data-test="`recall-option-mark-${question.id}-${o.id}`">
              {{ optionMark(o.id) ? t('recall.optionCorrect') : t('recall.optionWrong') }}
            </CorrectionMark>
          </label>
        </template>
      </fieldset>
      <UiButton
        v-if="!result && !disabled"
        type="submit"
        :data-test="`recall-submit-${question.id}`"
        :disabled="busy || !answer.trim()"
      >
        {{ busy ? t('recall.checking') : t('recall.submit') }}
      </UiButton>
    </form>
    <p v-if="error" class="recall-error" role="alert" :data-test="`recall-error-${question.id}`">{{ error }}</p>

    <div
      v-if="result"
      class="exam-correction"
      :class="result.correct ? 'exam-correction--correct' : 'exam-correction--wrong'"
      role="status"
      :data-test="`recall-feedback-${question.id}`"
    >
      <p class="exam-correction-status" :data-test="`recall-status-${question.id}`">
        <CorrectionMark :correct="result.correct">{{ result.correct ? t('recall.correct') : t('recall.incorrect') }}</CorrectionMark>
      </p>
      <p v-if="!result.correct" :data-test="`recall-given-${question.id}`">
        {{ t('recall.yourAnswer') }}
        <code v-if="isShortAnswer">{{ result.givenAnswer }}</code>
        <InlineText v-else :text="givenLabel" />
      </p>
      <p :data-test="`recall-expected-${question.id}`">
        {{ t('recall.correctAnswer') }}
        <code v-if="isShortAnswer" :lang="correctionLang('acceptedAnswers')">{{ expectedLabel }}</code>
        <InlineText v-else :text="expectedLabel" :lang="correctionLang(`options.${result.expectedAnswer}`)" />
      </p>
      <p v-if="explanation" class="exam-explanation" :data-test="`recall-explanation-${question.id}`">
        <span class="exam-explanation-label">{{ t('recall.why') }}</span>{{ ' ' }}<InlineText :text="explanation" :lang="correctionLang('explanation')" />
      </p>
      <ContentFallbackNotice v-if="correction" :localization="correctionLocalization" :field="[`question:${question.id}.explanation`, `question:${question.id}.acceptedAnswers`]" />
      <p v-if="result.correct && result.closedBook === false" class="recall-hint" :data-test="`recall-open-book-${question.id}`">{{ t('recall.openBook') }}</p>
      <p v-if="result.review?.scheduled" class="recall-hint" :data-test="`recall-review-${question.id}`">{{ tn('recall.scheduled', result.review.intervalDays) }}</p>
    </div>
  </div>
</template>

<script setup>
// Question du mini-quiz (story #28) : envoyée seule dès que l'apprenant la valide (POST .../recall), corrigée
// tout de suite par le serveur (réponse enregistrée + répétition espacée). 409 => `stale` : le quiz parent recharge.
import { computed, ref, watch } from 'vue'
import * as api from '../services/api'
import InlineText from './InlineText.vue'
import ContentFallbackNotice from './ContentFallbackNotice.vue'
import { contentLang } from '../contentLanguage'
import UiButton from './ui/UiButton.vue'
import CorrectionMark from './CorrectionMark.vue'
import { t, tn } from '../i18n'
import '../learningMessages'

const props = defineProps({
  courseId: { type: String, default: '' },
  section: { type: Number, default: 0 },
  question: { type: Object, required: true },
  index: { type: Number, required: true },
  total: { type: Number, required: true },
  disabled: { type: Boolean, default: false },
  // Story #129 : rapport `localization` du quiz (mention de repli, langue des textes)
  localization: { type: Object, default: null },
  // Story #139 : textes de la correction relus dans la langue affichée ({expectedLabel, explanation}) et leur rapport
  correction: { type: Object, default: null },
  correctionLocalization: { type: Object, default: null },
  // Story #140 : envoi de la réponse remplacé (quiz de révision mixte) : (questionId, answer) => Promise<résultat>
  submitAnswer: { type: Function, default: null },
  // Story #48 : correction déjà enregistrée côté serveur (quiz hebdomadaire rechargé) : question affichée corrigée
  initialResult: { type: Object, default: null }
})
const emit = defineEmits(['answered', 'stale'])

const answer = ref('')
const result = ref(props.initialResult)
watch(() => props.initialResult, (value) => { if (value) result.value = value })
const busy = ref(false)
const error = ref('')

const isShortAnswer = computed(() => props.question.type === 'SHORT_ANSWER')
const givenLabel = computed(() => props.question.options?.find((o) => o.id === result.value?.givenAnswer)?.label ?? result.value?.givenAnswer ?? '')
// Story #139 : textes relus après un changement de langue prioritaires sur ceux de la réponse d'origine
const expectedLabel = computed(() => props.correction?.expectedLabel ?? result.value?.expectedLabel ?? '')
const explanation = computed(() => props.correction?.explanation ?? result.value?.explanation ?? '')
const answerClass = computed(() => (result.value ? (result.value.correct ? 'exam-answer--correct' : 'exam-answer--wrong') : null))

// Story #151 : true = bonne réponse, false = réponse donnée fausse, null = rien à marquer.
function optionMark(optionId) {
  const r = result.value
  if (!r) return null
  if (optionId === r.expectedAnswer) return true
  return optionId === r.givenAnswer ? false : null
}

function optionClass(optionId) {
  const mark = optionMark(optionId)
  if (mark === null) return null
  return mark ? 'exam-option--correct' : 'exam-option--wrong'
}

/** Langue d'un texte de la correction (rapport de la relecture, sinon celui de la réponse d'origine). */
function correctionLang(field) {
  const localization = props.correction ? props.correctionLocalization : result.value?.localization
  return contentLang(localization ?? null, `question:${props.question.id}.${field}`)
}

async function submit() {
  if (busy.value || result.value || props.disabled || !answer.value.trim()) return
  busy.value = true
  error.value = ''
  try {
    result.value = props.submitAnswer
      ? await props.submitAnswer(props.question.id, answer.value)
      : await api.answerSectionRecall(props.courseId, props.section, props.question.id, answer.value)
    emit('answered', result.value)
  } catch (e) {
    if (e.status === 409) emit('stale')
    else if (e.status !== 401) error.value = t('recall.error')
  } finally {
    busy.value = false
  }
}
</script>
