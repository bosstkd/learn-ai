<!--
  Story #250 : console du bouton « Run » d'un exercice de code. Message d'état (role=status, annoncé), erreur Python
  (type, ligne, message) et sorties standard / d'erreur SÉPARÉES dans deux onglets (stdout, stderr ; flèches gauche /
  droite entre les onglets). Sortie tronquée => mention « sortie tronquée » sur l'onglet et dans le panneau. Le texte
  de la console = jetons du bloc de code (--color-code-text sur --color-code-background, >= 4,5:1 en clair et en
  sombre). Ne bloque jamais la page : service arrêté = simple message.
-->
<template>
  <section class="code-console" data-test="code-console" :data-state="state" :aria-labelledby="titleId">
    <h3 :id="titleId" class="code-exercise-subtitle">{{ t('exercise.console.title') }}</h3>
    <p
      class="code-console-status"
      :class="`code-console-status--${state}`"
      role="status"
      aria-live="polite"
      data-test="code-console-status"
    >
      <span v-if="state === 'running'" class="code-console-spinner" aria-hidden="true" />
      <span data-test="code-console-message">{{ statusText }}</span>
    </p>
    <p v-if="result?.error" class="code-console-error" data-test="code-console-error" lang="en">
      <span class="code-console-error-type" data-test="code-console-error-type">{{ result.error.type }}</span>
      <span v-if="result.error.line" data-test="code-console-error-line">{{ t('exercise.console.line', { line: result.error.line }) }}</span>
      <span v-if="result.error.message" data-test="code-console-error-message">{{ result.error.message }}</span>
    </p>
    <template v-if="result">
      <div class="code-console-tabs" role="tablist" :aria-label="t('exercise.console.streams')" data-test="code-console-tabs" @keydown="onTabKey">
        <UiButton
          v-for="stream in STREAMS"
          :id="`${titleId}-tab-${stream}`"
          :key="stream"
          :ref="(el) => (tabRefs[stream] = el)"
          variant="ghost"
          class="code-console-tab"
          :class="{ 'code-console-tab--active': tab === stream }"
          role="tab"
          :aria-selected="String(tab === stream)"
          :aria-controls="`${titleId}-panel`"
          :tabindex="tab === stream ? 0 : -1"
          :data-test="`code-console-tab-${stream}`"
          @click="tab = stream"
        >
          {{ stream === 'stdout' ? t('exercise.console.stdout') : t('exercise.console.stderr') }}
          <span v-if="truncated(stream)" class="code-console-truncated-badge" :data-test="`code-console-tab-truncated-${stream}`">{{ t('exercise.console.truncated') }}</span>
        </UiButton>
      </div>
      <div :id="`${titleId}-panel`" class="code-console-panel" role="tabpanel" :aria-labelledby="`${titleId}-tab-${tab}`">
        <pre
          v-if="output(tab)"
          class="code-console-output"
          :class="{ 'code-console-output--stderr': tab === 'stderr' }"
          tabindex="0"
          lang="en"
          :data-test="`code-console-${tab}`"
        >{{ output(tab) }}</pre>
        <p v-else class="hint" :data-test="`code-console-${tab}-empty`">{{ t('exercise.console.nothing') }}</p>
        <p v-if="truncated(tab)" class="code-console-truncated" :data-test="`code-console-truncated-${tab}`">{{ t('exercise.console.truncatedLong') }}</p>
      </div>
    </template>
  </section>
</template>

<script setup>
import { computed, ref, useId, watch } from 'vue'
import { codeText, t } from '../i18n'
import '../examMessages'
import { consoleState, defaultTab } from '../codeConsole'
import UiButton from './ui/UiButton.vue'

const STREAMS = ['stdout', 'stderr']

const props = defineProps({
  /** Réponse 200 de POST /api/exercises/{id}/run, null avant la 1re exécution. */
  result: { type: Object, default: null },
  /** Échec de l'appel ({code, status, message} d'une ApiError), null sinon. */
  failure: { type: Object, default: null },
  running: { type: Boolean, default: false },
})

const titleId = `code-console-${useId()}`
const tab = ref('stdout')
const tabRefs = {}

const state = computed(() => consoleState({ running: props.running, result: props.result, failure: props.failure }))

const statusText = computed(() => {
  switch (state.value) {
    case 'running': return t('exercise.console.running')
    case 'idle': return t('exercise.console.idle')
    case 'unavailable':
    case 'refused': return props.failure?.message || t('errors.generic')
    case 'ok': return t('exercise.console.ok')
    default: return codeText('errors', props.result.code, props.result.params) ?? t('errors.generic')
  }
})

watch(() => props.result, (result) => { tab.value = defaultTab(result) })

function output(stream) {
  return props.result?.[stream] ?? ''
}

function truncated(stream) {
  return Boolean(props.result?.[`${stream}Truncated`])
}

function onTabKey(event) {
  if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return
  event.preventDefault()
  const index = STREAMS.indexOf(tab.value)
  tab.value = STREAMS[(index + (event.key === 'ArrowRight' ? 1 : STREAMS.length - 1)) % STREAMS.length]
  tabRefs[tab.value]?.$el?.focus()
}
</script>
