<template>
  <!-- HTML produit par renderMarkdown : le HTML brut du Markdown y est échappé. -->
  <div class="markdown" data-test="markdown" :aria-busy="pending ? 'true' : undefined" v-html="html"></div>
</template>

<script setup>
import { ref, watch } from 'vue'
import 'highlight.js/styles/github.css'
import { isReady, prepareMarkdown, renderMarkdown } from '../markdown'

const props = defineProps({ source: { type: String, default: '' } })
const emit = defineEmits(['rendered'])

const html = ref('')
const pending = ref(false)
let generation = 0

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
</script>
