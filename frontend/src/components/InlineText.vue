<template>
  <span class="inline-text" :lang="lang"><template v-for="(part, i) in parts" :key="i"><code v-if="part.code">{{ part.text }}</code><template v-else>{{ part.text }}</template></template></span>
</template>

<script setup>
// Texte court (énoncé, option, explication d'examen) dont les passages entre accents graves sont du code.
import { computed } from 'vue'
import { inlineCodeParts } from './statuses'

const props = defineProps({
  text: { type: String, default: '' },
  // Story #129 : langue réelle du texte servi (anglais par défaut, `contentLang`)
  lang: { type: String, default: 'en' }
})
const parts = computed(() => inlineCodeParts(props.text))
</script>
