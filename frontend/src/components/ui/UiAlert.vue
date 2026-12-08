<!--
  Alerte de la charte (story #119) : message de page. Tons : info, success, warning, error ; erreur et alerte =>
  role="alert" (annoncée aussitôt), information et succès => role="status". Icône décorative (aria-hidden) en plus
  de la couleur. `dismissible` : bouton de fermeture (événement dismiss) avec états survol, focus clavier et
  désactivé (`disabled`), zone tactile >= 44 x 44 px. Slot actions : boutons d'action (UiButton).
-->
<template>
  <div class="ui-alert" :class="`ui-alert--${tone}`" :role="role">
    <span class="ui-alert-icon" aria-hidden="true">{{ ICONS[tone] }}</span>
    <div class="ui-alert-content">
      <p v-if="title" class="ui-alert-title">{{ title }}</p>
      <div class="ui-alert-message"><slot /></div>
      <div v-if="$slots.actions" class="ui-alert-actions"><slot name="actions" /></div>
    </div>
    <button
      v-if="dismissible"
      type="button"
      class="ui-alert-dismiss"
      :disabled="disabled"
      :aria-label="dismissLabel || t('ui.alert.dismiss')"
      @click="emit('dismiss')"
    ><span aria-hidden="true">×</span></button>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { t } from '../../i18n'

const props = defineProps({
  tone: { type: String, default: 'info', validator: (v) => ['info', 'success', 'warning', 'error'].includes(v) },
  title: { type: String, default: '' },
  dismissible: { type: Boolean, default: false },
  dismissLabel: { type: String, default: '' },
  disabled: { type: Boolean, default: false }
})
const emit = defineEmits(['dismiss'])

/** Icônes (symboles, sans texte à traduire). */
const ICONS = { info: 'i', success: '✓', warning: '!', error: '×' }
const role = computed(() => (props.tone === 'error' || props.tone === 'warning' ? 'alert' : 'status'))
</script>

<style>
.ui-alert {
  display: flex; align-items: flex-start; gap: var(--space-3); min-width: 0; margin-bottom: var(--space-4);
  padding: var(--space-3) var(--space-4); border: var(--border-width-thin) solid; border-left-width: var(--border-width-thick); border-radius: var(--radius-sm);
  overflow-wrap: anywhere;
}
.ui-alert--info { background: var(--color-info-soft); color: var(--color-info-strong); border-color: var(--color-info-strong); }
.ui-alert--success { background: var(--color-success-soft); color: var(--color-success-strong); border-color: var(--color-success); }
.ui-alert--warning { background: var(--color-warning-soft); color: var(--color-warning-strong); border-color: var(--color-warning); }
.ui-alert--error { background: var(--color-error-soft); color: var(--color-error-strong); border-color: var(--color-error); }
.ui-alert-icon {
  display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0; width: var(--size-icon); height: var(--size-icon);
  margin-top: calc(var(--space-1) / 2); border: var(--border-width-medium) solid currentColor; border-radius: 50%; font-weight: var(--font-weight-bold);
  font-size: var(--font-size-sm); line-height: 1;
}
.ui-alert-content { flex: 1; min-width: 0; }
.ui-alert-title { margin: 0 0 var(--space-1); font-weight: var(--font-weight-bold); }
.ui-alert-message > :first-child { margin-top: 0; }
.ui-alert-message > :last-child { margin-bottom: 0; }
.ui-alert-actions { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-top: var(--space-3); }
.ui-alert-dismiss {
  display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0;
  width: var(--touch-target); min-width: var(--touch-target); height: var(--touch-target); margin: calc(-1 * var(--space-2)) calc(-1 * var(--space-2)) 0 0;
  padding: 0; border: 0; border-radius: var(--radius-sm); background: transparent; color: inherit;
  font-size: var(--font-size-xl); line-height: 1; cursor: pointer;
}
.ui-alert-dismiss:hover:not(:disabled), .ui-alert.is-hover .ui-alert-dismiss { background: var(--color-overlay-hover); }
.ui-alert-dismiss:focus-visible, .ui-alert.is-focus .ui-alert-dismiss { outline: var(--border-width-medium) solid transparent; box-shadow: var(--focus-ring); }
.ui-alert-dismiss:disabled { cursor: not-allowed; opacity: 1; background: transparent; color: var(--color-disabled-text); }
</style>
