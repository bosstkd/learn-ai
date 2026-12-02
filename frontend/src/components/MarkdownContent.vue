<template>
  <!-- HTML produit par renderMarkdown : le HTML brut du Markdown y est échappé. -->
  <div class="markdown" data-test="markdown" v-html="html"></div>
</template>

<script setup>
import { computed } from 'vue'
import 'katex/dist/katex.min.css'
import 'highlight.js/styles/github.css'
import { renderMarkdown } from '../markdown'

const props = defineProps({ source: { type: String, default: '' } })
const html = computed(() => renderMarkdown(props.source))
</script>
