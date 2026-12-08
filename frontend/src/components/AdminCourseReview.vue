<template>
  <section class="admin-block" data-test="course-review">
    <h3>{{ t('content.review.title') }}</h3>
    <template v-if="review.source === 'ONLINE'">
      <p data-test="course-review-state">
        <UiBadge :tone="review.kind === 'HUMAN' ? 'success' : 'warning'">{{ review.kind === 'HUMAN' ? t('content.review.reviewed') : t('content.review.notReviewed') }}</UiBadge>
        <template v-if="review.kind === 'HUMAN'">
          {{ t('content.review.by', { reviewer: review.reviewer, date: formatDateTime(review.reviewedAt) }) }}
        </template>
        <template v-else>{{ t('content.review.learnersSee') }}</template>
      </p>
      <p v-if="reviewRequired" class="muted" data-test="course-review-required">{{ t('content.review.required') }}</p>
      <p class="muted" data-test="course-review-hint">{{ t('content.review.languageHint', { command }) }}</p>
      <UiButton variant="secondary" :disabled="busy" data-test="course-export" @click="download">{{ t('content.review.export') }}</UiButton>
      <form class="admin-form" data-test="course-review-form" @submit.prevent="submit">
        <fieldset>
          <legend>{{ t('content.review.checklist') }}</legend>
          <label v-for="point in POINTS" :key="point.id" class="inline">
            <input v-model="checked" type="checkbox" :value="point.id" :data-test="`review-check-${point.id}`">
            {{ point.label }}
          </label>
        </fieldset>
        <UiButton type="submit" :disabled="busy || checked.length < POINTS.length" data-test="course-review-submit">
          {{ t('content.review.record') }}
        </UiButton>
      </form>
    </template>
    <p v-else data-test="course-review-state">
      <UiBadge>{{ fileKindLabel }}</UiBadge> {{ t('content.review.fromFiles') }}
    </p>
    <UiAlert v-if="error" tone="error"><span data-test="course-review-error">{{ error }}</span></UiAlert>
  </section>
</template>

<script setup>
import { computed, ref } from 'vue'
import { exportAdminCourse, reviewAdminCourse } from '../services/adminContentApi'
import { adminErrorMessage } from './adminContent'
import { formatDateTime } from './statuses'
import { t } from '../i18n'
import '../adminMessages'
import UiAlert from './ui/UiAlert.vue'
import UiBadge from './ui/UiBadge.vue'
import UiButton from './ui/UiButton.vue'

// Story #114 : relecture des cours gérés en ligne (hors registre livré) : six points, comme scripts/course-review.py ;
// l'anglais se vérifie avec LanguageTool sur l'export du cours (scripts/online-content-check.py).
const props = defineProps({
  courseId: { type: String, required: true },
  review: { type: Object, required: true },
  contentSha256: { type: String, default: null },
  reviewRequired: { type: Boolean, default: false }
})
const emit = defineEmits(['reviewed'])

const POINTS = [
  { id: 'english', label: t('content.review.point.english') },
  { id: 'technical-accuracy', label: t('content.review.point.technicalAccuracy') },
  { id: 'fit-with-summary', label: t('content.review.point.fitWithSummary') },
  { id: 'anchoring', label: t('content.review.point.anchoring') },
  { id: 'exam', label: t('content.review.point.exam') },
  { id: 'originality', label: t('content.review.point.originality') }
]
const checked = ref([])
const error = ref('')
const busy = ref(false)
const command = computed(() => `python3 scripts/online-content-check.py ${props.courseId}.export.json`)
const fileKindLabel = computed(() => props.review.kind === 'HUMAN' ? t('content.review.reviewed')
  : props.review.kind === 'AI_ASSISTED' ? t('content.review.aiAssisted') : t('content.review.notReviewed'))

async function submit() {
  error.value = ''
  busy.value = true
  try {
    const course = await reviewAdminCourse(props.courseId, props.contentSha256, checked.value)
    checked.value = []
    emit('reviewed', course)
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}

/** Télécharge l'export du cours, entrée de scripts/online-content-check.py. */
async function download() {
  error.value = ''
  busy.value = true
  try {
    const data = await exportAdminCourse(props.courseId)
    const blob = new Blob([JSON.stringify(data, null, 2) + '\n'], { type: 'application/json' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `${props.courseId}.export.json`
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}
</script>
