<!--
  Story #149 : illustration LÉGÈRE de l'accueil (tableau de bord) : réseau de neurones stylisé sur un écran.
  SVG en ligne, décoratif (aria-hidden), couleurs = jetons (--color-illustration-*, deux thèmes), apparition animée
  (.ui-appear, <= 300 ms, nulle si mouvement réduit).
-->
<template>
  <svg class="ui-illustration ui-appear" viewBox="0 0 160 120" aria-hidden="true" focusable="false" data-test="illustration-welcome">
    <rect class="ui-illustration-fill" x="16" y="14" width="128" height="80" rx="10" />
    <rect class="ui-illustration-line" x="16" y="14" width="128" height="80" rx="10" fill="none" stroke-width="3" />
    <path class="ui-illustration-line" d="M56 104h48M80 94v10" fill="none" stroke-width="3" stroke-linecap="round" />
    <path class="ui-illustration-line" d="M46 38l34 16M46 70l34-16M80 54l34-16M80 54l34 16" fill="none" stroke-width="2" />
    <circle class="ui-illustration-accent" cx="46" cy="38" r="7" />
    <circle class="ui-illustration-accent" cx="46" cy="70" r="7" />
    <circle class="ui-illustration-solid" cx="80" cy="54" r="9" />
    <circle class="ui-illustration-accent" cx="114" cy="38" r="7" />
    <circle class="ui-illustration-accent" cx="114" cy="70" r="7" />
  </svg>
</template>
