<template>
  <!-- HTML produit par renderMarkdown : le HTML brut du Markdown y est échappé. Chaque bloc de code est un
       emplacement (data-code-block) où est monté le composant unique CodeBlock (bouton « Copy » compris). -->
  <div ref="root" class="markdown" data-test="markdown" :lang="lang" :aria-busy="pending ? 'true' : undefined" v-html="html"></div>
</template>

<script setup>
import { getCurrentInstance, h, nextTick, onBeforeUnmount, ref, render, watch } from 'vue'
import { codeBlockOfSlot, isReady, prepareMarkdown, renderMarkdown } from '../markdown'
import CodeBlock from './CodeBlock.vue'

const props = defineProps({
  source: { type: String, default: '' },
  // Story #128 : langue réelle du contenu servi (anglais par défaut, `contentLang`)
  lang: { type: String, default: 'en' },
})
const emit = defineEmits(['rendered', 'copied'])

const root = ref(null)
const html = ref('')
const pending = ref(false)
const appContext = getCurrentInstance()?.appContext
let generation = 0
let mounted = []

function unmountBlocks() {
  mounted.forEach((slot) => render(null, slot))
  mounted = []
}

// Remplace le contenu de chaque emplacement par le composant CodeBlock (contexte de l'application conservé).
function mountBlocks() {
  const slots = root.value ? [...root.value.querySelectorAll('[data-code-block]')] : []
  for (const slot of slots) {
    const vnode = h(CodeBlock, { ...codeBlockOfSlot(slot), onCopied: (text) => emit('copied', text) })
    vnode.appContext = appContext
    slot.textContent = ''
    render(vnode, slot)
    mounted.push(slot)
  }
}

async function show(rendered, current) {
  if (rendered === html.value && !pending.value) {
    emit('rendered') // même HTML : le DOM et ses blocs montés sont déjà à jour
    return
  }
  unmountBlocks()
  html.value = rendered
  pending.value = false
  await nextTick()
  if (current !== generation) return
  mountBlocks()
  emit('rendered')
}

// KaTeX et les langages de coloration sont chargés à la demande : rendu immédiat s'ils le sont déjà, sinon
// après leur chargement (une source plus récente remplace un rendu en cours).
watch(() => props.source, async (source) => {
  const current = ++generation
  if (isReady(source)) {
    await show(renderMarkdown(source), current)
    return
  }
  unmountBlocks()
  pending.value = true
  html.value = ''
  const rendered = await prepareMarkdown(source)
  if (current !== generation) return
  await show(rendered, current)
}, { immediate: true })

onBeforeUnmount(unmountBlocks)
</script>
