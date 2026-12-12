<template>
  <section class="admin" data-test="admin">
    <h1 class="ui-gradient-title" data-test="admin-heading">{{ t('admin.title') }}</h1>
    <p>{{ t('admin.intro') }}</p>
    <p><RouterLink :to="{ name: 'admin-content' }" data-test="admin-content-link">{{ t('admin.contentLink') }}</RouterLink></p>
    <UiAlert v-if="error" tone="error"><span data-test="admin-error">{{ error }}</span></UiAlert>

    <section class="admin-block" data-test="admin-edits">
      <h2>{{ t('admin.edits.title') }}</h2>
      <p data-test="admin-edits-count">{{ tn('admin.edits.count', edits.length) }}</p>
      <ul v-if="edits.length" class="admin-list">
        <li v-for="edit in edits" :key="edit.courseId + ':' + edit.questionId"
            :data-test="`edit-${edit.courseId}-${edit.questionId}`">
          <span>{{ t('admin.questionRef', { course: edit.courseId, question: edit.questionId }) }}</span>
          <span class="muted">{{ t('admin.edits.changed', { fields: edit.changedFields.join(', ') }) }}</span>
          <UiButton variant="ghost" data-test="edit-open"
                    @click="openQuestion(edit.courseId, edit.questionId)">{{ t('admin.edits.open') }}</UiButton>
        </li>
      </ul>
      <UiButton variant="secondary" data-test="admin-edits-download" :disabled="!edits.length" @click="downloadEdits">
        {{ t('admin.edits.download') }}
      </UiButton>
      <p class="muted" data-test="admin-edits-hint">{{ t('admin.edits.adoptHint', { command: adoptCommand }) }}</p>
    </section>

    <section class="admin-block" data-test="admin-conflicts">
      <h2>{{ t('admin.conflicts.title') }}</h2>
      <p class="muted">{{ t('admin.conflicts.intro') }}</p>
      <p v-if="!conflicts.length" data-test="admin-conflicts-none">{{ t('admin.conflicts.none') }}</p>
      <article v-for="conflict in conflicts" :key="conflict.courseId + ':' + conflict.questionId" class="admin-conflict"
               :data-test="`conflict-${conflict.courseId}-${conflict.questionId}`">
        <h3>{{ t('admin.questionRef', { course: conflict.courseId, question: conflict.questionId }) }}</h3>
        <UiAlert v-if="!conflict.current" tone="error"><span data-test="conflict-stale">{{ t('admin.conflicts.stale') }}</span></UiAlert>
        <div class="admin-table">
        <table class="admin-fields">
          <thead>
            <tr>
              <th>{{ t('admin.conflicts.field') }}</th>
              <th>{{ t('admin.conflicts.file') }}</th>
              <th>{{ t('admin.conflicts.database') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="field in conflict.fields" :key="field.name" :data-test="`field-${field.name}`">
              <td :data-label="t('admin.conflicts.field')"><code>{{ field.name }}</code></td>
              <td :data-label="t('admin.conflicts.file')">
                <label>
                  <input type="radio" :name="choiceName(conflict, field)" value="file"
                         :checked="choiceOf(conflict, field) === 'file'" :disabled="!conflict.current"
                         :data-test="`choice-${field.name}-file`" @change="choose(conflict, field, 'file')">
                  <span>{{ formatValue(field.file) }}</span>
                </label>
              </td>
              <td :data-label="t('admin.conflicts.database')">
                <label>
                  <input type="radio" :name="choiceName(conflict, field)" value="database"
                         :checked="choiceOf(conflict, field) === 'database'" :disabled="!conflict.current"
                         :data-test="`choice-${field.name}-database`" @change="choose(conflict, field, 'database')">
                  <span>{{ formatValue(field.database) }}</span>
                </label>
              </td>
            </tr>
          </tbody>
        </table>
        </div>
        <div class="admin-actions">
          <UiButton data-test="conflict-resolve" :disabled="!conflict.current || busy"
                    @click="resolve(conflict)">{{ t('admin.conflicts.resolve') }}</UiButton>
          <UiButton variant="ghost" data-test="conflict-dismiss" :disabled="busy"
                    @click="dismiss(conflict)">{{ t('admin.conflicts.dismiss') }}</UiButton>
        </div>
      </article>
      <UiAlert v-if="resolved" tone="success"><span data-test="conflict-resolved">{{ t('admin.conflicts.resolved', { question: resolved }) }}</span></UiAlert>
    </section>

    <section class="admin-block" data-test="admin-editor">
      <h2>{{ t('admin.editor.title') }}</h2>
      <p class="muted">{{ t('admin.editor.intro') }}</p>
      <form class="admin-load" data-test="question-load-form" @submit.prevent="openQuestion(courseId, questionId)">
        <UiField v-model.trim="courseId" :label="t('admin.editor.course')" required test-id="question-course" />
        <UiField v-model.trim="questionId" :label="t('admin.editor.question')" required test-id="question-id" />
        <UiButton type="submit" data-test="question-load" :disabled="busy">{{ t('admin.editor.load') }}</UiButton>
      </form>
      <div v-if="detail" data-test="question-editor">
        <p class="muted" data-test="question-state">
          {{ detail.editedInDatabase ? t('admin.editor.edited') : t('admin.editor.asInFile') }}
        </p>
        <UiField v-model="draft" class="admin-code-field" :label="t('admin.editor.json')" multiline :rows="16" :spellcheck="false"
                 code test-id="question-json" />
        <UiButton data-test="question-save" :disabled="busy" @click="save">{{ t('admin.editor.save') }}</UiButton>
        <UiAlert v-if="saved" tone="success"><span data-test="question-saved">{{ t('admin.editor.saved') }}</span></UiAlert>
        <UiAlert v-if="editorError" tone="error"><span data-test="question-error">{{ editorError }}</span></UiAlert>
        <h3>{{ t('admin.editor.history') }}</h3>
        <ol class="admin-list" data-test="question-history">
          <li v-for="(revision, i) in detail.revisions" :key="revision.fingerprint" :data-test="`revision-${i}`">
            <span>{{ formatDateTime(revision.recordedAt) }}</span>
            <span class="muted">{{ revision.origin === 'FILE' ? t('admin.editor.fromFile') : t('admin.editor.fromDatabase') }}</span>
            <span v-if="revision.fingerprint === detail.fingerprint" data-test="revision-current">{{ t('admin.editor.current') }}</span>
            <UiButton v-else variant="ghost" data-test="revision-use"
                      @click="useRevision(revision)">{{ t('admin.editor.useRevision') }}</UiButton>
          </li>
        </ol>
      </div>
    </section>

    <ExpertReview />
    <AdminRoles />
    <PublicAddress />
    <ReviewTiming />
  </section>
</template>

<script setup>
import '../adminMessages'
import { onMounted, reactive, ref } from 'vue'
import { ApiError } from '../services/api'
import {
  dismissAdminExamConflict, getAdminExamConflicts, getAdminExamEdits, getAdminExamQuestion,
  resolveAdminExamConflict, saveAdminExamQuestion
} from '../services/adminApi'
import { formatDateTime } from '../components/statuses'
import AdminRoles from '../components/AdminRoles.vue'
import PublicAddress from '../components/PublicAddress.vue'
import ReviewTiming from '../components/ReviewTiming.vue'
import ExpertReview from '../components/ExpertReview.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiField from '../components/ui/UiField.vue'
import { t, tn } from '../i18n'

const EXPORT_FILE = 'exam-edits.json'
const adoptCommand = `python3 scripts/course-review.py adopt --edits ${EXPORT_FILE}`

const report = ref({ count: 0, edits: [] })
const edits = ref([])
const conflicts = ref([])
const choices = reactive({})
const error = ref('')
const busy = ref(false)
const resolved = ref('')

const courseId = ref('')
const questionId = ref('')
const detail = ref(null)
const draft = ref('')
const saved = ref(false)
const editorError = ref('')

function messageOf(e) {
  if (e instanceof ApiError && e.status === 403) return t('admin.forbidden')
  if (e instanceof ApiError && Object.keys(e.errors || {}).length) {
    return `${e.message} ${Object.values(e.errors).join(' ')}`
  }
  return e?.message || t('api.unexpected')
}

/** Valeur d'un champ en conflit, lisible (texte tel quel, listes et options en JSON). */
function formatValue(value) {
  if (value === null || value === undefined) return t('admin.conflicts.empty')
  return typeof value === 'string' ? value : JSON.stringify(value)
}

const conflictKey = (conflict) => `${conflict.courseId}:${conflict.questionId}`
const choiceName = (conflict, field) => `${conflictKey(conflict)}:${field.name}`
const choiceOf = (conflict, field) => choices[choiceName(conflict, field)] || 'file'
function choose(conflict, field, side) {
  choices[choiceName(conflict, field)] = side
}

async function loadAll() {
  error.value = ''
  try {
    const [loadedEdits, loadedConflicts] = await Promise.all([getAdminExamEdits(), getAdminExamConflicts()])
    report.value = loadedEdits
    edits.value = loadedEdits.edits || []
    conflicts.value = loadedConflicts || []
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    error.value = messageOf(e)
  }
}

/** Télécharge l'export (même document que /actuator/examedits), entrée de `course-review.py adopt`. */
function downloadEdits() {
  const blob = new Blob([JSON.stringify(report.value, null, 2) + '\n'], { type: 'application/json' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = EXPORT_FILE
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

async function resolve(conflict) {
  busy.value = true
  error.value = ''
  resolved.value = ''
  try {
    const keep = conflict.fields.filter((f) => choiceOf(conflict, f) === 'database').map((f) => f.name)
    await resolveAdminExamConflict(conflict.courseId, conflict.questionId, keep)
    resolved.value = conflictKey(conflict)
    await loadAll()
  } catch (e) {
    error.value = messageOf(e)
    if (e instanceof ApiError && e.status === 409) await loadAll()
  } finally {
    busy.value = false
  }
}

async function dismiss(conflict) {
  busy.value = true
  error.value = ''
  try {
    await dismissAdminExamConflict(conflict.courseId, conflict.questionId)
  } catch (e) {
    error.value = messageOf(e)
  } finally {
    busy.value = false
  }
  await loadAll()
}

function show(loaded) {
  detail.value = loaded
  draft.value = JSON.stringify(loaded.question, null, 2)
}

async function openQuestion(course, question) {
  courseId.value = course
  questionId.value = question
  editorError.value = ''
  saved.value = false
  busy.value = true
  try {
    show(await getAdminExamQuestion(course, question))
  } catch (e) {
    detail.value = null
    error.value = messageOf(e)
  } finally {
    busy.value = false
  }
}

function useRevision(revision) {
  draft.value = JSON.stringify(revision.question, null, 2)
  saved.value = false
}

async function save() {
  editorError.value = ''
  saved.value = false
  let question
  try {
    question = JSON.parse(draft.value)
  } catch {
    editorError.value = t('admin.editor.invalidJson')
    return
  }
  busy.value = true
  try {
    show(await saveAdminExamQuestion(detail.value.courseId, detail.value.questionId, detail.value.fingerprint, question))
    saved.value = true
    await loadAll()
  } catch (e) {
    editorError.value = messageOf(e)
  } finally {
    busy.value = false
  }
}

onMounted(loadAll)
</script>
