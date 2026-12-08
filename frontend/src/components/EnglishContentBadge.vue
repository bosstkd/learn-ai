<template>
  <!-- Story #118 : interface dans une autre langue que l'anglais => le contenu pédagogique (cours, points clés,
       questions, corrections, cartes) reste en anglais ; ce badge le signale près du titre du cours. Rien en
       anglais (ce serait redondant). -->
  <UiBadge
    v-if="visible"
    tone="primary"
    class="english-content-badge"
    data-test="english-content-badge"
    :title="t('common.englishContentHint')"
  >{{ t('common.englishContent') }}</UiBadge>
</template>

<script setup>
import { computed } from 'vue'
import UiBadge from './ui/UiBadge.vue'
import { currentLocale, t } from '../i18n'

const visible = computed(() => currentLocale() !== 'en')
</script>
