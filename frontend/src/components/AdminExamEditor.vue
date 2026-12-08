<template>
  <section class="admin-panel" data-test="exam-editor">
    <h3>{{ t('content.exam.title') }}</h3>
    <p class="muted">{{ t('content.exam.intro') }}</p>
    <template v-if="bank">
      <p data-test="exam-valid" :data-valid="bank.valid">
        {{ bank.valid ? tn('content.exam.valid', bank.questions.length) : t('content.exam.invalid') }}
      </p>
      <UiField v-model="draft" class="admin-code-field" :label="t('content.exam.json')" multiline :rows="16" :spellcheck="false"
               code test-id="exam-json" />
      <UiAlert v-if="error" tone="error"><span data-test="exam-error">{{ error }}</span></UiAlert>
      <UiAlert v-if="saved" tone="success"><span data-test="exam-saved">{{ t('content.exam.saved') }}</span></UiAlert>
      <div class="admin-actions">
        <UiButton variant="secondary" :disabled="busy" data-test="exam-template" @click="useTemplate">{{ t('content.exam.template') }}</UiButton>
        <UiButton :disabled="busy" data-test="exam-save" @click="save">{{ t('content.save') }}</UiButton>
        <UiButton v-if="!published && bank.questions.length" variant="danger" :disabled="busy" data-test="exam-delete"
                  @click="remove">{{ t('content.exam.delete') }}</UiButton>
      </div>
    </template>
    <UiAlert v-else-if="error" tone="error"><span data-test="exam-error">{{ error }}</span></UiAlert>
  </section>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { deleteAdminExam, getAdminExam, saveAdminExam } from '../services/adminContentApi'
import { adminErrorMessage, examTemplate } from './adminContent'
import { t, tn } from '../i18n'
import '../adminMessages'
import UiAlert from './ui/UiAlert.vue'
import UiButton from './ui/UiButton.vue'
import UiField from './ui/UiField.vue'

const props = defineProps({
  courseId: { type: String, required: true },
  published: { type: Boolean, default: false }
})
const emit = defineEmits(['changed'])

const bank = ref(null)
const draft = ref('[]')
const error = ref('')
const saved = ref(false)
const busy = ref(false)

function show(loaded) {
  bank.value = loaded
  draft.value = JSON.stringify(loaded.questions, null, 2)
}

async function load() {
  error.value = ''
  try {
    show(await getAdminExam(props.courseId))
  } catch (e) {
    error.value = adminErrorMessage(e)
  }
}

function useTemplate() {
  draft.value = JSON.stringify(examTemplate(bank.value.minBankSize), null, 2)
  saved.value = false
}

async function save() {
  error.value = ''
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
  busy.value = true
  try {
    show(await saveAdminExam(props.courseId, bank.value.fingerprint, questions))
    saved.value = true
    emit('changed')
  } catch (e) {
    error.value = adminErrorMessage(e)
    if (e?.status === 409) await load()
  } finally {
    busy.value = false
  }
}

async function remove() {
  error.value = ''
  busy.value = true
  try {
    await deleteAdminExam(props.courseId)
    await load()
    emit('changed')
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}

onMounted(load)
</script>
