<template>
  <section class="admin-panel" data-test="course-editor">
    <h2>{{ isNew ? t('content.course.newTitle') : t('content.course.editTitle', { title: savedTitle }) }}</h2>
    <p v-if="!isNew" data-test="course-status">
      <span class="badge">{{ published ? t('content.published') : t('content.draft') }}</span>
      {{ published ? t('content.course.visible') : t('content.course.invisible') }}
    </p>
    <div v-if="!isNew && (fileUpdatePending || revertible)" class="admin-block" data-test="course-files">
      <p v-if="fileUpdatePending" class="warning" data-test="course-file-update">{{ t('content.course.fileUpdate') }}</p>
      <p v-else class="muted" data-test="course-managed-online">{{ t('content.course.managedOnline') }}</p>
      <template v-if="revertible">
        <button v-if="!confirmRevert" type="button" :disabled="busy" data-test="course-revert"
                @click="confirmRevert = true">{{ t('content.course.revert') }}</button>
        <span v-else>
          {{ t('content.course.revertConfirm') }}
          <button type="button" :disabled="busy" data-test="course-revert-confirm" @click="revert">{{ t('content.course.revertYes') }}</button>
          <button type="button" class="link-button" data-test="course-revert-cancel" @click="confirmRevert = false">{{ t('content.cancel') }}</button>
        </span>
      </template>
    </div>
    <form class="admin-form" @submit.prevent="save">
      <label v-if="isNew">{{ t('content.course.id') }}
        <input v-model.trim="id" required data-test="course-id">
        <span class="muted">{{ t('content.idHint') }}</span>
      </label>
      <label>{{ t('content.course.step') }}
        <select v-model="stepId" data-test="course-step">
          <option v-for="s in steps" :key="s.id" :value="s.id">{{ s.title }}</option>
        </select>
      </label>
      <label>{{ t('content.course.title') }} <input v-model="title" required data-test="course-title"></label>
      <label>{{ t('content.course.summary') }}
        <textarea v-model="summary" rows="2" data-test="course-summary"></textarea>
      </label>
      <label>{{ t('content.course.markdown') }}
        <textarea v-model="markdown" rows="18" spellcheck="false" data-test="course-markdown"></textarea>
        <span class="muted">{{ t('content.course.markdownHint') }}</span>
      </label>
      <p v-if="error" class="error" role="alert" data-test="course-error">{{ error }}</p>
      <p v-if="savedMessage" data-test="course-saved">{{ savedMessage }}</p>
      <div class="admin-actions">
        <button type="button" :disabled="busy" data-test="course-preview" @click="showPreview">{{ t('content.course.preview') }}</button>
        <button type="submit" :disabled="busy" data-test="course-save">{{ t('content.save') }}</button>
        <template v-if="!isNew">
          <button v-if="!published" type="button" :disabled="busy || blockers.length > 0" data-test="course-publish"
                  @click="setPublished(true)">{{ t('content.course.publish') }}</button>
          <button v-else type="button" :disabled="busy" data-test="course-unpublish"
                  @click="setPublished(false)">{{ t('content.course.unpublish') }}</button>
          <button v-if="createdOnline && !published" type="button" :disabled="busy" data-test="course-delete"
                  @click="remove">{{ t('content.course.delete') }}</button>
        </template>
      </div>
      <ul v-if="!isNew && !published && blockers.length" class="admin-list" data-test="course-blockers">
        <li v-for="b in blockers" :key="b">{{ b }}</li>
      </ul>
      <div v-if="!isNew && languageIssues.length" class="admin-block warning" data-test="course-language-issues">
        <p>{{ t('content.course.languageIssues') }}</p>
        <ul class="admin-list">
          <li v-for="issue in languageIssues" :key="issue">{{ issue }}</li>
        </ul>
      </div>
    </form>

    <section v-if="preview" class="admin-preview" data-test="course-preview-panel" :aria-label="t('content.course.previewTitle')">
      <h3>{{ t('content.course.previewTitle') }}</h3>
      <p class="muted" data-test="course-preview-duration">
        {{ t('content.course.previewDuration', { reading: preview.readingMinutes, practice: preview.practiceMinutes }) }}
      </p>
      <div v-if="preview.languageIssues?.length" class="warning" data-test="course-preview-language">
        <p>{{ t('content.course.previewLanguage') }}</p>
        <ul class="admin-list">
          <li v-for="issue in preview.languageIssues" :key="issue">{{ issue }}</li>
        </ul>
      </div>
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
    <AdminFlashcards v-if="!isNew" :course-id="id" @changed="refresh" />
  </section>
</template>

<script setup>
import { ref } from 'vue'
import {
  createAdminCourse, deleteAdminCourse, getAdminCourse, previewAdminCourse, publishAdminCourse,
  revertAdminCourse, unpublishAdminCourse, updateAdminCourse
} from '../services/adminContentApi'
import AdminCourseReview from './AdminCourseReview.vue'
import MarkdownContent from './MarkdownContent.vue'
import KeyTakeaways from './KeyTakeaways.vue'
import AdminExamEditor from './AdminExamEditor.vue'
import AdminFlashcards from './AdminFlashcards.vue'
import AdminRecallEditor from './AdminRecallEditor.vue'
import { adminErrorMessage } from './adminContent'
import { t } from '../i18n'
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
const published = ref(Boolean(props.initial.published))
const createdOnline = ref(Boolean(props.initial.createdOnline))
const blockers = ref(props.initial.publicationBlockers || [])
// Story #115 : contrôle d'anglais des fichiers livrés appliqué au cours tel qu'il est en base.
const languageIssues = ref(props.initial.languageIssues || [])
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
  published.value = course.published
  createdOnline.value = course.createdOnline
  blockers.value = course.publicationBlockers || []
  languageIssues.value = course.languageIssues || []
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
  const body = { stepId: stepId.value, title: title.value, summary: summary.value, markdown: markdown.value }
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
    blockers.value = course.publicationBlockers || []
    languageIssues.value = course.languageIssues || []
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
