<!-- Story #122 : examen sur la charte (UiAlert, UiButton, variables de src/styles/tokens.css ; styles/screens/exam.css). -->
<template>
  <section class="exam-page">
    <RouterLink :to="{ name: 'course', params: { courseId } }" class="back-link" data-test="back-to-course">← {{ t('exam.backToCourse') }}</RouterLink>

    <p v-if="loading" data-test="loading">{{ t('exam.loading') }}</p>

    <UiAlert v-else-if="cooldown" tone="warning" :title="t('exam.cooldownTitle')" class="exam-cooldown" role="status" data-test="exam-cooldown">
      <p v-if="retryRuleLabel(cooldown.history)" class="hint" data-test="exam-retry-rule">{{ retryRuleLabel(cooldown.history) }}</p>
      <p v-if="retryWaitLabel(cooldown.retryAvailableAt, now)" data-test="exam-retry-wait">{{ retryWaitLabel(cooldown.retryAvailableAt, now) }}</p>
      <template v-else>
        <p data-test="exam-cooldown-over">{{ t('exam.cooldownReady') }}</p>
        <UiButton data-test="exam-start" @click="load()">{{ t('exam.start') }}</UiButton>
      </template>
      <p v-if="cooldown.history?.attempts" class="hint" data-test="exam-history">
        <span data-test="exam-attempts">{{ attemptsSummary(cooldown.history) }}</span>
      </p>
      <ExamAttemptHistory :history="cooldown.history" />
    </UiAlert>

    <UiAlert v-else-if="error" tone="error" :title="errorTitle" data-test="exam-error">
      <template v-if="error.status === 403 && error.unreadSections?.length">
        <p>{{ t('exam.readFirst') }}</p>
        <ul class="exam-unread" data-test="exam-unread">
          <li v-for="s in error.unreadSections" :key="s.order" :data-test="`unread-${s.order}`">
            <RouterLink :to="{ name: 'course', params: { courseId }, query: { section: String(s.order) } }" class="course-link">{{ s.title }}</RouterLink>
          </li>
        </ul>
      </template>
      <template v-else-if="error.status === 403">
        <p>{{ t('common.validateFirst') }}</p>
        <ul data-test="exam-prerequisites">
          <li v-for="p in error.missingPrerequisites" :key="prerequisiteKey(p)" :data-test="`missing-${prerequisiteKey(p)}`">{{ prerequisiteLabel(p) }}<span v-if="!isEmptyStepPrerequisite(p)" class="hint"> ({{ p.stepTitle }})</span></li>
        </ul>
      </template>
      <template v-if="error.status !== 403 && error.status !== 404" #actions>
        <UiButton variant="secondary" data-test="retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>

    <template v-else-if="exam">
      <header class="course-header">
        <p class="course-step">{{ t('exam.kicker') }}</p>
        <div class="course-title-row">
          <h1 class="ui-gradient-title" data-test="exam-heading" :lang="contentLang(exam.localization, `course:${courseId}.title`)">{{ exam.courseTitle }}</h1>
          <EnglishContentBadge :localization="exam.localization" :scope="['question:']" />
        </div>
        <p class="hint">
          {{ tn('exam.intro', exam.questions.length, { threshold: formatPercent(exam.passThresholdPercent) }) }}
        </p>
        <p v-if="!result && retryRuleLabel(history)" class="hint" data-test="exam-retry-rule">{{ retryRuleLabel(history) }}</p>
        <p v-if="exam.questionBankSize > exam.questions.length" class="hint" data-test="exam-bank">
          {{ t('exam.bank', { bank: exam.questionBankSize }) }}
        </p>
        <UiAlert v-if="reloaded && !result" tone="info"><span data-test="exam-reloaded">{{ t('exam.reloaded') }}</span></UiAlert>
        <p v-if="history?.attempts" class="hint" data-test="exam-history">
          <span data-test="exam-attempts">{{ attemptsSummary(history) }}</span>
          <template v-if="nextReviewLabel(history)"> · <span data-test="exam-next-review">{{ nextReviewLabel(history) }}</span></template>
        </p>
        <template v-if="!result && history?.attempts">
          <p v-if="exam.recalledQuestions > 0" class="hint" data-test="exam-recalled-questions">
            {{ tn('exam.recalledQuestions', exam.recalledQuestions) }}
          </p>
          <p v-if="exam.repeatedQuestions > 0" class="hint" data-test="exam-repeated-questions">
            {{ tn('exam.repeatedQuestions', exam.repeatedQuestions) }}
          </p>
          <p v-else-if="!(exam.recalledQuestions > 0)" class="hint" data-test="exam-different-questions">{{ t('exam.differentQuestions') }}</p>
        </template>
        <ExamAttemptHistory :history="history" />
      </header>

      <p v-if="result && restored" class="hint" role="status" data-test="exam-correction-restored">{{ t('exam.correctionRestored') }}</p>
      <p v-if="result && restored && result.questionsSource && result.questionsSource !== 'FROZEN'" class="hint" data-test="exam-correction-approximate">{{ t('exam.correctionApproximate') }}</p>

      <div v-if="result" class="exam-result" :class="result.passed ? 'exam-result--passed' : 'exam-result--failed'" role="status" data-test="exam-result">
        <!-- Story #151 : RÉUSSITE seulement : illustration + micro-animation de célébration (<= 800 ms, jeton
             --animation-celebrate ; neutralisée par base.css sous prefers-reduced-motion). Échec : aucune célébration. -->
        <div v-if="result.passed" class="exam-celebration" data-test="exam-celebration">
          <IllustrationSuccess class="exam-illustration" />
          <p class="exam-celebration-text"><IconSparkles />{{ t('exam.celebration') }}</p>
        </div>
        <p class="exam-status" :class="result.passed ? 'exam-status--validated' : 'exam-status--not-validated'" data-test="exam-status">
          <IconCheck v-if="result.passed" /><IconAlert v-else />{{ result.passed ? t('exam.statusValidated') : t('exam.statusNotValidated') }}
        </p>
        <p class="alert-title exam-score" data-test="exam-score">
          {{ t('exam.score', { outcome: result.passed ? t('exam.passed') : t('exam.notPassed'), correct: result.correct, total: result.total, score: formatPercent(result.scorePercent) }) }}
        </p>
        <p class="hint" data-test="exam-threshold">{{ t('exam.threshold', { threshold: formatPercent(result.passThresholdPercent) }) }}</p>
        <p data-test="exam-mistakes">
          {{ mistakes ? tn('exam.mistakes', mistakes) : t('exam.noMistakes') }}
        </p>
        <div v-if="reviewSections.length" data-test="exam-review-sections">
          <p>{{ t('exam.reviewSectionsTitle') }}</p>
          <ul>
            <li v-for="s in reviewSections" :key="s.order" :data-test="`review-${s.order}`">
              <RouterLink :to="correctionSectionRoute(courseId, s.order)" class="course-link">{{ t('exam.reviewSectionItem', { order: s.order, title: s.title }) }}</RouterLink>
              <span class="hint"> ({{ tn('exam.sectionMistakes', s.mistakes) }})</span>
            </li>
          </ul>
        </div>
        <p v-if="result.passed && result.validation?.unlockedSteps?.length" data-test="unlocked-steps">
          {{ t('exam.unlocked', { steps: result.validation.unlockedSteps.map((s) => s.title).join(', ') }) }}
        </p>
        <p v-else-if="result.passed">{{ t('exam.validated') }}</p>
        <p v-if="result.passed && result.history?.nextReviewAt" data-test="exam-review-planned">
          {{ t('exam.reviewPlanned', { date: formatDay(result.history.nextReviewAt) }) }}
        </p>
        <p v-else>{{ t('exam.tryAgainHint') }}</p>
        <p v-if="!result.passed && retryWaitLabel(result.history?.retryAvailableAt, now)" data-test="exam-retry-wait">
          {{ retryWaitLabel(result.history?.retryAvailableAt, now) }}
        </p>
      </div>

      <form novalidate @submit.prevent="submit">
        <!-- Story #38 : une question par écran avant l'envoi (navigation libre), toutes après la correction. -->
        <template v-if="!result">
          <p class="hint exam-progress" data-test="exam-progress" aria-live="polite">
            {{ t('exam.progress', { current: current + 1, total: exam.questions.length }) }} ·
            <span data-test="exam-answered">{{ t('exam.answered', { answered: answeredCount, total: exam.questions.length }) }}</span>
          </p>
          <nav class="exam-nav" :aria-label="t('exam.navLabel')" data-test="exam-nav">
            <UiButton
              v-for="(q, i) in exam.questions"
              :key="q.id"
              variant="secondary"
              class="exam-nav-item"
              :class="{ 'exam-nav-item--current': i === current, 'exam-nav-item--answered': isAnswered(q) }"
              :aria-current="i === current ? 'step' : null"
              :aria-label="t('exam.goTo', { number: i + 1 })"
              :data-test="`exam-goto-${i + 1}`"
              @click="goTo(i)"
            >{{ i + 1 }}</UiButton>
          </nav>
        </template>

        <div v-for="(q, i) in exam.questions" v-show="result || i === current" :key="q.id" :data-test="`exam-slide-${i + 1}`">
          <component
            :is="q.type === 'SHORT_ANSWER' ? ExamShortAnswerQuestion : ExamChoiceQuestion"
            v-model="answers[q.id]"
            :question="q"
            :number="i + 1"
            :correction="correctionOf(q.id)"
            :course-id="courseId"
            :localization="exam.localization ?? null"
            :correction-localization="result?.localization ?? null"
            :disabled="Boolean(result)"
          />
        </div>

        <div v-if="!result" class="section-nav">
          <UiButton variant="secondary" data-test="exam-prev" :disabled="current === 0" @click="goTo(current - 1)">← {{ t('exam.previous') }}</UiButton>
          <UiButton v-if="!isLast" variant="secondary" data-test="exam-next" @click="goTo(current + 1)">{{ t('exam.next') }} →</UiButton>
        </div>

        <UiAlert v-if="submitError" tone="error"><span data-test="submit-error">{{ submitError }}</span></UiAlert>

        <UiButton v-if="!result && (isLast || allAnswered)" type="submit" block class="exam-submit" :disabled="submitting" data-test="exam-submit">
          {{ submitting ? t('exam.checking') : t('exam.submit') }}
        </UiButton>
      </form>

      <div v-if="result" class="section-nav">
        <UiButton v-if="!result.passed" data-test="exam-retry" :disabled="retryBlocked" @click="retry">{{ t('exam.retry') }}</UiButton>
        <RouterLink :to="{ name: 'roadmap' }" class="back-link" data-test="exam-to-roadmap">{{ t('common.backToRoadmap') }}</RouterLink>
      </div>

      <!-- Story #61 : exercice de code noté de certains examens (demandé seulement s'il existe). -->
      <CodeExercise v-if="exam.codeExercise" :key="courseId" :course-id="courseId" />
    </template>
  </section>
</template>

<script setup>
import IllustrationSuccess from '../components/illustrations/IllustrationSuccess.vue'
import { IconAlert, IconCheck, IconSparkles } from '../components/icons'
import { computed, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import * as api from '../services/api'
import { clearCorrection, readCorrection, saveCorrection } from '../examCorrections'
import { withCorrectionTexts, withQuestionTexts } from '../examLanguage'
import { contentLang, contentLanguage, watchContentLanguage } from '../contentLanguage'
import { useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'
import {
  attemptsSummary, correctionSectionRoute, formatDay, isEmptyStepPrerequisite, mistakesCount, nextReviewLabel, prerequisiteKey,
  prerequisiteLabel, retryRuleLabel, retryWaitLabel, retryWaitMs, sectionsToReview
} from '../components/statuses'
import ExamAttemptHistory from '../components/ExamAttemptHistory.vue'
import CodeExercise from '../components/CodeExercise.vue'
import EnglishContentBadge from '../components/EnglishContentBadge.vue'
import { formatPercent, t, tn } from '../i18n'
import '../examMessages'
import ExamChoiceQuestion from '../components/ExamChoiceQuestion.vue'
import ExamShortAnswerQuestion from '../components/ExamShortAnswerQuestion.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'

// Cours sans examen : code de l'API (story #117) ; ancien serveur sans code : son message (comparé, jamais affiché).
const EXAM_NOT_FOUND_CODE = 'EXAM_NOT_FOUND'
const EXAM_NOT_FOUND = 'Exam not found.'
const isNoExam = (e) => e?.status === 404 && (e.code === EXAM_NOT_FOUND_CODE || (!e.code && e.message === EXAM_NOT_FOUND))

const route = useRoute()
const router = useRouter()
const roadmap = useRoadmapStore()
const auth = useAuthStore()

const courseId = computed(() => route.params.courseId)
const exam = ref(null)
const loading = ref(false)
const error = ref(null)
const answers = reactive({})
const result = ref(null)
const submitting = ref(false)
const submitError = ref(null)
// Story #27 : correction conservée réaffichée au retour d'une section du cours (`?correction=1`).
const restored = ref(false)
// Examen rechargé parce que l'envoi ne correspondait plus au dernier tirage (409 : autre onglet, déjà corrigé).
const reloaded = ref(false)
// Story #23 : examen échoué il y a moins que le délai configuré (429) : {retryAvailableAt, history}.
const cooldown = ref(null)
// Heure courante (ms), rafraîchie chaque seconde tant qu'un délai est en cours (compte à rebours).
const now = ref(Date.now())
let ticker = null

function tick() {
  now.value = Date.now()
  const pending = cooldown.value?.retryAvailableAt ?? result.value?.history?.retryAvailableAt
  if (!retryWaitMs(pending, now.value)) stopTicker()
}

function startTicker() {
  now.value = Date.now()
  if (!ticker) ticker = setInterval(tick, 1000)
}

function stopTicker() {
  if (ticker) clearInterval(ticker)
  ticker = null
}

onUnmounted(stopTicker)

// Délai encore en cours après l'échec qui vient d'être corrigé : « Try again » désactivé.
const retryBlocked = computed(() => retryWaitMs(result.value?.history?.retryAvailableAt, now.value) > 0)

const errorTitle = computed(() =>
  isNoExam(error.value) ? t('exam.noExam') : error.value?.message)
// Historique des tentatives : celui de la correction (tentative comprise) sinon celui servi avec l'examen.
const history = computed(() => result.value?.history ?? exam.value?.history ?? null)

// Story #38 : question affichée (index dans exam.questions) avant l'envoi.
const current = ref(0)
const isLast = computed(() => current.value >= (exam.value?.questions.length ?? 1) - 1)

function isAnswered(q) {
  return Boolean(answers[q.id]?.trim())
}

const answeredCount = computed(() => exam.value?.questions.filter(isAnswered).length ?? 0)
const allAnswered = computed(() => Boolean(exam.value) && answeredCount.value === exam.value.questions.length)

function goTo(index) {
  const total = exam.value?.questions.length ?? 0
  current.value = Math.min(Math.max(index, 0), Math.max(total - 1, 0))
}

// Story #39 : bilan de la correction (erreurs, sections du cours à relire).
const mistakes = computed(() => mistakesCount(result.value?.corrections))
const reviewSections = computed(() => sectionsToReview(result.value?.corrections))

function correctionOf(questionId) {
  return result.value?.corrections?.find((c) => c.questionId === questionId) ?? null
}

function reset() {
  for (const key of Object.keys(answers)) delete answers[key]
  result.value = null
  submitError.value = null
  current.value = 0
}

// 401 : géré par le client API (fin de session et retour à la connexion).
async function load({ afterConflict = false } = {}) {
  reloaded.value = afterConflict
  loading.value = true
  error.value = null
  exam.value = null
  cooldown.value = null
  stopTicker()
  reset()
  restored.value = false
  // Story #27 : retour depuis une section du cours => la correction conservée, sans nouveau tirage : celle de
  // l'onglet (sans requête), sinon (story #113 : autre onglet, navigateur rouvert) celle enregistrée par le serveur.
  const wanted = route.query.correction === '1' && !afterConflict
  let saved = wanted ? readCorrection(auth.user?.id, courseId.value) : null
  if (wanted && !saved) saved = await serverCorrection()
  if (saved) {
    exam.value = saved.exam
    Object.assign(answers, saved.answers)
    result.value = saved.result
    restored.value = true
    loading.value = false
    if (!saved.result.passed && retryWaitMs(saved.result.history?.retryAvailableAt, Date.now())) startTicker()
    // Story #130 : correction gardée dans une autre langue => textes relus, résultat inchangé.
    if (saved.language && saved.language !== contentLanguage()) await reloadForLanguage()
    return
  }
  try {
    exam.value = await api.getExam(courseId.value)
  } catch (e) {
    if (e.status === 429 && e.retryAvailableAt) {
      // Échec récent : le serveur impose un délai ; l'historique reste consultable pendant l'attente.
      cooldown.value = { retryAvailableAt: e.retryAvailableAt, history: null }
      startTicker()
      cooldown.value.history = await api.getExamHistory(courseId.value).catch(() => null)
    } else {
      error.value = e
    }
  } finally {
    loading.value = false
  }
}

// Correction de la dernière tentative enregistrée par le serveur ; null si aucune (404) ou en cas d'erreur : l'examen
// est alors chargé normalement.
async function serverCorrection() {
  try {
    const saved = await api.getLatestExamCorrection(courseId.value)
    if (!saved?.exam?.questions || !Array.isArray(saved?.result?.corrections)) return null
    const localization = saved.localization ?? null
    const restoredExam = { ...saved.exam, localization }
    // Story #157 : tentative antérieure à la copie figée => questions reconstituées (approchées), signalé.
    const restoredResult = { ...saved.result, localization, questionsSource: saved.questionsSource ?? 'FROZEN' }
    const answersOf = saved.answers ?? {}
    saveCorrection(auth.user?.id, courseId.value, { exam: restoredExam, answers: answersOf, result: restoredResult, language: contentLanguage() })
    return { exam: restoredExam, answers: answersOf, result: restoredResult }
  } catch {
    return null
  }
}

async function submit() {
  submitError.value = null
  const missing = exam.value.questions.findIndex((q) => !isAnswered(q))
  if (missing >= 0) {
    // Retour à la première question sans réponse.
    submitError.value = t('exam.answerRequired')
    goTo(missing)
    return
  }
  submitting.value = true
  try {
    result.value = await api.submitExam(courseId.value, { ...answers })
    saveCorrection(auth.user?.id, courseId.value, { exam: exam.value, answers: { ...answers }, result: result.value, language: contentLanguage() })
    // Cours validé : statuts et modules débloqués à jour sur la roadmap.
    if (result.value.passed) await roadmap.load()
    else if (result.value.history?.retryAvailableAt) startTicker()
  } catch (e) {
    if (e.status === 409) {
      // Les questions tirées ont changé (examen rechargé ailleurs ou déjà corrigé) : nouveau tirage.
      submitting.value = false
      await load({ afterConflict: true })
      return
    }
    if (e.status === 429 && e.retryAvailableAt) {
      // Tirage envoyé une seconde fois juste après un échec (autre onglet) : attente imposée.
      submitting.value = false
      exam.value = null
      cooldown.value = { retryAvailableAt: e.retryAvailableAt, history: null }
      startTicker()
      cooldown.value.history = await api.getExamHistory(courseId.value).catch(() => null)
      return
    }
    submitError.value = e.message
  } finally {
    submitting.value = false
  }
}

// Nouvelle tentative : l'examen est rechargé (nouveau tirage dans la banque, questions ratées en premier).
// La correction conservée est oubliée : elle ne doit pas réapparaître à la place du nouvel examen.
async function retry() {
  clearCorrection(auth.user?.id, courseId.value)
  if (route.query.correction) {
    const { correction: _ignored, ...query } = route.query
    await router.replace({ query })
  }
  load()
}

// Story #130 : langue changée pendant l'examen ou sa correction => seuls les TEXTES sont relus, sans nouveau tirage ni
// effet sur le résultat : avant l'envoi, ceux du tirage en cours (réponses, ordre et question affichée gardés ; le
// score ne dépend que des identifiants) ; après, ceux de la correction rejouée (score, seuil, validation gardés).
// Échec (tirage remplacé, réseau) : textes précédents conservés.
async function reloadForLanguage() {
  const id = courseId.value
  try {
    if (result.value) {
      const fresh = await api.getLatestExamCorrection(id)
      if (id !== courseId.value || !result.value) return
      const localization = fresh?.localization ?? null
      exam.value = withQuestionTexts(exam.value, { ...fresh?.exam, localization })
      result.value = withCorrectionTexts(result.value, fresh?.result, localization)
      saveCorrection(auth.user?.id, id, { exam: exam.value, answers: { ...answers }, result: result.value, language: contentLanguage() })
    } else if (exam.value) {
      const fresh = await api.getExamDraw(id)
      if (id !== courseId.value || !exam.value || result.value) return
      exam.value = withQuestionTexts(exam.value, fresh)
    }
  } catch {
    // textes précédents conservés
  }
}
watchContentLanguage(reloadForLanguage)

watch(courseId, (id) => id && load(), { immediate: true })
</script>
