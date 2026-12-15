<template>
  <section class="admin-panel" data-test="course-editor">
    <h2>{{ isNew ? t('content.course.newTitle') : t('content.course.editTitle', { title: savedTitle }) }}</h2>
    <p v-if="!isNew" data-test="course-status">
      <UiBadge :tone="published ? 'success' : 'neutral'">{{ published ? t('content.published') : t('content.draft') }}</UiBadge>
      {{ published ? t('content.course.visible') : t('content.course.invisible') }}
    </p>
    <div v-if="!isNew && (fileUpdatePending || revertible)" class="admin-block" data-test="course-files">
      <UiAlert v-if="fileUpdatePending" tone="warning"><span data-test="course-file-update">{{ t('content.course.fileUpdate') }}</span></UiAlert>
      <p v-else class="muted" data-test="course-managed-online">{{ t('content.course.managedOnline') }}</p>
      <template v-if="revertible">
        <UiButton v-if="!confirmRevert" variant="secondary" :disabled="busy" data-test="course-revert"
                  @click="confirmRevert = true">{{ t('content.course.revert') }}</UiButton>
        <span v-else class="admin-confirm">
          {{ t('content.course.revertConfirm') }}
          <UiButton variant="danger" :disabled="busy" data-test="course-revert-confirm" @click="revert">{{ t('content.course.revertYes') }}</UiButton>
          <UiButton variant="ghost" data-test="course-revert-cancel" @click="confirmRevert = false">{{ t('content.cancel') }}</UiButton>
        </span>
      </template>
    </div>
    <form class="admin-form" @submit.prevent="save">
      <UiField v-if="isNew" v-model.trim="id" :label="t('content.course.id')" :hint="t('content.idHint')" required test-id="course-id" />
      <UiField v-model="stepId" :label="t('content.course.step')" :options="steps.map((s) => ({ value: s.id, label: s.title }))"
               test-id="course-step" />
      <LocalizedTextField v-model:en="title" v-model:fr="titleFr" :label="t('content.course.title')" required test-id="course-title" />
      <LocalizedTextField v-model:en="summary" v-model:fr="summaryFr" :label="t('content.course.summary')" multiline :rows="2"
                          test-id="course-summary" />
      <LocalizedTextField v-model:en="markdown" v-model:fr="markdownFr" :label="t('content.course.markdown')"
                          :hint="t('content.course.markdownHint')" multiline :rows="18" :spellcheck="false" code
                          test-id="course-markdown" />
      <UiAlert v-if="error" tone="error"><span data-test="course-error">{{ error }}</span></UiAlert>
      <UiAlert v-if="savedMessage" tone="success"><span data-test="course-saved">{{ savedMessage }}</span></UiAlert>
      <div class="admin-actions">
        <UiButton variant="secondary" :disabled="busy" data-test="course-preview" @click="showPreview">{{ t('content.course.preview') }}</UiButton>
        <UiButton type="submit" :disabled="busy" data-test="course-save">{{ t('content.save') }}</UiButton>
        <template v-if="!isNew">
          <UiButton v-if="!published" variant="secondary" :disabled="busy || blockers.length > 0" data-test="course-publish"
                    @click="setPublished(true)">{{ t('content.course.publish') }}</UiButton>
          <UiButton v-else variant="secondary" :disabled="busy" data-test="course-unpublish"
                    @click="setPublished(false)">{{ t('content.course.unpublish') }}</UiButton>
          <UiButton v-if="createdOnline && !published" variant="danger" :disabled="busy" data-test="course-delete"
                    @click="remove">{{ t('content.course.delete') }}</UiButton>
        </template>
      </div>
      <ul v-if="!isNew && !published && blockers.length" class="admin-list" data-test="course-blockers">
        <li v-for="b in blockers" :key="b">{{ b }}</li>
      </ul>
      <p v-if="!isNew" data-test="course-translation-count" :data-count="missingTranslations.length">
        <UiBadge :tone="missingTranslations.length ? 'warning' : 'success'">
          {{ missingTranslations.length ? tn('content.missingFrench', missingTranslations.length) : t('content.translated') }}
        </UiBadge>
      </p>
      <UiAlert v-if="!isNew && missingTranslations.length" tone="info" data-test="course-missing-translations">
        <p>{{ t('content.course.missingTranslations', { count: missingTranslations.length }) }}</p>
        <ul>
          <li v-for="field in missingTranslations.slice(0, 10)" :key="field">{{ field }}</li>
        </ul>
      </UiAlert>
      <UiAlert v-if="!isNew && languageIssues.length" tone="warning" data-test="course-language-issues">
        <p>{{ t('content.course.languageIssues') }}</p>
        <ul class="admin-list">
          <li v-for="issue in languageIssues" :key="issue">{{ issue }}</li>
        </ul>
      </UiAlert>
    </form>

    <section v-if="preview" class="admin-preview" data-test="course-preview-panel" :aria-label="t('content.course.previewTitle')">
      <h3>{{ t('content.course.previewTitle') }}</h3>
      <p class="muted" data-test="course-preview-duration">
        {{ t('content.course.previewDuration', { reading: preview.readingMinutes, practice: preview.practiceMinutes }) }}
      </p>
      <UiAlert v-if="preview.languageIssues?.length" tone="warning" data-test="course-preview-language">
        <p>{{ t('content.course.previewLanguage') }}</p>
        <ul class="admin-list">
          <li v-for="issue in preview.languageIssues" :key="issue">{{ issue }}</li>
        </ul>
      </UiAlert>
      <LessonSummary :points="preview.lessonSummary ?? []" heading-id="preview-lesson-summary" />
      <article v-for="section in preview.sections" :key="section.order" class="course-section"
               :data-test="`course-preview-section-${section.order}`">
        <h2>{{ section.title }}</h2>
        <MarkdownContent :source="section.markdown" />
        <KeyTakeaways :points="section.keyTakeaways" :heading-id="`preview-takeaways-${section.order}`" />
      </article>
    </section>

    <AdminCourseReview v-if="!isNew && review" :key="contentSha256 || 'none'" :course-id="id" :review="review"
                       :content-sha256="contentSha256" :review-required="reviewRequired" @reviewed="reviewed" />
    <AdminExamEditor v-if="!isNew" :course-id="id" :published="published" @changed="refresh" />
    <AdminRecallEditor v-if="!isNew" :course-id="id" @changed="refresh" />
    <AdminHiddenTests v-if="!isNew" :course-id="id" />
    <AdminFlashcards v-if="!isNew" :course-id="id" @changed="refresh" />
  </section>
</template>

<script setup>
import { computed, ref } from 'vue'
import {
  createAdminCourse, deleteAdminCourse, getAdminCourse, previewAdminCourse, publishAdminCourse,
  revertAdminCourse, unpublishAdminCourse, updateAdminCourse
} from '../services/adminContentApi'
import AdminCourseReview from './AdminCourseReview.vue'
import MarkdownContent from './MarkdownContent.vue'
import KeyTakeaways from './KeyTakeaways.vue'
import LessonSummary from './LessonSummary.vue'
import AdminExamEditor from './AdminExamEditor.vue'
import AdminFlashcards from './AdminFlashcards.vue'
import AdminRecallEditor from './AdminRecallEditor.vue'
import AdminHiddenTests from './AdminHiddenTests.vue'
import LocalizedTextField from './LocalizedTextField.vue'
import UiAlert from './ui/UiAlert.vue'
import UiBadge from './ui/UiBadge.vue'
import UiButton from './ui/UiButton.vue'
import UiField from './ui/UiField.vue'
import { adminErrorMessage, blockerLabels } from './adminContent'
import { t, tn } from '../i18n'
import '../adminMessages'

const props = defineProps({
  initial: { type: Object, required: true },
  steps: { type: Array, default: () => [] }
})
const emit = defineEmits(['changed', 'deleted'])

const isNew = ref(Boolean(props.initial.isNew))
const id = ref(props.initial.id || '')
const stepId = ref(props.initial.stepId || '')
const title = ref(props.initial.title || '')
const savedTitle = ref(props.initial.title || '')
const summary = ref(props.initial.summary || '')
const markdown = ref(props.initial.markdown || '')
// Story #131 : variantes françaises saisies à côté de l'anglais
const titleFr = ref(props.initial.titleFr || '')
const summaryFr = ref(props.initial.summaryFr || '')
const markdownFr = ref(props.initial.markdownFr || '')
const published = ref(Boolean(props.initial.published))
const createdOnline = ref(Boolean(props.initial.createdOnline))
// Story #127 : motifs par code, traduits dans la langue de l'interface (recalculés si elle change).
const blockerSource = ref(props.initial)
const blockers = computed(() => blockerLabels(blockerSource.value))
// Story #115 : contrôle d'anglais des fichiers livrés appliqué au cours tel qu'il est en base.
const languageIssues = ref(props.initial.languageIssues || [])
// Story #128 : textes français manquants (signalés, jamais bloquants)
const missingTranslations = ref(props.initial.missingTranslations || [])
// Story #114 : version plus récente du fichier livré ignorée, reprise du fichier, relecture.
const fileUpdatePending = ref(Boolean(props.initial.fileUpdatePending))
const revertible = ref(Boolean(props.initial.revertible))
const confirmRevert = ref(false)
const review = ref(props.initial.review || null)
const contentSha256 = ref(props.initial.contentSha256 || null)
const reviewRequired = ref(Boolean(props.initial.reviewRequired))
const preview = ref(null)
const error = ref('')
const savedMessage = ref('')
const busy = ref(false)

function apply(course) {
  isNew.value = false
  id.value = course.id
  stepId.value = course.stepId
  title.value = course.title
  savedTitle.value = course.title
  summary.value = course.summary || ''
  markdown.value = course.markdown || ''
  titleFr.value = course.titleFr || ''
  summaryFr.value = course.summaryFr || ''
  markdownFr.value = course.markdownFr || ''
  published.value = course.published
  createdOnline.value = course.createdOnline
  blockerSource.value = course
  languageIssues.value = course.languageIssues || []
  missingTranslations.value = course.missingTranslations || []
  fileUpdatePending.value = Boolean(course.fileUpdatePending)
  revertible.value = Boolean(course.revertible)
  review.value = course.review || null
  contentSha256.value = course.contentSha256 || null
  reviewRequired.value = Boolean(course.reviewRequired)
}

async function run(action, message) {
  error.value = ''
  savedMessage.value = ''
  busy.value = true
  try {
    const result = await action()
    if (result) apply(result)
    if (message) savedMessage.value = message
    emit('changed')
    return true
  } catch (e) {
    error.value = adminErrorMessage(e)
    return false
  } finally {
    busy.value = false
  }
}

async function showPreview() {
  error.value = ''
  busy.value = true
  try {
    preview.value = await previewAdminCourse(markdown.value, isNew.value ? null : id.value)
  } catch (e) {
    preview.value = null
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}

function save() {
  const body = {
    stepId: stepId.value,
    title: title.value,
    summary: summary.value,
    markdown: markdown.value,
    titleFr: titleFr.value,
    summaryFr: summaryFr.value,
    markdownFr: markdownFr.value
  }
  return run(() => isNew.value ? createAdminCourse({ ...body, id: id.value }) : updateAdminCourse(id.value, body),
    t('content.course.saved'))
}

function setPublished(value) {
  return run(() => value ? publishAdminCourse(id.value) : unpublishAdminCourse(id.value),
    value ? t('content.course.publishedNow') : t('content.course.unpublishedNow'))
}

/** Rend le cours à ses fichiers livrés (story #114). */
function revert() {
  confirmRevert.value = false
  return run(() => revertAdminCourse(id.value), t('content.course.reverted'))
}

function reviewed(course) {
  apply(course)
  savedMessage.value = t('content.review.recorded')
  emit('changed')
}

/** L'examen ou les cartes ont changé : les blocages de publication, le contrôle d'anglais et la relecture aussi. */
async function refresh() {
  try {
    const course = await getAdminCourse(id.value)
    blockerSource.value = course
    languageIssues.value = course.languageIssues || []
    missingTranslations.value = course.missingTranslations || []
    review.value = course.review || null
    emit('changed')
  } catch (e) {
    error.value = adminErrorMessage(e)
  }
}

async function remove() {
  error.value = ''
  busy.value = true
  try {
    await deleteAdminCourse(id.value)
    emit('deleted', id.value)
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}
</script>
