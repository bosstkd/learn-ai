<!-- Story #132 : textes des cartes dans la langue affichée (attribut lang par champ, mention « Contenu disponible en
     anglais uniquement » si la variante manque) ; changement de langue => textes relus en place (GET /api/reviews/cards),
     séance, carte affichée, face retournée et planning inchangés.
     Story #122 : révision des flashcards sur la charte (UiAlert, UiButton, UiBadge, UiCard ; styles/screens/flashcards.css).
     Story #40 : carte retournée, raccourcis clavier, durée estimée puis mesurée (20 cartes < 10 min). -->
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
      <p v-if="estimateMinutes > 0" class="hint" data-test="reviews-estimate">
        {{ tn('reviews.estimate', cards.length, { minutes: estimateMinutes }) }}
      </p>
      <UiCard v-if="!current" tone="primary" class="reviews-done" data-test="reviews-done">
        <p v-if="reviewed > 0" data-test="reviews-summary">{{ tn('reviews.done', reviewed) }}</p>
        <p v-if="reviewed > 0 && elapsedMs !== null" class="hint" data-test="reviews-duration">
          {{ t('reviews.duration', { time: elapsedLabel(elapsedMs) }) }}
        </p>
        <!-- story #149 : illustration légère de l'état vide (décorative) -->
        <IllustrationEmpty v-if="reviewed === 0" />
        <p v-if="reviewed === 0 && session.validatedCourses === 0" data-test="reviews-no-deck">{{ t('reviews.noDeck') }}</p>
        <p v-else-if="reviewed === 0" data-test="reviews-empty">{{ t('reviews.empty') }}</p>
        <RouterLink :to="{ name: 'roadmap' }" class="course-link" data-test="back-to-roadmap">{{ t('reviews.backToRoadmap') }}</RouterLink>
      </UiCard>

      <template v-else>
        <p class="hint" data-test="reviews-progress">
          {{ t('reviews.progress', { index: index + 1, total: cards.length }) }}
          <UiBadge v-if="current.isNew" tone="primary" data-test="card-new">{{ t('reviews.new') }}</UiBadge>
          <UiBadge v-if="current.repeat" tone="warning" data-test="card-repeat">{{ t('reviews.repeat') }}</UiBadge>
          <UiBadge v-if="current.keyTakeaway" tone="success" data-test="card-key-takeaway">{{ t('reviews.keyTakeaway') }}</UiBadge>
        </p>
        <!-- Story #40 : carte retournée (rotation 3D, recto/verso superposés ; sans animation si mouvement réduit). -->
        <div class="flashcard-scene" :data-test="`card-${current.id}`">
          <div :class="['flashcard-inner', { 'is-flipped': revealed }]" data-test="card-flip" :data-flipped="String(revealed)">
            <UiCard class="flashcard flashcard-face flashcard-face--front" :aria-hidden="revealed ? 'true' : undefined" @click="flip">
              <p class="hint flashcard-side">{{ t('reviews.cardFront') }}</p>
              <p class="hint" data-test="card-course" :lang="contentLang(localization, `course:${current.courseId}.title`)">{{ current.courseId === 'glossary' ? t('reviews.glossaryCard') : current.courseTitle }}</p>
              <ContentFallbackNotice :localization="localization" :field="[`card:${current.id}.front`, `card:${current.id}.back`, `card:${current.id}.explanation`]" />
              <p class="flashcard-front" data-test="card-front"><InlineText :text="current.front" :lang="contentLang(localization, `card:${current.id}.front`)" /></p>
              <UiButton v-if="!revealed" block data-test="show-answer" @click.stop="flip">{{ t('reviews.showAnswer') }}</UiButton>
            </UiCard>
            <UiCard v-if="revealed" ref="backFace" class="flashcard flashcard-face flashcard-face--back" tabindex="-1" data-test="card-back-face">
              <p class="hint flashcard-side">{{ t('reviews.cardBack') }}</p>
              <p class="flashcard-question" data-test="card-question"><InlineText :text="current.front" :lang="contentLang(localization, `card:${current.id}.front`)" /></p>
              <p class="flashcard-back" data-test="card-back"><strong><InlineText :text="current.back" :lang="contentLang(localization, `card:${current.id}.back`)" /></strong></p>
              <p v-if="current.explanation" class="hint" data-test="card-explanation"><InlineText :text="current.explanation" :lang="contentLang(localization, `card:${current.id}.explanation`)" /></p>
            </UiCard>
          </div>
        </div>

        <template v-if="revealed">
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
        <p class="hint" data-test="reviews-shortcuts">{{ t('reviews.shortcuts') }}</p>
      </template>
    </template>
  </section>
</template>

<script setup>
import IllustrationEmpty from '../components/illustrations/IllustrationEmpty.vue'
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import InlineText from '../components/InlineText.vue'
import ContentFallbackNotice from '../components/ContentFallbackNotice.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiBadge from '../components/ui/UiBadge.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import * as api from '../services/api'
import { useRoadmapStore } from '../stores/roadmap'
import { t, tn } from '../i18n'
import '../examMessages'
import { contentLang, watchContentLanguage } from '../contentLanguage'
import { cardIds, mergeLocalization, withCardTexts } from '../reviewLanguage'
import { elapsedLabel, reviewEstimateMinutes, reviewShortcut, timeZoneChangeLabel } from '../components/statuses'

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
const backFace = ref(null)
// Durée de la séance : du premier recto affiché à la dernière note (Date.now, horloge simulable en test).
const startedAt = ref(null)
const elapsedMs = ref(null)

const cards = computed(() => session.value?.cards ?? [])
// Story #132 : rapport de langue des textes affichés (champs en repli anglais).
const localization = computed(() => session.value?.localization ?? null)
const current = computed(() => cards.value[index.value] ?? null)
// Story #101 : nouveau fuseau de l'appareil en attente jusqu'au minuit suivant du fuseau actuel.
const timeZoneChange = computed(() => timeZoneChangeLabel(session.value?.timeZone))
// Estimation affichée au début de la séance seulement (cartes du jour, avant toute note).
// Story #125 : budget par carte calibré par le serveur sur les séances enregistrées (25 s par défaut).
const estimateMinutes = computed(() => (reviewed.value === 0 && current.value
  ? reviewEstimateMinutes(cards.value.length, session.value?.secondsPerCard)
  : 0))

// 401 : traité par l'interception globale (installGuards) ; rien à afficher ici.
async function load() {
  loading.value = true
  error.value = null
  try {
    session.value = await api.getDueFlashcards(roadmapStore.roadmapId || undefined)
    index.value = 0
    revealed.value = false
    reviewed.value = 0
    elapsedMs.value = null
    startedAt.value = Date.now()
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

// Retourne la carte puis place le focus sur le verso (annoncé par les lecteurs d'écran).
async function flip() {
  if (!current.value || revealed.value) return
  revealed.value = true
  await nextTick()
  backFace.value?.$el?.focus?.({ preventScroll: true })
}

function onKeydown(event) {
  if (!current.value || sending.value) return
  const action = reviewShortcut(event, revealed.value)
  if (!action) return
  event.preventDefault()
  if (action === 'flip') flip()
  else rate(action)
}

function next() {
  index.value += 1
  revealed.value = false
  rateError.value = null
  // Session terminée : le compteur du tableau de bord est rafraîchi.
  if (!current.value && reviewed.value > 0) {
    if (startedAt.value !== null) elapsedMs.value = Date.now() - startedAt.value
    roadmapStore.load()
    recordSession(session.value?.sessionId)
  }
}

// Story #125/#126 : séance enregistrée côté serveur (calibrage du budget par carte). Ouverte par le serveur avec le
// paquet (`sessionId`) : durée et nombre de notes MESURÉS PAR LE SERVEUR, rien n'est déclaré par le navigateur.
// Un échec est sans effet sur l'écran (mesure perdue).
function recordSession(sessionId) {
  if (sessionId) api.recordReviewSession(sessionId).catch(() => {})
}

async function rate(rating) {
  if (!current.value || sending.value) return
  sending.value = true
  rateError.value = null
  try {
    const outcome = await api.reviewFlashcard(current.value.id, rating)
    // SM-2 d'origine : une carte notée Again ou Hard revient en fin de séance jusqu'à être notée Good ou Easy.
    if (outcome?.repeatToday && outcome.card) {
      session.value.cards.push(outcome.card)
      session.value.localization = mergeLocalization(session.value.localization, outcome.localization)
    }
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

// Story #132 : langue changée pendant la séance : seuls les textes des cartes sont relus (aucune nouvelle séance,
// aucune écriture) ; échec => textes précédents gardés.
let textsRequest = 0
async function reloadTexts() {
  if (!session.value || !cards.value.length) return
  const requestId = ++textsRequest
  try {
    const texts = await api.getFlashcardTexts(cardIds(cards.value), session.value.roadmapId || undefined)
    if (requestId !== textsRequest || !session.value) return
    session.value.cards = withCardTexts(session.value.cards, texts?.cards)
    session.value.localization = texts?.localization ?? null
  } catch {
    // 401 : interception globale ; autre erreur : textes de l'autre langue conservés
  }
}
watchContentLanguage(reloadTexts)

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  load()
})
onUnmounted(() => window.removeEventListener('keydown', onKeydown))
</script>
