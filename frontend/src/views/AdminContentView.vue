<template>
  <section class="admin admin-content" data-test="admin-content">
    <p><RouterLink :to="{ name: 'admin' }" data-test="content-back">{{ t('content.back') }}</RouterLink></p>
    <h1>{{ t('content.title') }}</h1>
    <p>{{ t('content.intro') }}</p>
    <p v-if="error" class="error" role="alert" data-test="content-error">{{ error }}</p>

    <label v-if="structure && structure.roadmaps.length > 1">{{ t('content.roadmap') }}
      <select v-model="roadmapId" data-test="content-roadmap" @change="load">
        <option v-for="r in structure.roadmaps" :key="r.id" :value="r.id">{{ r.title }}</option>
      </select>
    </label>

    <section v-if="structure" class="admin-block" data-test="content-structure">
      <h2>{{ structure.roadmapTitle }}</h2>
      <article v-for="step in structure.steps" :key="step.id" class="admin-step" :data-test="`content-step-${step.id}`">
        <header class="admin-step-head">
          <h3>{{ t('content.stepHeading', { order: step.order, title: step.title }) }}</h3>
          <span v-if="step.hiddenFromLearners" class="badge" data-test="step-hidden">{{ t('content.stepHidden') }}</span>
          <span v-if="step.fileUpdatePending" class="badge warning" :data-test="`step-file-update-${step.id}`">{{ t('content.fileUpdateBadge') }}</span>
          <button type="button" class="link-button" :data-test="`content-step-edit-${step.id}`"
                  @click="editStep(step)">{{ t('content.editStep') }}</button>
          <button type="button" class="link-button" :data-test="`content-new-course-${step.id}`"
                  @click="newCourse(step)">{{ t('content.newCourse') }}</button>
        </header>
        <ul class="admin-list">
          <li v-for="course in step.courses" :key="course.id" :data-test="`content-course-${course.id}`">
            <span>{{ course.title }}</span>
            <span class="badge" :data-test="`course-state-${course.id}`">
              {{ course.published ? t('content.published') : t('content.draft') }}
            </span>
            <span v-if="course.fileUpdatePending" class="badge warning" :data-test="`course-file-update-${course.id}`">{{ t('content.fileUpdateBadge') }}</span>
            <span v-if="!course.hasExam" class="muted" :data-test="`course-no-exam-${course.id}`">{{ t('content.noExam') }}</span>
            <button type="button" class="link-button" :data-test="`content-edit-${course.id}`"
                    @click="openCourse(course.id)">{{ t('content.edit') }}</button>
          </li>
        </ul>
      </article>
      <button type="button" data-test="content-new-step" @click="newStep">{{ t('content.newStep') }}</button>
    </section>

    <AdminStepForm v-if="stepDraft" :step="stepDraft" :steps="structure ? structure.steps : []"
                   :roadmap-id="structure ? structure.roadmapId : null"
                   @saved="stepSaved" @deleted="stepSaved" @cancel="stepDraft = null" />

    <AdminCourseEditor v-if="courseDraft" :key="courseDraft.key" :initial="courseDraft"
                       :steps="structure ? structure.steps : []" @changed="load" @deleted="courseDeleted" />
  </section>
</template>

<script setup>
import '../adminMessages'
import { onMounted, ref } from 'vue'
import { ApiError } from '../services/api'
import { getAdminContent, getAdminCourse } from '../services/adminContentApi'
import AdminStepForm from '../components/AdminStepForm.vue'
import AdminCourseEditor from '../components/AdminCourseEditor.vue'
import { adminErrorMessage } from '../components/adminContent'
import { t } from '../i18n'

const structure = ref(null)
const roadmapId = ref(null)
const error = ref('')
const stepDraft = ref(null)
const courseDraft = ref(null)
let draftCount = 0

async function load() {
  error.value = ''
  try {
    structure.value = await getAdminContent(roadmapId.value)
    roadmapId.value = structure.value.roadmapId
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    error.value = adminErrorMessage(e)
  }
}

function newStep() {
  courseDraft.value = null
  stepDraft.value = { id: '', title: '', description: '', prerequisites: null, isNew: true }
}

function editStep(step) {
  courseDraft.value = null
  stepDraft.value = { ...step, isNew: false }
}

async function stepSaved() {
  stepDraft.value = null
  await load()
}

function newCourse(step) {
  stepDraft.value = null
  courseDraft.value = { key: `new-${++draftCount}`, isNew: true, id: '', stepId: step.id, title: '', summary: '', markdown: '' }
}

async function openCourse(id) {
  stepDraft.value = null
  error.value = ''
  try {
    const course = await getAdminCourse(id)
    courseDraft.value = { ...course, key: `${id}-${++draftCount}`, isNew: false }
  } catch (e) {
    error.value = adminErrorMessage(e)
  }
}

async function courseDeleted() {
  courseDraft.value = null
  await load()
}

onMounted(load)
</script>

<style scoped>
/* Lisible à 375 px (tests-browser/PagesLayout.browser.test.js) : titres, identifiants et code en ligne longs
   passent à la ligne au lieu d'élargir la page. */
.admin-content { overflow-wrap: anywhere; }
.admin-step-head > * { min-width: 0; }
.admin-content :deep(.admin-block) { margin-top: 2rem; }
.admin-content :deep(.admin-list) { padding-left: 1.2rem; }
.admin-content :deep(.admin-list li) { display: flex; flex-wrap: wrap; gap: 0.6rem; align-items: baseline; margin: 0.3rem 0; }
.admin-step { border: 1px solid #ddd; border-radius: 6px; padding: 0.6rem 0.8rem; margin: 0.8rem 0; }
.admin-step-head { display: flex; flex-wrap: wrap; gap: 0.8rem; align-items: baseline; }
.admin-step-head h3 { margin: 0; }
.admin-content :deep(.badge) { font-size: 0.85rem; padding: 0.1rem 0.5rem; border-radius: 999px; background: #eef1f5; }
.admin-content :deep(.muted) { color: #666; }
.admin-content :deep(.admin-form) { display: grid; grid-template-columns: minmax(0, 1fr); gap: 0.7rem; margin-top: 1rem; }
.admin-content :deep(.admin-form label) { display: grid; grid-template-columns: minmax(0, 1fr); gap: 0.25rem; }
.admin-content :deep(.admin-form label.inline) { display: block; }
/* Une option longue (titre d'étape) ne doit pas élargir le formulaire au-delà de l'écran (375 px). */
.admin-content :deep(select), .admin-content :deep(input:not([type="checkbox"])), .admin-content :deep(textarea) { max-width: 100%; min-width: 0; box-sizing: border-box; }
.admin-content :deep(.admin-form textarea) { width: 100%; font-family: monospace; }
.admin-content :deep(.admin-actions) { display: flex; flex-wrap: wrap; gap: 0.6rem; }
.admin-content :deep(.admin-panel) { border-top: 1px solid #ddd; margin-top: 1.5rem; padding-top: 1rem; }
</style>
