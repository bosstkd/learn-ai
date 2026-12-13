<!--
  Story #150 : ÉTAT VIDE d'un écran (rien à afficher) : illustration d'état vide (décorative) + message. Le
  data-test est posé sur le message (les tests comparent son texte) ; `small` = illustration réduite (dans une carte).
-->
<template>
  <div class="empty-state" :class="{ 'empty-state--small': small }">
    <IllustrationEmpty />
    <p class="empty-state-text" :data-test="testId"><slot /></p>
  </div>
</template>

<script setup>
import IllustrationEmpty from './illustrations/IllustrationEmpty.vue'

defineProps({
  testId: { type: String, default: undefined },
  small: { type: Boolean, default: false }
})
</script>
