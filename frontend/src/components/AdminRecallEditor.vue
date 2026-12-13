<template>
  <section class="admin-panel" data-test="recall-editor">
    <h3>{{ t('content.recall.title') }}</h3>
    <p class="muted">{{ t('content.recall.intro') }}</p>
    <UiButton v-if="!bank" variant="secondary" :disabled="busy" data-test="recall-load" @click="load">{{ t('content.recall.load') }}</UiButton>
    <template v-if="bank">
      <p data-test="recall-state" :data-edited-online="bank.editedOnline">
        {{ bank.editedOnline ? t('content.recall.editedOnline') : bank.fromFiles ? t('content.recall.fromFile') : t('content.recall.onlineOnly') }}
        {{ tn('content.recall.count', bank.questions.length) }}
      </p>
      <UiAlert v-if="bank.fileUpdatePending" tone="warning"><span data-test="recall-file-update">{{ t('content.recall.fileUpdate') }}</span></UiAlert>
      <p class="muted" data-test="recall-sections">
        {{ t('content.recall.sections', { sections: bank.sections.map((s) => `${s.order}. ${s.title}`).join(' | ') }) }}
      </p>
      <UiAlert v-if="bank.languageIssues.length" tone="error">
        <ul class="admin-list" data-test="recall-language-issues">
          <li v-for="issue in bank.languageIssues" :key="issue">{{ issue }}</li>
        </ul>
      </UiAlert>
      <AdminQuestionsForm v-if="parsed" :questions="parsed" prefix="recall" @update:questions="edited" />
      <details class="admin-questions-json" data-test="recall-json-details" :open="!parsed">
        <summary>{{ t('content.questions.json') }}</summary>
        <UiField v-model="draft" class="admin-code-field" :label="t('content.recall.json')" multiline :rows="16" :spellcheck="false"
                 code test-id="recall-json" />
      </details>
      <UiAlert v-if="saved" tone="success"><span data-test="recall-saved">{{ t('content.recall.saved') }}</span></UiAlert>
      <div class="admin-actions">
        <UiButton :disabled="busy" data-test="recall-save" @click="save">{{ t('content.save') }}</UiButton>
        <UiButton v-if="bank.fromFiles && (bank.editedOnline || bank.fileUpdatePending)" variant="secondary" :disabled="busy"
                  data-test="recall-revert" @click="revert">{{ t('content.recall.revert') }}</UiButton>
        <UiButton variant="secondary" :disabled="busy" data-test="recall-history" @click="history">{{ t('content.recall.history') }}</UiButton>
      </div>
      <ol v-if="revisions" class="admin-list" data-test="recall-revisions">
        <li v-for="(revision, i) in revisions" :key="revision.fingerprint" :data-test="`recall-revision-${i}`">
          {{ t('content.recall.revision', {
            date: formatDateTime(revision.recordedAt),
            origin: revision.origin === 'FILE' ? t('content.recall.originFile') : t('content.recall.originOnline'),
            by: revision.recordedBy || t('content.recall.bySystem'),
            count: revision.questions.length
          }) }}
          <span v-if="revision.current" data-test="recall-revision-current">{{ t('content.recall.current') }}</span>
          <UiButton v-else variant="ghost" data-test="recall-revision-use" @click="useRevision(revision)">{{ t('content.recall.useRevision') }}</UiButton>
        </li>
      </ol>
    </template>
    <UiAlert v-if="error" tone="error"><span data-test="recall-error">{{ error }}</span></UiAlert>
  </section>
</template>

<script setup>
import { computed, ref } from 'vue'
import { getAdminRecall, getAdminRecallRevisions, revertAdminRecall, saveAdminRecall } from '../services/adminContentApi'
import { adminErrorMessage } from './adminContent'
import { formatDateTime } from './statuses'
import { t, tn } from '../i18n'
import '../adminMessages'
import UiAlert from './ui/UiAlert.vue'
import UiButton from './ui/UiButton.vue'
import UiField from './ui/UiField.vue'
import AdminQuestionsForm from './AdminQuestionsForm.vue'
import { parsedQuestions } from './adminQuestions'

const props = defineProps({
  courseId: { type: String, required: true }
})
const emit = defineEmits(['changed'])

const bank = ref(null)
const draft = ref('[]')
const error = ref('')
const saved = ref(false)
const busy = ref(false)
const revisions = ref(null)
// Story #131 : saisie bilingue question par question ; le JSON reste la source (structure : ajout, retrait).
const parsed = computed(() => parsedQuestions(draft.value))

function edited(questions) {
  draft.value = JSON.stringify(questions, null, 2)
  saved.value = false
}

function show(loaded) {
  bank.value = loaded
  draft.value = JSON.stringify(loaded.questions, null, 2)
  revisions.value = null
}

async function run(action) {
  error.value = ''
  busy.value = true
  try {
    await action()
  } catch (e) {
    error.value = adminErrorMessage(e)
    if (e?.status === 409 && bank.value) {
      try {
        show(await getAdminRecall(props.courseId))
      } catch {
        // l'erreur affichée reste celle de l'enregistrement
      }
    }
  } finally {
    busy.value = false
  }
}

function load() {
  saved.value = false
  return run(async () => show(await getAdminRecall(props.courseId)))
}

function save() {
  saved.value = false
  let questions
  try {
    questions = JSON.parse(draft.value)
  } catch {
    error.value = t('content.exam.invalidJson')
    return
  }
  if (!Array.isArray(questions)) {
    error.value = t('content.exam.notAList')
    return
  }
  return run(async () => {
    show(await saveAdminRecall(props.courseId, bank.value.fingerprint, questions))
    saved.value = true
    emit('changed')
  })
}

function revert() {
  saved.value = false
  return run(async () => {
    show(await revertAdminRecall(props.courseId))
    emit('changed')
  })
}

function history() {
  return run(async () => {
    revisions.value = await getAdminRecallRevisions(props.courseId)
  })
}

function useRevision(revision) {
  draft.value = JSON.stringify(revision.questions, null, 2)
  saved.value = false
}
</script>
