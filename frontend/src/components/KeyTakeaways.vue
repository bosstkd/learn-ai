<template>
  <!-- Encadré « Key takeaways » de fin de section (story #26) : 3 à 5 points à retenir. -->
  <aside v-if="source" class="key-takeaways" data-test="key-takeaways" :aria-labelledby="headingId">
    <h3 :id="headingId" class="key-takeaways-title">{{ t('takeaways.title') }}</h3>
    <MarkdownContent :source="source" />
  </aside>
</template>

<script setup>
import { computed } from 'vue'
import MarkdownContent from './MarkdownContent.vue'
import { takeawaysMarkdown } from './statuses'
import { t } from '../i18n'
import '../learningMessages'

const props = defineProps({
  points: { type: Array, default: () => [] },
  headingId: { type: String, default: 'key-takeaways' }
})

const source = computed(() => takeawaysMarkdown(props.points))
</script>
