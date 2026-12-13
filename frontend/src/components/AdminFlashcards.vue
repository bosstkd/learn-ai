<template>
  <section class="admin-panel" data-test="flashcards-editor">
    <h3>{{ t('content.cards.title') }}</h3>
    <p class="muted">{{ t('content.cards.intro') }}</p>
    <p v-if="deck && !deck.served" class="muted" data-test="cards-not-served">{{ t('content.cards.notServed') }}</p>
    <ul v-if="deck" class="admin-list" data-test="cards-list">
      <li v-for="card in deck.cards" :key="card.flashcardId" :data-test="`card-${card.id}`">
        <span>{{ card.front }}</span>
        <span class="muted">{{ card.back }}</span>
        <UiBadge v-if="!card.frontFr || !card.backFr" tone="warning" :data-test="`card-fr-missing-${card.id}`">{{ t('content.localized.frMissing') }}</UiBadge>
        <UiBadge>{{ sourceLabel(card.source) }}</UiBadge>
        <template v-if="card.editable">
          <UiButton variant="ghost" :data-test="`card-edit-${card.id}`" @click="edit(card)">{{ t('content.edit') }}</UiButton>
          <UiButton variant="danger" :data-test="`card-delete-${card.id}`" :disabled="busy"
                    @click="remove(card)">{{ t('content.cards.delete') }}</UiButton>
        </template>
      </li>
    </ul>
    <form class="admin-form" data-test="card-form" @submit.prevent="save">
      <h4>{{ editing ? t('content.cards.editTitle') : t('content.cards.newTitle') }}</h4>
      <LocalizedTextField v-model:en="front" v-model:fr="frontFr" :label="t('content.cards.front')" multiline :rows="2" required
                          test-id="card-front" />
      <LocalizedTextField v-model:en="back" v-model:fr="backFr" :label="t('content.cards.back')" multiline :rows="2" required
                          test-id="card-back" />
      <LocalizedTextField v-model:en="explanation" v-model:fr="explanationFr" :label="t('content.cards.explanation')" multiline
                          :rows="2" test-id="card-explanation" />
      <UiAlert v-if="error" tone="error"><span data-test="card-error">{{ error }}</span></UiAlert>
      <div class="admin-actions">
        <UiButton type="submit" :disabled="busy" data-test="card-save">{{ t('content.save') }}</UiButton>
        <UiButton v-if="editing" variant="ghost" data-test="card-cancel" @click="reset">{{ t('content.cancel') }}</UiButton>
      </div>
    </form>
  </section>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { createAdminFlashcard, deleteAdminFlashcard, getAdminFlashcards, updateAdminFlashcard } from '../services/adminContentApi'
import { adminErrorMessage } from './adminContent'
import { t } from '../i18n'
import '../adminMessages'
import UiAlert from './ui/UiAlert.vue'
import UiBadge from './ui/UiBadge.vue'
import UiButton from './ui/UiButton.vue'
import LocalizedTextField from './LocalizedTextField.vue'

const props = defineProps({ courseId: { type: String, required: true } })
// Story #115 : une carte écrite change le contrôle d'anglais du cours (éditeur de cours rafraîchi).
const emit = defineEmits(['changed'])

const deck = ref(null)
const editing = ref(null)
const front = ref('')
const back = ref('')
const explanation = ref('')
// Story #131 : variantes françaises
const frontFr = ref('')
const backFr = ref('')
const explanationFr = ref('')
const error = ref('')
const busy = ref(false)

const SOURCES = {
  ONLINE: () => t('content.cards.sourceOnline'),
  EXAM: () => t('content.cards.sourceExam'),
  RECALL: () => t('content.cards.sourceRecall'),
  TAKEAWAY: () => t('content.cards.sourceTakeaway'),
  FILE: () => t('content.cards.sourceFile')
}
const sourceLabel = (source) => (SOURCES[source] || SOURCES.FILE)()

async function load() {
  try {
    deck.value = await getAdminFlashcards(props.courseId)
  } catch (e) {
    error.value = adminErrorMessage(e)
  }
}

function reset() {
  editing.value = null
  front.value = ''
  back.value = ''
  explanation.value = ''
  frontFr.value = ''
  backFr.value = ''
  explanationFr.value = ''
}

function edit(card) {
  editing.value = card.id
  front.value = card.front
  back.value = card.back
  explanation.value = card.explanation || ''
  frontFr.value = card.frontFr || ''
  backFr.value = card.backFr || ''
  explanationFr.value = card.explanationFr || ''
  error.value = ''
}

async function save() {
  error.value = ''
  busy.value = true
  const body = {
    front: front.value,
    back: back.value,
    explanation: explanation.value,
    frontFr: frontFr.value,
    backFr: backFr.value,
    explanationFr: explanationFr.value
  }
  try {
    if (editing.value) await updateAdminFlashcard(props.courseId, editing.value, body)
    else await createAdminFlashcard({ ...body, courseId: props.courseId })
    reset()
    await load()
    emit('changed')
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}

async function remove(card) {
  error.value = ''
  busy.value = true
  try {
    await deleteAdminFlashcard(props.courseId, card.id)
    if (editing.value === card.id) reset()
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
