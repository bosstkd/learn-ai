<!--
  Bouton de la charte (story #119). Variantes : primary (action principale), secondary, ghost (action discrète),
  danger (action destructrice). États : normal, survol (:hover), focus clavier (:focus-visible, anneau visible sur
  tout fond), désactivé (attribut disabled), erreur (`error` : bordure et texte d'erreur, ex. action à refaire).
  Zone tactile >= 44 x 44 px. Le libellé passe à la ligne au lieu d'être tronqué. Story #149 : primary en dégradé
  (--gradient-primary), slot facultatif d'icône (composants src/components/icons/) avant le libellé.
  Les classes is-hover / is-focus forcent l'apparence d'un état (page de référence /styleguide).
-->
<template>
  <button
    :type="type"
    class="ui-button"
    :class="[`ui-button--${variant}`, { 'ui-button--block': block, 'ui-button--error': error }]"
    :disabled="disabled"
    :aria-pressed="pressed === null ? undefined : String(pressed)"
  >
    <slot />
  </button>
</template>

<script setup>
defineProps({
  variant: { type: String, default: 'primary', validator: (v) => ['primary', 'secondary', 'ghost', 'danger'].includes(v) },
  type: { type: String, default: 'button' },
  disabled: { type: Boolean, default: false },
  error: { type: Boolean, default: false },
  /** Bouton bascule : true/false => aria-pressed ; null => bouton simple. */
  pressed: { type: Boolean, default: null },
  /** Pleine largeur. */
  block: { type: Boolean, default: false }
})
</script>

<style>
.ui-button {
  display: inline-flex; align-items: center; justify-content: center; gap: var(--space-2);
  width: auto; max-width: 100%; min-width: var(--touch-target); min-height: var(--touch-target);
  padding: var(--space-2) var(--space-4); border: var(--border-width-medium) solid transparent; border-radius: var(--radius-md);
  font-family: var(--font-family-base); font-size: var(--font-size-md); font-weight: var(--font-weight-semibold);
  line-height: var(--line-height-tight); text-align: center; white-space: normal; overflow-wrap: anywhere;
  cursor: pointer;
  transition: background-color var(--transition-fast), border-color var(--transition-fast), box-shadow var(--transition-fast);
}
.ui-button--block { display: flex; width: 100%; }
/* Story #149 : bouton principal en DÉGRADÉ (primaire -> accent), halo au survol. */
.ui-button--primary { background: var(--color-primary); background-image: var(--gradient-primary); color: var(--color-text-inverse); }
.ui-button--primary:hover:not(:disabled), .ui-button--primary.is-hover { background-image: var(--gradient-primary-hover); box-shadow: var(--shadow-glow); }
.ui-button--primary:focus-visible, .ui-button--primary.is-focus { box-shadow: var(--focus-ring); }
.ui-button--secondary { background: var(--color-surface); color: var(--color-primary-strong); border-color: var(--color-primary); }
.ui-button--secondary:hover:not(:disabled), .ui-button--secondary.is-hover { background: var(--color-primary-soft); }
.ui-button--secondary[aria-pressed='true'] { background: var(--color-primary); color: var(--color-text-inverse); }
.ui-button--secondary[aria-pressed='true']:hover:not(:disabled) { background: var(--color-primary-hover); }
.ui-button--ghost { background: transparent; color: var(--color-primary-strong); text-decoration: underline; text-underline-offset: var(--text-underline-offset); }
.ui-button--ghost:hover:not(:disabled), .ui-button--ghost.is-hover { background: var(--color-neutral-100); }
.ui-button--danger { background: var(--color-error); color: var(--color-text-inverse); }
.ui-button--danger:hover:not(:disabled), .ui-button--danger.is-hover { background: var(--color-error-hover); }
.ui-button--error, .ui-button--error.ui-button--primary { background: var(--color-error-soft); color: var(--color-error-strong); border-color: var(--color-error); }
.ui-button--error:hover:not(:disabled), .ui-button--error.is-hover { background: var(--color-error-soft); border-color: var(--color-error-strong); }
.ui-button:focus-visible, .ui-button.is-focus { outline: var(--border-width-medium) solid transparent; box-shadow: var(--focus-ring); }
.ui-button:disabled, .ui-button:disabled:hover {
  background: var(--color-disabled-bg); color: var(--color-disabled-text); border-color: var(--color-border);
  cursor: not-allowed; opacity: 1; text-decoration: none;
}
</style>
