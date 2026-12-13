<template>
  <!-- Encadré « Key takeaways » de fin de section (story #26) : 3 à 5 points à retenir. -->
  <aside v-if="source" class="key-takeaways" data-test="key-takeaways" :aria-labelledby="headingId">
    <h3 :id="headingId" class="key-takeaways-title">{{ t('takeaways.title') }}</h3>
    <ContentFallbackNotice :localization="localization" :field="field" />
    <MarkdownContent :source="source" :lang="lang" />
  </aside>
</template>

<script setup>
import { computed } from 'vue'
import MarkdownContent from './MarkdownContent.vue'
import ContentFallbackNotice from './ContentFallbackNotice.vue'
import { contentLang } from '../contentLanguage'
import { takeawaysMarkdown } from './statuses'
import { t } from '../i18n'
import '../learningMessages'

const props = defineProps({
  points: { type: Array, default: () => [] },
  // Story #129 : rapport `localization` de la réponse et racine des clés de la liste (`course:c.lessonSummary`)
  localization: { type: Object, default: null },
  field: { type: String, default: '' },
  headingId: { type: String, default: 'key-takeaways' }
})

const source = computed(() => takeawaysMarkdown(props.points))
// Story #129 : langue réelle des points (1er point : une liste est traduite en entier ou pas du tout) + mention
// de repli au-dessus de la liste.
const lang = computed(() => (props.field ? contentLang(props.localization, `${props.field}[0]`) : 'en'))
</script>
