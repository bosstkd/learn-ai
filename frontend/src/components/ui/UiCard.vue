<!--
  Carte de la charte (story #119) : surface blanche, rayon, ombre. Titre facultatif (niveau `level`), contenu,
  pied (slot footer). `href` : la carte entière est cliquable (lien sur le titre étendu à la carte) => états survol
  (ombre plus marquée) et focus clavier (anneau autour de la carte). États : désactivé (`disabled` : lien retiré,
  surface grisée, aria-disabled), erreur (`error` : bordure rouge + message du slot error), ton (`tone`).
-->
<template>
  <article
    class="ui-card"
    :class="[`ui-card--${tone}`, { 'ui-card--link': href && !disabled, 'ui-card--disabled': disabled, 'ui-card--error': error }]"
    :aria-disabled="disabled ? 'true' : undefined"
  >
    <component :is="`h${level}`" v-if="title || $slots.title" class="ui-card-title">
      <a v-if="href && !disabled" :href="href" class="ui-card-link"><slot name="title">{{ title }}</slot></a>
      <slot v-else name="title">{{ title }}</slot>
    </component>
    <div class="ui-card-body"><slot /></div>
    <p v-if="error && $slots.error" class="ui-card-error"><slot name="error" /></p>
    <footer v-if="$slots.footer" class="ui-card-footer"><slot name="footer" /></footer>
  </article>
</template>

<script setup>
defineProps({
  title: { type: String, default: '' },
  level: { type: Number, default: 3, validator: (v) => v >= 2 && v <= 6 },
  href: { type: String, default: '' },
  tone: { type: String, default: 'default', validator: (v) => ['default', 'primary', 'accent', 'success', 'warning', 'error'].includes(v) },
  disabled: { type: Boolean, default: false },
  error: { type: Boolean, default: false }
})
</script>

<style>
.ui-card {
  position: relative; min-width: 0; padding: var(--space-4) var(--space-5); background: var(--color-surface);
  border: var(--border-width-thin) solid var(--color-neutral-200); border-left-width: var(--border-width-thick); border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm); overflow-wrap: anywhere; transition: box-shadow var(--transition-fast);
}
.ui-card--primary { border-left-color: var(--color-primary); }
.ui-card--success { border-left-color: var(--color-success); }
.ui-card--warning { border-left-color: var(--color-warning); }
.ui-card--error, .ui-card.ui-card--error { border-color: var(--color-error); border-left-color: var(--color-error); }
.ui-card-title { margin: 0 0 var(--space-2); font-family: var(--font-family-heading); font-size: var(--font-size-lg); line-height: var(--line-height-tight); }
.ui-card-body > :first-child { margin-top: 0; }
.ui-card-body > :last-child { margin-bottom: 0; }
.ui-card-footer { margin-top: var(--space-3); display: flex; flex-wrap: wrap; gap: var(--space-2); }
.ui-card-error { margin: var(--space-2) 0 0; color: var(--color-error); font-weight: var(--font-weight-semibold); }
.ui-card-link { color: var(--color-primary-strong); text-decoration: underline; text-underline-offset: var(--text-underline-offset); }
.ui-card-link::after { content: ''; position: absolute; inset: 0; border-radius: var(--radius-lg); }
.ui-card--accent { border-left-color: var(--color-accent); }
.ui-card--link:hover, .ui-card--link.is-hover { box-shadow: var(--shadow-lg); }
.ui-card-link:focus-visible { outline: none; }
.ui-card--link:focus-within, .ui-card--link.is-focus { box-shadow: var(--focus-ring); }
.ui-card--disabled { background: var(--color-neutral-100); color: var(--color-disabled-text); box-shadow: none; }
.ui-card--disabled .ui-card-title { color: var(--color-disabled-text); }
</style>
