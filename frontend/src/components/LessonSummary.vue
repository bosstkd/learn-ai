<!--
  Résumé de la leçon (story #41) : les 3 à 5 points essentiels du cours entier, affichés à la fin du cours avant
  l'accès à l'examen, sur la page récapitulative et dans la fiche du module (roadmap). Contenu dans la langue servie (story #129).
-->
<template>
  <aside v-if="source" class="lesson-summary" data-test="lesson-summary" :aria-labelledby="headingId">
    <h3 :id="headingId" class="lesson-summary-title">{{ t('lessonSummary.title') }}</h3>
    <p v-if="intro" class="lesson-summary-intro" data-test="lesson-summary-intro">{{ t('lessonSummary.intro') }}</p>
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
  headingId: { type: String, default: 'lesson-summary' },
  intro: { type: Boolean, default: false }
})

const source = computed(() => takeawaysMarkdown(props.points))
// Story #129 : langue réelle des points (1er point : une liste est traduite en entier ou pas du tout) + mention
// de repli au-dessus de la liste.
const lang = computed(() => (props.field ? contentLang(props.localization, `${props.field}[0]`) : 'en'))
</script>
