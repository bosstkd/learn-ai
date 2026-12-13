<template>
  <!-- Story #118/#128 : interface dans une autre langue que l'anglais et contenu pédagogique servi (au moins en
       partie) en anglais faute de traduction => ce badge le signale près du titre. Rien en anglais (redondant), rien
       si tout le contenu de la portée est servi dans la langue de l'interface. -->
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
import { servedInEnglish } from '../contentLanguage'

const props = defineProps({
  // Rapport `localization` de la réponse de contenu (null : contenu réputé anglais)
  localization: { type: Object, default: null },
  // Débuts de clés des champs affichés par l'écran (ex. `course:<id>`, `question:`)
  scope: { type: Array, default: () => [] },
})

const visible = computed(() => currentLocale() !== 'en' && servedInEnglish(props.localization, props.scope))
</script>
