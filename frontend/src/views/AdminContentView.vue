<template>
  <section class="admin admin-content" data-test="admin-content">
    <p><RouterLink :to="{ name: 'admin' }" data-test="content-back">{{ t('content.back') }}</RouterLink></p>
    <h1>{{ t('content.title') }}</h1>
    <p>{{ t('content.intro') }}</p>
    <UiAlert v-if="error" tone="error"><span data-test="content-error">{{ error }}</span></UiAlert>

    <UiField v-if="structure && structure.roadmaps.length > 1" v-model="roadmapId" class="admin-field" :label="t('content.roadmap')"
             :options="structure.roadmaps.map((r) => ({ value: r.id, label: r.title }))" test-id="content-roadmap" @change="load" />

    <section v-if="structure" class="admin-block" data-test="content-structure">
      <h2>{{ structure.roadmapTitle }}</h2>
      <article v-for="step in structure.steps" :key="step.id" class="admin-step" :data-test="`content-step-${step.id}`">
        <header class="admin-step-head">
          <h3>{{ t('content.stepHeading', { order: step.order, title: step.title }) }}</h3>
          <UiBadge v-if="step.hiddenFromLearners" data-test="step-hidden">{{ t('content.stepHidden') }}</UiBadge>
          <UiBadge v-if="step.fileUpdatePending" tone="warning" :data-test="`step-file-update-${step.id}`">{{ t('content.fileUpdateBadge') }}</UiBadge>
          <UiButton variant="ghost" :data-test="`content-step-edit-${step.id}`"
                    @click="editStep(step)">{{ t('content.editStep') }}</UiButton>
          <UiButton variant="ghost" :data-test="`content-new-course-${step.id}`"
                    @click="newCourse(step)">{{ t('content.newCourse') }}</UiButton>
        </header>
        <ul class="admin-list">
          <li v-for="course in step.courses" :key="course.id" :data-test="`content-course-${course.id}`">
            <span>{{ course.title }}</span>
            <UiBadge :tone="course.published ? 'success' : 'neutral'" :data-test="`course-state-${course.id}`">
              {{ course.published ? t('content.published') : t('content.draft') }}
            </UiBadge>
            <UiBadge v-if="course.fileUpdatePending" tone="warning" :data-test="`course-file-update-${course.id}`">{{ t('content.fileUpdateBadge') }}</UiBadge>
            <UiBadge :tone="course.missingTranslations ? 'warning' : 'success'" :data-test="`course-translations-${course.id}`"
                     :data-count="course.missingTranslations ?? 0">
              {{ course.missingTranslations ? tn('content.missingFrench', course.missingTranslations) : t('content.translated') }}
            </UiBadge>
            <span v-if="!course.hasExam" class="muted" :data-test="`course-no-exam-${course.id}`">{{ t('content.noExam') }}</span>
            <UiButton variant="ghost" :data-test="`content-edit-${course.id}`"
                      @click="openCourse(course.id)">{{ t('content.edit') }}</UiButton>
          </li>
        </ul>
      </article>
      <UiButton variant="secondary" data-test="content-new-step" @click="newStep">{{ t('content.newStep') }}</UiButton>
    </section>

    <AdminStepForm v-if="stepDraft" :step="stepDraft" :steps="structure ? structure.steps : []"
                   :roadmap-id="structure ? structure.roadmapId : null"
                   @saved="stepSaved" @deleted="stepSaved" @cancel="stepDraft = null" />

    <AdminCourseEditor v-if="courseDraft" :key="courseDraft.key" :initial="courseDraft"
                       :steps="structure ? structure.steps : []" @changed="load" @deleted="courseDeleted" />

    <AdminGlossary />
  </section>
</template>

<script setup>
import '../adminMessages'
import { onMounted, ref } from 'vue'
import { ApiError } from '../services/api'
import { getAdminContent, getAdminCourse } from '../services/adminContentApi'
import AdminStepForm from '../components/AdminStepForm.vue'
import AdminCourseEditor from '../components/AdminCourseEditor.vue'
import AdminGlossary from '../components/AdminGlossary.vue'
import { adminErrorMessage } from '../components/adminContent'
import UiAlert from '../components/ui/UiAlert.vue'
import UiBadge from '../components/ui/UiBadge.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiField from '../components/ui/UiField.vue'
import { t, tn } from '../i18n'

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
