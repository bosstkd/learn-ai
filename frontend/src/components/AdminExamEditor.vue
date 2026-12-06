<template>
  <section class="admin-panel" data-test="exam-editor">
    <h3>{{ t('content.exam.title') }}</h3>
    <p class="muted">{{ t('content.exam.intro') }}</p>
    <template v-if="bank">
      <p data-test="exam-valid" :data-valid="bank.valid">
        {{ bank.valid ? tn('content.exam.valid', bank.questions.length) : t('content.exam.invalid') }}
      </p>
      <label class="admin-form">{{ t('content.exam.json') }}
        <textarea v-model="draft" rows="16" spellcheck="false" data-test="exam-json"></textarea>
      </label>
      <p v-if="error" class="error" role="alert" data-test="exam-error">{{ error }}</p>
      <p v-if="saved" data-test="exam-saved">{{ t('content.exam.saved') }}</p>
      <div class="admin-actions">
        <button type="button" :disabled="busy" data-test="exam-template" @click="useTemplate">{{ t('content.exam.template') }}</button>
        <button type="button" :disabled="busy" data-test="exam-save" @click="save">{{ t('content.save') }}</button>
        <button v-if="!published && bank.questions.length" type="button" :disabled="busy" data-test="exam-delete"
                @click="remove">{{ t('content.exam.delete') }}</button>
      </div>
    </template>
    <p v-else-if="error" class="error" role="alert" data-test="exam-error">{{ error }}</p>
  </section>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { deleteAdminExam, getAdminExam, saveAdminExam } from '../services/adminContentApi'
import { adminErrorMessage, examTemplate } from './adminContent'
import { t, tn } from '../i18n'
import '../adminMessages'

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
  draft.value = JSON.stringify(examTemplate(), null, 2)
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
