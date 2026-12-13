<!--
  Navigation de la charte (story #119) : liste de liens nommée (aria-label = `label`). Élément `items` :
  {id, label, to? (route vue-router) | href?, current?, disabled?, error?}. États de chaque lien : normal, survol,
  focus clavier (anneau), courant (aria-current="page", souligné et gras), désactivé (texte grisé, pas de lien,
  aria-disabled), erreur (marque « ! » + texte « needs attention » pour les aides techniques). Horizontale par
  défaut (passe à la ligne si la place manque, jamais de défilement), `vertical` sinon ; `inverse` = sur fond
  sombre (En-tête). Zones tactiles >= 44 px de haut.
-->
<template>
  <nav class="ui-nav" :class="{ 'ui-nav--vertical': vertical, 'ui-nav--inverse': inverse }" :aria-label="label">
    <ul class="ui-nav-list">
      <li v-for="item in items" :key="item.id" class="ui-nav-item" :data-test="`ui-nav-item-${item.id}`">
        <span v-if="item.disabled" class="ui-nav-link ui-nav-link--disabled" aria-disabled="true">{{ item.label }}</span>
        <RouterLink
          v-else-if="item.to"
          :to="item.to"
          class="ui-nav-link"
          :class="linkClass(item)"
          :aria-current="item.current ? 'page' : undefined"
        ><span class="ui-nav-text">{{ item.label }}</span><template v-if="item.error"><span class="ui-nav-error" aria-hidden="true">!</span><span class="visually-hidden">{{ t('ui.nav.error') }}</span></template></RouterLink>
        <a
          v-else
          :href="item.href"
          class="ui-nav-link"
          :class="linkClass(item)"
          :aria-current="item.current ? 'page' : undefined"
        ><span class="ui-nav-text">{{ item.label }}</span><template v-if="item.error"><span class="ui-nav-error" aria-hidden="true">!</span><span class="visually-hidden">{{ t('ui.nav.error') }}</span></template></a>
      </li>
    </ul>
  </nav>
</template>

<script setup>
import { RouterLink } from 'vue-router'
import { t } from '../../i18n'

defineProps({
  label: { type: String, required: true },
  items: { type: Array, required: true },
  vertical: { type: Boolean, default: false },
  inverse: { type: Boolean, default: false }
})

function linkClass(item) {
  return { 'ui-nav-link--current': item.current, 'ui-nav-link--error': item.error, [item.state ?? '']: !!item.state }
}
</script>

<style>
.ui-nav { min-width: 0; }
.ui-nav-list { display: flex; flex-wrap: wrap; gap: var(--space-1); margin: 0; padding: 0; list-style: none; }
.ui-nav--vertical .ui-nav-list { flex-direction: column; }
.ui-nav-item { min-width: 0; max-width: 100%; }
.ui-nav-link {
  display: flex; align-items: center; gap: var(--space-1); min-height: var(--touch-target); min-width: var(--touch-target);
  padding: var(--space-2) var(--space-3); border-radius: var(--radius-sm); color: var(--color-primary-strong);
  text-decoration: none; overflow-wrap: anywhere; transition: background-color var(--transition-fast);
}
.ui-nav-text { min-width: 0; }
a.ui-nav-link:hover, .ui-nav-link.is-hover { background: var(--color-primary-soft); color: var(--color-primary-strong); text-decoration: underline; }
.ui-nav-link:focus-visible, .ui-nav-link.is-focus { outline: var(--border-width-medium) solid transparent; box-shadow: var(--focus-ring); }
.ui-nav-link--current { font-weight: var(--font-weight-bold); text-decoration: underline; text-decoration-thickness: var(--border-width-focus); text-underline-offset: calc(var(--text-underline-offset) * 1.75); }
.ui-nav-link--disabled { color: var(--color-disabled-text); cursor: not-allowed; }
.ui-nav-link--error { color: var(--color-error); }
.ui-nav-error {
  display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0; width: var(--size-icon-sm); height: var(--size-icon-sm);
  border-radius: 50%; background: var(--color-error); color: var(--color-text-inverse); font-size: var(--font-size-xs); font-weight: var(--font-weight-bold);
}
.ui-nav--inverse .ui-nav-link, .ui-nav--inverse a.ui-nav-link:hover, .ui-nav--inverse .ui-nav-link.is-hover { color: var(--color-header-text); }
.ui-nav--inverse a.ui-nav-link:hover, .ui-nav--inverse .ui-nav-link.is-hover { background: var(--color-overlay-inverse); }
.ui-nav--inverse .ui-nav-link:focus-visible, .ui-nav--inverse .ui-nav-link.is-focus { box-shadow: var(--focus-ring-inverse); }
.ui-nav--inverse .ui-nav-link--disabled { color: var(--color-header-muted); }
.ui-nav--inverse .ui-nav-link--error { color: var(--color-header-error); }
.ui-nav--inverse .ui-nav-error { background: var(--color-header-error); color: var(--color-on-header-error); }
</style>
