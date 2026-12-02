<template>
  <section class="course-page">
    <RouterLink :to="{ name: 'roadmap' }" class="back-link" data-test="back-to-roadmap">← Back to the roadmap</RouterLink>

    <p v-if="loading" data-test="loading">Loading the course…</p>

    <div v-else-if="error" class="alert" role="alert" data-test="course-error">
      <p class="alert-title">{{ error.message }}</p>
      <template v-if="error.status === 403">
        <p>Validate these courses first:</p>
        <ul data-test="course-prerequisites">
          <li v-for="p in error.missingPrerequisites" :key="prerequisiteKey(p)" :data-test="`missing-${prerequisiteKey(p)}`">{{ prerequisiteLabel(p) }}<span v-if="!isEmptyStepPrerequisite(p)" class="hint"> ({{ p.stepTitle }})</span></li>
        </ul>
      </template>
      <button v-else-if="error.status !== 404" type="button" class="retry-button" data-test="retry" @click="load">Retry</button>
    </div>

    <template v-else-if="course">
      <header class="course-header" data-test="course-header">
        <p class="course-step">{{ course.stepTitle }}</p>
        <h1 data-test="course-heading">{{ course.title }}</h1>
        <p class="course-summary-text">{{ course.summary }}</p>
        <p class="course-facts">
          <!-- Durée = lecture + pratique (contenu) + examen : la même que dans la roadmap, détaillée ici. -->
          <span v-if="course.durationMinutes > 0" data-test="course-duration">⏱ Estimated duration: {{ formatMinutes(course.durationMinutes) }}<span
            v-if="breakdown" class="hint" data-test="course-duration-breakdown"> ({{ breakdown }})</span></span>
          <span v-if="sections.length" data-test="course-reading">
            {{ sections.length }} {{ sections.length > 1 ? 'sections' : 'section' }}
          </span>
        </p>
      </header>

      <p v-if="!sections.length" class="hint" data-test="course-empty">
        The content of this course is being written. Please come back soon.
      </p>

      <div v-else class="course-layout">
        <nav class="course-toc" aria-label="Course sections" data-test="course-toc">
          <ol>
            <li v-for="(s, i) in sections" :key="s.order">
              <button
                type="button"
                class="toc-item"
                :class="{ 'toc-item--current': i === index, 'toc-item--read': i < index }"
                :aria-current="i === index ? 'step' : undefined"
                :data-test="`toc-${s.order}`"
                @click="goTo(i)"
              >
                <span class="toc-title">{{ s.title }}</span>
                <span class="toc-time">{{ s.readingMinutes }} min</span>
              </button>
            </li>
          </ol>
        </nav>

        <article ref="sectionEl" class="course-section" data-test="course-section" :aria-labelledby="`section-title-${current.order}`">
          <p class="section-position" data-test="section-position">Section {{ index + 1 }} of {{ sections.length }} · {{ current.readingMinutes }} min read</p>
          <div class="section-progress" aria-hidden="true">
            <div class="section-progress-fill" :style="{ width: `${((index + 1) * 100) / sections.length}%` }"></div>
          </div>
          <h2 :id="`section-title-${current.order}`" data-test="section-title">{{ current.title }}</h2>
          <MarkdownContent :source="current.markdown" />

          <div v-if="isLast" class="course-end" data-test="course-end">
            <p>You reached the end of this course. Take a moment to recall the key takeaways before the exam.</p>
            <RouterLink :to="{ name: 'exam', params: { courseId: course.id } }" class="exam-link" data-test="take-exam">
              {{ course.status === 'VALIDATED' ? 'Retake the exam' : 'Take the exam' }} →
            </RouterLink>
          </div>

          <div class="section-nav">
            <button type="button" class="nav-button" data-test="previous-section" :disabled="index === 0" @click="goTo(index - 1)">
              ← Previous
            </button>
            <button type="button" class="nav-button" data-test="next-section" :disabled="isLast" @click="goTo(index + 1)">
              Next →
            </button>
          </div>
        </article>
      </div>
    </template>
  </section>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import MarkdownContent from '../components/MarkdownContent.vue'
import * as api from '../services/api'
import { useRoadmapStore } from '../stores/roadmap'
import { durationBreakdown, isEmptyStepPrerequisite, prerequisiteKey, prerequisiteLabel } from '../components/statuses'

const route = useRoute()
const router = useRouter()
const roadmap = useRoadmapStore()

const course = ref(null)
const loading = ref(false)
const error = ref(null)
const sectionEl = ref(null)

const sections = computed(() => course.value?.sections ?? [])
const breakdown = computed(() => durationBreakdown(course.value?.duration))

// La section affichée est portée par l'URL (?section=2) : rechargement et partage gardent la position.
const index = computed(() => {
  const n = Number.parseInt(route.query.section, 10)
  return Number.isInteger(n) && n >= 1 && n <= sections.value.length ? n - 1 : 0
})
const current = computed(() => sections.value[index.value])
const isLast = computed(() => index.value === sections.value.length - 1)

function formatMinutes(minutes) {
  if (minutes < 60) return `${minutes} min`
  const h = Math.floor(minutes / 60)
  const m = minutes % 60
  return m ? `${h} h ${m} min` : `${h} h`
}

async function goTo(i) {
  if (i < 0 || i >= sections.value.length || i === index.value) return
  await router.replace({ query: { ...route.query, section: String(i + 1) } })
  sectionEl.value?.scrollIntoView?.({ behavior: 'smooth', block: 'start' })
}

async function load() {
  loading.value = true
  error.value = null
  course.value = null
  try {
    course.value = await api.getCourse(route.params.courseId)
    if (course.value.status === 'AVAILABLE') markStarted(course.value.id)
  } catch (e) {
    // 401 : l'interception globale (installGuards) ferme la session et renvoie à la connexion.
    if (e.status !== 401) error.value = e
  } finally {
    loading.value = false
  }
}

// Ouvrir un cours disponible l'enregistre comme commencé (course_progress), puis la roadmap est rechargée
// pour afficher « In progress ». Un échec n'empêche pas la lecture (401 : géré par le client API).
async function markStarted(courseId) {
  try {
    const result = await api.startCourse(courseId)
    if (course.value?.id === courseId) course.value = { ...course.value, status: result.status }
    if (result.started) await roadmap.load()
  } catch {
    // progression non enregistrée : sans effet sur l'affichage du cours
  }
}

watch(() => route.params.courseId, (id) => id && load(), { immediate: true })
</script>
