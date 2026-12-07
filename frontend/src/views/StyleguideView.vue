<!--
  Page de référence de la charte (story #119) : tokens (palette, typographie, espacements, rayons, ombres) et les
  huit composants de base (src/components/ui/) avec leurs états, en anglais, en français ou en pseudo-langue
  allongée (?lang=fr|en|pseudo). Étalon de la refonte en l'absence de maquette. Route /styleguide déclarée
  SEULEMENT dans les builds de test (STYLEGUIDE=true, dev, Vitest) : absente de la production.
  Les classes is-hover / is-focus forcent l'apparence d'un état pour l'afficher sans souris ni clavier.
-->
<template>
  <div class="styleguide" data-test="styleguide">
    <UiCard class="styleguide-intro" tone="primary">
      <h1 class="styleguide-title" data-test="styleguide-title">{{ t('styleguide.title') }}</h1>
      <p>{{ t('styleguide.intro') }}</p>
      <div class="styleguide-languages" role="group" :aria-label="t('styleguide.language.label')" data-test="styleguide-languages">
        <UiButton variant="secondary" lang="fr" :pressed="mode === 'fr'" data-test="styleguide-lang-fr" @click="show('fr')">{{ t('language.name.fr') }}</UiButton>
        <UiButton variant="secondary" lang="en" :pressed="mode === 'en'" data-test="styleguide-lang-en" @click="show('en')">{{ t('language.name.en') }}</UiButton>
        <UiButton variant="secondary" :pressed="mode === 'pseudo'" data-test="styleguide-lang-pseudo" @click="show('pseudo')">{{ t('styleguide.language.pseudo') }}</UiButton>
      </div>
    </UiCard>

    <nav class="styleguide-toc" :aria-label="t('styleguide.toc')">
      <ul>
        <li v-for="section in sections()" :key="section.id"><a :href="`#sg-${section.id}`">{{ section.title }}</a></li>
      </ul>
    </nav>

    <!-- Tokens -->
    <section id="sg-colors" class="styleguide-section" data-test="sg-section-colors">
      <h2>{{ t('styleguide.colors.title') }}</h2>
      <p>{{ t('styleguide.colors.intro') }}</p>
      <div v-for="family in COLOR_FAMILIES" :key="family.id" class="styleguide-family">
        <h3>{{ familyName(family.id) }}</h3>
        <ul class="styleguide-swatches">
          <li v-for="token in family.tokens" :key="token" class="styleguide-swatch">
            <span class="styleguide-swatch-color" :style="{ background: `var(${token})` }" aria-hidden="true"></span>
            <code>{{ token }}</code>
            <span class="styleguide-swatch-value">{{ tokenValue(token) }}</span>
          </li>
        </ul>
      </div>
    </section>

    <section id="sg-typography" class="styleguide-section" data-test="sg-section-typography">
      <h2>{{ t('styleguide.typography.title') }}</h2>
      <p>{{ t('styleguide.typography.intro') }}</p>
      <dl class="styleguide-tokens">
        <template v-for="size in FONT_SIZES" :key="size">
          <dt><code>{{ size }}</code></dt>
          <dd :style="{ fontSize: `var(${size})` }">{{ t('styleguide.typography.sample') }}</dd>
        </template>
        <dt><code>{{ MONO_TOKEN }}</code></dt>
        <dd class="styleguide-mono">{{ t('styleguide.typography.mono') }}</dd>
        <dt><code>{{ RELAXED_TOKEN }}</code></dt>
        <dd class="styleguide-relaxed">{{ t('styleguide.typography.paragraph') }}</dd>
      </dl>
    </section>

    <section id="sg-spacing" class="styleguide-section" data-test="sg-section-spacing">
      <h2>{{ t('styleguide.spacing.title') }}</h2>
      <p>{{ t('styleguide.spacing.intro') }}</p>
      <ul class="styleguide-spacing">
        <li v-for="space in SPACES" :key="space">
          <code>{{ space }}</code>
          <span class="styleguide-space-bar" :style="{ width: `var(${space})` }" aria-hidden="true"></span>
        </li>
      </ul>
      <h3>{{ t('styleguide.radii.title') }}</h3>
      <ul class="styleguide-boxes">
        <li v-for="radius in RADII" :key="radius" class="styleguide-box" :style="{ borderRadius: `var(${radius})` }"><code>{{ radius }}</code></li>
      </ul>
      <h3>{{ t('styleguide.shadows.title') }}</h3>
      <ul class="styleguide-boxes">
        <li v-for="shadow in SHADOWS" :key="shadow" class="styleguide-box" :style="{ boxShadow: `var(${shadow})` }"><code>{{ shadow }}</code></li>
      </ul>
    </section>

    <!-- Composants -->
    <section id="sg-button" class="styleguide-section" data-test="sg-section-button">
      <h2>{{ t('styleguide.button.title') }}</h2>
      <p>{{ t('styleguide.button.intro') }}</p>
      <h3>{{ t('styleguide.variants') }}</h3>
      <div class="styleguide-row">
        <UiButton data-test="sg-button-primary">{{ t('styleguide.sample.start') }}</UiButton>
        <UiButton variant="secondary" data-test="sg-button-secondary">{{ t('styleguide.sample.later') }}</UiButton>
        <UiButton variant="ghost" data-test="sg-button-ghost">{{ t('styleguide.sample.details') }}</UiButton>
        <UiButton variant="danger" data-test="sg-button-danger">{{ t('styleguide.sample.delete') }}</UiButton>
      </div>
      <h3>{{ t('styleguide.states') }}</h3>
      <dl class="styleguide-states">
        <div><dt>{{ t('styleguide.state.normal') }}</dt><dd><UiButton>{{ t('styleguide.sample.start') }}</UiButton></dd></div>
        <div><dt>{{ t('styleguide.state.hover') }}</dt><dd><UiButton class="is-hover">{{ t('styleguide.sample.start') }}</UiButton></dd></div>
        <div><dt>{{ t('styleguide.state.focus') }}</dt><dd><UiButton class="is-focus">{{ t('styleguide.sample.start') }}</UiButton></dd></div>
        <div><dt>{{ t('styleguide.state.disabled') }}</dt><dd><UiButton disabled data-test="sg-button-disabled">{{ t('styleguide.sample.start') }}</UiButton></dd></div>
        <div><dt>{{ t('styleguide.state.error') }}</dt><dd><UiButton error data-test="sg-button-error">{{ t('styleguide.sample.retry') }}</UiButton></dd></div>
      </dl>
    </section>

    <section id="sg-card" class="styleguide-section" data-test="sg-section-card">
      <h2>{{ t('styleguide.card.title') }}</h2>
      <p>{{ t('styleguide.card.intro') }}</p>
      <div class="styleguide-grid">
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.normal') }}</p>
          <UiCard :title="t('styleguide.sample.courseTitle')" data-test="sg-card-normal">
            <p>{{ t('styleguide.sample.courseSummary') }}</p>
            <template #footer><UiBadge tone="success">{{ t('styleguide.sample.validated') }}</UiBadge></template>
          </UiCard>
        </div>
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.link') }}</p>
          <UiCard :title="t('styleguide.sample.courseTitle')" href="#sg-card" data-test="sg-card-link"><p>{{ t('styleguide.sample.courseSummary') }}</p></UiCard>
        </div>
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.hover') }}</p>
          <UiCard class="is-hover" :title="t('styleguide.sample.courseTitle')" href="#sg-card"><p>{{ t('styleguide.sample.courseSummary') }}</p></UiCard>
        </div>
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.focus') }}</p>
          <UiCard class="is-focus" :title="t('styleguide.sample.courseTitle')" href="#sg-card"><p>{{ t('styleguide.sample.courseSummary') }}</p></UiCard>
        </div>
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.disabled') }}</p>
          <UiCard :title="t('styleguide.sample.courseTitle')" href="#sg-card" disabled data-test="sg-card-disabled"><p>{{ t('styleguide.sample.locked') }}</p></UiCard>
        </div>
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.error') }}</p>
          <UiCard :title="t('styleguide.sample.courseTitle')" error data-test="sg-card-error">
            <p>{{ t('styleguide.sample.courseSummary') }}</p>
            <template #error>{{ t('styleguide.sample.loadError') }}</template>
          </UiCard>
        </div>
      </div>
    </section>

    <section id="sg-field" class="styleguide-section" data-test="sg-section-field">
      <h2>{{ t('styleguide.field.title') }}</h2>
      <p>{{ t('styleguide.field.intro') }}</p>
      <div class="styleguide-grid">
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.normal') }}</p>
          <UiField v-model="email" :label="t('styleguide.sample.email')" type="email" :hint="t('styleguide.sample.emailHint')" required data-test="sg-field-normal" />
        </div>
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.hover') }}</p>
          <UiField v-model="email" class="is-hover" :label="t('styleguide.sample.email')" type="email" />
        </div>
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.focus') }}</p>
          <UiField v-model="email" class="is-focus" :label="t('styleguide.sample.email')" type="email" />
        </div>
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.disabled') }}</p>
          <UiField model-value="learner@example.com" :label="t('styleguide.sample.email')" disabled data-test="sg-field-disabled" />
        </div>
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.error') }}</p>
          <UiField model-value="learner@" :label="t('styleguide.sample.email')" :error="t('styleguide.sample.emailError')" data-test="sg-field-error" />
        </div>
        <div>
          <p class="styleguide-state-name">{{ t('styleguide.state.multiline') }}</p>
          <UiField v-model="note" :label="t('styleguide.sample.note')" multiline :rows="3" />
        </div>
      </div>
    </section>

    <section id="sg-badge" class="styleguide-section" data-test="sg-section-badge">
      <h2>{{ t('styleguide.badge.title') }}</h2>
      <p>{{ t('styleguide.badge.intro') }}</p>
      <h3>{{ t('styleguide.variants') }}</h3>
      <div class="styleguide-row">
        <UiBadge>{{ t('styleguide.sample.locked') }}</UiBadge>
        <UiBadge tone="primary">{{ t('styleguide.sample.inProgress') }}</UiBadge>
        <UiBadge tone="secondary">{{ t('styleguide.sample.new') }}</UiBadge>
        <UiBadge tone="success">{{ t('styleguide.sample.validated') }}</UiBadge>
        <UiBadge tone="warning">{{ t('styleguide.sample.reviewDue') }}</UiBadge>
      </div>
      <h3>{{ t('styleguide.states') }}</h3>
      <dl class="styleguide-states">
        <div><dt>{{ t('styleguide.state.normal') }}</dt><dd><UiBadge tone="primary" removable :remove-label="t('styleguide.sample.removeFilter')" data-test="sg-badge-removable">{{ t('styleguide.sample.filter') }}</UiBadge></dd></div>
        <div><dt>{{ t('styleguide.state.hover') }}</dt><dd><UiBadge class="is-hover" tone="primary" removable :remove-label="t('styleguide.sample.removeFilter')">{{ t('styleguide.sample.filter') }}</UiBadge></dd></div>
        <div><dt>{{ t('styleguide.state.focus') }}</dt><dd><UiBadge class="is-focus" tone="primary" removable :remove-label="t('styleguide.sample.removeFilter')">{{ t('styleguide.sample.filter') }}</UiBadge></dd></div>
        <div><dt>{{ t('styleguide.state.disabled') }}</dt><dd><UiBadge disabled removable :remove-label="t('styleguide.sample.removeFilter')">{{ t('styleguide.sample.filter') }}</UiBadge></dd></div>
        <div><dt>{{ t('styleguide.state.error') }}</dt><dd><UiBadge error>{{ t('styleguide.sample.failed') }}</UiBadge></dd></div>
      </dl>
    </section>

    <section id="sg-progress" class="styleguide-section" data-test="sg-section-progress">
      <h2>{{ t('styleguide.progress.title') }}</h2>
      <p>{{ t('styleguide.progress.intro') }}</p>
      <div class="styleguide-stack">
        <UiProgress :label="t('styleguide.sample.progress')" :value="0" data-test="sg-progress-empty" />
        <UiProgress :label="t('styleguide.sample.progress')" :value="45" data-test="sg-progress-normal" />
        <UiProgress :label="t('styleguide.sample.progressDone')" :value="100" tone="success" />
        <UiProgress :label="t('styleguide.sample.progressReview')" :value="60" tone="warning" />
        <UiProgress :label="t('styleguide.sample.progress')" :value="30" error data-test="sg-progress-error">
          <template #error>{{ t('styleguide.sample.progressError') }}</template>
        </UiProgress>
        <UiProgress :label="t('styleguide.sample.locked')" :value="0" disabled data-test="sg-progress-disabled" />
      </div>
    </section>

    <section id="sg-alert" class="styleguide-section" data-test="sg-section-alert">
      <h2>{{ t('styleguide.alert.title') }}</h2>
      <p>{{ t('styleguide.alert.intro') }}</p>
      <UiAlert tone="info" :title="t('styleguide.sample.infoTitle')" data-test="sg-alert-info">{{ t('styleguide.sample.infoText') }}</UiAlert>
      <UiAlert tone="success" :title="t('styleguide.sample.successTitle')" dismissible data-test="sg-alert-success">{{ t('styleguide.sample.successText') }}</UiAlert>
      <UiAlert tone="warning" :title="t('styleguide.sample.warningTitle')" dismissible class="is-hover">{{ t('styleguide.sample.warningText') }}</UiAlert>
      <UiAlert tone="error" :title="t('styleguide.sample.errorTitle')" dismissible class="is-focus" data-test="sg-alert-error">
        {{ t('styleguide.sample.errorText') }}
        <template #actions><UiButton variant="secondary">{{ t('styleguide.sample.retry') }}</UiButton></template>
      </UiAlert>
      <UiAlert tone="info" dismissible disabled>{{ t('styleguide.sample.disabledText') }}</UiAlert>
    </section>

    <section id="sg-header" class="styleguide-section" data-test="sg-section-header">
      <h2>{{ t('styleguide.header.title') }}</h2>
      <p>{{ t('styleguide.header.intro') }}</p>
      <div class="styleguide-stack">
        <div v-for="demo in headerDemos()" :key="demo.id">
          <p class="styleguide-state-name">{{ demo.state }}</p>
          <UiHeader
            :class="demo.className"
            :brand="t('app.brand')"
            brand-href="#sg-header"
            :disabled="demo.disabled"
            :error="demo.error"
            :data-test="`sg-header-${demo.id}`"
          >
            <UiNav inverse :label="t('styleguide.nav.label', { n: demo.id })" :items="navItems(false)" />
            <template #actions><UiButton variant="secondary">{{ t('nav.logout') }}</UiButton></template>
            <template #status>{{ t('styleguide.sample.offline') }}</template>
          </UiHeader>
        </div>
      </div>
    </section>

    <section id="sg-nav" class="styleguide-section" data-test="sg-section-nav">
      <h2>{{ t('styleguide.nav.title') }}</h2>
      <p>{{ t('styleguide.nav.intro') }}</p>
      <h3>{{ t('styleguide.nav.horizontal') }}</h3>
      <UiNav :label="t('styleguide.nav.label', { n: 'h' })" :items="navItems(true)" data-test="sg-nav-horizontal" />
      <h3>{{ t('styleguide.nav.vertical') }}</h3>
      <UiNav vertical :label="t('styleguide.nav.label', { n: 'v' })" :items="navItems(false)" data-test="sg-nav-vertical" />
      <p class="styleguide-legend">{{ t('styleguide.nav.legend') }}</p>
    </section>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import '../styleguideMessages'
import { currentLocale, t } from '../i18n'
import { PSEUDO_LOCALE, disablePseudoLocale, enablePseudoLocale, isPseudoLocale } from '../pseudoLocale'
import { useLocaleStore } from '../stores/locale'
import UiAlert from '../components/ui/UiAlert.vue'
import UiBadge from '../components/ui/UiBadge.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import UiField from '../components/ui/UiField.vue'
import UiHeader from '../components/ui/UiHeader.vue'
import UiNav from '../components/ui/UiNav.vue'
import UiProgress from '../components/ui/UiProgress.vue'

/** Tokens présentés (noms des variables de src/styles/tokens.css). */
const COLOR_FAMILIES = [
  { id: 'primary', tokens: ['--color-primary', '--color-primary-hover', '--color-primary-soft', '--color-primary-strong'] },
  { id: 'secondary', tokens: ['--color-secondary', '--color-secondary-hover', '--color-secondary-soft', '--color-secondary-strong'] },
  { id: 'neutral', tokens: ['--color-neutral-0', '--color-neutral-50', '--color-neutral-100', '--color-neutral-200', '--color-neutral-300', '--color-neutral-500', '--color-neutral-600', '--color-neutral-700', '--color-neutral-800', '--color-neutral-900'] },
  { id: 'success', tokens: ['--color-success', '--color-success-hover', '--color-success-soft', '--color-success-strong'] },
  { id: 'warning', tokens: ['--color-warning', '--color-warning-soft', '--color-warning-strong'] },
  { id: 'error', tokens: ['--color-error', '--color-error-hover', '--color-error-soft', '--color-error-strong'] },
  { id: 'info', tokens: ['--color-info-soft', '--color-info-strong', '--color-focus'] }
]
const FONT_SIZES = ['--font-size-xs', '--font-size-sm', '--font-size-md', '--font-size-lg', '--font-size-xl', '--font-size-2xl']
const MONO_TOKEN = '--font-family-mono'
const RELAXED_TOKEN = '--line-height-relaxed'
const SPACES = ['--space-1', '--space-2', '--space-3', '--space-4', '--space-5', '--space-6', '--space-7']
const RADII = ['--radius-sm', '--radius-md', '--radius-lg', '--radius-pill']
const SHADOWS = ['--shadow-sm', '--shadow-md', '--shadow-lg']

const route = useRoute()
const localeStore = useLocaleStore()
const email = ref('')
const note = ref('')
const tokenValues = ref({})

/** Langue affichée : fr, en ou pseudo. */
const mode = computed(() => (currentLocale() === PSEUDO_LOCALE ? 'pseudo' : currentLocale()))

async function show(lang) {
  if (lang === 'pseudo') {
    enablePseudoLocale()
    return
  }
  if (isPseudoLocale()) disablePseudoLocale(localeStore.locale)
  await localeStore.choose(lang)
}

function familyName(id) {
  return {
    primary: t('styleguide.colors.primary'),
    secondary: t('styleguide.colors.secondary'),
    neutral: t('styleguide.colors.neutral'),
    success: t('styleguide.colors.success'),
    warning: t('styleguide.colors.warning'),
    error: t('styleguide.colors.error'),
    info: t('styleguide.colors.info')
  }[id]
}

function tokenValue(token) {
  return tokenValues.value[token] ?? ''
}

function sections() {
  return [
    { id: 'colors', title: t('styleguide.colors.title') },
    { id: 'typography', title: t('styleguide.typography.title') },
    { id: 'spacing', title: t('styleguide.spacing.title') },
    { id: 'button', title: t('styleguide.button.title') },
    { id: 'card', title: t('styleguide.card.title') },
    { id: 'field', title: t('styleguide.field.title') },
    { id: 'badge', title: t('styleguide.badge.title') },
    { id: 'progress', title: t('styleguide.progress.title') },
    { id: 'alert', title: t('styleguide.alert.title') },
    { id: 'header', title: t('styleguide.header.title') },
    { id: 'nav', title: t('styleguide.nav.title') }
  ]
}

function headerDemos() {
  return [
    { id: 'normal', state: t('styleguide.state.normal') },
    { id: 'hover', state: t('styleguide.state.hover'), className: 'is-hover' },
    { id: 'focus', state: t('styleguide.state.focus'), className: 'is-focus' },
    { id: 'disabled', state: t('styleguide.state.disabled'), disabled: true },
    { id: 'error', state: t('styleguide.state.error'), error: true }
  ]
}

/** Liens de démonstration : courant, normal, survol et focus forcés, erreur, désactivé. */
function navItems(withForcedStates) {
  return [
    { id: 'dashboard', label: t('nav.dashboard'), href: '#sg-nav', current: true },
    { id: 'roadmap', label: t('nav.roadmap'), href: '#sg-nav', state: withForcedStates ? 'is-hover' : undefined },
    { id: 'reviews', label: t('styleguide.sample.reviews'), href: '#sg-nav', state: withForcedStates ? 'is-focus' : undefined },
    { id: 'profile', label: t('nav.profile'), href: '#sg-nav', error: true },
    { id: 'admin', label: t('nav.admin'), disabled: true }
  ]
}

onMounted(() => {
  const styles = getComputedStyle(document.documentElement)
  tokenValues.value = Object.fromEntries(COLOR_FAMILIES.flatMap((f) => f.tokens)
    .map((token) => [token, styles.getPropertyValue(token).trim()]))
  const lang = route.query.lang
  if (lang === 'pseudo' || lang === 'fr' || lang === 'en') show(lang)
})

// La pseudo-langue ne vaut que pour cette page : en partant, l'interface reprend la langue choisie.
onBeforeUnmount(() => {
  if (isPseudoLocale()) disablePseudoLocale(localeStore.locale)
})
</script>

<style>
.styleguide { display: flex; flex-direction: column; gap: var(--space-5); min-width: 0; }
.styleguide-title { margin: 0 0 var(--space-2); }
.styleguide-languages, .styleguide-row { display: flex; flex-wrap: wrap; gap: var(--space-2); align-items: center; }
.styleguide-toc ul { display: flex; flex-wrap: wrap; gap: var(--space-1) var(--space-3); margin: 0; padding: 0; list-style: none; }
.styleguide-toc a { display: inline-flex; align-items: center; justify-content: center; min-height: var(--touch-target); min-width: var(--touch-target); padding: 0 var(--space-1); overflow-wrap: anywhere; }
.styleguide-section { background: var(--color-surface); border-radius: var(--radius-md); box-shadow: var(--shadow-sm); padding: var(--space-4) var(--space-5); min-width: 0; overflow-wrap: anywhere; }
.styleguide-section > h2 { margin-top: 0; }
.styleguide-swatches { display: grid; grid-template-columns: repeat(auto-fill, minmax(var(--size-label-min), 1fr)); gap: var(--space-3); margin: 0; padding: 0; list-style: none; }
.styleguide-swatch { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--font-size-sm); min-width: 0; }
.styleguide-swatch-color { height: var(--size-swatch); border-radius: var(--radius-sm); border: var(--border-width-thin) solid var(--color-border); }
.styleguide-swatch-value { color: var(--color-text-muted); }
.styleguide-tokens { display: grid; grid-template-columns: minmax(0, max-content) minmax(0, 1fr); gap: var(--space-2) var(--space-4); align-items: baseline; }
.styleguide-tokens dd { margin: 0; min-width: 0; }
.styleguide-mono { font-family: var(--font-family-mono); }
.styleguide-relaxed { line-height: var(--line-height-relaxed); }
.styleguide-spacing { margin: 0; padding: 0; list-style: none; display: flex; flex-direction: column; gap: var(--space-2); }
.styleguide-spacing li { display: flex; align-items: center; gap: var(--space-3); }
.styleguide-space-bar { display: inline-block; height: var(--size-dot); background: var(--color-primary); border-radius: var(--border-width-medium); }
.styleguide-boxes { display: flex; flex-wrap: wrap; gap: var(--space-4); margin: 0; padding: 0; list-style: none; }
.styleguide-box { min-width: 0; padding: var(--space-4); background: var(--color-surface); border: var(--border-width-thin) solid var(--color-border); font-size: var(--font-size-sm); }
.styleguide-states { display: grid; grid-template-columns: repeat(auto-fill, minmax(var(--layout-state-min), 1fr)); gap: var(--space-4); margin: 0; }
.styleguide-states dt, .styleguide-state-name { margin: 0 0 var(--space-1); font-size: var(--font-size-sm); font-weight: var(--font-weight-semibold); color: var(--color-text-muted); }
.styleguide-states dd { margin: 0; min-width: 0; }
.styleguide-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(var(--layout-grid-min), 1fr)); gap: var(--space-4); }
.styleguide-grid > div { min-width: 0; }
.styleguide-stack { display: flex; flex-direction: column; gap: var(--space-4); }
.styleguide-legend { color: var(--color-text-muted); font-size: var(--font-size-sm); }
@media (max-width: 600px) {
  .styleguide-section { padding: var(--space-3); }
  .styleguide-grid { grid-template-columns: minmax(0, 1fr); }
  .styleguide-tokens { grid-template-columns: minmax(0, 1fr); }
}
</style>
