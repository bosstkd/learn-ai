<!-- Story #48 : quiz de rappel HEBDOMADAIRE : 5 questions d'au moins 2 modules validés, tirées une fois par semaine
     par le serveur (GET reviews/weekly-quiz, figé jusqu'au lundi suivant), corrigées une à une (POST
     reviews/weekly-quiz/answers). Bilan par module : sous le seuil (60 %), les flashcards du module redeviennent dues.
     Réponses gardées par le serveur : un rechargement (ou un changement de langue) réaffiche les corrections. -->
<template>
  <section class="flashcards review-quiz weekly-quiz">
    <h1 class="ui-gradient-title" data-test="weekly-heading">{{ t('weeklyQuiz.title') }}</h1>
    <p class="hint">{{ t('weeklyQuiz.intro') }}</p>

    <p v-if="loading && !quiz" data-test="weekly-loading">{{ t('weeklyQuiz.loading') }}</p>

    <UiCard v-else-if="locked" tone="primary" data-test="weekly-locked">
      <EmptyState test-id="weekly-locked-text">{{ lockedText }}</EmptyState>
      <RouterLink :to="{ name: 'roadmap' }" class="course-link" data-test="back-to-roadmap">{{ t('reviews.backToRoadmap') }}</RouterLink>
    </UiCard>

    <UiAlert v-else-if="error" tone="error" data-test="weekly-error">
      {{ error }}
      <template #actions>
        <UiButton variant="secondary" data-test="weekly-retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>

    <template v-if="quiz && !locked">
      <p class="hint" data-test="weekly-rule">{{ t('weeklyQuiz.rule', { threshold: formatPercent(quiz.reviewThresholdPercent) }) }}</p>
      <p class="hint" role="status" data-test="weekly-progress">{{ t('weeklyQuiz.progress', { answered, total: questions.length }) }}</p>
      <ol class="review-quiz-list">
        <li v-for="(item, i) in questions" :key="item.id" class="review-quiz-item" :data-test="`weekly-item-${i}`">
          <p class="hint" :data-test="`weekly-module-${i}`">
            {{ t('weeklyQuiz.from') }}{{ ' ' }}<span :lang="contentLang(quiz.localization, `step:${item.stepId}.title`)">{{ item.stepTitle }}</span>
            ·
            <span :lang="contentLang(quiz.localization, `course:${item.courseId}.title`)">{{ item.courseTitle }}</span>
          </p>
          <RecallQuizQuestion
            :question="item.question"
            :course-id="item.courseId"
            :index="i"
            :total="questions.length"
            :localization="quiz.localization"
            :initial-result="item.correction ?? results[item.id] ?? null"
            :correction="item.correction ? { expectedLabel: item.correction.expectedLabel, explanation: item.correction.explanation } : null"
            :correction-localization="item.correction ? quiz.localization : null"
            :submit-answer="(_, answer) => submit(item, answer)"
            @stale="load"
          />
        </li>
      </ol>

      <UiCard v-if="summary" tone="primary" data-test="weekly-summary">
        <p data-test="weekly-score">
          {{ t('weeklyQuiz.summary', { correct: summary.correct, total: summary.total, score: formatPercent(summary.scorePercent) }) }}
        </p>
        <ul class="weekly-quiz-modules">
          <li v-for="m in summary.modules" :key="m.stepId" :data-test="`weekly-result-${m.stepId}`" :data-review="m.needsReview">
            <strong :lang="contentLang(quiz.localization, `step:${m.stepId}.title`)">{{ m.stepTitle }}</strong>{{ ' ' }}
            <span>{{ t('weeklyQuiz.moduleScore', { correct: m.correct, total: m.total, score: formatPercent(m.percent) }) }}</span>{{ ' ' }}
            <span v-if="!m.needsReview" class="hint" :data-test="`weekly-ok-${m.stepId}`">{{ t('weeklyQuiz.moduleOk') }}</span>
            <span v-else-if="m.requeuedCards > 0" class="hint" :data-test="`weekly-requeued-${m.stepId}`">
              {{ tn('weeklyQuiz.moduleReview', m.requeuedCards, { threshold: formatPercent(summary.reviewThresholdPercent) }) }}
            </span>
            <span v-else class="hint" :data-test="`weekly-requeued-${m.stepId}`">
              {{ t('weeklyQuiz.moduleReviewNew', { threshold: formatPercent(summary.reviewThresholdPercent) }) }}
            </span>
          </li>
        </ul>
        <p class="hint" data-test="weekly-next">{{ t('weeklyQuiz.next', { date: calendarDayLabel(quiz.nextWeekStart) }) }}</p>
        <RouterLink v-if="needsReview" :to="{ name: 'reviews' }" class="continue-button" data-test="weekly-review-cards">{{ t('weeklyQuiz.reviewCards') }}</RouterLink>
        <RouterLink :to="{ name: 'dashboard' }" class="course-link" data-test="weekly-back">{{ t('weeklyQuiz.backToDashboard') }}</RouterLink>
      </UiCard>
    </template>
  </section>
</template>

<script setup>
import { useActivityStudyTime } from '../composables/useActivityStudyTime'
import EmptyState from '../components/EmptyState.vue'
import { computed, onMounted, ref } from 'vue'
import RecallQuizQuestion from '../components/RecallQuizQuestion.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import * as api from '../services/api'
import { useRoadmapStore } from '../stores/roadmap'
import { formatPercent, t, tn } from '../i18n'
import '../examMessages'
import { calendarDayLabel } from '../components/statuses'
import { contentLang, watchContentLanguage } from '../contentLanguage'

const roadmapStore = useRoadmapStore()
const quiz = ref(null)
const loading = ref(true)
const locked = ref(false)
const lockedText = ref('')
const error = ref(null)
// corrections reçues pendant cette visite (par identifiant courseId:questionId) et dernier bilan reçu
const results = ref({})
const lastSummary = ref(null)

const questions = computed(() => quiz.value?.questions ?? [])
const answered = computed(() => questions.value.filter((q) => q.correction || results.value[q.id]).length)
const summary = computed(() => quiz.value?.summary ?? lastSummary.value)
const needsReview = computed(() => (summary.value?.modules ?? []).some((m) => m.needsReview))

// 401 : interception globale ; 404 WEEKLY_QUIZ_LOCKED : moins de 2 modules validés. Rechargement (langue, 409) :
// le serveur renvoie le même quiz avec les corrections déjà enregistrées, dans la langue affichée.
async function load() {
  loading.value = true
  error.value = null
  try {
    quiz.value = await api.getWeeklyQuiz(roadmapStore.selectedId || undefined)
    locked.value = false
    results.value = {}
  } catch (e) {
    if (e.code === 'WEEKLY_QUIZ_LOCKED') {
      locked.value = true
      lockedText.value = e.message
    } else if (e.status !== 401) {
      error.value = e.message
    }
  } finally {
    loading.value = false
  }
}

async function submit(item, answer) {
  const result = await api.answerWeeklyQuiz(item.id, answer, quiz.value?.roadmapId)
  results.value = { ...results.value, [item.id]: result }
  if (result.summary) lastSummary.value = result.summary
  return result
}

watchContentLanguage(load)
onMounted(load)

// Story #157 : temps actif passé sur cet écran (tableau de bord « Temps d'apprentissage »).
useActivityStudyTime('WEEKLY_QUIZ')
</script>
