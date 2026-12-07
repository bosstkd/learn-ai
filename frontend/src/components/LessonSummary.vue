<!--
  Résumé de la leçon (story #41) : les 3 à 5 points essentiels du cours entier, affichés à la fin du cours avant
  l'accès à l'examen, sur la page récapitulative et dans la fiche du module (roadmap). Contenu anglais.
-->
<template>
  <aside v-if="source" class="lesson-summary" data-test="lesson-summary" :aria-labelledby="headingId">
    <h3 :id="headingId" class="lesson-summary-title">{{ t('lessonSummary.title') }}</h3>
    <p v-if="intro" class="lesson-summary-intro" data-test="lesson-summary-intro">{{ t('lessonSummary.intro') }}</p>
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
  headingId: { type: String, default: 'lesson-summary' },
  intro: { type: Boolean, default: false }
})

const source = computed(() => takeawaysMarkdown(props.points))
</script>
