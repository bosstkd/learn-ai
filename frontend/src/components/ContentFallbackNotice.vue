<!--
  Story #129 : mention « Contenu disponible en anglais uniquement » affichée À L'ENDROIT d'un bloc de contenu servi en
  repli anglais (variante de la langue de l'interface absente, rapport `localization` de la réponse). Rien en anglais,
  rien si le bloc est traduit. Le reste de la page reste dans la langue de l'interface.
-->
<template>
  <p v-if="visible" class="content-fallback" role="note" data-test="content-fallback" :data-field="fields[0]">{{ t('common.englishOnly') }}</p>
</template>

<script setup>
import { computed } from 'vue'
import { currentLocale, t } from '../i18n'
import { contentLanguageOf, isFallback } from '../contentLanguage'

const props = defineProps({
  // Rapport `localization` de la réponse (null : aucune mention)
  localization: { type: Object, default: null },
  // Clé du champ ou racine d'une liste de champs (`course:c.section:1.keyTakeaways`) ; plusieurs : l'un suffit
  field: { type: [String, Array], required: true },
})

const fields = computed(() => (Array.isArray(props.field) ? props.field : [props.field]))
const visible = computed(() => contentLanguageOf(currentLocale()) !== 'en'
  && fields.value.some((f) => isFallback(props.localization, f)))
</script>

<style>
.content-fallback {
  display: inline-block;
  margin: 0 0 var(--space-2);
  padding: var(--space-1) var(--space-2);
  border-radius: var(--radius-sm);
  background: var(--color-info-soft);
  color: var(--color-info-strong);
  font-size: var(--font-size-xs);
  line-height: var(--line-height-base);
  overflow-wrap: anywhere;
}
</style>
