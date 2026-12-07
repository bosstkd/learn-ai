<template>
  <!--
    Sélecteur « FR | EN » (story #116), en haut à droite de TOUS les écrans (App.vue), connecté ou non.
    Groupe nommé « Langue : Français » / « Language: English » (annoncé par les lecteurs d'écran), deux vrais boutons
    (Tab, Entrée/Espace) ; aria-pressed marque la langue active. Le composant n'est jamais recréé au changement de
    langue : le focus reste sur le bouton choisi.
  -->
  <div class="language-switcher" role="group" :aria-label="groupLabel" data-test="language-switcher">
    <template v-for="(code, index) in SUPPORTED_LOCALES" :key="code">
      <span v-if="index > 0" class="language-separator" aria-hidden="true">|</span>
      <button
        type="button"
        class="language-option"
        :class="{ 'language-option--active': code === active }"
        :lang="code"
        :aria-pressed="code === active ? 'true' : 'false'"
        :aria-label="optionLabel(code)"
        :data-test="`language-${code}`"
        @click="locale.choose(code)"
      >{{ shortNames()[code] }}</button>
    </template>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { SUPPORTED_LOCALES, t } from '../i18n'
import { useLocaleStore } from '../stores/locale'

const locale = useLocaleStore()
const active = computed(() => locale.locale)

/** Noms des langues dans leur propre langue (identiques dans tous les catalogues). */
function names() {
  return { fr: t('language.name.fr'), en: t('language.name.en') }
}

/**
 * Nom accessible d'un bouton : abréviation VISIBLE puis nom complet (« FR (Français) ») : le nom annoncé contient le
 * texte affiché (WCAG 2.5.3, règle axe-core label-content-name-mismatch, story #119) : la commande vocale « FR » marche.
 */
function optionLabel(code) {
  return t('language.option', { short: shortNames()[code], name: names()[code] })
}

function shortNames() {
  return { fr: t('language.short.fr'), en: t('language.short.en') }
}

const groupLabel = computed(() => t('language.label', { name: names()[active.value] }))
</script>
