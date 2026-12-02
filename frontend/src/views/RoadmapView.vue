<template>
  <section class="roadmap">
    <h1>Your AI engineer roadmap</h1>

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
        <RouterLink :to="{ name: 'profile' }" class="course-link">Retake the placement questionnaire from your profile</RouterLink>
      </p>
      <p v-else-if="!roadmap.placementSkippedAt" class="placement-banner" data-test="placement-invite">
        Already know some of this?
        <RouterLink :to="{ name: 'placement' }" class="course-link" data-test="placement-link">Take the 5-minute placement questionnaire</RouterLink>
        to start at the right level.
      </p>

      <ol class="step-path" data-test="steps">
        <RoadmapStep v-for="step in roadmap.steps" :key="step.id" :step="step" />
      </ol>
    </template>
  </section>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import RoadmapStep from '../components/RoadmapStep.vue'
import { useRoadmapStore } from '../stores/roadmap'

const store = useRoadmapStore()
const router = useRouter()
const route = useRoute()
const roadmap = computed(() => store.roadmap)

async function reload() {
  try {
    await store.load()
  } catch {
    // Session refusée par le serveur (jeton expiré ou révoqué) : retour à la connexion.
    await router.push({ name: 'login', query: route.fullPath !== '/roadmap' ? { redirect: route.fullPath } : {} })
  }
}

// Rechargée à chaque affichage : le pourcentage reflète les derniers cours validés.
onMounted(reload)
</script>
