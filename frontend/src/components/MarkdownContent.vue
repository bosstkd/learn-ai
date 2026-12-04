<template>
  <!-- HTML produit par renderMarkdown : le HTML brut du Markdown y est échappé. Les boutons « Copy » des blocs
       de code (data-copy-code) sont traités ici par délégation du clic. -->
  <div class="markdown" data-test="markdown" :aria-busy="pending ? 'true' : undefined" @click="onClick" v-html="html"></div>
</template>

<script setup>
import { onBeforeUnmount, ref, watch } from 'vue'
import 'highlight.js/styles/github.css'
import { isReady, prepareMarkdown, renderMarkdown } from '../markdown'
import { copyText } from '../clipboard'
import { t } from '../i18n'

/** Durée d'affichage de « Copied! » avant le retour au libellé « Copy ». */
const COPY_FEEDBACK_MS = 2000

const props = defineProps({ source: { type: String, default: '' } })
const emit = defineEmits(['rendered', 'copied'])

const html = ref('')
const pending = ref(false)
let generation = 0
const timers = new Set()

// KaTeX et les langages de coloration sont chargés à la demande : rendu immédiat s'ils le sont déjà, sinon
// après leur chargement (une source plus récente remplace un rendu en cours).
watch(() => props.source, async (source) => {
  const current = ++generation
  if (isReady(source)) {
    html.value = renderMarkdown(source)
    pending.value = false
    emit('rendered')
    return
  }
  pending.value = true
  html.value = ''
  const rendered = await prepareMarkdown(source)
  if (current !== generation) return
  html.value = rendered
  pending.value = false
  emit('rendered')
}, { immediate: true })

// Copie en un clic : texte brut du bloc (textContent du <code>, sans le balisage de coloration).
async function onClick(event) {
  const button = event.target.closest?.('[data-copy-code]')
  if (!button) return
  const code = button.parentElement?.querySelector('pre code')
  if (!code) return
  const ok = await copyText(code.textContent)
  button.textContent = ok ? t('markdown.copied') : t('markdown.copyFailed')
  button.dataset.state = ok ? 'copied' : 'failed'
  if (ok) emit('copied', code.textContent)
  const timer = setTimeout(() => {
    timers.delete(timer)
    button.textContent = t('markdown.copyCode')
    delete button.dataset.state
  }, COPY_FEEDBACK_MS)
  timers.add(timer)
}

onBeforeUnmount(() => timers.forEach(clearTimeout))
</script>
