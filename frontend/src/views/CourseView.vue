<template>
  <section class="course-page">
    <RouterLink :to="{ name: 'roadmap' }" class="back-link" data-test="back-to-roadmap">← {{ t('common.backToRoadmap') }}</RouterLink>

    <p v-if="loading" data-test="loading">{{ t('course.loading') }}</p>

    <div v-else-if="error" class="alert" role="alert" data-test="course-error">
      <p class="alert-title">{{ error.message }}</p>
      <template v-if="error.status === 403">
        <p>{{ t('common.validateFirst') }}</p>
        <ul data-test="course-prerequisites">
          <li v-for="p in error.missingPrerequisites" :key="prerequisiteKey(p)" :data-test="`missing-${prerequisiteKey(p)}`">{{ prerequisiteLabel(p) }}<span v-if="!isEmptyStepPrerequisite(p)" class="hint"> ({{ p.stepTitle }})</span></li>
        </ul>
      </template>
      <button v-else-if="error.status !== 404" type="button" class="retry-button" data-test="retry" @click="load">{{ t('common.retry') }}</button>
    </div>

    <template v-else-if="course">
      <header class="course-header" data-test="course-header">
        <p class="course-step">{{ course.stepTitle }}</p>
        <h1 data-test="course-heading">{{ course.title }}</h1>
        <p class="course-summary-text">{{ course.summary }}</p>
        <p class="course-facts">
          <!-- Durée = lecture + pratique (contenu) + examen : la même que dans la roadmap, détaillée ici. -->
          <span v-if="course.durationMinutes > 0" data-test="course-duration">⏱ {{ t('course.duration', { duration: formatDuration(course.durationMinutes) }) }}<span
            v-if="breakdown" class="hint" data-test="course-duration-breakdown"> ({{ breakdown }})</span></span>
          <span v-if="sections.length" data-test="course-reading">
            {{ tn('course.sections', sections.length) }}
          </span>
          <RouterLink v-if="hasTakeaways" :to="takeawaysRoute" data-test="course-takeaways-link">{{ t('course.allTakeaways') }}</RouterLink>
        </p>
      </header>

      <!-- Relecture éditoriale de la version actuelle : signalée tant qu'un expert humain ne l'a pas relue. -->
      <p v-if="reviewNotice" class="hint course-review-notice" role="note" data-test="course-review-notice">{{ reviewNotice }}</p>

      <p v-if="!sections.length" class="hint" data-test="course-empty">
        {{ t('course.empty') }}
      </p>

      <!-- Position de lecture restaurée (story #55) : le cours rouvert sans ?section reprend à la dernière section. -->
      <p v-if="resumed" class="hint course-resumed" role="status" data-test="course-resumed">
        {{ t('course.resumed', { index: index + 1, total: sections.length }) }}
        <button type="button" class="restart-button" data-test="restart-course" @click="goTo(0)">{{ t('course.restart') }}</button>
      </p>

      <div v-if="sections.length" class="course-layout">
        <nav class="course-toc" :aria-label="t('course.toc')" data-test="course-toc">
          <ol>
            <li v-for="(s, i) in sections" :key="s.order">
              <button
                type="button"
                class="toc-item"
                :class="{ 'toc-item--current': i === index, 'toc-item--read': readSet.has(s.order) }"
                :aria-current="i === index ? 'step' : undefined"
                :data-test="`toc-${s.order}`"
                @click="goTo(i)"
              >
                <span class="toc-title">{{ s.title }}</span>
                <span class="toc-time">{{ t('duration.minutes', { minutes: s.readingMinutes }) }}<span
                  v-if="readSet.has(s.order)" class="toc-read" :data-test="`toc-read-${s.order}`"> · {{ t('course.sectionRead') }}</span></span>
              </button>
            </li>
          </ol>
        </nav>

        <article ref="sectionEl" class="course-section" data-test="course-section" :aria-labelledby="`section-title-${current.order}`">
          <p class="section-position" data-test="section-position">{{ t('course.position', { index: index + 1, total: sections.length, minutes: current.readingMinutes }) }}</p>
          <div class="section-progress" aria-hidden="true">
            <div class="section-progress-fill" :style="{ width: `${((index + 1) * 100) / sections.length}%` }"></div>
          </div>
          <h2 :id="`section-title-${current.order}`" data-test="section-title">{{ current.title }}</h2>
          <MarkdownContent :source="current.markdown" />
          <KeyTakeaways :points="current.keyTakeaways ?? []" :heading-id="`takeaways-${current.order}`" />
          <!-- Question de rappel (story #56), après les points clés et avant de passer à la section suivante. -->
          <SectionRecall
            ref="recallEl"
            :key="`${course.id}-${current.order}`"
            :course-id="course.id"
            :section="current.order"
            @update:pending="recallPending = $event"
            @answered="recallBlocked = false"
          />

          <div v-if="isLast" class="course-end" data-test="course-end">
            <p>{{ t('course.end') }}</p>
            <p v-if="hasTakeaways">
              <RouterLink :to="takeawaysRoute" data-test="review-takeaways">{{ t('course.reviewTakeaways') }} →</RouterLink>
            </p>
            <RouterLink v-if="examOpen" :to="{ name: 'exam', params: { courseId: course.id } }" class="exam-link" data-test="take-exam">
              {{ course.status === 'VALIDATED' ? t('course.retakeExam') : t('course.takeExam') }} →
            </RouterLink>
            <p v-else class="hint exam-locked" data-test="exam-locked">
              {{ t('course.examLocked', { read: readCount, total: sections.length }) }}
            </p>
          </div>

          <div class="section-nav">
            <button type="button" class="nav-button" data-test="previous-section" :disabled="index === 0" @click="goTo(index - 1)">
              ← {{ t('common.previous') }}
            </button>
            <button type="button" class="nav-button" data-test="next-section" :disabled="isLast" @click="next">
              {{ t('common.next') }} →
            </button>
          </div>
          <p v-if="recallBlocked && recallPending" class="hint recall-required" role="alert" data-test="recall-required">{{ t('recall.required') }}</p>
        </article>
      </div>
    </template>
  </section>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import MarkdownContent from '../components/MarkdownContent.vue'
import KeyTakeaways from '../components/KeyTakeaways.vue'
import SectionRecall from '../components/SectionRecall.vue'
import * as api from '../services/api'
import { useRoadmapStore } from '../stores/roadmap'
import { durationBreakdown, formatDuration, isEmptyStepPrerequisite, prerequisiteKey, prerequisiteLabel, sectionsWithTakeaways } from '../components/statuses'
import { t, tn } from '../i18n'

const route = useRoute()
const router = useRouter()
const roadmap = useRoadmapStore()

const course = ref(null)
const loading = ref(false)
const error = ref(null)
const sectionEl = ref(null)
const recallEl = ref(null)
// Question de rappel de la section (story #56) : tant qu'elle attend une première réponse, « Next » la montre au
// lieu de changer de section (le sommaire reste libre).
const recallPending = ref(false)
const recallBlocked = ref(false)

const sections = computed(() => course.value?.sections ?? [])
// Sections lues (numéros) : l'examen n'est accessible (côté serveur aussi) qu'une fois toutes les sections lues.
const readSet = ref(new Set())
const readCount = computed(() => sections.value.filter((s) => readSet.value.has(s.order)).length)
const examOpen = computed(() => course.value?.status === 'VALIDATED' || readCount.value === sections.value.length)
const breakdown = computed(() => durationBreakdown(course.value?.duration))
const reviewNotice = computed(() => {
  const kind = course.value?.review?.kind
  if (kind === 'AI_ASSISTED') return t('course.reviewPending')
  if (kind === 'NOT_REVIEWED') return t('course.reviewMissing')
  return ''
})
// Page récapitulative des points clés (story #26), proposée si au moins une section en a.
const hasTakeaways = computed(() => sectionsWithTakeaways(course.value).length > 0)
const takeawaysRoute = computed(() => ({ name: 'course-takeaways', params: { courseId: course.value?.id } }))

// La section affichée est portée par l'URL (?section=2) : rechargement et partage gardent la position.
// Sans ?section valide, le cours reprend à la position de lecture enregistrée (story #55 : `lastSection` du
// serveur = dernière section ouverte), sinon à la première section.
const requestedIndex = computed(() => {
  const n = Number.parseInt(route.query.section, 10)
  return Number.isInteger(n) && n >= 1 && n <= sections.value.length ? n - 1 : null
})
const savedIndex = computed(() => {
  const last = course.value?.lastSection
  const i = last == null ? -1 : sections.value.findIndex((s) => s.order === last)
  return i > 0 ? i : null
})
const index = computed(() => requestedIndex.value ?? savedIndex.value ?? 0)
// Message de reprise : affiché tant que l'apprenant n'a pas changé de section.
const resumed = computed(() => requestedIndex.value === null && savedIndex.value !== null)
const current = computed(() => sections.value[index.value])
const isLast = computed(() => index.value === sections.value.length - 1)

async function goTo(i) {
  if (i < 0 || i >= sections.value.length) return
  if (i === index.value && requestedIndex.value !== null) return
  recallBlocked.value = false
  await router.replace({ query: { ...route.query, section: String(i + 1) } })
  sectionEl.value?.scrollIntoView?.({ behavior: 'smooth', block: 'start' })
}

function next() {
  if (recallPending.value) {
    recallBlocked.value = true
    recallEl.value?.focus?.()
    return
  }
  goTo(index.value + 1)
}

async function load() {
  loading.value = true
  error.value = null
  course.value = null
  try {
    course.value = await api.getCourse(route.params.courseId)
    readSet.value = new Set(course.value.readSections ?? [])
    // Un cours avec des sections est commencé par l'enregistrement de la section affichée (saveSection).
    if (course.value.status === 'AVAILABLE' && !sections.value.length) markStarted(course.value.id)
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

// Chaque section affichée est enregistrée (story #25) : dernière section ouverte (bouton « Continue » de la
// roadmap) et section lue. Un cours disponible devient alors commencé : la roadmap est rechargée. Un échec
// n'empêche pas la lecture (nouvel envoi au prochain changement de section ; 401 : géré par le client API).
async function saveSection(courseId, order) {
  try {
    const result = await api.saveCourseProgress(courseId, order)
    if (course.value?.id !== courseId) return
    readSet.value = Array.isArray(result?.readSections)
      ? new Set(result.readSections)
      : new Set([...readSet.value, order])
    if (result?.status) course.value = { ...course.value, status: result.status }
    if (result?.started) await roadmap.load()
  } catch {
    // position non enregistrée : sans effet sur l'affichage
  }
}

watch(() => route.params.courseId, (id) => id && load(), { immediate: true })
watch(() => [course.value?.id, current.value?.order], ([courseId, order], previous) => {
  if (!courseId || order === undefined) return
  if (previous && previous[0] === courseId && previous[1] === order) return
  saveSection(courseId, order)
})
</script>
