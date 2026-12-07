<template>
  <!-- Story #118 : interface dans une autre langue que l'anglais => le contenu pédagogique (cours, points clés,
       questions, corrections, cartes) reste en anglais ; ce badge le signale près du titre du cours. Rien en
       anglais (ce serait redondant). -->
  <span
    v-if="visible"
    class="badge english-content-badge"
    data-test="english-content-badge"
    :title="t('common.englishContentHint')"
  >{{ t('common.englishContent') }}</span>
</template>

<script setup>
import { computed } from 'vue'
import { currentLocale, t } from '../i18n'

const visible = computed(() => currentLocale() !== 'en')
</script>
