<template>
  <div class="code-block" data-test="code-block">
    <!-- Bloc de code UNIQUE de l'application (leçons, points clés, corrections d'examen) : conteneur relatif, <pre>
         qui défile horizontalement, bouton « Copy » ancré en haut à droite du CONTENEUR (pas dans le <pre> : il ne
         défile pas avec une ligne longue) au-dessus d'une bande réservée (padding-top du <pre>) où il ne cache
         jamais la première ligne. Le code en ligne (InlineText, `code` du Markdown) n'utilise pas ce composant. -->
    <button
      type="button"
      class="code-copy"
      data-copy-code
      data-test="code-copy"
      :data-state="state || undefined"
      :aria-label="t('markdown.copyCodeLabel')"
      @click="copy"
      ref="button"
      v-text="label"
    ></button>
    <pre class="hljs code-block-pre" tabindex="0"><code v-if="highlighted !== null" :class="languageClass" v-html="highlighted"></code><code v-else :class="languageClass">{{ code }}</code></pre>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, useTemplateRef, watch } from 'vue'
import 'highlight.js/styles/github.css'
import { copyText } from '../clipboard'
import { t } from '../i18n'

/** Durée d'affichage de « Copied! » (ou « Copy failed ») avant le retour au libellé « Copy ». */
const COPY_FEEDBACK_MS = 2000

const props = defineProps({
  // Texte brut copié tel quel (tabulations, espaces finaux, Unicode compris).
  code: { type: String, default: '' },
  // Langage annoncé du bloc (classe language-<x> du <code>).
  language: { type: String, default: 'text' },
  // HTML coloré par highlight.js (déjà échappé par markdown.js) ; null = code affiché en texte.
  highlighted: { type: String, default: null }
})
const emit = defineEmits(['copied'])

const state = ref(null)
const label = computed(() => {
  if (state.value === 'copied') return t('markdown.copied')
  if (state.value === 'failed') return t('markdown.copyFailed')
  return t('markdown.copyCode')
})
const languageClass = computed(() => `language-${props.language || 'text'}`)

let timer = null

// Retour visuel appliqué SANS attendre le prochain rendu de Vue (qui posera ensuite les mêmes valeurs) : le
// libellé change dès la fin de la copie et dès l'expiration du délai, même avec des minuteries simulées.
const button = useTemplateRef('button')
watch(state, (value) => {
  const element = button.value
  if (!element) return
  element.textContent = label.value
  if (value) element.dataset.state = value
  else delete element.dataset.state
}, { flush: 'sync' })

async function copy() {
  const text = props.code
  const ok = await copyText(text)
  state.value = ok ? 'copied' : 'failed'
  if (ok) emit('copied', text)
  clearTimeout(timer)
  timer = setTimeout(() => {
    timer = null
    state.value = null
  }, COPY_FEEDBACK_MS)
}

onBeforeUnmount(() => clearTimeout(timer))
</script>

<style>
/* Seules règles du bloc de code et de son bouton dans tout le front (story #106). */
.code-block { position: relative; margin: 1rem 0; max-width: 100%; }
.code-block-pre {
  margin: 0;
  /* bande haute réservée au bouton : il ne recouvre jamais la première ligne de code */
  padding: 2.5rem 1rem 0.9rem;
  border-radius: 6px;
  overflow-x: auto;
  background: #f6f8fa;
  font-size: 0.9rem;
  line-height: 1.5;
}
.code-block-pre code { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; white-space: pre; }
.code-block .code-copy {
  position: absolute;
  top: 0.5rem;
  right: 0.5rem;
  width: auto;
  height: 1.5rem;
  margin: 0;
  padding: 0 0.55rem;
  border: 1px solid #cbd5e1;
  border-radius: 4px;
  background: #fff;
  color: #1e3a8a;
  font-size: 0.75rem;
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
  opacity: 0.85;
}
.code-block .code-copy:hover, .code-block .code-copy:focus-visible { opacity: 1; }
.code-block .code-copy[data-state="copied"] { color: #15803d; border-color: #86efac; }
.code-block .code-copy[data-state="failed"] { color: #b91c1c; border-color: #fca5a5; }
</style>
