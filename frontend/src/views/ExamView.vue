<template>
  <section class="exam-page">
    <RouterLink :to="{ name: 'course', params: { courseId } }" class="back-link" data-test="back-to-course">← {{ t('exam.backToCourse') }}</RouterLink>

    <p v-if="loading" data-test="loading">{{ t('exam.loading') }}</p>

    <div v-else-if="error" class="alert" role="alert" data-test="exam-error">
      <p class="alert-title">{{ errorTitle }}</p>
      <template v-if="error.status === 403">
        <p>{{ t('common.validateFirst') }}</p>
        <ul data-test="exam-prerequisites">
          <li v-for="p in error.missingPrerequisites" :key="prerequisiteKey(p)" :data-test="`missing-${prerequisiteKey(p)}`">{{ prerequisiteLabel(p) }}<span v-if="!isEmptyStepPrerequisite(p)" class="hint"> ({{ p.stepTitle }})</span></li>
        </ul>
      </template>
      <button v-else-if="error.status !== 404" type="button" class="retry-button" data-test="retry" @click="load">{{ t('common.retry') }}</button>
    </div>

    <template v-else-if="exam">
      <header class="course-header">
        <p class="course-step">{{ t('exam.kicker') }}</p>
        <h1 data-test="exam-heading">{{ exam.courseTitle }}</h1>
        <p class="hint">
          {{ tn('exam.intro', exam.questions.length, { threshold: exam.passThresholdPercent }) }}
        </p>
        <p v-if="exam.questionBankSize > exam.questions.length" class="hint" data-test="exam-bank">
          {{ t('exam.bank', { bank: exam.questionBankSize }) }}
        </p>
        <p v-if="reloaded && !result" class="alert" role="status" data-test="exam-reloaded">{{ t('exam.reloaded') }}</p>
        <p v-if="history?.attempts" class="hint" data-test="exam-history">
          <span data-test="exam-attempts">{{ attemptsSummary(history) }}</span>
          <template v-if="nextReviewLabel(history)"> · <span data-test="exam-next-review">{{ nextReviewLabel(history) }}</span></template>
        </p>
        <p v-if="!result && missedFirst" class="hint" data-test="exam-missed-first">
          {{ t('exam.missedFirst') }}
        </p>
      </header>

      <div v-if="result" class="exam-result" :class="result.passed ? 'exam-result--passed' : 'exam-result--failed'" role="status" data-test="exam-result">
        <p class="alert-title" data-test="exam-score">
          {{ result.passed ? t('exam.passed') : t('exam.notPassed') }} — {{ result.correct }}/{{ result.total }} ({{ result.scorePercent }}%)
        </p>
        <p v-if="result.passed && result.validation?.unlockedSteps?.length" data-test="unlocked-steps">
          {{ t('exam.unlocked', { steps: result.validation.unlockedSteps.map((s) => s.title).join(', ') }) }}
        </p>
        <p v-else-if="result.passed">{{ t('exam.validated') }}</p>
        <p v-if="result.passed && result.history?.nextReviewAt" data-test="exam-review-planned">
          {{ t('exam.reviewPlanned', { date: formatDay(result.history.nextReviewAt) }) }}
        </p>
        <p v-else>{{ t('exam.tryAgainHint') }}</p>
      </div>

      <form novalidate @submit.prevent="submit">
        <fieldset
          v-for="(q, i) in exam.questions"
          :key="q.id"
          class="exam-question"
          :data-test="`question-${q.id}`"
          :disabled="Boolean(result)"
        >
          <legend>{{ i + 1 }}. <InlineText :text="q.prompt" /></legend>
          <label v-for="o in q.options" :key="o.id" class="exam-option" :class="optionClass(q.id, o.id)">
            <input
              v-model="answers[q.id]"
              type="radio"
              :name="q.id"
              :value="o.id"
              :data-test="`option-${q.id}-${o.id}`"
            />
            <InlineText :text="o.label" />
          </label>
          <p v-if="correctionOf(q.id)" class="hint" :data-test="`correction-${q.id}`">
            {{ correctionOf(q.id).correct ? t('exam.correct') : t('exam.incorrect') }} <InlineText :text="correctionOf(q.id).explanation" />
          </p>
        </fieldset>

        <div v-if="submitError" class="alert" role="alert" data-test="submit-error">{{ submitError }}</div>

        <button v-if="!result" type="submit" :disabled="submitting" data-test="exam-submit">
          {{ submitting ? t('exam.checking') : t('exam.submit') }}
        </button>
      </form>

      <div v-if="result" class="section-nav">
        <button v-if="!result.passed" type="button" class="nav-button" data-test="exam-retry" @click="retry">{{ t('exam.retry') }}</button>
        <RouterLink :to="{ name: 'roadmap' }" data-test="exam-to-roadmap">{{ t('common.backToRoadmap') }}</RouterLink>
      </div>
    </template>
  </section>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import * as api from '../services/api'
import { useRoadmapStore } from '../stores/roadmap'
import {
  attemptsSummary, formatDay, isEmptyStepPrerequisite, nextReviewLabel, prerequisiteKey, prerequisiteLabel
} from '../components/statuses'
import { t, tn } from '../i18n'
import InlineText from '../components/InlineText.vue'

// Message du serveur pour un cours sans examen (comparé, jamais affiché tel quel).
const EXAM_NOT_FOUND = 'Exam not found.'

const route = useRoute()
const roadmap = useRoadmapStore()

const courseId = computed(() => route.params.courseId)
const exam = ref(null)
const loading = ref(false)
const error = ref(null)
const answers = reactive({})
const result = ref(null)
const submitting = ref(false)
const submitError = ref(null)
// Examen rechargé parce que l'envoi ne correspondait plus au dernier tirage (409 : autre onglet, déjà corrigé).
const reloaded = ref(false)

const errorTitle = computed(() =>
  error.value?.status === 404 && error.value.message === EXAM_NOT_FOUND ? t('exam.noExam') : error.value?.message)
// Historique des tentatives : celui de la correction (tentative comprise) sinon celui servi avec l'examen.
const history = computed(() => result.value?.history ?? exam.value?.history ?? null)
// Une tentative précédente a des erreurs : ces questions sont reposées en premier (ordre choisi par l'API).
const missedFirst = computed(() => {
  const last = exam.value?.history?.recent?.[0]
  return Boolean(last && last.correct < last.total)
})

function correctionOf(questionId) {
  return result.value?.corrections?.find((c) => c.questionId === questionId) ?? null
}

function optionClass(questionId, optionId) {
  const c = correctionOf(questionId)
  if (!c) return null
  if (optionId === c.correctOptionId) return 'exam-option--correct'
  return optionId === c.answer ? 'exam-option--wrong' : null
}

function reset() {
  for (const key of Object.keys(answers)) delete answers[key]
  result.value = null
  submitError.value = null
}

// 401 : géré par le client API (fin de session et retour à la connexion).
async function load({ afterConflict = false } = {}) {
  reloaded.value = afterConflict
  loading.value = true
  error.value = null
  exam.value = null
  reset()
  try {
    exam.value = await api.getExam(courseId.value)
  } catch (e) {
    error.value = e
  } finally {
    loading.value = false
  }
}

async function submit() {
  submitError.value = null
  if (exam.value.questions.some((q) => !answers[q.id])) {
    submitError.value = t('exam.answerRequired')
    return
  }
  submitting.value = true
  try {
    result.value = await api.submitExam(courseId.value, { ...answers })
    // Cours validé : statuts et modules débloqués à jour sur la roadmap.
    if (result.value.passed) await roadmap.load()
  } catch (e) {
    if (e.status === 409) {
      // Les questions tirées ont changé (examen rechargé ailleurs ou déjà corrigé) : nouveau tirage.
      submitting.value = false
      await load({ afterConflict: true })
      return
    }
    submitError.value = e.message
  } finally {
    submitting.value = false
  }
}

// Nouvelle tentative : l'examen est rechargé (nouveau tirage dans la banque, questions ratées en premier).
function retry() {
  load()
}

watch(courseId, (id) => id && load(), { immediate: true })
</script>
