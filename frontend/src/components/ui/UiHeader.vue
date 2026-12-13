<!--
  En-tête de la charte (story #119) : barre du haut sur fond sombre (story #149 : --gradient-header, texte --color-header-text) : marque (lien vers l'accueil,
  `brandHref` ou route `brandTo`), navigation (slot default, ex. UiNav inverse) et actions (slot actions, ex. langue,
  déconnexion). États du lien de marque : normal, survol (souligné), focus clavier (anneau clair), désactivé
  (`disabled` : marque en texte simple, sans lien). `error` : liseré et message d'état (slot status, role=alert),
  ex. connexion perdue. Passe sur plusieurs lignes à 375 px : jamais de défilement horizontal.
-->
<template>
  <header class="ui-header" :class="{ 'ui-header--error': error }">
    <div class="ui-header-bar">
      <RouterLink v-if="brandTo && !disabled" :to="brandTo" class="ui-header-brand">{{ brand }}</RouterLink>
      <a v-else-if="brandHref && !disabled" :href="brandHref" class="ui-header-brand">{{ brand }}</a>
      <span v-else class="ui-header-brand ui-header-brand--plain">{{ brand }}</span>
      <div v-if="$slots.default" class="ui-header-nav"><slot /></div>
      <div v-if="$slots.actions" class="ui-header-actions"><slot name="actions" /></div>
    </div>
    <p v-if="error && $slots.status" class="ui-header-status" role="alert"><slot name="status" /></p>
  </header>
</template>

<script setup>
import { RouterLink } from 'vue-router'

defineProps({
  brand: { type: String, required: true },
  brandHref: { type: String, default: '' },
  brandTo: { type: [String, Object], default: null },
  disabled: { type: Boolean, default: false },
  error: { type: Boolean, default: false }
})
</script>

<style>
.ui-header { background: var(--color-header); background-image: var(--gradient-header); color: var(--color-header-text); border-bottom: var(--border-width-thick) solid transparent; }
.ui-header--error { border-bottom-color: var(--color-header-error-border); }
.ui-header-bar {
  display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2) var(--space-4); min-width: 0;
  padding: var(--space-2) var(--space-5);
}
.ui-header-brand {
  display: inline-flex; align-items: center; min-height: var(--touch-target); padding: 0 var(--space-1);
  color: var(--color-header-text); font-family: var(--font-family-heading); font-size: var(--font-size-lg); font-weight: var(--font-weight-bold);
  text-decoration: none; border-radius: var(--radius-sm); overflow-wrap: anywhere;
}
a.ui-header-brand:hover, .ui-header.is-hover a.ui-header-brand { color: var(--color-header-text); text-decoration: underline; text-underline-offset: var(--text-underline-offset); }
.ui-header-brand:focus-visible, .ui-header.is-focus a.ui-header-brand { outline: var(--border-width-medium) solid transparent; box-shadow: var(--focus-ring-inverse); }
.ui-header-nav { flex: 1 1 auto; min-width: 0; }
.ui-header-actions { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); margin-left: auto; min-width: 0; }
.ui-header-status { margin: 0; padding: var(--space-2) var(--space-5); background: var(--color-error-soft); color: var(--color-error-strong); font-weight: var(--font-weight-semibold); overflow-wrap: anywhere; }
@media (max-width: 600px) {
  .ui-header-bar { padding: var(--space-2) var(--space-3); }
  .ui-header-nav { flex-basis: 100%; order: 2; }
  .ui-header-status { padding: var(--space-2) var(--space-3); }
}
</style>
