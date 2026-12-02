<template>
  <section class="roadmap">
    <h1 data-test="roadmap-heading">{{ heading }}</h1>

    <div v-if="store.roadmaps.length > 1" class="roadmap-picker">
      <label for="roadmap-select">Roadmap</label>
      <select id="roadmap-select" data-test="roadmap-select" :value="roadmap?.id ?? ''" @change="choose($event.target.value)">
        <option v-for="r in store.roadmaps" :key="r.id" :value="r.id">{{ r.title }}</option>
      </select>
    </div>

    <p v-if="store.loading && !roadmap" data-test="loading">Loading your roadmap…</p>

    <div v-else-if="store.error" class="alert" role="alert" data-test="roadmap-error">
      {{ store.error }}
      <button type="button" class="retry-button" data-test="retry" @click="reload">Retry</button>
    </div>

    <template v-if="roadmap">
      <p class="roadmap-description" data-test="roadmap-description">{{ roadmap.description }}</p>

      <div class="overall-progress" data-test="overall-progress">
        <div class="overall-progress-label">
          <span>Overall progress</span>
          <strong data-test="progress-percent">{{ roadmap.progress.percent }}%</strong>
        </div>
        <div
          class="progress-bar"
          role="progressbar"
          aria-label="Overall progress"
          aria-valuemin="0"
          aria-valuemax="100"
          :aria-valuenow="roadmap.progress.percent"
        >
          <div class="progress-bar-fill" :style="{ width: `${roadmap.progress.percent}%` }"></div>
        </div>
        <span class="hint" data-test="progress-count">
          {{ roadmap.progress.validatedCourses }} of {{ roadmap.progress.totalCourses }} courses validated
        </span>
      </div>

      <p v-if="roadmap.placement" class="placement-banner" data-test="placement-summary">
        Starting level: <strong>{{ roadmap.placement.levelTitle }}</strong>.
        <RouterLink v-if="isDefault" :to="{ name: 'profile' }" class="course-link">Retake the placement questionnaire from your profile</RouterLink>
        <RouterLink v-else :to="placementRoute" class="course-link" data-test="placement-retake">Retake the placement questionnaire</RouterLink>
      </p>
      <p v-else-if="roadmap.placementAvailable !== false && !roadmap.placementSkippedAt" class="placement-banner" data-test="placement-invite">
        Already know some of this?
        <RouterLink :to="placementRoute" class="course-link" data-test="placement-link">Take the 5-minute placement questionnaire</RouterLink>
        to start at the right level.
      </p>

      <section v-if="roadmap.reviews?.length" class="placement-banner reviews-due" data-test="reviews-due">
        <h2>Time to review</h2>
        <p class="hint">Spaced repetition: retake these exams now to anchor what you learned.</p>
        <ul>
          <li v-for="r in roadmap.reviews" :key="r.courseId" :data-test="`review-${r.courseId}`">
            <RouterLink :to="{ name: 'exam', params: { courseId: r.courseId } }" class="course-link">{{ r.courseTitle }}</RouterLink>
            <span class="hint"> (last score {{ r.lastScorePercent }}%, due since {{ formatDay(r.dueAt) }})</span>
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
import { formatDay } from '../components/statuses'
import { useRoadmapStore } from '../stores/roadmap'

const DEFAULT_HEADING = 'Your AI engineer roadmap'

const store = useRoadmapStore()
const roadmap = computed(() => store.roadmap)
const defaultId = computed(() => store.roadmaps.find((r) => r.defaultRoadmap)?.id ?? 'ai-engineer')
const isDefault = computed(() => !roadmap.value || roadmap.value.id === defaultId.value)
const heading = computed(() => (isDefault.value ? DEFAULT_HEADING : roadmap.value.title))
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
