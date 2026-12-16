<!--
  Story #61 : exercice de code noté d'un examen (montré par ExamView si `exam.codeExercise`). Énoncé (contenu anglais,
  variante française éventuelle), noms des tests, éditeur intégré (CodeEditor), exécution dans le bac à sable du
  serveur (10 s au plus) => tests passés sur le total, détail par test, erreur du code, sortie de print(). Le dernier
  code envoyé est repris à l'ouverture ; meilleur score affiché. Changement de langue : textes rechargés, code gardé.
  Story #250 : bouton « Run » (`code-exercise-execute`) = exécution TELLE QUELLE dans le service d'exécution Python
  (POST /api/exercises/{id}/run), sans notation ; sorties dans CodeConsole (stdout / stderr). Désactivé pendant
  l'exécution (indicateur de chargement, un double clic n'envoie qu'une requête) ; code vide ou > 20 Ko refusé sans
  appel ; service arrêté = message dans la console, énoncé / éditeur / boutons Copier restent utilisables.
  Story #251 : bouton « Validate » (`code-exercise-validate`) SEULEMENT si l'exercice a des tests cachés
  (`exercise.validation.available`) : POST /api/exercises/{id}/validate, résultat test par test
  (ExerciseValidationResults) ; la réussite est enregistrée par le SERVEUR seul. Service d'exécution indisponible
  (état du GET ou 503) => bouton désactivé + message (`code-exercise-validate-unavailable`, « Check again ») ;
  énoncé lisible, réussite déjà acquise affichée (`code-exercise-validated`).
-->
<template>
  <section class="code-exercise" data-test="code-exercise" :aria-labelledby="headingId">
    <p v-if="loading" class="hint" data-test="code-exercise-loading">{{ t('exercise.loading') }}</p>
    <UiAlert v-else-if="loadError" tone="error">
      <span data-test="code-exercise-load-error">{{ loadError }}</span>
      <template #actions>
        <UiButton variant="secondary" data-test="code-exercise-reload" @click="load()">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>
    <template v-else-if="exercise">
      <p class="course-step">{{ t('exercise.kicker') }}</p>
      <h2 :id="headingId" class="code-exercise-title" data-test="code-exercise-title" :lang="contentLang(exercise.localization, titleField)">{{ exercise.title }}</h2>
      <ContentFallbackNotice :localization="exercise.localization ?? null" :field="[titleField, promptField]" />
      <p class="hint" data-test="code-exercise-rule">{{ t('exercise.rule', { seconds: exercise.timeoutSeconds }) }}</p>
      <div data-test="code-exercise-prompt">
        <MarkdownContent :source="exercise.prompt" :lang="contentLang(exercise.localization, promptField)" />
      </div>

      <h3 class="code-exercise-subtitle">{{ t('exercise.testsTitle') }}</h3>
      <ul class="code-exercise-tests" data-test="code-exercise-tests">
        <li
          v-for="(name, i) in exercise.tests"
          :key="name"
          class="code-exercise-test"
          :class="testClass(i)"
          :data-test="`code-test-${i}`"
          :data-passed="outcome(i) ? String(outcome(i).passed) : null"
        >
          <span class="code-exercise-test-status" :data-test="`code-test-status-${i}`">{{ statusLabel(i) }}</span>
          <span lang="en">{{ name }}</span>
          <span v-if="failureKind(i)" class="code-exercise-test-kind" :data-test="`code-test-kind-${i}`" :data-status="outcome(i).status">{{ failureKind(i) }}</span>
          <span v-if="outcome(i) && !outcome(i).passed && outcome(i).message" class="code-exercise-test-message" lang="en" :data-test="`code-test-message-${i}`">{{ outcome(i).message }}</span>
        </li>
      </ul>

      <p v-if="exercise.best" class="hint" data-test="code-exercise-best">
        {{ t('exercise.best', { passed: exercise.best.passed, total: exercise.best.total }) }}
      </p>
      <UiAlert v-if="!exercise.sandboxAvailable" tone="warning"><span data-test="code-exercise-unavailable">{{ t('exercise.unavailable') }}</span></UiAlert>

      <form novalidate @submit.prevent="run">
        <CodeEditor v-model="code" :label="t('exercise.editor.label')" :error="codeError" :max-length="exercise.maxCodeLength" :disabled="running" />
        <div class="code-exercise-actions">
          <UiButton type="submit" :disabled="running" data-test="code-exercise-run">
            {{ running ? t('exercise.running', { seconds: exercise.timeoutSeconds }) : t('exercise.run') }}
          </UiButton>
          <UiButton
            variant="secondary"
            class="code-exercise-execute"
            :disabled="executing || running"
            :aria-busy="executing ? 'true' : 'false'"
            data-test="code-exercise-execute"
            @click="execute"
          >
            <span v-if="executing" class="code-console-spinner" aria-hidden="true" data-test="code-exercise-execute-spinner" />
            {{ executing ? t('exercise.executing') : t('exercise.execute') }}
          </UiButton>
          <UiButton
            v-if="hasValidation(exercise)"
            class="code-exercise-validate"
            :disabled="validateDisabled"
            :aria-busy="validating ? 'true' : 'false'"
            :aria-describedby="validateHintId"
            data-test="code-exercise-validate"
            @click="validateCode"
          >
            <span v-if="validating" class="code-console-spinner" aria-hidden="true" data-test="code-exercise-validate-spinner" />
            {{ validating ? t('exercise.validating') : t('exercise.validate') }}
          </UiButton>
          <UiButton variant="secondary" :disabled="running || executing || validating" data-test="code-exercise-reset" @click="reset">{{ t('exercise.reset') }}</UiButton>
        </div>
        <p class="hint" data-test="code-exercise-execute-hint">{{ t('exercise.executeHint') }}</p>
        <p v-if="hasValidation(exercise)" :id="validateHintId" class="hint" data-test="code-exercise-validate-hint">{{ t('exercise.validateHint', { count: exercise.validation.testCount }) }}</p>
      </form>

      <template v-if="hasValidation(exercise)">
        <p v-if="exercise.validation.passedAt" class="exercise-validation-done" data-test="code-exercise-validated">
          <CorrectionMark :correct="true">{{ t('exercise.validation.validatedOn', { date: formatDate(exercise.validation.passedAt, 'day') }) }}</CorrectionMark>
        </p>
        <UiAlert v-if="exercise.validation.runnerAvailable === false" tone="warning">
          <span data-test="code-exercise-validate-unavailable">{{ t('exercise.validation.unavailable') }}</span>
          <template #actions>
            <UiButton variant="secondary" :disabled="rechecking" data-test="code-exercise-validate-recheck" @click="recheck">{{ t('exercise.validation.recheck') }}</UiButton>
          </template>
        </UiAlert>
        <UiAlert v-if="validateError" tone="error"><span data-test="code-exercise-validate-error">{{ validateError }}</span></UiAlert>
        <ExerciseValidationResults v-if="validation" :result="validation" :course-id="courseId" :localization="validation.localization ?? null" />
      </template>

      <CodeConsole :result="runOutput" :failure="runFailure" :running="executing" />

      <UiAlert v-if="runError" tone="error"><span data-test="code-exercise-error">{{ runError }}</span></UiAlert>

      <div
        v-if="result"
        class="code-exercise-result"
        :class="result.allPassed ? 'code-exercise-result--passed' : 'code-exercise-result--failed'"
        role="status"
        data-test="code-exercise-result"
        :data-passed="String(result.passed)"
        :data-total="String(result.total)"
        :data-engine="result.engine || null"
      >
        <p class="alert-title" data-test="code-exercise-score">{{ t('exercise.score', { passed: result.passed, total: result.total }) }}</p>
        <p v-if="result.allPassed" data-test="code-exercise-all-passed">{{ t('exercise.allPassed') }}</p>
        <p v-if="result.code && result.status !== 'TIMEOUT'" data-test="code-exercise-run-code" :data-code="result.code">{{ codeText('errors', result.code, result.params || {}) }}</p>
        <p v-if="result.status === 'TIMEOUT'" data-test="code-exercise-timeout">{{ t('exercise.timeout', { seconds: result.timeoutSeconds }) }}</p>
        <p v-else-if="result.error" data-test="code-exercise-code-error">
          {{ t('exercise.codeError') }} <code lang="en">{{ result.error }}</code>
        </p>
        <details v-if="result.output" class="code-exercise-output" data-test="code-exercise-output">
          <summary>{{ result.outputTruncated ? t('exercise.outputTruncated') : t('exercise.output') }}</summary>
          <pre lang="en">{{ result.output }}</pre>
        </details>
      </div>
    </template>
  </section>
</template>

<script setup>
import { useActivityStudyTime } from '../composables/useActivityStudyTime'
import { computed, onMounted, ref, useId } from 'vue'
import * as api from '../services/api'
import { codeText, formatDate, t } from '../i18n'
import { MAX_RUN_CODE_BYTES, runCodeProblem } from '../codeConsole'
import { hasValidation, validateDisabledReason } from '../exerciseValidation'
import '../examMessages'
import { contentLang, watchContentLanguage } from '../contentLanguage'
import CodeConsole from './CodeConsole.vue'
import CodeEditor from './CodeEditor.vue'
import CorrectionMark from './CorrectionMark.vue'
import ExerciseValidationResults from './ExerciseValidationResults.vue'
import ContentFallbackNotice from './ContentFallbackNotice.vue'
import MarkdownContent from './MarkdownContent.vue'
import UiAlert from './ui/UiAlert.vue'
import UiButton from './ui/UiButton.vue'

const props = defineProps({
  courseId: { type: String, required: true },
})

const headingId = `code-exercise-${useId()}`
const exercise = ref(null)
const loading = ref(false)
const loadError = ref('')
const code = ref('')
const running = ref(false)
const runError = ref('')
const codeError = ref('')
const result = ref(null)
// Story #250 : bouton « Run » (exécution sans notation) et sa console.
const executing = ref(false)
const runOutput = ref(null)
const runFailure = ref(null)

// Story #251 : bouton « Validate » (tests cachés) et son résultat.
const validating = ref(false)
const validation = ref(null)
const validateError = ref('')
const rechecking = ref(false)
const validateHintId = `code-exercise-validate-hint-${useId()}`
const validateDisabled = computed(() => validateDisabledReason(exercise.value, {
  validating: validating.value, executing: executing.value, running: running.value,
}) !== null)

const titleField = computed(() => `exercise:${props.courseId}.title`)
const promptField = computed(() => `exercise:${props.courseId}.prompt`)

/** Charge l'exercice ; `keepCode` : rechargement pour la langue (le code en cours est gardé). */
async function load(keepCode = false) {
  loading.value = !exercise.value
  loadError.value = ''
  try {
    const loaded = await api.getCodeExercise(props.courseId)
    if (!keepCode || !exercise.value) code.value = loaded.lastCode ?? loaded.starterCode ?? ''
    exercise.value = loaded
  } catch (e) {
    if (e.status === 401) return
    if (!exercise.value) loadError.value = e.message
  } finally {
    loading.value = false
  }
}

async function run() {
  runError.value = ''
  codeError.value = ''
  if (!code.value.trim()) {
    codeError.value = t('exercise.codeRequired')
    return
  }
  running.value = true
  try {
    const outcome = await api.runCodeExercise(props.courseId, code.value)
    result.value = outcome
    exercise.value = { ...exercise.value, best: outcome.best, sandboxAvailable: true }
  } catch (e) {
    if (e.status === 401) return
    if (e.fieldErrors?.code) codeError.value = e.fieldErrors.code
    else runError.value = e.message
    if (e.code === 'CODE_SANDBOX_UNAVAILABLE') exercise.value = { ...exercise.value, sandboxAvailable: false }
  } finally {
    running.value = false
  }
}

/** Story #250 : exécute le code tel quel ; un 2e clic pendant l'exécution est ignoré (une seule requête). */
async function execute() {
  if (executing.value || !exercise.value) return
  codeError.value = ''
  const problem = runCodeProblem(code.value)
  if (problem === 'empty') {
    codeError.value = t('exercise.codeRequired')
    return
  }
  if (problem === 'tooLarge') {
    codeError.value = codeText('errors', 'CODE_RUN_CODE_TOO_LARGE', { max: MAX_RUN_CODE_BYTES / 1000 })
    return
  }
  executing.value = true
  runFailure.value = null
  try {
    runOutput.value = await api.runExerciseCode(exercise.value.exerciseId, code.value)
  } catch (e) {
    if (e.status === 401) return
    if (e.fieldErrors?.code) {
      codeError.value = e.fieldErrors.code
    } else {
      runOutput.value = null
      runFailure.value = { code: e.code, status: e.status, message: e.message, params: e.params }
    }
  } finally {
    executing.value = false
  }
}

/** Story #251 : fait passer le code aux tests cachés ; un 2e clic pendant la validation est ignoré. */
async function validateCode() {
  if (validateDisabled.value) return
  codeError.value = ''
  validateError.value = ''
  const problem = runCodeProblem(code.value)
  if (problem === 'empty') {
    codeError.value = t('exercise.codeRequired')
    return
  }
  if (problem === 'tooLarge') {
    codeError.value = codeText('errors', 'CODE_RUN_CODE_TOO_LARGE', { max: MAX_RUN_CODE_BYTES / 1000 })
    return
  }
  validating.value = true
  try {
    const outcome = await api.validateExerciseCode(exercise.value.exerciseId, code.value)
    validation.value = outcome
    exercise.value = {
      ...exercise.value,
      validation: { ...exercise.value.validation, runnerAvailable: true, passedAt: outcome.exercisePassedAt ?? exercise.value.validation.passedAt },
    }
  } catch (e) {
    if (e.status === 401) return
    if (e.fieldErrors?.code) {
      codeError.value = e.fieldErrors.code
    } else if (e.code === 'CODE_RUNNER_UNAVAILABLE') {
      exercise.value = { ...exercise.value, validation: { ...exercise.value.validation, runnerAvailable: false } }
    } else {
      validateError.value = e.message
    }
  } finally {
    validating.value = false
  }
}

/** Story #251 : relit l'état du service d'exécution (le code en cours est gardé). */
async function recheck() {
  rechecking.value = true
  try {
    await load(true)
  } finally {
    rechecking.value = false
  }
}

function reset() {
  code.value = exercise.value?.starterCode ?? ''
  result.value = null
  codeError.value = ''
  runError.value = ''
  runOutput.value = null
  runFailure.value = null
  validation.value = null
  validateError.value = ''
}

function outcome(i) {
  return result.value?.tests?.[i] ?? null
}

function statusLabel(i) {
  const o = outcome(i)
  if (!o) return t('exercise.testPending')
  return o.passed ? t('exercise.testPassed') : t('exercise.testFailed')
}

/** Story #254 : nature de l'échec d'un test (statut générique du moteur), traduite ; '' si inconnue ou réussi. */
function failureKind(i) {
  const o = outcome(i)
  if (!o || o.passed) return ''
  switch (o.status) {
    case 'ASSERTION': return t('exercise.validation.error.ASSERTION')
    case 'EXCEPTION': return t('exercise.validation.error.EXCEPTION')
    case 'TIMEOUT': return t('exercise.validation.error.TIMEOUT')
    case 'MEMORY_LIMIT': return t('exercise.validation.error.MEMORY_LIMIT')
    case 'SYNTAX_ERROR': return t('exercise.validation.error.SYNTAX_ERROR')
    default: return ''
  }
}

function testClass(i) {
  const o = outcome(i)
  if (!o) return null
  return o.passed ? 'code-exercise-test--passed' : 'code-exercise-test--failed'
}

watchContentLanguage(() => load(true))
onMounted(() => load())

// Story #157 : temps actif passé sur cet écran (tableau de bord « Temps d'apprentissage »).
useActivityStudyTime('CODE_EXERCISE')
</script>
