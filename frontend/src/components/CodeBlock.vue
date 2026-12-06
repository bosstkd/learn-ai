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
/* Seules règles du bloc de code et de son bouton dans tout le front (story #106/#107).
   Contrastes sur le fond du bloc #f6f8fa (>= 4,5:1, vérifiés en navigateur réel) : texte du bouton #1e3a8a
   (~9,9:1), bordure #475569 (~7:1), message #334155 (~9,6:1), succès #166534 (~6,8:1), échec #b91c1c (~5,9:1). */
.code-block { position: relative; margin: 1rem 0; max-width: 100%; }
.code-block-pre {
  margin: 0;
  /* bande haute réservée au bouton (44 px de haut) et au message : ils ne recouvrent jamais la première ligne */
  padding: 3.25rem 1rem 0.9rem;
  border-radius: 6px;
  overflow-x: auto;
  background: #f6f8fa;
  font-size: 0.9rem;
  line-height: 1.5;
}
.code-block-pre code { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; white-space: pre; }
.code-block .code-copy {
  position: absolute;
  top: 0.25rem;
  right: 0.25rem;
  /* zone tactile d'au moins 44 x 44 px (WCAG 2.5.5) */
  width: auto;
  min-width: 2.75rem;
  height: 2.75rem;
  margin: 0;
  padding: 0 0.75rem;
  border: 1px solid #475569;
  border-radius: 6px;
  background: #fff;
  color: #1e3a8a;
  font-size: 0.8rem;
  font-weight: 600;
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
}
.code-block .code-copy:hover { background: #eff6ff; }
.code-block .code-copy:focus-visible { outline: 3px solid #1d4ed8; outline-offset: 2px; }
.code-block .code-copy-status {
  position: absolute;
  top: 0.25rem;
  left: 0.75rem;
  right: 5rem;
  height: 2.75rem;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  overflow: hidden;
  color: #334155;
  font-size: 0.8rem;
  line-height: 1.2;
  text-align: right;
  pointer-events: none;
}
.code-block .code-copy-status[data-state="copied"] { color: #166534; font-weight: 600; }
.code-block .code-copy-status[data-state="failed"] { color: #b91c1c; font-weight: 600; }
</style>
