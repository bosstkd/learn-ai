<!--
  Badge de la charte (story #119) : statut court (« Validated », « New »…). Tons : neutral, primary, secondary,
  success, warning, error (texte foncé sur fond clair de la même famille, contraste >= 4,5:1). États : normal,
  désactivé (`disabled` : grisé, ex. statut inactif), erreur (`error` = ton error). `removable` : puce de filtre
  avec un bouton de retrait (événement remove) qui porte les états survol, focus clavier et désactivé, zone tactile
  >= 44 x 44 px. Le texte passe à la ligne s'il est trop long.
-->
<template>
  <span class="ui-badge" :class="[`ui-badge--${error ? 'error' : tone}`, { 'ui-badge--disabled': disabled, 'ui-badge--removable': removable }]">
    <span class="ui-badge-label"><slot /></span>
    <button
      v-if="removable"
      type="button"
      class="ui-badge-remove"
      :disabled="disabled"
      :aria-label="removeLabel || t('ui.badge.remove')"
      @click="emit('remove')"
    ><span aria-hidden="true">×</span></button>
  </span>
</template>

<script setup>
import { t } from '../../i18n'

defineProps({
  tone: { type: String, default: 'neutral', validator: (v) => ['neutral', 'primary', 'secondary', 'success', 'warning', 'error'].includes(v) },
  disabled: { type: Boolean, default: false },
  error: { type: Boolean, default: false },
  removable: { type: Boolean, default: false },
  /** Nom accessible du bouton de retrait (défaut : « Remove »). */
  removeLabel: { type: String, default: '' }
})
const emit = defineEmits(['remove'])
</script>

<style>
.ui-badge {
  display: inline-flex; align-items: center; gap: var(--space-1); max-width: 100%;
  padding: var(--space-1) var(--space-3); border: var(--border-width-thin) solid transparent; border-radius: var(--radius-pill);
  font-size: var(--font-size-sm); font-weight: var(--font-weight-semibold); line-height: var(--line-height-tight);
  vertical-align: middle;
}
.ui-badge-label { min-width: 0; overflow-wrap: anywhere; }
.ui-badge--neutral { background: var(--color-neutral-100); color: var(--color-neutral-800); border-color: var(--color-border); }
.ui-badge--primary { background: var(--color-primary-soft); color: var(--color-primary-strong); }
.ui-badge--secondary { background: var(--color-secondary-soft); color: var(--color-secondary-strong); }
.ui-badge--success { background: var(--color-success-soft); color: var(--color-success-strong); }
.ui-badge--warning { background: var(--color-warning-soft); color: var(--color-warning-strong); }
.ui-badge--error { background: var(--color-error-soft); color: var(--color-error-strong); border-color: var(--color-error); }
.ui-badge--disabled { background: var(--color-disabled-bg); color: var(--color-disabled-text); border-color: var(--color-border); }
.ui-badge--removable { padding-right: 0; }
.ui-badge-remove {
  display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0;
  width: var(--touch-target); min-width: var(--touch-target); height: var(--touch-target); margin: calc(-1 * var(--space-3)) 0;
  padding: 0; border: 0; border-radius: var(--radius-pill); background: transparent; color: inherit;
  font-size: var(--font-size-lg); line-height: 1; cursor: pointer;
}
.ui-badge-remove:hover:not(:disabled), .ui-badge.is-hover .ui-badge-remove { background: var(--color-overlay-hover); }
.ui-badge-remove:focus-visible, .ui-badge.is-focus .ui-badge-remove { outline: var(--border-width-medium) solid transparent; box-shadow: var(--focus-ring); }
.ui-badge-remove:disabled { cursor: not-allowed; opacity: 1; background: transparent; color: var(--color-disabled-text); }
</style>
