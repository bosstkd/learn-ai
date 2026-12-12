<template>
  <!--
    Bascule de thème (story #149), en haut de TOUS les écrans (App.vue) à côté du sélecteur de langue : trois vrais
    boutons (Tab, Entrée/Espace) « Système | Clair | Sombre », icônes SVG locales + nom accessible traduit FR/EN ;
    aria-pressed marque la préférence active ; focus visible sur l'en-tête (anneau clair) dans les deux thèmes.
  -->
  <div class="theme-switcher" role="group" :aria-label="groupLabel" data-test="theme-switcher">
    <button
      v-for="preference in THEME_PREFERENCES"
      :key="preference"
      type="button"
      class="theme-option"
      :class="{ 'theme-option--active': preference === theme.preference }"
      :aria-pressed="preference === theme.preference ? 'true' : 'false'"
      :aria-label="names()[preference]"
      :title="names()[preference]"
      :data-test="`theme-${preference}`"
      @click="theme.choose(preference)"
    >
      <IconMonitor v-if="preference === 'system'" />
      <IconSun v-else-if="preference === 'light'" />
      <IconMoon v-else />
    </button>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { t } from '../i18n'
import { THEME_PREFERENCES } from '../theme'
import { useThemeStore } from '../stores/theme'
import IconMonitor from './icons/IconMonitor.vue'
import IconMoon from './icons/IconMoon.vue'
import IconSun from './icons/IconSun.vue'

const theme = useThemeStore()

function names() {
  return { system: t('theme.name.system'), light: t('theme.name.light'), dark: t('theme.name.dark') }
}

const groupLabel = computed(() => t('theme.label', { name: names()[theme.preference] }))
</script>
