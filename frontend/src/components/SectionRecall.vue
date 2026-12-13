<template>
  <!-- Mini-quiz de rappel actif de fin de section (story #56/#28) : 2 à 3 questions, correction immédiate, hors score d'examen. -->
  <section v-if="quiz" ref="root" class="section-recall" data-test="section-recall" tabindex="-1" :aria-labelledby="headingId">
    <h3 :id="headingId" class="section-recall-title">{{ t('recall.title') }}</h3>
    <p class="recall-hint">{{ t('recall.intro') }}</p>
    <p class="recall-hint" data-test="recall-not-scored">{{ t('recall.notScored') }}</p>
    <p class="recall-hint" data-test="recall-progress">{{ t('recall.progress', { answered: answeredCount, total: questions.length }) }}</p>
    <p v-if="notice" class="recall-hint" role="status" data-test="recall-reloaded">{{ notice }}</p>

    <!-- Story #43 : réponse « livre fermé » : les questions n'apparaissent qu'au démarrage, qui masque la section. -->
    <template v-if="!started && !skipped">
      <p class="recall-hint" data-test="recall-closed-book">{{ t('recall.closedBook') }}</p>
      <UiButton class="recall-start" data-test="recall-start" @click="start">{{ t('recall.start') }}</UiButton>
    </template>
    <p v-if="closedBook" class="recall-hint" role="status" data-test="recall-section-hidden">{{ t('recall.sectionHidden') }}</p>
    <!-- Story #126 : la section est encore ouverte dans un autre onglet : les réponses ne comptent pas « de mémoire ». -->
    <p v-if="openElsewhere" class="recall-hint" role="status" data-test="recall-open-elsewhere">{{ t('recall.openElsewhere') }}</p>

    <RecallQuizQuestion
      v-for="(q, i) in shownQuestions"
      :key="`${loadCount}-${q.id}`"
      :course-id="courseId"
      :section="section"
      :question="q"
      :index="i"
      :total="questions.length"
      :disabled="skipped"
      :localization="quiz.localization ?? null"
      :correction="corrections[q.id] ?? null"
      :correction-localization="correctionLocalization"
      @answered="onAnswered"
      @stale="reload"
    />

    <p v-if="allAnswered" class="recall-summary" role="status" data-test="recall-summary">
      {{ t('recall.summary', { correct: correctCount, total: questions.length }) }}
    </p>
    <p v-if="skipped" class="recall-hint" role="status" data-test="recall-skipped">{{ t('recall.skipped') }}</p>
    <UiButton
      v-if="!allAnswered && !skipped"
      variant="secondary"
      class="recall-skip"
      data-test="recall-skip"
      :disabled="skipping"
      @click="skip"
    >
      {{ skipping ? t('recall.skipping') : t('recall.skip') }}
    </UiButton>
    <p v-if="error" class="recall-error" role="alert" data-test="recall-error">{{ error }}</p>
  </section>
</template>

<script setup>
// Mini-quiz de fin de section (story #28, sur le rappel de la story #56) : GET .../recall renvoie 2 à 3 questions
// de la banque de RAPPEL du cours (séparée de l'examen, options mélangées par le serveur) ; chaque question est
// corrigée dès sa validation (RecallQuizQuestion). L'apprenant peut PASSER le quiz : POST .../recall/skip avec les
// questions restées sans réponse (choix enregistré par le serveur). Le quiz ne compte pas dans le score de l'examen.
// Section sans question ou erreur de chargement : rien n'est affiché, la lecture n'est jamais bloquée.
// `pending` (événement `update:pending`) : quiz affiché, ni terminé ni passé, et jamais répondu/passé pour cette
// section => la page retient le passage à la section suivante.
// Story #43 : les questions ne sont affichées qu'après « Start the quiz » (`recall-start`) ; dès lors et jusqu'à la
// dernière réponse (ou au passage du quiz), `update:closedBook` vaut true : la page masque la section et bloque la
// navigation, l'apprenant répond de mémoire sans relire.
import { computed, nextTick, ref, watch } from 'vue'
import * as api from '../services/api'
import UiButton from './ui/UiButton.vue'
import RecallQuizQuestion from './RecallQuizQuestion.vue'
import { watchContentLanguage } from '../contentLanguage'
import { t } from '../i18n'
import '../learningMessages'

const props = defineProps({
  courseId: { type: String, required: true },
  section: { type: Number, required: true }
})
const emit = defineEmits(['update:pending', 'update:closedBook', 'answered', 'skipped'])

const root = ref(null)
const quiz = ref(null)
const results = ref({})
// Story #139 : textes des corrections relus après un changement de langue (par question) et leur rapport de langue
const corrections = ref({})
const correctionLocalization = ref(null)
const skipped = ref(false)
const skipping = ref(false)
const error = ref('')
const notice = ref('')
const loadCount = ref(0)
const started = ref(false)
const openElsewhere = ref(false)

const questions = computed(() => quiz.value?.questions ?? [])
const headingId = computed(() => `recall-${props.section}`)
const answeredCount = computed(() => questions.value.filter((q) => results.value[q.id]).length)
const correctCount = computed(() => questions.value.filter((q) => results.value[q.id]?.correct).length)
const allAnswered = computed(() => questions.value.length > 0 && answeredCount.value === questions.value.length)
const pending = computed(() => !!quiz.value && !allAnswered.value && !skipped.value
  && !quiz.value.answeredBefore && !quiz.value.skippedBefore)

const closedBook = computed(() => started.value && !!quiz.value && !allAnswered.value && !skipped.value)
const shownQuestions = computed(() => (started.value || skipped.value ? questions.value : []))

watch(pending, (value) => emit('update:pending', value), { immediate: true })
watch(closedBook, (value) => emit('update:closedBook', value), { immediate: true })

/** Démarre le quiz : la section est masquée (événement `update:closedBook`) jusqu'à la dernière réponse. */
async function start() {
  started.value = true
  // Story #125 : le serveur enregistre le démarrage et vérifie à chaque réponse que la section n'a pas été
  // réaffichée (autre onglet). Un échec n'empêche pas le quiz (réponses comptées « livre ouvert »).
  // Story #126 : section encore ouverte dans un autre onglet => signalé (réponses « livre ouvert »).
  const startedFor = `${props.courseId}|${props.section}`
  api.startSectionRecall(props.courseId, props.section)
    .then((r) => {
      if (`${props.courseId}|${props.section}` === startedFor) openElsewhere.value = r?.openElsewhere === true
    })
    .catch(() => {})
  await focus()
}

function onAnswered(result) {
  results.value = { ...results.value, [result.questionId]: result }
  emit('answered', result)
}

async function load() {
  const key = `${props.courseId}/${props.section}`
  quiz.value = null
  results.value = {}
  corrections.value = {}
  correctionLocalization.value = null
  skipped.value = false
  started.value = false
  openElsewhere.value = false
  error.value = ''
  try {
    const loaded = await api.getSectionRecall(props.courseId, props.section)
    if (key !== `${props.courseId}/${props.section}`) return // section changée entre-temps
    quiz.value = loaded?.questions?.length ? loaded : null
    loadCount.value++
  } catch {
    // pas de question pour cette section (404) ou erreur : la lecture continue sans quiz (401 : géré ailleurs)
    quiz.value = null
  }
}

async function reload() {
  const wasStarted = started.value
  await load()
  started.value = wasStarted // quiz changé en cours de route : on reste « livre fermé »
  notice.value = t('recall.reloaded')
}

// Story #139 : corrections déjà affichées relues dans la nouvelle langue (bonne réponse, explication) ; seuls les
// textes changent (réponse donnée, verdict, programmation gardés). Échec : textes précédents conservés.
async function reloadCorrections(key) {
  const ids = Object.keys(results.value)
  if (!ids.length) return
  try {
    const fresh = await api.getRecallCorrections(props.courseId, props.section, ids)
    if (key !== `${props.courseId}/${props.section}`) return
    corrections.value = Object.fromEntries((fresh?.corrections ?? [])
      .filter((c) => results.value[c.questionId])
      .map((c) => [c.questionId, { expectedLabel: c.expectedLabel, explanation: c.explanation }]))
    correctionLocalization.value = fresh?.localization ?? null
  } catch {
    // corrections précédentes conservées
  }
}

// Story #129 : langue changée => questions relues dans la nouvelle langue. Quiz pas encore commencé : simplement
// rechargé. Commencé (réponses en cours) : seuls les TEXTES des mêmes questions sont remplacés (ordre des questions
// et des options, réponses saisies et corrections déjà affichées conservés). Le GET n'a aucun effet côté serveur.
async function reloadForLanguage() {
  if (!quiz.value) return
  const key = `${props.courseId}/${props.section}`
  const untouched = !started.value && !skipped.value && answeredCount.value === 0
  try {
    const fresh = await api.getSectionRecall(props.courseId, props.section)
    if (key !== `${props.courseId}/${props.section}` || !quiz.value || !fresh?.questions?.length) return
    if (untouched && !started.value) {
      quiz.value = fresh
      loadCount.value++
      return
    }
    const byId = new Map(fresh.questions.map((q) => [q.id, q]))
    quiz.value = {
      ...quiz.value,
      sectionTitle: fresh.sectionTitle,
      localization: fresh.localization ?? null,
      questions: quiz.value.questions.map((q) => {
        const f = byId.get(q.id)
        if (!f) return q
        const labels = new Map((f.options ?? []).map((o) => [o.id, o.label]))
        return { ...q, prompt: f.prompt, options: (q.options ?? []).map((o) => ({ ...o, label: labels.get(o.id) ?? o.label })) }
      })
    }
    await reloadCorrections(key)
  } catch {
    // textes précédents conservés
  }
}
watchContentLanguage(reloadForLanguage)

async function skip() {
  if (skipping.value || skipped.value) return
  const unanswered = questions.value.filter((q) => !results.value[q.id]).map((q) => q.id)
  if (!unanswered.length) return
  skipping.value = true
  error.value = ''
  try {
    await api.skipSectionRecall(props.courseId, props.section, unanswered)
    skipped.value = true
    emit('skipped', unanswered)
  } catch (e) {
    if (e.status === 409) await reload()
    else if (e.status !== 401) error.value = t('recall.skipError')
  } finally {
    skipping.value = false
  }
}

/** Amène le quiz à l'écran (bouton « Next » pressé avant d'y avoir répondu ou de l'avoir passé). */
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
