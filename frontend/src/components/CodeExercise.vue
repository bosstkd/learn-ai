<!--
  Story #61 : exercice de code noté d'un examen (montré par ExamView si `exam.codeExercise`). Énoncé (contenu anglais,
  variante française éventuelle), noms des tests, éditeur intégré (CodeEditor), exécution dans le bac à sable du
  serveur (10 s au plus) => tests passés sur le total, détail par test, erreur du code, sortie de print(). Le dernier
  code envoyé est repris à l'ouverture ; meilleur score affiché. Changement de langue : textes rechargés, code gardé.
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
          <UiButton variant="secondary" :disabled="running" data-test="code-exercise-reset" @click="reset">{{ t('exercise.reset') }}</UiButton>
        </div>
      </form>

      <UiAlert v-if="runError" tone="error"><span data-test="code-exercise-error">{{ runError }}</span></UiAlert>

      <div
        v-if="result"
        class="code-exercise-result"
        :class="result.allPassed ? 'code-exercise-result--passed' : 'code-exercise-result--failed'"
        role="status"
        data-test="code-exercise-result"
        :data-passed="String(result.passed)"
        :data-total="String(result.total)"
      >
        <p class="alert-title" data-test="code-exercise-score">{{ t('exercise.score', { passed: result.passed, total: result.total }) }}</p>
        <p v-if="result.allPassed" data-test="code-exercise-all-passed">{{ t('exercise.allPassed') }}</p>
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
import { t } from '../i18n'
import '../examMessages'
import { contentLang, watchContentLanguage } from '../contentLanguage'
import CodeEditor from './CodeEditor.vue'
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

function reset() {
  code.value = exercise.value?.starterCode ?? ''
  result.value = null
  codeError.value = ''
  runError.value = ''
}

function outcome(i) {
  return result.value?.tests?.[i] ?? null
}

function statusLabel(i) {
  const o = outcome(i)
  if (!o) return t('exercise.testPending')
  return o.passed ? t('exercise.testPassed') : t('exercise.testFailed')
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
