<template>
  <section class="admin-block" data-test="expert-review">
    <h2>{{ t('admin.review.title') }}</h2>
    <p class="muted">{{ t('admin.review.intro') }}</p>
    <form class="admin-load" data-test="expert-review-form" @submit.prevent="load">
      <UiField v-model.trim="courseId" :label="t('admin.review.course')" test-id="expert-review-course" />
      <UiButton type="submit" data-test="expert-review-load" :disabled="busy">{{ t('admin.review.load') }}</UiButton>
    </form>
    <template v-if="report">
      <p data-test="expert-review-summary">
        {{ t('admin.review.summary', { pending: report.pending, confirmed: report.confirmedOnline }) }}
      </p>
      <article v-for="item in report.items" :key="itemKey(item)" class="admin-conflict"
               :data-test="`review-item-${item.kind}-${item.courseId}-${item.questionId}`">
        <h3>{{ t('admin.questionRef', { course: item.courseId, question: item.questionId }) }}</h3>
        <template v-if="item.kind === 'tf'">
          <p>{{ t('admin.review.statement', { text: item.prompt }) }}</p>
          <p>{{ t('admin.review.answer', { answer: item.answer === 'true' ? t('admin.review.true') : t('admin.review.false') }) }}</p>
          <p class="muted">{{ t('admin.review.explanation', { text: item.explanation }) }}</p>
          <label>
            <input type="checkbox" :checked="!!item.confirmation" :disabled="busy" data-test="review-item-confirm"
                   @change="toggle(item, $event.target.checked)">
            {{ t('admin.review.checkTrueFalse') }}
          </label>
        </template>
        <template v-else-if="item.kind === 'recall'">
          <p>{{ t('admin.review.recallQuestion', { text: item.prompt, order: item.section, title: item.sectionTitle }) }}</p>
          <ul v-if="item.options" data-test="review-item-options">
            <li v-for="option in item.options" :key="option">{{ option }}</li>
          </ul>
          <p>{{ t('admin.review.answer', { answer: item.answer === 'true' ? t('admin.review.true') : item.answer === 'false' ? t('admin.review.false') : item.answer }) }}</p>
          <p class="muted">{{ t('admin.review.explanation', { text: item.explanation }) }}</p>
          <label>
            <input type="checkbox" :checked="!!item.confirmation" :disabled="busy" data-test="review-item-confirm"
                   @change="toggle(item, $event.target.checked)">
            {{ t('admin.review.checkRecall') }}
          </label>
        </template>
        <template v-else>
          <p>{{ t('admin.review.question', { text: item.prompt }) }}</p>
          <p>{{ t('admin.review.section', { order: item.section, title: item.sectionTitle }) }}</p>
          <label>
            <input type="checkbox" :checked="!!item.confirmation" :disabled="busy" data-test="review-item-confirm"
                   @change="toggle(item, $event.target.checked)">
            {{ t('admin.review.checkLink') }}
          </label>
        </template>
        <p v-if="item.confirmation" class="muted" data-test="review-item-confirmed">
          {{ t('admin.review.confirmedBy', { reviewer: item.confirmation.reviewer, date: formatDateTime(item.confirmation.confirmedAt) }) }}
        </p>
      </article>
      <UiButton variant="secondary" data-test="expert-review-download" :disabled="busy || !report.confirmedOnline"
                @click="download">{{ t('admin.review.download') }}</UiButton>
      <p class="muted" data-test="expert-review-hint">{{ t('admin.review.confirmHint', { command: confirmCommand }) }}</p>
    </template>
    <UiAlert v-if="error" tone="error"><span data-test="expert-review-error">{{ error }}</span></UiAlert>
  </section>
</template>

<script setup>
import '../adminMessages'
import { ref } from 'vue'
import { ApiError } from '../services/api'
import { confirmExpertReviewItem, getExpertReviewItems, getExpertReviewSheet } from '../services/adminApi'
import { formatDateTime } from './statuses'
import { t } from '../i18n'
import UiAlert from './ui/UiAlert.vue'
import UiButton from './ui/UiButton.vue'
import UiField from './ui/UiField.vue'

const confirmCommand = 'python3 scripts/course-review.py confirm --sheet expert-confirmations.md --reviewer "<your name>"'

const courseId = ref('')
const report = ref(null)
const busy = ref(false)
const error = ref('')

const itemKey = (item) => `${item.kind}:${item.courseId}:${item.questionId}`

function messageOf(e) {
  return e?.message || t('api.unexpected')
}

async function load() {
  busy.value = true
  error.value = ''
  try {
    report.value = await getExpertReviewItems(courseId.value || null)
  } catch (e) {
    if (!(e instanceof ApiError && e.status === 401)) error.value = messageOf(e)
  } finally {
    busy.value = false
  }
}

async function toggle(item, confirmed) {
  busy.value = true
  error.value = ''
  try {
    const updated = await confirmExpertReviewItem(item, confirmed)
    const was = !!item.confirmation
    item.confirmation = updated.confirmation || null
    report.value.confirmedOnline += (item.confirmation ? 1 : 0) - (was ? 1 : 0)
  } catch (e) {
    error.value = messageOf(e)
    if (e instanceof ApiError && e.status === 409) {
      busy.value = false
      await load()
      error.value = messageOf(e)
    }
  } finally {
    busy.value = false
  }
}

async function download() {
  error.value = ''
  try {
    const sheet = await getExpertReviewSheet()
    const blob = new Blob([sheet.content], { type: 'text/markdown' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = sheet.fileName
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
  } catch (e) {
    error.value = messageOf(e)
  }
}
</script>
