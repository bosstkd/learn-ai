<!-- Story #120 : questionnaire de positionnement sur la charte (cartes, barre de progression, boutons, alertes). -->
<template>
  <section class="placement">
    <RouterLink :to="{ name: 'profile' }" class="back-link">← {{ t('placement.backToProfile') }}</RouterLink>
    <h1 class="placement-title">{{ t('placement.title') }}</h1>

    <p v-if="loading" role="status" data-test="loading">{{ t('placement.loading') }}</p>
    <UiAlert v-else-if="loadError" tone="error" data-test="placement-error">
      {{ loadError }}
      <template #actions>
        <UiButton variant="secondary" data-test="retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>

    <UiCard v-else-if="result" class="placement-panel" tone="success">
      <PlacementResult :result="result" />
      <template #footer>
        <RouterLink :to="{ name: 'roadmap' }" class="button-link" data-test="to-roadmap">{{ t('placement.toRoadmap') }}</RouterLink>
        <UiButton variant="secondary" data-test="restart" @click="restart">{{ t('placement.restart') }}</UiButton>
      </template>
    </UiCard>

    <UiCard v-else-if="questionnaire && !started" class="placement-panel" tone="primary" data-test="placement-intro">
      <p>
        {{ t('placement.intro', { count: questionnaire.totalQuestions, minutes: questionnaire.estimatedMinutes }) }}
      </p>
      <p class="placement-hint" data-test="placement-rule">
        {{ t('placement.rule', { threshold: formatPercent(questionnaire.masteryThresholdPercent) }) }}
      </p>
      <template #footer>
        <UiButton data-test="start" @click="started = true">{{ t('placement.start') }}</UiButton>
        <UiButton variant="secondary" data-test="skip" :disabled="submitting || skipping" @click="skip">
          {{ t('placement.skipFromIntro') }}
        </UiButton>
      </template>
    </UiCard>

    <UiCard v-else-if="question" class="placement-panel" tone="primary">
      <form novalidate @submit.prevent="next">
        <div class="placement-progress-label">
          <span data-test="question-position">{{ t('placement.position', { index: index + 1, total }) }}</span>
          <UiBadge tone="secondary" :lang="contentLang(questionnaire.localization, domainField)">{{ question.domainLabel }}</UiBadge>
        </div>
        <UiProgress :label="t('placement.progress')" :value="answeredCount" :max="total" track-test="placement-progress" />

        <fieldset class="placement-question" :data-test="`question-${question.id}`">
          <legend class="placement-prompt" data-test="question-prompt" :lang="contentLang(questionnaire.localization, `${questionField}.prompt`)">{{ question.prompt }}</legend>
          <!-- Story #129 : mention de repli si cette question est servie en anglais. -->
          <ContentFallbackNotice :localization="questionnaire.localization" :field="questionField" />
          <label v-for="o in question.options" :key="o.id" class="placement-option" :class="{ 'placement-option--selected': answers[question.id] === o.id }">
            <input
              type="radio"
              :name="question.id"
              :value="o.id"
              :checked="answers[question.id] === o.id"
              :data-test="`option-${o.id}`"
              @change="choose(o.id)"
            />
            <span :lang="contentLang(questionnaire.localization, `${questionField}.option.${o.id}`)">{{ o.label }}</span>
          </label>
        </fieldset>

        <UiAlert v-if="submitError" tone="error"><span data-test="submit-error">{{ submitError }}</span></UiAlert>

        <div class="placement-nav">
          <UiButton variant="secondary" data-test="previous" :disabled="index === 0" @click="previous">
            {{ t('common.previous') }}
          </UiButton>
          <UiButton type="submit" data-test="next" :disabled="!answers[question.id] || submitting">
            {{ isLast ? (submitting ? t('placement.computing') : t('placement.seeLevel')) : t('common.next') }}
          </UiButton>
        </div>
        <p class="placement-skip">
          <UiButton variant="ghost" data-test="skip" :disabled="submitting || skipping" @click="skip">
            {{ t('placement.skip') }}
          </UiButton>
        </p>
      </form>
    </UiCard>
  </section>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PlacementResult from '../components/PlacementResult.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiBadge from '../components/ui/UiBadge.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import UiProgress from '../components/ui/UiProgress.vue'
import * as api from '../services/api'
import ContentFallbackNotice from '../components/ContentFallbackNotice.vue'
import { contentLang, watchContentLanguage } from '../contentLanguage'
import { useRoadmapStore } from '../stores/roadmap'
import { formatPercent, t } from '../i18n'
import '../accountMessages'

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
// Clés des textes de la question affichée dans le rapport `localization` (story #128/#129).
const questionField = computed(() => {
  const q = question.value
  const root = `placement:${questionnaire.value?.id}`
  return q?.kind === 'GOAL' ? `${root}.goal` : `${root}.q.${q?.id}`
})
const domainField = computed(() => `placement:${questionnaire.value?.id}.domain.${question.value?.domain}.label`)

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

// Story #129 : langue changée => questions relues dans la nouvelle langue ; réponses, question affichée et résultat
// déjà obtenu CONSERVÉS (rien n'est relancé ni renvoyé). Échec : textes précédents conservés.
watchContentLanguage(async () => {
  if (!questionnaire.value || loading.value) return
  const id = roadmapId.value
  try {
    const fresh = await api.getPlacementQuestionnaire(id)
    if (roadmapId.value !== id) return
    // mêmes questions (identifiants) : seul le texte change, l'index reste valable
    if (fresh?.questions?.length === questions.value.length) questionnaire.value = fresh
  } catch {
    // textes précédents conservés
  }
})

onMounted(load)
</script>
