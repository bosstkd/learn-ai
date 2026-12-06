<template>
  <section class="admin-panel" data-test="flashcards-editor">
    <h3>{{ t('content.cards.title') }}</h3>
    <p class="muted">{{ t('content.cards.intro') }}</p>
    <p v-if="deck && !deck.served" class="muted" data-test="cards-not-served">{{ t('content.cards.notServed') }}</p>
    <ul v-if="deck" class="admin-list" data-test="cards-list">
      <li v-for="card in deck.cards" :key="card.flashcardId" :data-test="`card-${card.id}`">
        <span>{{ card.front }}</span>
        <span class="muted">{{ card.back }}</span>
        <span class="badge">{{ sourceLabel(card.source) }}</span>
        <template v-if="card.editable">
          <button type="button" class="link-button" :data-test="`card-edit-${card.id}`" @click="edit(card)">{{ t('content.edit') }}</button>
          <button type="button" class="link-button" :data-test="`card-delete-${card.id}`" :disabled="busy"
                  @click="remove(card)">{{ t('content.cards.delete') }}</button>
        </template>
      </li>
    </ul>
    <form class="admin-form" data-test="card-form" @submit.prevent="save">
      <h4>{{ editing ? t('content.cards.editTitle') : t('content.cards.newTitle') }}</h4>
      <label>{{ t('content.cards.front') }} <textarea v-model="front" rows="2" required data-test="card-front"></textarea></label>
      <label>{{ t('content.cards.back') }} <textarea v-model="back" rows="2" required data-test="card-back"></textarea></label>
      <label>{{ t('content.cards.explanation') }}
        <textarea v-model="explanation" rows="2" data-test="card-explanation"></textarea>
      </label>
      <p v-if="error" class="error" role="alert" data-test="card-error">{{ error }}</p>
      <div class="admin-actions">
        <button type="submit" :disabled="busy" data-test="card-save">{{ t('content.save') }}</button>
        <button v-if="editing" type="button" class="link-button" data-test="card-cancel" @click="reset">{{ t('content.cancel') }}</button>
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

const props = defineProps({ courseId: { type: String, required: true } })
// Story #115 : une carte écrite change le contrôle d'anglais du cours (éditeur de cours rafraîchi).
const emit = defineEmits(['changed'])

const deck = ref(null)
const editing = ref(null)
const front = ref('')
const back = ref('')
const explanation = ref('')
const error = ref('')
const busy = ref(false)

const SOURCES = {
  ONLINE: () => t('content.cards.sourceOnline'),
  EXAM: () => t('content.cards.sourceExam'),
  RECALL: () => t('content.cards.sourceRecall'),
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
}

function edit(card) {
  editing.value = card.id
  front.value = card.front
  back.value = card.back
  explanation.value = card.explanation || ''
  error.value = ''
}

async function save() {
  error.value = ''
  busy.value = true
  const body = { front: front.value, back: back.value, explanation: explanation.value }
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
