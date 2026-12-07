<template>
  <section class="roadmap">
    <h1 data-test="roadmap-heading">{{ heading }}</h1>

    <div v-if="store.roadmaps.length > 1" class="roadmap-picker">
      <label for="roadmap-select">{{ t('roadmap.picker') }}</label>
      <select id="roadmap-select" data-test="roadmap-select" :value="roadmap?.id ?? ''" @change="choose($event.target.value)">
        <option v-for="r in store.roadmaps" :key="r.id" :value="r.id">{{ r.title }}</option>
      </select>
    </div>

    <p v-if="store.loading && !roadmap" data-test="loading">{{ t('roadmap.loading') }}</p>

    <div v-else-if="store.error" class="alert" role="alert" data-test="roadmap-error">
      {{ store.error }}
      <button type="button" class="retry-button" data-test="retry" @click="reload">{{ t('common.retry') }}</button>
    </div>

    <template v-if="roadmap">
      <p class="roadmap-description" data-test="roadmap-description" lang="en">{{ roadmap.description }}</p>

      <div class="overall-progress" data-test="overall-progress">
        <div class="overall-progress-label">
          <span>{{ t('roadmap.overallProgress') }}</span>
          <strong data-test="progress-percent">{{ formatPercent(roadmap.progress.percent) }}</strong>
        </div>
        <div
          class="progress-bar"
          role="progressbar"
          :aria-label="t('roadmap.overallProgress')"
          aria-valuemin="0"
          aria-valuemax="100"
          :aria-valuenow="roadmap.progress.percent"
        >
          <div class="progress-bar-fill" :style="{ width: `${roadmap.progress.percent}%` }"></div>
        </div>
        <span class="hint" data-test="progress-count">
          {{ t('roadmap.progressCount', { validated: roadmap.progress.validatedCourses, total: roadmap.progress.totalCourses }) }}
        </span>
      </div>

      <p v-if="roadmap.placement" class="placement-banner" data-test="placement-summary">
        {{ t('roadmap.startingLevel') }} <strong>{{ roadmap.placement.levelTitle }}</strong>.
        <RouterLink v-if="isDefault" :to="{ name: 'profile' }" class="course-link">{{ t('roadmap.retakeFromProfile') }}</RouterLink>
        <RouterLink v-else :to="placementRoute" class="course-link" data-test="placement-retake">{{ t('common.retakePlacement') }}</RouterLink>
      </p>
      <p v-else-if="roadmap.placementAvailable !== false && !roadmap.placementSkippedAt" class="placement-banner" data-test="placement-invite">
        {{ t('roadmap.invite.before') }}
        <RouterLink :to="placementRoute" class="course-link" data-test="placement-link">{{ t('roadmap.invite.link') }}</RouterLink>
        {{ t('roadmap.invite.after') }}
      </p>

      <section v-if="roadmap.resume" class="placement-banner resume" data-test="resume">
        <h2>{{ t('roadmap.resume.title') }}</h2>
        <p>
          <strong data-test="resume-course" lang="en">{{ roadmap.resume.courseTitle }}</strong> ·
          <span data-test="resume-section">{{ resumeSection }}</span>
        </p>
        <RouterLink :to="resumeRoute(roadmap.resume.courseId, roadmap.resume.section)" class="continue-button" data-test="continue">{{ t('roadmap.resume.continue') }}</RouterLink>
      </section>

      <section v-if="showFlashcards" class="placement-banner flashcards-due" data-test="flashcards-due">
        <h2>{{ t('roadmap.flashcards.title') }}</h2>
        <p data-test="flashcards-count">{{ tn('roadmap.flashcards.due', roadmap.flashcardsDue) }}</p>
        <RouterLink v-if="roadmap.flashcardsDue > 0" :to="{ name: 'reviews' }" class="course-link" data-test="start-flashcards">{{ t('roadmap.flashcards.start') }}</RouterLink>
        <p v-else class="hint" data-test="flashcards-none">{{ t('roadmap.flashcards.none') }}</p>
      </section>

      <section v-if="roadmap.reviews?.length" class="placement-banner reviews-due" data-test="reviews-due">
        <h2>{{ t('roadmap.reviews.title') }}</h2>
        <p class="hint">{{ t('roadmap.reviews.intro') }}</p>
        <ul>
          <li v-for="r in roadmap.reviews" :key="r.courseId" :data-test="`review-${r.courseId}`">
            <RouterLink :to="{ name: 'exam', params: { courseId: r.courseId } }" class="course-link">{{ r.courseTitle }}</RouterLink>
            <span class="hint"> ({{ t('roadmap.reviews.detail', { score: formatPercent(r.lastScorePercent), date: formatDay(r.dueAt) }) }})</span>
          </li>
        </ul>
      </section>

      <ol class="step-path" data-test="steps">
        <RoadmapStep v-for="step in roadmap.steps" :key="step.id" :step="step" />
      </ol>
    </template>
  </section>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import RoadmapStep from '../components/RoadmapStep.vue'
import { formatDay, resumeRoute } from '../components/statuses'
import { useRoadmapStore } from '../stores/roadmap'
import { formatPercent, t, tn } from '../i18n'

const store = useRoadmapStore()
const roadmap = computed(() => store.roadmap)
const defaultId = computed(() => store.roadmaps.find((r) => r.defaultRoadmap)?.id ?? 'ai-engineer')
const isDefault = computed(() => !roadmap.value || roadmap.value.id === defaultId.value)
// Flashcards : compteur affiché dès qu'un cours de la roadmap est validé (son paquet n'est plus vide).
const showFlashcards = computed(() =>
  typeof roadmap.value?.flashcardsDue === 'number' && (roadmap.value.flashcardsDue > 0 || roadmap.value.progress.validatedCourses > 0))
// Cours à reprendre (story #25) : « Section 2 of 4 » (nombre de sections inconnu : « Section 2 »).
const resumeSection = computed(() => {
  const resume = roadmap.value?.resume
  if (!resume) return ''
  return resume.totalSections > 0
    ? t('roadmap.resume.section', { section: resume.section, total: resume.totalSections })
    : t('roadmap.resume.sectionOnly', { section: resume.section })
})
const heading = computed(() => (isDefault.value ? t('roadmap.defaultHeading') : roadmap.value.title))
// Positionnement de la roadmap affichée (paramètre omis pour la roadmap par défaut).
const placementRoute = computed(() =>
  isDefault.value ? { name: 'placement' } : { name: 'placement', query: { roadmap: roadmap.value.id } })

// 401 : traité par l'interception globale (installGuards) ; rien à faire ici.
async function reload() {
  await store.load()
}

async function choose(id) {
  store.select(id === defaultId.value ? null : id)
  await store.load()
}

// Rechargée à chaque affichage : le pourcentage reflète les derniers cours validés. La liste des roadmaps
// (sélecteur, affiché s'il y en a plusieurs) est demandée ensuite, une fois par session.
onMounted(async () => {
  await reload()
  if (store.roadmap && !store.roadmaps.length) await store.loadRoadmaps()
})
</script>
