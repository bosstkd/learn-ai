<!-- Story #122 : révision des flashcards sur la charte (UiAlert, UiButton, UiBadge, UiCard ; styles/screens/flashcards.css). -->
<template>
  <section class="flashcards">
    <h1 data-test="reviews-heading">{{ t('reviews.title') }}</h1>
    <p class="hint">{{ t('reviews.intro') }}</p>

    <p v-if="loading" data-test="reviews-loading">{{ t('reviews.loading') }}</p>

    <UiAlert v-else-if="error" tone="error" data-test="reviews-error">
      {{ error }}
      <template #actions>
        <UiButton variant="secondary" data-test="retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>

    <template v-else-if="session">
      <p v-if="timeZoneChange" class="hint" role="status" data-test="reviews-time-zone-pending">{{ timeZoneChange }}</p>
      <p v-if="session.newLaterCount > 0" class="hint" data-test="reviews-new-later">
        {{ tn('reviews.newLater', session.newLaterCount, { limit: session.newPerDay }) }}
      </p>
      <UiCard v-if="!current" tone="primary" class="reviews-done" data-test="reviews-done">
        <p v-if="reviewed > 0" data-test="reviews-summary">{{ tn('reviews.done', reviewed) }}</p>
        <p v-else-if="session.validatedCourses === 0" data-test="reviews-no-deck">{{ t('reviews.noDeck') }}</p>
        <p v-else data-test="reviews-empty">{{ t('reviews.empty') }}</p>
        <RouterLink :to="{ name: 'roadmap' }" class="course-link" data-test="back-to-roadmap">{{ t('reviews.backToRoadmap') }}</RouterLink>
      </UiCard>

      <UiCard v-else class="flashcard" :data-test="`card-${current.id}`">
        <p class="hint" data-test="reviews-progress">
          {{ t('reviews.progress', { index: index + 1, total: cards.length }) }}
          <UiBadge v-if="current.isNew" tone="primary" data-test="card-new">{{ t('reviews.new') }}</UiBadge>
          <UiBadge v-if="current.repeat" tone="warning" data-test="card-repeat">{{ t('reviews.repeat') }}</UiBadge>
        </p>
        <p class="hint" data-test="card-course" lang="en">{{ current.courseTitle }}</p>
        <p class="flashcard-front" data-test="card-front"><InlineText :text="current.front" /></p>

        <UiButton v-if="!revealed" block data-test="show-answer" @click="revealed = true">{{ t('reviews.showAnswer') }}</UiButton>

        <template v-else>
          <p class="flashcard-back" data-test="card-back"><strong><InlineText :text="current.back" /></strong></p>
          <p v-if="current.explanation" class="hint" data-test="card-explanation"><InlineText :text="current.explanation" /></p>
          <p class="hint">{{ t('reviews.rateHint') }}</p>
          <p class="hint" data-test="reviews-repeat-hint">{{ t('reviews.repeatHint') }}</p>
          <div class="rating-buttons" role="group" :aria-label="t('reviews.rateHint')">
            <UiButton
              v-for="r in RATINGS"
              :key="r.value"
              :class="['rating', r.className]"
              :data-test="`rate-${r.key}`"
              :disabled="sending"
              @click="rate(r.value)"
            >
              <span>{{ r.label }}</span>
              <small class="rating-interval" :data-test="`interval-${r.key}`">{{ intervalLabel(current.nextIntervals?.[r.value] ?? 1) }}</small>
            </UiButton>
          </div>
          <UiAlert v-if="rateError" tone="error"><span data-test="rate-error">{{ rateError }}</span></UiAlert>
        </template>
      </UiCard>
    </template>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import InlineText from '../components/InlineText.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiBadge from '../components/ui/UiBadge.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import * as api from '../services/api'
import { useRoadmapStore } from '../stores/roadmap'
import { t, tn } from '../i18n'
import '../examMessages'
import { timeZoneChangeLabel } from '../components/statuses'

// Auto-évaluation SM-2 : du plus faible (oubliée) au plus fort (sans effort).
const RATINGS = [
  { value: 'AGAIN', key: 'again', className: 'rating--again', label: t('reviews.rating.again') },
  { value: 'HARD', key: 'hard', className: 'rating--hard', label: t('reviews.rating.hard') },
  { value: 'GOOD', key: 'good', className: 'rating--good', label: t('reviews.rating.good') },
  { value: 'EASY', key: 'easy', className: 'rating--easy', label: t('reviews.rating.easy') }
]

const roadmapStore = useRoadmapStore()
const loading = ref(true)
const error = ref(null)
const session = ref(null)
const index = ref(0)
const revealed = ref(false)
const sending = ref(false)
const rateError = ref(null)
const reviewed = ref(0)

const cards = computed(() => session.value?.cards ?? [])
const current = computed(() => cards.value[index.value] ?? null)
// Story #101 : nouveau fuseau de l'appareil en attente jusqu'au minuit suivant du fuseau actuel.
const timeZoneChange = computed(() => timeZoneChangeLabel(session.value?.timeZone))

// 401 : traité par l'interception globale (installGuards) ; rien à afficher ici.
async function load() {
  loading.value = true
  error.value = null
  try {
    session.value = await api.getDueFlashcards(roadmapStore.roadmapId || undefined)
    index.value = 0
    revealed.value = false
  } catch (e) {
    if (e.status !== 401) error.value = e.message
  } finally {
    loading.value = false
  }
}

// 0 jour = répétition dans la séance du jour (carte notée Again/Hard pendant une répétition).
function intervalLabel(days) {
  return days === 0 ? t('reviews.intervalToday') : tn('reviews.interval', days)
}

function next() {
  index.value += 1
  revealed.value = false
  rateError.value = null
  // Session terminée : le compteur du tableau de bord est rafraîchi.
  if (!current.value && reviewed.value > 0) roadmapStore.load()
}

async function rate(rating) {
  if (!current.value || sending.value) return
  sending.value = true
  rateError.value = null
  try {
    const outcome = await api.reviewFlashcard(current.value.id, rating)
    // SM-2 d'origine : une carte notée Again ou Hard revient en fin de séance jusqu'à être notée Good ou Easy.
    if (outcome?.repeatToday && outcome.card) session.value.cards.push(outcome.card)
    reviewed.value += 1
    next()
  } catch (e) {
    // 409 : déjà révisée (autre onglet) ; 403/404 : plus dans le paquet. On passe à la suivante.
    if ([403, 404, 409].includes(e.status)) next()
    else if (e.status !== 401) rateError.value = e.message
  } finally {
    sending.value = false
  }
}

onMounted(load)
</script>
