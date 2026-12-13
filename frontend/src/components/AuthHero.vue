<!--
  Story #150 : présentation PUBLIQUE de l'application, à côté des formulaires de connexion et d'inscription (seules
  pages vues sans compte) : illustration d'accueil, titre en dégradé (.ui-gradient-title), promesse et trois points
  (icônes décoratives). Jetons et composants de la charte v2 seulement (styles/screens/access.css).
-->
<template>
  <aside class="auth-hero" :aria-label="t('auth.hero.label')" data-test="auth-hero">
    <IllustrationWelcome class="auth-hero-illustration" />
    <p class="auth-hero-brand ui-gradient-title">{{ t('app.brand') }}</p>
    <p class="auth-hero-tagline">{{ t('auth.hero.tagline') }}</p>
    <ul class="auth-hero-points">
      <li><IconArrowRight />{{ t('auth.hero.roadmap') }}</li>
      <li><IconBook />{{ t('auth.hero.lessons') }}</li>
      <li><IconSparkles />{{ t('auth.hero.memory') }}</li>
    </ul>
  </aside>
</template>

<script setup>
import IllustrationWelcome from './illustrations/IllustrationWelcome.vue'
import { IconArrowRight, IconBook, IconSparkles } from './icons'
import { t } from '../i18n'
import '../accessMessages'
</script>
