<!-- Story #120 : module de la roadmap sur la charte (carte, badges d'état UiBadge, bouton des prérequis).
     Story #150 : jalon du PARCOURS VISUEL à trois états (réussi, en cours, verrouillé) : icône propre à chaque état
     + nom accessible (role="img"), trait vers le module suivant plein ou pointillé : distinction sans la couleur. -->
<template>
  <li class="step" :class="[`step--${cssStatus}`, `step--journey-${journey}`]" :data-test="`step-${step.id}`" :data-status="step.status" :data-journey="journey">
    <div class="step-marker" :class="`step-marker--${journey}`" role="img" :aria-label="journeyName" :title="journeyName" data-test="step-state" :data-state="journey">
      <component :is="JOURNEY_ICONS[journey]" class="step-marker-icon" />
    </div>
    <article class="step-body" :class="{ 'step-body--clickable': locked }" @click="toggle">
      <header class="step-header">
        <h2 class="step-title" data-test="step-title">{{ t('step.title', { order: step.order, title: step.title }) }}</h2>
        <UiBadge :tone="tone(step.status)" :class="`badge--${cssStatus}`" data-test="step-status">{{ statusLabel(step.status) }}</UiBadge>
      </header>
      <p v-if="requires.length" class="step-requires step-hint" data-test="step-requires">
        {{ t('step.requires') }}
        <template v-for="(r, i) in requires" :key="r.stepId"><template v-if="i > 0">, </template><span
          class="step-require"
          :class="{ 'step-require--done': r.validated }"
          :data-test="`requires-${r.stepId}`"
          :data-validated="String(r.validated)"
        >{{ r.validated ? '✓ ' : '' }}{{ r.title }}</span></template>
      </p>
      <UiButton
        v-if="locked"
        variant="secondary"
        class="prerequisites-toggle"
        data-test="prerequisites-toggle"
        :aria-expanded="String(showPrerequisites)"
        :aria-controls="`prerequisites-${step.id}`"
        @click.stop="toggle"
      >
        {{ showPrerequisites ? t('step.hidePrerequisites') : t('step.whyLocked') }}
      </UiButton>
      <div
        v-if="locked && showPrerequisites"
        :id="`prerequisites-${step.id}`"
        class="prerequisites"
        role="region"
        :aria-label="t('step.missingPrerequisites')"
        data-test="prerequisites"
        @click.stop
      >
        <p class="prerequisites-intro">{{ t('step.prerequisitesIntro') }}</p>
        <ul v-if="missing.length" class="prerequisites-list">
          <li
            v-for="p in missing"
            :key="prerequisiteKey(p)"
            :class="{ 'prerequisite--empty': isEmptyStepPrerequisite(p) }"
            :data-test="isEmptyStepPrerequisite(p) ? `prerequisite-empty-${p.stepId}` : `prerequisite-${p.courseId}`"
          >
            <span class="prerequisite-course">{{ prerequisiteLabel(p) }}</span>
            <span v-if="isEmptyStepPrerequisite(p)" class="prerequisite-step">{{ t('step.emptyPrerequisite') }}</span>
            <span v-else class="prerequisite-step">{{ t('step.prerequisiteStep', { title: p.stepTitle }) }}</span>
          </li>
        </ul>
        <p v-else class="step-hint" data-test="prerequisites-empty">{{ t('step.prerequisitesEmpty') }}</p>
      </div>
      <p class="step-description" data-test="step-description" :lang="contentLang(localization, `step:${step.id}.description`)">{{ step.description }}</p>
      <!-- Story #129 : mention de repli sous le bloc servi en anglais (titre ou description du module). -->
      <ContentFallbackNotice :localization="localization" :field="[`step:${step.id}.title`, `step:${step.id}.description`]" />
      <p class="step-progress" data-test="step-progress">
        {{ t('step.progress', { validated: step.progress.validatedCourses, total: step.progress.totalCourses }) }}
      </p>
      <p class="step-duration step-hint" data-test="step-duration">
        {{ t('step.duration', { duration: formatDuration(duration.total) }) }}<template v-if="duration.remaining > 0 && duration.remaining < duration.total"> · {{ t('step.durationLeft', { duration: formatDuration(duration.remaining) }) }}</template>
      </p>
      <EmptyState v-if="!step.courses?.length" small test-id="step-empty">{{ t('step.empty') }}</EmptyState>
      <ol class="course-list">
        <li
          v-for="course in step.courses"
          :key="course.id"
          class="course"
          :class="`course--${css(course.status)}`"
          :data-test="`course-${course.id}`"
          :data-status="course.status"
        >
          <div class="course-text">
            <RouterLink
              v-if="isCourseOpenable(course)"
              :to="{ name: 'course', params: { courseId: course.id } }"
              class="course-title course-link"
              data-test="course-title"
              @click.stop
            ><span :lang="contentLang(localization, `course:${course.id}.title`)">{{ course.title }}</span></RouterLink>
            <span v-else class="course-title" data-test="course-title" :lang="contentLang(localization, `course:${course.id}.title`)">{{ course.title }}</span>
            <span class="course-summary" :lang="contentLang(localization, `course:${course.id}.summary`)">{{ course.summary }}</span>
            <ContentFallbackNotice :localization="localization" :field="[`course:${course.id}.title`, `course:${course.id}.summary`]" />
            <span v-if="sectionsRead(course)" class="course-sections-read step-hint" :data-test="`sections-read-${course.id}`">{{ t('step.sectionsRead', sectionsRead(course)) }}</span>
            <!-- Story #41 : le résumé de la leçon reste consultable depuis la fiche du module (chargé au clic). -->
            <div
              v-if="isCourseOpenable(course) && summaries[course.id]?.open"
              :id="`course-summary-${course.id}`"
              class="course-lesson-summary"
              role="region"
              :aria-label="t('lessonSummary.title')"
              :data-test="`course-summary-${course.id}`"
              @click.stop
            >
              <p v-if="summaries[course.id].loading" class="step-hint">{{ t('lessonSummary.loading') }}</p>
              <p v-else-if="summaries[course.id].error" class="step-hint" :data-test="`course-summary-error-${course.id}`">{{ t('lessonSummary.error') }}</p>
              <template v-else>
                <LessonSummary
                  v-if="summaries[course.id].points.length"
                  :points="summaries[course.id].points"
                  :heading-id="`lesson-summary-${course.id}`"
                  :localization="summaries[course.id].localization"
                  :field="`course:${course.id}.lessonSummary`"
                />
                <p v-else class="step-hint" :data-test="`course-summary-empty-${course.id}`">{{ t('lessonSummary.empty') }}</p>
                <RouterLink
                  :to="{ name: 'course-takeaways', params: { courseId: course.id } }"
                  class="course-link"
                  :data-test="`course-summary-takeaways-${course.id}`"
                >{{ t('lessonSummary.allTakeaways') }} →</RouterLink>
              </template>
            </div>
          </div>
          <span class="course-meta">
            <RouterLink
              v-if="canContinueCourse(course)"
              :to="resumeRoute(course.id, course.lastSection)"
              class="continue-button continue-button--small"
              :data-test="`continue-${course.id}`"
              :aria-label="t('step.continueLabel', { title: course.title, section: course.lastSection })"
              @click.stop
            >{{ t('step.continue') }}</RouterLink>
            <UiButton
              v-if="isCourseOpenable(course)"
              variant="ghost"
              class="course-summary-toggle"
              :data-test="`course-summary-toggle-${course.id}`"
              :aria-expanded="String(Boolean(summaries[course.id]?.open))"
              :aria-controls="`course-summary-${course.id}`"
              :aria-label="summaries[course.id]?.open ? t('lessonSummary.hide') : t('lessonSummary.showLabel', { title: course.title })"
              @click.stop="toggleSummary(course.id)"
            >{{ summaries[course.id]?.open ? t('lessonSummary.hide') : t('lessonSummary.show') }}</UiButton>
            <span class="course-duration" data-test="course-duration" :title="durationTitle(course)">{{ formatDuration(course.durationMinutes) }}</span>
            <UiBadge :tone="tone(course.status)" :class="`badge--${css(course.status)}`" data-test="course-status">
              {{ courseBadge(course) }}
            </UiBadge>
          </span>
        </li>
      </ol>
    </article>
  </li>
</template>

<script setup>
import { computed, defineAsyncComponent, reactive, ref, watch } from 'vue'
import UiBadge from './ui/UiBadge.vue'
import UiButton from './ui/UiButton.vue'
import { IconCheck, IconLock, IconPlay } from './icons'
import * as api from '../services/api'
import ContentFallbackNotice from './ContentFallbackNotice.vue'
import EmptyState from './EmptyState.vue'
import { contentLang, watchContentLanguage } from '../contentLanguage'
import {
  canContinueCourse, courseBadge, journeyLabel, journeyState, resumeRoute, sectionsRead, durationBreakdown, formatDuration, isCourseOpenable, isEmptyStepPrerequisite, prerequisiteKey, prerequisiteLabel,
  statusClass, statusLabel, stepDuration
} from './statuses'
import { t } from '../i18n'
import '../learningMessages'

// Le rendu Markdown du résumé n'est chargé qu'à la première ouverture (page de la roadmap plus légère).
const LessonSummary = defineAsyncComponent(() => import('./LessonSummary.vue'))

const props = defineProps({
  step: { type: Object, required: true },
  // Story #129 : rapport `localization` de la roadmap (langue des textes, mentions de repli)
  localization: { type: Object, default: null }
})

const locked = computed(() => props.step.status === 'LOCKED')
const missing = computed(() => props.step.missingPrerequisites ?? [])
const requires = computed(() => props.step.prerequisites ?? [])
const showPrerequisites = ref(false)
const duration = computed(() => stepDuration(props.step))

// Un clic sur une étape verrouillée affiche (ou masque) la liste des prérequis manquants.
function toggle() {
  if (locked.value) showPrerequisites.value = !showPrerequisites.value
}

// L'étape a été débloquée (roadmap rechargée) : le panneau n'a plus lieu d'être.
watch(locked, (isLocked) => {
  if (!isLocked) showPrerequisites.value = false
})

const css = statusClass

/**
 * Story #41 : résumé de la leçon de chaque cours, chargé à la première ouverture
 * (GET /api/courses/:id/takeaways, sans le Markdown des sections) puis gardé ; une erreur est retentée au clic suivant.
 */
const summaries = reactive({})
async function toggleSummary(courseId) {
  const current = summaries[courseId]
  if (current?.open) {
    current.open = false
    return
  }
  if (current && !current.error && !current.loading) {
    current.open = true
    return
  }
  const state = reactive({ open: true, loading: true, error: false, points: [], localization: null })
  summaries[courseId] = state
  await fetchSummary(courseId, state)
}

async function fetchSummary(courseId, state) {
  try {
    const recap = await api.getCourseTakeaways(courseId)
    state.points = recap.lessonSummary ?? []
    state.localization = recap.localization ?? null
    state.error = false
  } catch {
    // 401 : l'interception globale (installGuards) s'en charge ; sinon message dans le panneau.
    state.error = true
  } finally {
    state.loading = false
  }
}

// Story #129 : langue changée => résumés ouverts relus dans la nouvelle langue, les autres oubliés (relus au clic).
watchContentLanguage(() => {
  for (const [courseId, state] of Object.entries(summaries)) {
    if (state.open && !state.loading) {
      state.loading = true
      fetchSummary(courseId, state)
    } else if (!state.open) {
      delete summaries[courseId]
    }
  }
})

/** Ton du badge d'état (charte) : verrouillé = neutre, disponible = primaire, en cours = alerte, validé = succès. */
const TONES = { LOCKED: 'neutral', AVAILABLE: 'primary', IN_PROGRESS: 'warning', VALIDATED: 'success' }
function tone(status) {
  return TONES[status] ?? 'neutral'
}

// Infobulle de la durée d'un cours : total + détail (lecture, pratique, examen).
function durationTitle(course) {
  const detail = durationBreakdown(course.duration)
  const total = formatDuration(course.durationMinutes)
  return detail ? t('step.durationWithDetail', { duration: total, detail }) : t('step.duration', { duration: total })
}

const cssStatus = computed(() => css(props.step.status))

/** Story #150 : une icône par état du parcours (forme différente : coche, lecture, cadenas). */
const JOURNEY_ICONS = { done: IconCheck, current: IconPlay, locked: IconLock }
const journey = computed(() => journeyState(props.step.status))
const journeyName = computed(() => journeyLabel(props.step.status))
</script>
