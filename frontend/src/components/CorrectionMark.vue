<!--
  Story #151 : marque d'une réponse JUSTE ou FAUSSE, distinguée SANS la couleur : icône (coche / croix, formes
  différentes) + TEXTE visible (lu par les aides techniques, traduit FR/EN par l'appelant). Couleur et liseré (plein /
  pointillé) en plus seulement. Utilisée par la correction d'examen, ses options, et les quiz (rappel, révision, hebdo).
-->
<template>
  <span class="correction-mark" :class="correct ? 'correction-mark--correct' : 'correction-mark--wrong'" :data-mark="correct ? 'correct' : 'wrong'">
    <IconCheck v-if="correct" />
    <IconCross v-else />
    <span class="correction-mark-text"><slot /></span>
  </span>
</template>

<script setup>
import IconCheck from './icons/IconCheck.vue'
import IconCross from './icons/IconCross.vue'

defineProps({ correct: { type: Boolean, required: true } })
</script>
