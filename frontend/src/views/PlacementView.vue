<template>
  <section class="placement">
    <RouterLink :to="{ name: 'profile' }" class="back-link">← Back to my profile</RouterLink>
    <h1>Placement questionnaire</h1>

    <p v-if="loading" data-test="loading">Loading the questionnaire…</p>
    <div v-else-if="loadError" class="alert" role="alert" data-test="placement-error">
      {{ loadError }}
      <button type="button" class="retry-button" data-test="retry" @click="load">Retry</button>
    </div>

    <div v-else-if="result" class="placement-card">
      <PlacementResult :result="result" />
      <div class="placement-actions">
        <RouterLink :to="{ name: 'roadmap' }" class="button-link" data-test="to-roadmap">Go to my roadmap</RouterLink>
        <button type="button" class="secondary-button" data-test="restart" @click="restart">Take it again</button>
      </div>
    </div>

    <div v-else-if="questionnaire && !started" class="placement-card" data-test="placement-intro">
      <p>
        Answer {{ questionnaire.totalQuestions }} short questions about Python, maths, machine learning, deep learning
        and your goal. It takes about {{ questionnaire.estimatedMinutes }} minutes.
      </p>
      <p class="hint" data-test="placement-rule">
        Score {{ questionnaire.masteryThresholdPercent }}% or more on a theme and its module is marked “Validated by
        placement”: you start at the right level and can still open those courses at any time. If you don't know an
        answer, choose “I don't know” rather than guessing.
      </p>
      <div class="placement-actions">
        <button type="button" data-test="start" @click="started = true">Start</button>
        <button type="button" class="secondary-button" data-test="skip" :disabled="submitting || skipping" @click="skip">
          Skip and start with the first module
        </button>
      </div>
    </div>

    <form v-else-if="question" class="placement-card" novalidate @submit.prevent="next">
      <div class="placement-progress-label">
        <span data-test="question-position">Question {{ index + 1 }} of {{ total }}</span>
        <span class="hint">{{ question.domainLabel }}</span>
      </div>
      <div
        class="progress-bar"
        role="progressbar"
        aria-label="Questionnaire progress"
        aria-valuemin="0"
        :aria-valuemax="total"
        :aria-valuenow="answeredCount"
        data-test="placement-progress"
      >
        <div class="progress-bar-fill" :style="{ width: `${percent}%` }"></div>
      </div>

      <fieldset class="placement-question" :data-test="`question-${question.id}`">
        <legend class="placement-prompt" data-test="question-prompt">{{ question.prompt }}</legend>
        <label v-for="o in question.options" :key="o.id" class="placement-option" :class="{ 'placement-option--selected': answers[question.id] === o.id }">
          <input
            type="radio"
            :name="question.id"
            :value="o.id"
            :checked="answers[question.id] === o.id"
            :data-test="`option-${o.id}`"
            @change="choose(o.id)"
          />
          {{ o.label }}
        </label>
      </fieldset>

      <div v-if="submitError" class="alert" role="alert" data-test="submit-error">{{ submitError }}</div>

      <div class="section-nav">
        <button type="button" class="nav-button secondary-button" data-test="previous" :disabled="index === 0" @click="previous">
          Previous
        </button>
        <button type="submit" class="nav-button" data-test="next" :disabled="!answers[question.id] || submitting">
          {{ isLast ? (submitting ? 'Computing your level…' : 'See my level') : 'Next' }}
        </button>
      </div>
      <p class="placement-skip">
        <button type="button" class="skip-button" data-test="skip" :disabled="submitting || skipping" @click="skip">
          Skip the questionnaire and start with the first module
        </button>
      </p>
    </form>
  </section>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PlacementResult from '../components/PlacementResult.vue'
import * as api from '../services/api'
import { useRoadmapStore } from '../stores/roadmap'

const roadmap = useRoadmapStore()
const router = useRouter()
const route = useRoute()

const questionnaire = ref(null)
const loading = ref(false)
const loadError = ref(null)
const started = ref(false)
const index = ref(0)
const answers = reactive({})
const submitting = ref(false)
const skipping = ref(false)
const submitError = ref(null)
const result = ref(null)

const questions = computed(() => questionnaire.value?.questions ?? [])
const total = computed(() => questions.value.length)
const question = computed(() => questions.value[index.value])
const isLast = computed(() => index.value === total.value - 1)
const answeredCount = computed(() => questions.value.filter((q) => answers[q.id]).length)
const percent = computed(() => (total.value ? Math.round((answeredCount.value * 100) / total.value) : 0))

// Roadmap du questionnaire : ?roadmap=<id> (absent = roadmap par défaut).
const roadmapId = computed(() => (typeof route.query.roadmap === 'string' && route.query.roadmap) || undefined)

// 401 : l'interception globale (installGuards) ferme la session et renvoie à la connexion ; la page s'arrête.
async function load() {
  loading.value = true
  loadError.value = null
  try {
    questionnaire.value = await api.getPlacementQuestionnaire(roadmapId.value)
  } catch (e) {
    if (e.status !== 401) loadError.value = e.message
  } finally {
    loading.value = false
  }
}

function choose(optionId) {
  answers[question.value.id] = optionId
}

function previous() {
  if (index.value > 0) index.value--
}

async function next() {
  if (!answers[question.value.id]) return
  if (!isLast.value) {
    index.value++
    return
  }
  submitting.value = true
  submitError.value = null
  try {
    result.value = await api.submitPlacement({ ...answers }, roadmapId.value)
    // Les cours validés par positionnement changent les statuts de cette roadmap, affichée ensuite.
    roadmap.select(roadmapId.value)
    roadmap.load()
  } catch (e) {
    if (e.status === 401) return
    const missing = questions.value.findIndex((q) => e.fieldErrors?.[q.id])
    if (missing >= 0) index.value = missing
    submitError.value = e.message
  } finally {
    submitting.value = false
  }
}

/**
 * Ignorer le questionnaire : le choix est enregistré côté serveur (la roadmap n'affiche plus l'invitation) ;
 * rien n'est validé, l'apprenant commence au premier module. Une erreur d'enregistrement (hors session expirée)
 * n'empêche pas d'aller à la roadmap : l'invitation y reste simplement affichée.
 */
async function skip() {
  skipping.value = true
  try {
    await api.skipPlacement(roadmapId.value)
  } catch (e) {
    if (e.status === 401) return
  } finally {
    skipping.value = false
  }
  roadmap.select(roadmapId.value)
  await router.push({ name: 'roadmap' })
}

function restart() {
  result.value = null
  Object.keys(answers).forEach((k) => delete answers[k])
  index.value = 0
  started.value = true
}

onMounted(load)
</script>
