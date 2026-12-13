<!-- Story #140 : quiz de révision MIXTE : questions des examens des cours validés (story #65 : au moins 2, tirage
     pondéré vers les scores d'examen les plus faibles, bilan par thème à la fin), alternées d'un cours à
     l'autre (pratique entrelacée), corrigées une à une (POST reviews/quiz/answers) ; ne compte ni pour les examens ni
     pour les flashcards. Textes dans la langue affichée (attribut lang, mention de repli par question) ; changement de
     langue => énoncés relus en place (GET reviews/quiz/questions) et corrections relues (reread), réponses gardées. -->
<template>
  <section class="flashcards review-quiz">
    <h1 class="ui-gradient-title" data-test="quiz-heading">{{ t('reviewQuiz.title') }}</h1>
    <p class="hint">{{ t('reviewQuiz.intro') }}</p>

    <p v-if="loading" data-test="quiz-loading">{{ t('reviewQuiz.loading') }}</p>

    <UiCard v-else-if="empty" tone="primary" data-test="quiz-empty">
      <EmptyState>{{ emptyMin == null ? emptyMessage : t('reviewQuiz.empty', { min: emptyMin }) }}</EmptyState>
      <RouterLink :to="{ name: 'roadmap' }" class="course-link" data-test="back-to-roadmap">{{ t('reviews.backToRoadmap') }}</RouterLink>
    </UiCard>

    <UiAlert v-else-if="error" tone="error" data-test="quiz-error">
      {{ error }}
      <template #actions>
        <UiButton variant="secondary" data-test="quiz-retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>

    <template v-else-if="quiz">
      <p class="hint" data-test="quiz-not-scored">{{ t('reviewQuiz.notScored') }}</p>
      <p class="hint" role="status" data-test="quiz-progress">{{ t('reviewQuiz.progress', { answered: score.answered, total: questions.length }) }}</p>
      <ol class="review-quiz-list">
        <li v-for="(item, i) in questions" :key="item.id" class="review-quiz-item" :data-test="`quiz-item-${i}`">
          <p class="hint" :data-test="`quiz-course-${i}`">
            {{ t('reviewQuiz.from') }}{{ ' ' }}<span :lang="contentLang(quiz.localization, `course:${item.courseId}.title`)">{{ item.courseTitle }}</span>
          </p>
          <RecallQuizQuestion
            :question="item.question"
            :course-id="item.courseId"
            :index="i"
            :total="questions.length"
            :localization="quiz.localization"
            :correction="corrections[item.id] ?? null"
            :correction-localization="correctionLocalizations[item.id] ?? null"
            :submit-answer="(_, answer) => submit(item, answer)"
          />
        </li>
      </ol>
      <UiCard v-if="finished" tone="primary" data-test="quiz-summary">
        <p data-test="quiz-score">{{ t('reviewQuiz.summary', { correct: score.correct, total: questions.length }) }}</p>
        <!-- Story #65 : résultat par thème (cours), thèmes à retravailler d'abord avec un lien vers leurs points clés. -->
        <h2 class="review-quiz-themes-title">{{ t('reviewQuiz.themes.title') }}</h2>
        <p class="hint" data-test="quiz-themes-rule">{{ t('reviewQuiz.themes.rule', { threshold: formatPercent(threshold) }) }}</p>
        <p v-if="!themesToReview" data-test="quiz-themes-ok">{{ t('reviewQuiz.themes.allGood') }}</p>
        <ul class="review-quiz-themes" data-test="quiz-themes">
          <li v-for="theme in themes" :key="theme.courseId" class="review-quiz-theme" :data-test="`quiz-theme-${theme.courseId}`" :data-review="String(theme.toReview)">
            <span class="review-quiz-theme-title" :lang="contentLang(quiz.localization, `course:${theme.courseId}.title`)">{{ theme.courseTitle }}</span>
            <span :data-test="`quiz-theme-score-${theme.courseId}`">{{ t('reviewQuiz.themes.score', { correct: theme.correct, total: theme.total, percent: formatPercent(theme.percent) }) }}</span>
            <UiBadge :tone="theme.toReview ? 'warning' : 'success'" :data-test="`quiz-theme-state-${theme.courseId}`">{{ theme.toReview ? t('reviewQuiz.themes.toReview') : t('reviewQuiz.themes.ok') }}</UiBadge>
            <RouterLink v-if="theme.toReview" :to="{ name: 'course-takeaways', params: { courseId: theme.courseId } }" class="course-link" :data-test="`quiz-theme-review-${theme.courseId}`">{{ t('reviewQuiz.themes.reread') }}</RouterLink>
          </li>
        </ul>
        <p class="hint" data-test="quiz-weighting">{{ t('reviewQuiz.themes.weighting') }}</p>
        <UiButton data-test="quiz-again" @click="load">{{ t('reviewQuiz.again') }}</UiButton>
        <RouterLink :to="{ name: 'roadmap' }" class="course-link" data-test="back-to-roadmap">{{ t('reviews.backToRoadmap') }}</RouterLink>
      </UiCard>
    </template>
  </section>
</template>

<script setup>
import { useActivityStudyTime } from '../composables/useActivityStudyTime'
import { computed, onMounted, ref } from 'vue'
import RecallQuizQuestion from '../components/RecallQuizQuestion.vue'
import EmptyState from '../components/EmptyState.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import UiBadge from '../components/ui/UiBadge.vue'
import * as api from '../services/api'
import { useRoadmapStore } from '../stores/roadmap'
import { formatPercent, t } from '../i18n'
import '../examMessages'
import { contentLang, watchContentLanguage } from '../contentLanguage'
import { quizIds, quizScore, withQuizTexts } from '../reviewQuizLanguage'
import { DEFAULT_REVIEW_THRESHOLD_PERCENT, quizMinCourses, quizThemes } from '../reviewQuizThemes'

const roadmapStore = useRoadmapStore()
const quiz = ref(null)
const loading = ref(true)
const empty = ref(false)
// Story #163 : seuil du 404 REVIEW_QUIZ_EMPTY (params.min), sinon celui de la roadmap ; inconnu => message du serveur.
const emptyMin = ref(null)
const emptyMessage = ref('')
const error = ref(null)
// résultats par identifiant de quiz (courseId:questionId) et réponses données (pour relire la correction)
const results = ref({})
const answers = ref({})
const corrections = ref({})
const correctionLocalizations = ref({})

const questions = computed(() => quiz.value?.questions ?? [])
const score = computed(() => quizScore(results.value))
const finished = computed(() => questions.value.length > 0 && score.value.answered === questions.value.length)
const threshold = computed(() => quiz.value?.reviewThresholdPercent ?? DEFAULT_REVIEW_THRESHOLD_PERCENT)
const themes = computed(() => quizThemes(questions.value, results.value, threshold.value))
const themesToReview = computed(() => themes.value.filter((theme) => theme.toReview).length)

// 401 : interception globale ; 404 REVIEW_QUIZ_EMPTY : moins de 2 cours validés (story #65).
async function load() {
  loading.value = true
  error.value = null
  empty.value = false
  results.value = {}
  answers.value = {}
  corrections.value = {}
  correctionLocalizations.value = {}
  try {
    quiz.value = await api.getReviewQuiz(roadmapStore.roadmapId || undefined)
  } catch (e) {
    quiz.value = null
    if (e.code === 'REVIEW_QUIZ_EMPTY') {
      empty.value = true
      const min = Number(e.params?.min)
      emptyMin.value = Number.isInteger(min) && min > 0 ? min : quizMinCourses(roadmapStore.roadmap)
      emptyMessage.value = e.message
    }
    else if (e.status !== 401) error.value = e.message
  } finally {
    loading.value = false
  }
}

async function submit(item, answer) {
  const result = await api.answerReviewQuiz(item.id, answer)
  results.value = { ...results.value, [item.id]: result }
  answers.value = { ...answers.value, [item.id]: answer }
  return result
}

// Langue changée : énoncés et corrections relus ; échec => textes précédents gardés.
let textsRequest = 0
async function reloadTexts() {
  if (!quiz.value || !questions.value.length) return
  const requestId = ++textsRequest
  try {
    const texts = await api.getReviewQuizTexts(quizIds(questions.value), quiz.value.roadmapId || undefined)
    if (requestId !== textsRequest || !quiz.value) return
    quiz.value = { ...quiz.value, questions: withQuizTexts(quiz.value.questions, texts?.questions),
      localization: texts?.localization ?? null }
    for (const [id, answer] of Object.entries(answers.value)) {
      const reread = await api.answerReviewQuiz(id, answer, true)
      if (requestId !== textsRequest) return
      corrections.value = { ...corrections.value, [id]: { expectedLabel: reread.expectedLabel, explanation: reread.explanation } }
      correctionLocalizations.value = { ...correctionLocalizations.value, [id]: reread.localization ?? null }
    }
  } catch {
    // 401 : interception globale ; autre erreur : textes de l'autre langue conservés
  }
}
watchContentLanguage(reloadTexts)

onMounted(load)

// Story #157 : temps actif passé sur cet écran (tableau de bord « Temps d'apprentissage »).
useActivityStudyTime('REVIEW_QUIZ')
</script>
