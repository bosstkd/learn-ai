<template>
  <div class="code-block" data-test="code-block">
    <!-- Bloc de code UNIQUE de l'application (leçons, points clés, corrections d'examen) : conteneur relatif, <pre>
         qui défile horizontalement, bouton « Copy » ancré en haut à droite du CONTENEUR (pas dans le <pre> : il ne
         défile pas avec une ligne longue) au-dessus d'une bande réservée (padding-top du <pre>) où il ne cache
         jamais la première ligne. Le résultat de la copie s'affiche dans la même bande, à gauche du bouton, dans
         une région aria-live polite (un seul message à la fois ; deux copies d'affilée : région vidée puis message
         réécrit, pour qu'il soit annoncé de nouveau). Le code en ligne (InlineText) n'utilise pas ce
         composant. -->
    <button
      type="button"
      class="code-copy"
      data-copy-code
      data-test="code-copy"
      :aria-label="t('markdown.copyCodeLabel')"
      @click="copy"
      @keydown.enter.prevent="copy"
    >{{ t('markdown.copyCode') }}</button>
    <span
      class="code-copy-status"
      role="status"
      aria-live="polite"
      aria-atomic="true"
      data-test="code-copy-status"
      :data-state="state || undefined"
    >{{ message }}</span>
    <pre class="hljs code-block-pre" tabindex="0"><code v-if="highlighted !== null" :class="languageClass" v-html="highlighted"></code><code v-else :class="languageClass">{{ code }}</code></pre>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import 'highlight.js/styles/github.css'
import { copyText } from '../clipboard'
import { t } from '../i18n'
import '../learningMessages'

/** Durée d'affichage de « Copied! » (ou du message d'échec) ; repart de zéro à chaque nouvelle copie. */
const COPY_FEEDBACK_MS = 2000
/**
 * Délai entre l'effacement de la région aria-live et la réécriture du message quand un message est DÉJÀ affiché
 * (deux copies d'affilée) : un texte identique réécrit à l'identique n'est pas annoncé par tous les lecteurs
 * d'écran ; vider la région, laisser passer ce délai (mutation DOM distincte), puis réécrire garantit l'annonce.
 */
const ANNOUNCE_RESET_MS = 100

const props = defineProps({
  // Texte brut copié tel quel (tabulations, espaces finaux, Unicode compris).
  code: { type: String, default: '' },
  // Langage annoncé du bloc (classe language-<x> du <code>).
  language: { type: String, default: 'text' },
  // HTML coloré par highlight.js (déjà échappé par markdown.js) ; null = code affiché en texte.
  highlighted: { type: String, default: null }
})
const emit = defineEmits(['copied'])

// null | 'copied' | 'failed' : UN seul message, remplacé (jamais empilé) par chaque nouvelle copie.
const state = ref(null)
const message = computed(() => {
  if (state.value === 'copied') return t('markdown.copied')
  if (state.value === 'failed') return t('markdown.copyFailed')
  return ''
})
const languageClass = computed(() => `language-${props.language || 'text'}`)

let timer = null
let announceTimer = null
// Numéro de la dernière copie demandée : le résultat d'une copie dépassée (double clic rapide) est ignoré.
let latest = 0

async function copy() {
  const attempt = ++latest
  const text = props.code
  const ok = await copyText(text)
  if (attempt !== latest) return
  if (ok) emit('copied', text)
  announce(ok ? 'copied' : 'failed')
}

/** Affiche le message dans la région aria-live ; si un message est déjà affiché, la vide puis le réécrit. */
function announce(next) {
  clearTimeout(timer)
  clearTimeout(announceTimer)
  timer = null
  announceTimer = null
  if (state.value === null) {
    show(next)
    return
  }
  state.value = null
  announceTimer = setTimeout(() => {
    announceTimer = null
    show(next)
  }, ANNOUNCE_RESET_MS)
}

function show(next) {
  state.value = next
  timer = setTimeout(() => {
    timer = null
    state.value = null
  }, COPY_FEEDBACK_MS)
}

onBeforeUnmount(() => {
  clearTimeout(timer)
  clearTimeout(announceTimer)
})
</script>

<style>
/* Seules règles du bloc de code et de son bouton dans tout le front (story #106/#107). Valeurs : jetons de la charte
   (src/styles/tokens.css, section « Bloc de code », story #120), géométrie et contrastes inchangés : fond du bloc
   --color-code-background, bouton --color-primary-strong (~9,9:1), bordure --color-neutral-600 (~7:1), message
   --color-neutral-700 (~9,6:1), succès --color-success-hover (~6,8:1), échec --color-error (~5,9:1). */
.code-block { position: relative; margin: var(--space-4) 0; max-width: 100%; }
.code-block-pre {
  margin: 0;
  /* bande haute réservée au bouton (44 px de haut) et au message : ils ne recouvrent jamais la première ligne */
  padding: var(--code-block-band) var(--space-4) var(--code-block-padding-bottom);
  border-radius: var(--radius-code);
  overflow-x: auto;
  background: var(--color-code-background);
  font-size: var(--font-size-code);
  line-height: var(--line-height-base);
}
.code-block-pre code { font-family: var(--font-family-mono); white-space: pre; }
.code-block .code-copy {
  position: absolute;
  top: var(--space-1);
  right: var(--space-1);
  /* zone tactile d'au moins 44 x 44 px (WCAG 2.5.5) */
  width: auto;
  min-width: var(--touch-target);
  height: var(--touch-target);
  margin: 0;
  padding: 0 var(--space-3);
  border: var(--border-width-thin) solid var(--color-neutral-600);
  border-radius: var(--radius-code);
  background: var(--color-surface);
  color: var(--color-primary-strong);
  font-size: var(--font-size-code-copy);
  font-weight: var(--font-weight-semibold);
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
}
.code-block .code-copy:hover { background: var(--color-code-copy-hover); }
.code-block .code-copy:focus-visible { outline: var(--border-width-focus) solid var(--color-primary); outline-offset: var(--focus-outline-offset); }
.code-block .code-copy-status {
  position: absolute;
  top: var(--space-1);
  left: var(--space-3);
  right: var(--code-copy-status-reserve);
  height: var(--touch-target);
  display: flex;
  align-items: center;
  justify-content: flex-end;
  overflow: hidden;
  color: var(--color-neutral-700);
  font-size: var(--font-size-code-copy);
  line-height: var(--line-height-code-status);
  text-align: right;
  pointer-events: none;
}
/* Coloration : couleurs du thème github trop peu contrastées sur le fond du bloc (story #120, axe-core WCAG AA). */
.code-block-pre .hljs-doctag, .code-block-pre .hljs-keyword, .code-block-pre .hljs-template-tag, .code-block-pre .hljs-template-variable,
.code-block-pre .hljs-type, .code-block-pre .hljs-variable.language_ { color: var(--color-code-keyword); }
.code-block-pre .hljs-built_in, .code-block-pre .hljs-symbol { color: var(--color-code-builtin); }
.code-block-pre .hljs-comment, .code-block-pre .hljs-code, .code-block-pre .hljs-formula { color: var(--color-code-comment); }
.code-block-pre .hljs-name, .code-block-pre .hljs-quote, .code-block-pre .hljs-selector-tag, .code-block-pre .hljs-selector-pseudo,
.code-block-pre .hljs-addition { color: var(--color-code-tag); }
/* Story #150 : toutes les couleurs du thème « github » passent par des jetons (thème sombre lisible : axe-core).
   Préfixe .code-block .code-block-pre.hljs : plus spécifique que chaque règle de github.css, quel que soit l'ordre. */
.code-block .code-block-pre.hljs { color: var(--color-code-text); background: var(--color-code-background); }
.code-block .code-block-pre.hljs :is(.hljs-title, .hljs-title.class_, .hljs-title.class_.inherited__, .hljs-title.function_) { color: var(--color-code-title); }
.code-block .code-block-pre.hljs :is(.hljs-attr, .hljs-attribute, .hljs-literal, .hljs-meta, .hljs-number, .hljs-operator,
  .hljs-selector-attr, .hljs-selector-class, .hljs-selector-id, .hljs-variable:not(.language_), .hljs-section) { color: var(--color-code-literal); }
.code-block .code-block-pre.hljs :is(.hljs-regexp, .hljs-string, .hljs-meta .hljs-string) { color: var(--color-code-string); }
.code-block .code-block-pre.hljs .hljs-bullet { color: var(--color-code-bullet); }
.code-block .code-block-pre.hljs :is(.hljs-emphasis, .hljs-strong) { color: var(--color-code-text); }
.code-block .code-block-pre.hljs .hljs-deletion { color: var(--color-code-keyword); background: var(--color-error-soft); }
.code-block .code-block-pre.hljs .hljs-addition { color: var(--color-code-tag); background: var(--color-success-soft); }
.code-block .code-copy-status[data-state="copied"] { color: var(--color-success-hover); font-weight: var(--font-weight-semibold); }
.code-block .code-copy-status[data-state="failed"] { color: var(--color-error); font-weight: var(--font-weight-semibold); }
</style>
