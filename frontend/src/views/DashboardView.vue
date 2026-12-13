<!-- Story #122 : tableau de bord sur la charte (UiCard, UiAlert, UiButton ; styles/screens/dashboard.css).
     Story #44 : action principale (revisions du jour sinon prochaine lecon) + modules valides.
     Story #48 : carte du quiz de rappel hebdomadaire.
     Story #63 : temps d'apprentissage de la semaine (barres par jour) et score moyen par module (barres
     horizontales) ; une seule teinte, valeurs lisibles en texte (title + texte masque visuellement).
     Story #152 : charte v2 : jauges = UiProgress (valeur en texte accessible FR/EN, aria-valuetext), serie avec
     flamme et jours coches (icone + texte masque, jamais la couleur seule), badges de competence par module
     (UiBadge + icone + texte). -->
<template>
  <section class="dashboard">
    <h1 class="dashboard-heading ui-gradient-title" data-test="dashboard-heading">{{ t('dashboard.title') }}</h1>
    <!-- story #149 : illustration légère de l'accueil (décorative) -->
    <IllustrationWelcome class="dashboard-illustration" />

    <p v-if="loading && !dashboard" data-test="dashboard-loading">{{ t('dashboard.loading') }}</p>

    <UiAlert v-else-if="error" tone="error" data-test="dashboard-error">
      {{ error }}
      <template #actions>
        <UiButton variant="secondary" data-test="dashboard-retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>

    <template v-if="dashboard">
      <p class="hint" data-test="dashboard-roadmap">
        {{ t('dashboard.roadmap', { title: dashboard.roadmapTitle }) }} ·
        <RouterLink :to="{ name: 'roadmap' }" class="course-link" data-test="dashboard-open-roadmap">{{ t('dashboard.openRoadmap') }}</RouterLink> ·
        <RouterLink :to="{ name: 'glossary' }" class="course-link" data-test="dashboard-open-glossary">{{ t('dashboard.openGlossary') }}</RouterLink>
      </p>

      <UiCard v-if="primary" :title="t('dashboard.next.title')" :level="2" tone="primary" class="dashboard-next" data-test="dashboard-next-action">
        <p class="dashboard-next-text" data-test="dashboard-next-text">
          {{ primaryText }}
          <strong v-if="primary.courseTitle" lang="en" data-test="dashboard-next-course">{{ primary.courseTitle }}</strong>
        </p>
        <RouterLink :to="dashboardActionRoute(primary)" class="continue-button" :data-kind="primary.kind" data-test="dashboard-primary-action">
          {{ primaryButton }}
        </RouterLink>
        <p v-if="laterLesson" class="hint dashboard-next-later" data-test="dashboard-next-lesson">
          {{ t('dashboard.next.lessonAfter') }}
          <RouterLink :to="dashboardActionRoute(laterLesson)" class="course-link" lang="en" data-test="dashboard-next-lesson-link">{{ laterLesson.courseTitle }}</RouterLink>
        </p>
      </UiCard>

      <UiCard v-if="weekly" :title="t('dashboard.weeklyQuiz.title')" :level="2" :tone="weekly.state === 'AVAILABLE' || weekly.state === 'IN_PROGRESS' ? 'primary' : 'default'" class="dashboard-weekly" data-test="dashboard-weekly-quiz" :data-state="weekly.state">
        <p v-if="weekly.state === 'LOCKED'" class="hint" data-test="dashboard-weekly-locked">
          {{ t('dashboard.weeklyQuiz.locked', { min: weekly.minModules, validated: weekly.validatedModules }) }}
        </p>
        <template v-else-if="weekly.state === 'COMPLETED'">
          <p class="dashboard-figure" data-test="dashboard-weekly-score">{{ t('dashboard.weeklyQuiz.done', { score: formatPercent(weekly.scorePercent) }) }}</p>
          <p v-if="weekly.modulesToReview > 0" class="hint" data-test="dashboard-weekly-review">{{ tn('dashboard.weeklyQuiz.toReview', weekly.modulesToReview) }}</p>
          <p class="hint" data-test="dashboard-weekly-next">{{ t('dashboard.weeklyQuiz.next', { date: calendarDayLabel(weekly.nextWeekStart) }) }}</p>
          <RouterLink :to="{ name: 'weekly-quiz' }" class="course-link" data-test="dashboard-weekly-results">{{ t('dashboard.weeklyQuiz.results') }}</RouterLink>
        </template>
        <template v-else>
          <p data-test="dashboard-weekly-text">
            {{ weekly.state === 'IN_PROGRESS'
              ? t('dashboard.weeklyQuiz.inProgress', { answered: weekly.answered, total: weekly.total })
              : t('dashboard.weeklyQuiz.available', { count: weekly.total }) }}
          </p>
          <RouterLink :to="{ name: 'weekly-quiz' }" class="continue-button" data-test="dashboard-start-weekly-quiz">
            {{ weekly.state === 'IN_PROGRESS' ? t('dashboard.weeklyQuiz.resume') : t('dashboard.weeklyQuiz.start') }}
          </RouterLink>
        </template>
      </UiCard>

      <div class="dashboard-grid">
        <UiCard v-if="modules" :title="t('dashboard.modules.title')" :level="2" class="dashboard-tile" data-test="dashboard-modules">
          <p class="dashboard-figure" data-test="dashboard-modules-count">
            {{ t('dashboard.modules.count', { validated: modules.validatedModules, total: modules.totalModules }) }}
          </p>
          <UiProgress
            class="dashboard-gauge"
            :label="t('dashboard.modules.title')"
            label-hidden
            :show-value="false"
            :value="modules.percent"
            :value-text="t('dashboard.modules.gauge', { validated: modules.validatedModules, total: modules.totalModules, percent: formatPercent(modules.percent) })"
            :tone="modules.percent >= 100 ? 'success' : 'primary'"
            track-test="dashboard-modules-gauge"
          />
          <span class="hint" data-test="dashboard-modules-percent">{{ t('dashboard.modules.percent', { percent: formatPercent(modules.percent) }) }}</span>
        </UiCard>

        <UiCard v-if="courses" :title="t('dashboard.courses.title')" :level="2" class="dashboard-tile" data-test="dashboard-courses">
          <p class="dashboard-figure" data-test="dashboard-courses-count">
            {{ t('dashboard.courses.count', { validated: courses.validatedCourses, total: courses.totalCourses }) }}
          </p>
          <UiProgress
            class="dashboard-gauge"
            :label="t('dashboard.courses.title')"
            label-hidden
            :show-value="false"
            :value="courses.percent"
            :value-text="t('dashboard.courses.gauge', { validated: courses.validatedCourses, total: courses.totalCourses, percent: formatPercent(courses.percent) })"
            :tone="courses.percent >= 100 ? 'success' : 'primary'"
            track-test="dashboard-courses-gauge"
          />
          <span class="hint" data-test="dashboard-courses-percent">{{ t('dashboard.courses.percent', { percent: formatPercent(courses.percent) }) }}</span>
        </UiCard>

        <UiCard v-if="exams" :title="t('dashboard.exams.title')" :level="2" class="dashboard-tile" data-test="dashboard-exams">
          <template v-if="exams.attempts > 0">
            <p class="dashboard-figure" data-test="dashboard-average-score">{{ formatPercent(exams.averageScorePercent) }}</p>
            <p class="hint" data-test="dashboard-exam-attempts">
              {{ tn('dashboard.exams.attempts', exams.attempts, { passed: tn('dashboard.exams.passed', exams.passedAttempts) }) }}
            </p>
            <p v-if="exams.averageBestScorePercent !== null && exams.averageBestScorePercent !== undefined" class="hint" data-test="dashboard-best-score">
              {{ t('dashboard.exams.best', { score: formatPercent(exams.averageBestScorePercent) }) }}
            </p>
          </template>
          <p v-else class="hint" data-test="dashboard-no-exam">{{ t('dashboard.exams.none') }}</p>
        </UiCard>

        <UiCard v-if="streak" :title="t('dashboard.streak.title')" :level="2" :tone="streak.current > 0 ? 'accent' : 'default'" class="dashboard-tile dashboard-streak" data-test="dashboard-streak">
          <p class="dashboard-figure dashboard-streak-figure">
            <IconFlame class="dashboard-streak-icon" :data-lit="streak.current > 0" />
            <span data-test="dashboard-streak-current">{{ tn('dashboard.streak.days', streak.current) }}</span>
          </p>
          <p class="hint" data-test="dashboard-streak-hint">{{ streakHint }}</p>
          <p class="hint" data-test="dashboard-streak-longest">
            {{ t('dashboard.streak.longest', { days: tn('dashboard.streak.days', streak.longest) }) }}
          </p>
          <ol class="streak-week" :aria-label="t('dashboard.streak.week')" data-test="dashboard-streak-week">
            <li
              v-for="(d, i) in streak.week || []"
              :key="d.day"
              :class="['streak-day', { active: d.active }]"
              :data-test="`streak-day-${i}`"
              :data-active="d.active"
            >
              <span :class="['streak-dot', { 'streak-dot--active': d.active }]" aria-hidden="true">
                <IconCheck v-if="d.active" class="streak-check" />
              </span>
              <span class="streak-label" aria-hidden="true">{{ weekdayLabel(d.day) }}</span>
              <span class="visually-hidden" :data-test="`streak-text-${i}`">
                {{ t('dashboard.streak.dayText', { day: calendarDayLabel(d.day), state: d.active ? t('dashboard.streak.active') : t('dashboard.streak.inactive') }) }}
              </span>
            </li>
          </ol>
          <p v-if="streak.rebuiltUntil" class="hint" data-test="dashboard-streak-rebuilt">
            {{ t('dashboard.streak.rebuilt', { date: calendarDayLabel(streak.rebuiltUntil) }) }}
          </p>
          <p class="hint" data-test="dashboard-streak-rule">{{ t('dashboard.streak.rule') }}</p>
          <RouterLink :to="{ name: 'profile', hash: '#reminders' }" class="course-link" data-test="dashboard-streak-reminder">
            {{ t('dashboard.streak.reminder') }}
          </RouterLink>
        </UiCard>

        <UiCard v-if="typeof dashboard.flashcardsDue === 'number'" :title="t('dashboard.flashcards.title')" :level="2" class="dashboard-tile" data-test="dashboard-flashcards">
          <p class="dashboard-figure" data-test="dashboard-flashcards-due">{{ tn('dashboard.flashcards.due', dashboard.flashcardsDue) }}</p>
          <RouterLink v-if="dashboard.flashcardsDue > 0" :to="{ name: 'reviews' }" class="continue-button" data-test="dashboard-start-flashcards">
            {{ t('dashboard.flashcards.start') }}
          </RouterLink>
          <p v-if="dashboard.examReviewsDue > 0" class="hint" data-test="dashboard-exam-reviews">
            {{ tn('dashboard.examReviews', dashboard.examReviewsDue) }}
          </p>
        </UiCard>
      </div>

      <UiCard v-if="studyTime" :title="t('dashboard.time.title')" :level="2" class="dashboard-time" data-test="dashboard-study-time">
        <p class="dashboard-figure" data-test="dashboard-study-total">{{ durationLabel(studyTime.totalSeconds) }}</p>
        <p class="hint" data-test="dashboard-study-week">
          {{ t('dashboard.time.week', { start: calendarDayLabel(studyTime.weekStart), end: calendarDayLabel(studyTime.weekEnd) }) }}
        </p>
        <ol class="study-chart" :aria-label="t('dashboard.time.chart')" data-test="dashboard-study-chart">
          <li
            v-for="(bar, i) in studyBars"
            :key="bar.day"
            class="study-chart-day"
            :data-test="`study-day-${i}`"
            :data-seconds="bar.seconds"
            :title="`${weekdayLabel(bar.day)}: ${durationLabel(bar.seconds)}`"
          >
            <span class="study-chart-track" aria-hidden="true">
              <span class="study-chart-bar" :data-test="`study-bar-${i}`" :style="{ height: `${bar.percent}%` }"></span>
            </span>
            <span class="study-chart-label" aria-hidden="true">{{ weekdayLabel(bar.day) }}</span>
            <span class="visually-hidden">{{ calendarDayLabel(bar.day) }}: {{ durationLabel(bar.seconds) }}</span>
          </li>
        </ol>
        <ul class="study-sources" data-test="dashboard-study-sources">
          <li v-for="source in studySources" :key="source.id" :data-test="`study-source-${source.id}`">{{ source.label }}</li>
        </ul>
        <p class="hint" data-test="dashboard-study-rule">{{ t('dashboard.time.rule') }}</p>
      </UiCard>

      <UiCard v-if="moduleScores.length" :title="t('dashboard.skills.title')" :level="2" class="dashboard-skills" data-test="dashboard-module-scores">
        <p class="hint">{{ t('dashboard.skills.hint') }}</p>
        <ul class="skill-chart" :aria-label="t('dashboard.skills.title')">
          <li v-for="m in moduleScores" :key="m.stepId" class="skill-row" :data-test="`module-score-${m.stepId}`" :data-status="m.status">
            <UiProgress
              class="skill-gauge"
              :label="m.title"
              :value="scoreWidth(m.averageScorePercent)"
              :display-value="scoreText(m)"
              :value-text="scoreText(m)"
              :tone="m.status === 'VALIDATED' ? 'success' : 'primary'"
              :disabled="!hasScore(m)"
              :track-test="`module-score-gauge-${m.stepId}`"
              :value-test="`module-score-value-${m.stepId}`"
              :fill-test="`module-score-bar-${m.stepId}`"
            />
            <UiBadge :tone="skillBadge(m.status).tone" class="skill-badge" :data-test="`module-badge-${m.stepId}`" :data-status="m.status">
              <component :is="skillBadge(m.status).icon" class="skill-badge-icon" />
              {{ skillBadge(m.status).label }}
            </UiBadge>
            <span class="hint skill-detail" :data-test="`module-courses-${m.stepId}`">
              {{ t('dashboard.skills.courses', { validated: m.validatedCourses, total: m.totalCourses }) }} · {{ tn('dashboard.skills.attempts', m.attempts) }}
            </span>
          </li>
        </ul>
      </UiCard>
    </template>
  </section>
</template>

<script setup>
import IllustrationWelcome from '../components/illustrations/IllustrationWelcome.vue'
import { IconCheck, IconFlame, IconLock, IconPlay, IconTarget } from '../components/icons'
import UiBadge from '../components/ui/UiBadge.vue'
import UiProgress from '../components/ui/UiProgress.vue'
import '../dashboardMessages'
import { computed, onMounted, ref } from 'vue'
import * as api from '../services/api'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import { useRoadmapStore } from '../stores/roadmap'
import { useAuthStore } from '../stores/auth'
import { calendarDayLabel, dashboardActionRoute, isLessonAction, weekdayLabel } from '../components/statuses'
import { formatPercent, t, tn } from '../i18n'
import { dayBars, durationParts, scoreWidth } from '../studyCharts'

const store = useRoadmapStore()
const auth = useAuthStore()
const dashboard = ref(null)
const loading = ref(false)
const error = ref(null)

const courses = computed(() => dashboard.value?.courses ?? null)
const exams = computed(() => dashboard.value?.exams ?? null)
const streak = computed(() => dashboard.value?.streak ?? null)
const modules = computed(() => dashboard.value?.modules ?? null)
// Story #63 : score moyen par module et temps d'apprentissage de la semaine.
const moduleScores = computed(() => dashboard.value?.moduleScores ?? [])
const studyTime = computed(() => dashboard.value?.studyTime ?? null)
const studyBars = computed(() => dayBars(studyTime.value?.days))
const studySources = computed(() => {
  const by = studyTime.value?.bySource ?? {}
  return [
    { id: 'READING', label: t('dashboard.time.reading', { time: durationLabel(by.READING) }) },
    { id: 'EXAM', label: t('dashboard.time.exams', { time: durationLabel(by.EXAM) }) },
    { id: 'REVIEW', label: t('dashboard.time.reviews', { time: durationLabel(by.REVIEW) }) },
    // Story #157 : activités déclarées par le navigateur, affichées seulement si du temps y a été passé.
    ...(by.QUIZ > 0 ? [{ id: 'QUIZ', label: t('dashboard.time.quizzes', { time: durationLabel(by.QUIZ) }) }] : []),
    ...(by.GLOSSARY > 0 ? [{ id: 'GLOSSARY', label: t('dashboard.time.glossary', { time: durationLabel(by.GLOSSARY) }) }] : []),
    ...(by.PRACTICE > 0 ? [{ id: 'PRACTICE', label: t('dashboard.time.practice', { time: durationLabel(by.PRACTICE) }) }] : [])
  ]
})

// Story #152 : score d'un module en texte (visible ET lu par les aides techniques) et badge de compétence (icône
// de forme différente + texte : jamais la couleur seule).
const hasScore = (m) => m.averageScorePercent !== null && m.averageScorePercent !== undefined
function scoreText(m) {
  return hasScore(m) ? formatPercent(m.averageScorePercent) : t('dashboard.skills.noScore')
}
const SKILL_BADGES = {
  VALIDATED: { tone: 'success', icon: IconCheck, label: () => t('dashboard.skills.badge.mastered') },
  IN_PROGRESS: { tone: 'warning', icon: IconPlay, label: () => t('dashboard.skills.badge.inProgress') },
  AVAILABLE: { tone: 'primary', icon: IconTarget, label: () => t('dashboard.skills.badge.toStart') },
  LOCKED: { tone: 'neutral', icon: IconLock, label: () => t('dashboard.skills.badge.locked') }
}
function skillBadge(status) {
  const b = SKILL_BADGES[status] ?? SKILL_BADGES.LOCKED
  return { tone: b.tone, icon: b.icon, label: b.label() }
}

function durationLabel(seconds) {
  const d = durationParts(seconds)
  if (d.seconds > 0 && d.totalMinutes === 0) return t('dashboard.time.lessThanMinute')
  if (d.hours > 0) return t('dashboard.time.hours', { hours: d.hours, minutes: String(d.minutes).padStart(2, '0') })
  return t('dashboard.time.minutes', { minutes: d.minutes })
}
// Story #48 : quiz de rappel hebdomadaire (LOCKED | AVAILABLE | IN_PROGRESS | COMPLETED)
const weekly = computed(() => dashboard.value?.weeklyQuiz ?? null)
// Story #44 : action principale = revisions du jour si elles existent, sinon prochaine lecon.
const primary = computed(() => dashboard.value?.primaryAction ?? null)
// Lecon proposee en second quand l'action principale est une revision.
const laterLesson = computed(() => {
  const next = dashboard.value?.nextLesson
  return primary.value && !isLessonAction(primary.value) && isLessonAction(next) ? next : null
})
const primaryText = computed(() => {
  const a = primary.value
  switch (a?.kind) {
    case 'REVIEW_FLASHCARDS': return tn('dashboard.next.flashcards', a.count)
    case 'REVIEW_EXAM': return tn('dashboard.next.exams', a.count)
    case 'CONTINUE_COURSE': return a.section ? t('dashboard.next.continueAt', { section: a.section }) : t('dashboard.next.continue')
    case 'START_COURSE': return t('dashboard.next.start')
    case 'ROADMAP_COMPLETED': return t('dashboard.next.completed')
    default: return t('dashboard.next.openRoadmap')
  }
})
const primaryButton = computed(() => {
  switch (primary.value?.kind) {
    case 'REVIEW_FLASHCARDS': return t('dashboard.next.flashcardsButton')
    case 'REVIEW_EXAM': return t('dashboard.next.examButton')
    case 'CONTINUE_COURSE': return t('dashboard.next.continueButton')
    case 'START_COURSE': return t('dashboard.next.startButton')
    default: return t('dashboard.openRoadmap')
  }
})
const streakHint = computed(() => {
  const s = streak.value
  if (!s) return ''
  if (s.activeToday) return t('dashboard.streak.doneToday')
  return s.current > 0 ? t('dashboard.streak.keepGoing') : t('dashboard.streak.start')
})

// Tableau de bord de la roadmap choisie sur la page Roadmap. 401 : interception globale (installGuards) ;
// roadmap choisie disparue (404) : retour à la roadmap par défaut.
async function load() {
  loading.value = true
  error.value = null
  try {
    dashboard.value = await api.getDashboard(store.selectedId || undefined)
    // story #118 : fuseau retenu sur le compte (1re déclaration) => fuseau d'affichage des dates
    if (dashboard.value?.timeZone && dashboard.value.timeZone !== auth.user?.timeZone) auth.updateUser({ timeZone: dashboard.value.timeZone })
  } catch (e) {
    if (e.status === 404 && store.selectedId) {
      store.select(null)
      return load()
    }
    if (e.status !== 401) error.value = e.message
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
