<template>
  <section class="admin-panel" data-test="step-form">
    <h2>{{ step.isNew ? t('content.step.newTitle') : t('content.step.editTitle', { title: step.title }) }}</h2>
    <div v-if="!step.isNew && (step.fileUpdatePending || step.revertible)" class="admin-block" data-test="step-files">
      <p v-if="step.fileUpdatePending" class="warning" data-test="step-file-update">{{ t('content.step.fileUpdate') }}</p>
      <template v-if="step.revertible">
        <button v-if="!confirmRevert" type="button" :disabled="busy" data-test="step-revert"
                @click="confirmRevert = true">{{ t('content.step.revert') }}</button>
        <span v-else>
          {{ t('content.step.revertConfirm') }}
          <button type="button" :disabled="busy" data-test="step-revert-confirm" @click="revert">{{ t('content.course.revertYes') }}</button>
          <button type="button" class="link-button" data-test="step-revert-cancel" @click="confirmRevert = false">{{ t('content.cancel') }}</button>
        </span>
      </template>
    </div>
    <form class="admin-form" @submit.prevent="save">
      <label v-if="step.isNew">{{ t('content.step.id') }}
        <input v-model.trim="id" required data-test="step-id">
        <span class="muted">{{ t('content.idHint') }}</span>
      </label>
      <label>{{ t('content.step.title') }} <input v-model="title" required data-test="step-title"></label>
      <label>{{ t('content.step.description') }}
        <textarea v-model="description" rows="3" data-test="step-description"></textarea>
      </label>
      <fieldset>
        <legend>{{ t('content.step.prerequisites') }}</legend>
        <label class="inline">
          <input v-model="previous" type="checkbox" data-test="step-prereq-previous">
          {{ t('content.step.previous') }}
        </label>
        <template v-if="!previous">
          <p v-if="!candidates.length" class="muted" data-test="step-prereq-none">{{ t('content.step.noCandidate') }}</p>
          <label v-for="other in candidates" :key="other.id" class="inline">
            <input v-model="chosen" type="checkbox" :value="other.id" :data-test="`step-prereq-${other.id}`">
            {{ other.title }}
          </label>
        </template>
      </fieldset>
      <p v-if="error" class="error" role="alert" data-test="step-error">{{ error }}</p>
      <div class="admin-actions">
        <button type="submit" :disabled="busy" data-test="step-save">{{ t('content.save') }}</button>
        <button v-if="!step.isNew && step.createdOnline" type="button" :disabled="busy" data-test="step-delete"
                @click="remove">{{ t('content.step.delete') }}</button>
        <button type="button" class="link-button" data-test="step-cancel" @click="emit('cancel')">{{ t('content.cancel') }}</button>
      </div>
    </form>
  </section>
</template>

<script setup>
import { computed, ref } from 'vue'
import { createAdminStep, deleteAdminStep, revertAdminStep, updateAdminStep } from '../services/adminContentApi'
import { adminErrorMessage } from './adminContent'
import { t } from '../i18n'
import '../adminMessages'

const props = defineProps({
  step: { type: Object, required: true },
  steps: { type: Array, default: () => [] },
  roadmapId: { type: String, default: null }
})
const emit = defineEmits(['saved', 'deleted', 'cancel'])

const id = ref(props.step.id || '')
const title = ref(props.step.title || '')
const description = ref(props.step.description || '')
const previous = ref(props.step.prerequisites === null || props.step.prerequisites === undefined)
const chosen = ref([...(props.step.prerequisites || [])])
const error = ref('')
const busy = ref(false)
const confirmRevert = ref(false)

/** Étapes antérieures (seules autorisées comme prérequis). */
const candidates = computed(() => props.step.isNew ? props.steps
  : props.steps.filter((s) => s.order < props.step.order))

async function save() {
  error.value = ''
  busy.value = true
  const body = {
    title: title.value,
    description: description.value,
    prerequisites: previous.value ? null : chosen.value
  }
  try {
    const saved = props.step.isNew
      ? await createAdminStep({ ...body, id: id.value, roadmapId: props.roadmapId })
      : await updateAdminStep(props.step.id, body)
    emit('saved', saved)
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}

/** Rend l'étape à son fichier livré (story #114). */
async function revert() {
  error.value = ''
  busy.value = true
  confirmRevert.value = false
  try {
    emit('saved', await revertAdminStep(props.step.id))
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}

async function remove() {
  error.value = ''
  busy.value = true
  try {
    await deleteAdminStep(props.step.id)
    emit('deleted', props.step.id)
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}
</script>
