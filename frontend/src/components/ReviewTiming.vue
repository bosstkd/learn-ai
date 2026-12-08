<!-- Story #125 : durées des séances de révision MESURÉES et enregistrées côté serveur ; budget par carte calibré
     (GET /api/admin/review-timing), chargé au clic. -->
<template>
  <section class="admin-block" data-test="review-timing">
    <h2>{{ t('admin.reviewTiming.title') }}</h2>
    <p class="muted">{{ t('admin.reviewTiming.intro') }}</p>
    <UiButton v-if="!timing" variant="secondary" data-test="review-timing-load" :disabled="busy" @click="load">
      {{ t('admin.reviewTiming.show') }}
    </UiButton>
    <template v-else>
      <p data-test="review-timing-budget">{{ t('admin.reviewTiming.budget', { seconds: formatNumber(timing.secondsPerCard) }) }}</p>
      <p class="muted" data-test="review-timing-source">
        {{ timing.measured ? t('admin.reviewTiming.measured') : t('admin.reviewTiming.hypothesis') }}
      </p>
      <p data-test="review-timing-sample">
        {{ t('admin.reviewTiming.sample', {
          sessions: formatNumber(timing.sessions), learners: formatNumber(timing.learners),
          cards: formatNumber(timing.cards), date: formatDateTime(timing.since), ignored: formatNumber(timing.ignoredSessions)
        }) }}
      </p>
      <p v-if="timing.medianSecondsPerCard !== null" data-test="review-timing-median">
        {{ t('admin.reviewTiming.median', { median: decimal(timing.medianSecondsPerCard), p90: decimal(timing.p90SecondsPerCard) }) }}
      </p>
      <!-- Story #126 : seuils appliqués (configurables) et plafond suggéré par les données, pour les revoir. -->
      <p v-if="timing.thresholds" data-test="review-timing-thresholds">
        {{ t('admin.reviewTiming.thresholds', {
          sessions: formatNumber(timing.thresholds.minSessions), learners: formatNumber(timing.thresholds.minLearners),
          max: formatNumber(timing.thresholds.maxSecondsPerCard)
        }) }}
      </p>
      <p v-if="timing.suggestedMaxSecondsPerCard != null" data-test="review-timing-suggested-max">
        {{ t('admin.reviewTiming.suggestedMax', { suggested: decimal(timing.suggestedMaxSecondsPerCard) }) }}
      </p>
      <!-- Story #138 : révision des seuils en ligne (confrontés aux mesures ci-dessus), tracée et réversible. -->
      <p v-if="timing.thresholdsReview" data-test="review-timing-reviewed">
        {{ t('admin.reviewTiming.reviewed', {
          by: timing.thresholdsReview.reviewedBy, date: formatDateTime(timing.thresholdsReview.reviewedAt),
          sessions: formatNumber(timing.thresholdsReview.sessionsAtReview),
          learners: formatNumber(timing.thresholdsReview.learnersAtReview)
        }) }}
      </p>
      <UiAlert v-else-if="timing.thresholds" tone="warning">
        <span data-test="review-timing-not-reviewed">{{ t('admin.reviewTiming.notReviewed') }}</span>
      </UiAlert>
      <form class="admin-form" data-test="review-timing-form" @submit.prevent="save">
        <UiField v-model="form.minSessions" type="number" :label="t('admin.reviewTiming.minSessions')"
          test-id="review-timing-min-sessions" :error="fieldErrors.minSessions || ''" required />
        <UiField v-model="form.minLearners" type="number" :label="t('admin.reviewTiming.minLearners')"
          test-id="review-timing-min-learners" :error="fieldErrors.minLearners || ''" required />
        <UiField v-model="form.maxSecondsPerCard" type="number" :label="t('admin.reviewTiming.maxSecondsPerCard')"
          test-id="review-timing-max-seconds" :error="fieldErrors.maxSecondsPerCard || ''" required />
        <div class="admin-actions">
          <UiButton v-if="timing.suggestedMaxSecondsPerCard != null" variant="secondary" type="button"
            data-test="review-timing-use-suggested" :disabled="busy" @click="useSuggested">
            {{ t('admin.reviewTiming.useSuggested') }}
          </UiButton>
          <UiButton type="submit" data-test="review-timing-save" :disabled="busy">
            {{ t('admin.reviewTiming.save') }}
          </UiButton>
          <UiButton v-if="timing.thresholdsReview" variant="ghost" type="button" data-test="review-timing-reset"
            :disabled="busy" @click="reset">
            {{ t('admin.reviewTiming.reset', configuredParams) }}
          </UiButton>
        </div>
      </form>
      <p v-if="saved" class="muted" data-test="review-timing-saved">{{ t('admin.reviewTiming.saved') }}</p>
      <p v-if="timing.targetSessions > 0" data-test="review-timing-target">
        {{ t('admin.reviewTiming.target', {
          cards: REVIEW_SESSION_TARGET.cards, minutes: REVIEW_SESSION_TARGET.minutes,
          within: formatNumber(timing.targetSessionsWithinTarget), total: formatNumber(timing.targetSessions),
          percent: formatPercent(Math.round((100 * timing.targetSessionsWithinTarget) / timing.targetSessions))
        }) }}
      </p>
      <p v-else class="muted" data-test="review-timing-no-target">
        {{ t('admin.reviewTiming.noTarget', { cards: REVIEW_SESSION_TARGET.cards }) }}
      </p>
    </template>
    <UiAlert v-if="error" tone="error"><span data-test="review-timing-error">{{ error }}</span></UiAlert>
  </section>
</template>

<script setup>
import '../adminMessages'
import { computed, ref } from 'vue'
import { ApiError } from '../services/api'
import { getReviewTiming, resetReviewTimingThresholds, saveReviewTimingThresholds } from '../services/adminApi'
import { REVIEW_SESSION_TARGET, formatDateTime } from './statuses'
import { INTL_LOCALES, currentLocale, formatNumber, formatPercent, t } from '../i18n'
import UiAlert from './ui/UiAlert.vue'
import UiButton from './ui/UiButton.vue'
import UiField from './ui/UiField.vue'

const timing = ref(null)

// Secondes par carte : une décimale au plus, au format de la langue active (« 17.5 » / « 17,5 »).
function decimal(value) {
  return new Intl.NumberFormat(INTL_LOCALES[currentLocale()], { maximumFractionDigits: 1 }).format(value ?? 0)
}
const busy = ref(false)
const error = ref('')
const saved = ref(false)
const fieldErrors = ref({})
const form = ref({ minSessions: '', minLearners: '', maxSecondsPerCard: '' })

const configuredParams = computed(() => {
  const c = timing.value?.configuredThresholds ?? timing.value?.thresholds ?? {}
  return {
    sessions: formatNumber(c.minSessions ?? 0), learners: formatNumber(c.minLearners ?? 0),
    max: formatNumber(c.maxSecondsPerCard ?? 0)
  }
})

function show(calibration) {
  timing.value = calibration
  const applied = calibration?.thresholds ?? {}
  form.value = {
    minSessions: applied.minSessions ?? '', minLearners: applied.minLearners ?? '',
    maxSecondsPerCard: applied.maxSecondsPerCard ?? ''
  }
}

// Plafond suggéré par les mesures, arrondi à la seconde supérieure (le serveur attend un entier).
function useSuggested() {
  form.value = { ...form.value, maxSecondsPerCard: Math.ceil(timing.value.suggestedMaxSecondsPerCard) }
}

async function run(action) {
  busy.value = true
  error.value = ''
  saved.value = false
  fieldErrors.value = {}
  try {
    show(await action())
    return true
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return false
    fieldErrors.value = e?.fieldErrors ?? {}
    error.value = e?.message || t('api.unexpected')
    return false
  } finally {
    busy.value = false
  }
}

function load() {
  return run(getReviewTiming)
}

async function save() {
  const toNumber = (v) => (v === '' || v === null ? null : Number(v))
  saved.value = await run(() => saveReviewTimingThresholds({
    minSessions: toNumber(form.value.minSessions), minLearners: toNumber(form.value.minLearners),
    maxSecondsPerCard: toNumber(form.value.maxSecondsPerCard)
  }))
}

async function reset() {
  saved.value = await run(resetReviewTimingThresholds)
}
</script>
