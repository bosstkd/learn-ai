<template>
  <!-- Question de rappel de fin de section (story #56) : rappel actif, correction et explication immédiates. -->
  <section v-if="recall" ref="root" class="section-recall" data-test="section-recall" tabindex="-1" :aria-labelledby="headingId">
    <h3 :id="headingId" class="section-recall-title">{{ t('recall.title') }}</h3>
    <p class="hint">{{ t('recall.intro') }}</p>
    <form data-test="recall-form" @submit.prevent="submit">
      <fieldset class="exam-question" :disabled="busy || !!result">
        <legend data-test="recall-prompt"><InlineText :text="question.prompt" /></legend>
        <p v-if="question.type === 'TRUE_FALSE'" class="hint" data-test="recall-true-false">{{ t('recall.trueFalseHint') }}</p>
        <template v-if="question.type === 'SHORT_ANSWER'">
          <label class="exam-short-answer">
            <span class="hint">{{ t('recall.shortAnswerLabel') }}</span>
            <input
              v-model="answer"
              type="text"
              class="exam-answer"
              :class="answerClass"
              :maxlength="question.maxAnswerLength || 200"
              autocomplete="off"
              autocapitalize="off"
              spellcheck="false"
              data-test="recall-answer"
            />
          </label>
        </template>
        <template v-else>
          <label v-for="o in question.options" :key="o.id" class="exam-option" :class="optionClass(o.id)">
            <input v-model="answer" type="radio" :name="`recall-${question.id}`" :value="o.id" :data-test="`recall-option-${o.id}`" />
            <InlineText :text="o.label" />
          </label>
        </template>
      </fieldset>
      <button v-if="!result" type="submit" class="nav-button" data-test="recall-submit" :disabled="busy || !answer.trim()">
        {{ busy ? t('recall.checking') : t('recall.submit') }}
      </button>
    </form>
    <p v-if="notice" class="hint" role="status" data-test="recall-reloaded">{{ notice }}</p>
    <p v-if="error" class="error" role="alert" data-test="recall-error">{{ error }}</p>

    <div
      v-if="result"
      class="exam-correction"
      :class="result.correct ? 'exam-correction--correct' : 'exam-correction--wrong'"
      role="status"
      data-test="recall-feedback"
    >
      <p class="exam-correction-status" data-test="recall-status">{{ result.correct ? t('recall.correct') : t('recall.incorrect') }}</p>
      <p v-if="!result.correct" data-test="recall-given">
        {{ t('recall.yourAnswer') }}
        <code v-if="isShortAnswer">{{ result.givenAnswer }}</code>
        <InlineText v-else :text="givenLabel" />
      </p>
      <p data-test="recall-expected">
        {{ t('recall.correctAnswer') }}
        <code v-if="isShortAnswer">{{ result.expectedLabel }}</code>
        <InlineText v-else :text="result.expectedLabel" />
      </p>
      <p v-if="result.explanation" class="exam-explanation" data-test="recall-explanation">
        <span class="exam-explanation-label">{{ t('recall.why') }}</span>{{ ' ' }}<InlineText :text="result.explanation" />
      </p>
      <p v-if="result.review?.scheduled" class="hint" data-test="recall-review">{{ tn('recall.scheduled', result.review.intervalDays) }}</p>
    </div>
  </section>
</template>

<script setup>
// Une question de rappel par section (story #56) : tirée de la banque de RAPPEL du cours (story #110 : séparée de l'examen,
// options mélangées par le serveur) ; la réponse est corrigée tout de suite, enregistrée par le serveur et reportée dans la répétition
// espacée (flashcard de la question de rappel). Section sans question ou erreur de chargement : rien n'est affiché et
// la lecture n'est jamais bloquée. `pending` (événement `update:pending`) : question affichée, pas encore
// répondue, et jamais répondue pour cette section => la page retient le passage à la section suivante.
import { computed, nextTick, ref, watch } from 'vue'
import * as api from '../services/api'
import InlineText from './InlineText.vue'
import { t, tn } from '../i18n'

const props = defineProps({
  courseId: { type: String, required: true },
  section: { type: Number, required: true }
})
const emit = defineEmits(['update:pending', 'answered'])

const root = ref(null)
const recall = ref(null)
const answer = ref('')
const result = ref(null)
const busy = ref(false)
const error = ref('')
const notice = ref('')

const question = computed(() => recall.value?.question ?? {})
const headingId = computed(() => `recall-${props.section}`)
const isShortAnswer = computed(() => question.value.type === 'SHORT_ANSWER')
const givenLabel = computed(() => question.value.options?.find((o) => o.id === result.value?.givenAnswer)?.label ?? result.value?.givenAnswer ?? '')
const answerClass = computed(() => (result.value ? (result.value.correct ? 'exam-answer--correct' : 'exam-answer--wrong') : null))
const pending = computed(() => !!recall.value && !result.value && !recall.value.answeredBefore)

watch(pending, (value) => emit('update:pending', value), { immediate: true })

function optionClass(optionId) {
  const r = result.value
  if (!r) return null
  if (optionId === r.expectedAnswer) return 'exam-option--correct'
  return optionId === r.givenAnswer ? 'exam-option--wrong' : null
}

async function load() {
  const key = `${props.courseId}/${props.section}`
  recall.value = null
  result.value = null
  answer.value = ''
  error.value = ''
  try {
    const loaded = await api.getSectionRecall(props.courseId, props.section)
    if (key !== `${props.courseId}/${props.section}`) return // section changée entre-temps
    recall.value = loaded?.question?.id ? loaded : null
  } catch {
    // pas de question pour cette section (404) ou erreur : la lecture continue sans rappel (401 : géré ailleurs)
    recall.value = null
  }
}

async function submit() {
  if (!recall.value || busy.value || !answer.value.trim()) return
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    result.value = await api.answerSectionRecall(props.courseId, props.section, question.value.id, answer.value)
    emit('answered', result.value)
  } catch (e) {
    if (e.status === 409) {
      await load()
      notice.value = t('recall.reloaded')
    } else if (e.status !== 401) {
      error.value = t('recall.error')
    }
  } finally {
    busy.value = false
  }
}

/** Amène la question à l'écran (bouton « Next » pressé avant d'y avoir répondu). */
async function focus() {
  await nextTick()
  root.value?.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
  root.value?.focus?.()
}

defineExpose({ focus })

watch(() => [props.courseId, props.section], () => {
  notice.value = ''
  load()
}, { immediate: true })
</script>
