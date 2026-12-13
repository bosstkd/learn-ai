<template>
  <section class="admin-panel" data-test="step-form">
    <h2>{{ step.isNew ? t('content.step.newTitle') : t('content.step.editTitle', { title: step.title }) }}</h2>
    <div v-if="!step.isNew && (step.fileUpdatePending || step.revertible)" class="admin-block" data-test="step-files">
      <UiAlert v-if="step.fileUpdatePending" tone="warning"><span data-test="step-file-update">{{ t('content.step.fileUpdate') }}</span></UiAlert>
      <template v-if="step.revertible">
        <UiButton v-if="!confirmRevert" variant="secondary" :disabled="busy" data-test="step-revert"
                  @click="confirmRevert = true">{{ t('content.step.revert') }}</UiButton>
        <span v-else class="admin-confirm">
          {{ t('content.step.revertConfirm') }}
          <UiButton variant="danger" :disabled="busy" data-test="step-revert-confirm" @click="revert">{{ t('content.course.revertYes') }}</UiButton>
          <UiButton variant="ghost" data-test="step-revert-cancel" @click="confirmRevert = false">{{ t('content.cancel') }}</UiButton>
        </span>
      </template>
    </div>
    <form class="admin-form" @submit.prevent="save">
      <UiField v-if="step.isNew" v-model.trim="id" :label="t('content.step.id')" :hint="t('content.idHint')" required test-id="step-id" />
      <LocalizedTextField v-model:en="title" v-model:fr="titleFr" :label="t('content.step.title')" required test-id="step-title" />
      <LocalizedTextField v-model:en="description" v-model:fr="descriptionFr" :label="t('content.step.description')" multiline
                          :rows="3" test-id="step-description" />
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
      <UiAlert v-if="error" tone="error"><span data-test="step-error">{{ error }}</span></UiAlert>
      <div class="admin-actions">
        <UiButton type="submit" :disabled="busy" data-test="step-save">{{ t('content.save') }}</UiButton>
        <UiButton v-if="!step.isNew && step.createdOnline" variant="danger" :disabled="busy" data-test="step-delete"
                  @click="remove">{{ t('content.step.delete') }}</UiButton>
        <UiButton variant="ghost" data-test="step-cancel" @click="emit('cancel')">{{ t('content.cancel') }}</UiButton>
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
import UiAlert from './ui/UiAlert.vue'
import UiButton from './ui/UiButton.vue'
import UiField from './ui/UiField.vue'
import LocalizedTextField from './LocalizedTextField.vue'

const props = defineProps({
  step: { type: Object, required: true },
  steps: { type: Array, default: () => [] },
  roadmapId: { type: String, default: null }
})
const emit = defineEmits(['saved', 'deleted', 'cancel'])

const id = ref(props.step.id || '')
const title = ref(props.step.title || '')
const description = ref(props.step.description || '')
// Story #131 : variantes françaises
const titleFr = ref(props.step.titleFr || '')
const descriptionFr = ref(props.step.descriptionFr || '')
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
    titleFr: titleFr.value,
    descriptionFr: descriptionFr.value,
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
