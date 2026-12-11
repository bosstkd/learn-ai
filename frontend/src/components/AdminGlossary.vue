<!-- Story #145 : glossaire modifiable EN LIGNE (rôle administrateur), chargé au clic. Liste des termes servis avec
     leur provenance (livré, modifié en ligne, ajouté en ligne), recherche, ajout, modification (la 1re forme
     anglaise identifie le terme et ne change pas), retrait d'un terme ajouté ou retour au fichier d'un terme livré
     modifié. Formes : une par ligne (la 1re = terme affiché). data-test `glossary-admin-*`.
     Story #148 : chaque saisie en ligne se relit ici (même liste que l'unité glossary:definitions du registre des
     traductions) ; anglais de la définition contrôlé par le serveur. -->
<template>
  <section class="admin-block" data-test="glossary-admin">
    <h2>{{ t('content.glossary.title') }}</h2>
    <p class="muted">{{ t('content.glossary.intro') }}</p>
    <UiButton v-if="!terms" variant="secondary" :disabled="busy" data-test="glossary-admin-load" @click="load">{{ t('content.glossary.load') }}</UiButton>
    <UiAlert v-if="error" tone="error"><span data-test="glossary-admin-error">{{ error }}</span></UiAlert>
    <UiAlert v-if="saved" tone="success"><span data-test="glossary-admin-saved">{{ saved }}</span></UiAlert>
    <template v-if="terms">
      <UiField v-model="query" class="admin-field" type="search" :label="t('content.glossary.search')" test-id="glossary-admin-search" />
      <p class="muted" data-test="glossary-admin-count">{{ tn('content.glossary.count', shown.length) }}</p>
      <p v-if="pendingReviews" class="muted" data-test="glossary-admin-pending">
        {{ tn('content.glossary.pendingReviews', pendingReviews) }}
        <template v-if="reviewRequired">{{ t('content.glossary.notServedUntilReviewed') }}</template>
      </p>
      <ul class="admin-list" data-test="glossary-admin-list">
        <li v-for="term in shown" :key="term.id" :data-test="`glossary-admin-term-${term.id}`">
          <span lang="en">{{ term.term }}</span>
          <span class="muted" lang="fr">{{ term.frenchForms[0] }}</span>
          <UiBadge :tone="ORIGIN_TONES[term.origin] || 'neutral'" :data-test="`glossary-admin-origin-${term.id}`">{{ originLabel(term.origin) }}</UiBadge>
          <UiBadge v-if="!term.definitionFr" tone="warning" :data-test="`glossary-admin-fr-missing-${term.id}`">{{ t('content.localized.frMissing') }}</UiBadge>
          <UiBadge v-if="term.reviewPending" tone="warning" :data-test="`glossary-admin-review-pending-${term.id}`">{{ t('content.glossary.reviewPending') }}</UiBadge>
          <UiBadge v-else-if="term.reviewedBy" tone="success" :data-test="`glossary-admin-reviewed-${term.id}`">{{ t('content.glossary.reviewedBy', { reviewer: term.reviewedBy }) }}</UiBadge>
          <UiBadge v-if="term.served === false" tone="neutral" :data-test="`glossary-admin-not-served-${term.id}`">{{ t('content.glossary.notServed') }}</UiBadge>
          <span v-if="term.languageIssues?.length" class="muted" :data-test="`glossary-admin-language-${term.id}`">{{ t('content.glossary.languageIssues', { detail: term.languageIssues.join('; ') }) }}</span>
          <UiButton v-if="term.reviewPending" variant="secondary" :data-test="`glossary-admin-review-${term.id}`" @click="startReview(term)">{{ t('content.glossary.review') }}</UiButton>
          <UiButton variant="ghost" :data-test="`glossary-admin-edit-${term.id}`" @click="edit(term)">{{ t('content.edit') }}</UiButton>
          <UiButton v-if="term.origin !== 'FILE'" :variant="term.origin === 'ONLINE' ? 'danger' : 'ghost'" :disabled="busy"
                    :data-test="`glossary-admin-remove-${term.id}`" @click="remove(term)">
            {{ term.origin === 'ONLINE' ? t('content.glossary.remove') : t('content.glossary.revert') }}
          </UiButton>
        </li>
      </ul>
      <form v-if="reviewing" class="admin-form" data-test="glossary-admin-review-form" @submit.prevent="submitReview">
        <fieldset>
          <legend>{{ t('content.glossary.reviewTitle', { term: reviewing.term }) }}</legend>
          <label v-for="point in checklist" :key="point" class="inline">
            <input v-model="reviewChecked" type="checkbox" :value="point" :data-test="`glossary-admin-check-${point}`">
            {{ checkLabel(point) }}
          </label>
        </fieldset>
        <div class="admin-actions">
          <UiButton type="submit" :disabled="busy || reviewChecked.length < checklist.length" data-test="glossary-admin-review-submit">{{ t('content.review.record') }}</UiButton>
          <UiButton variant="ghost" data-test="glossary-admin-review-cancel" @click="reviewing = null">{{ t('content.cancel') }}</UiButton>
        </div>
      </form>
      <UiButton v-if="!draft" variant="secondary" data-test="glossary-admin-new" @click="startNew">{{ t('content.glossary.new') }}</UiButton>
      <form v-if="draft" class="admin-form" data-test="glossary-admin-form" @submit.prevent="save">
        <h3>{{ draft.id ? t('content.glossary.editTitle', { term: draft.term }) : t('content.glossary.newTitle') }}</h3>
        <UiField v-model="draft.english" multiline :rows="3" :spellcheck="false" required :label="t('content.glossary.englishForms')"
                 :hint="draft.id ? t('content.glossary.firstFormFixed') : t('content.glossary.formsHint')"
                 :error="fieldErrors.englishForms" test-id="glossary-admin-english" />
        <UiField v-model="draft.french" multiline :rows="3" required :label="t('content.glossary.frenchForms')"
                 :hint="t('content.glossary.formsHint')" :error="fieldErrors.frenchForms" test-id="glossary-admin-french" />
        <UiField v-model="draft.definitionEn" multiline :rows="3" required :label="t('content.glossary.definitionEn')"
                 :error="fieldErrors.definitionEn" test-id="glossary-admin-definition-en" />
        <UiField v-model="draft.definitionFr" multiline :rows="3" :label="t('content.glossary.definitionFr')"
                 :error="fieldErrors.definitionFr" test-id="glossary-admin-definition-fr" />
        <div class="admin-actions">
          <UiButton type="submit" :disabled="busy" data-test="glossary-admin-save">{{ t('content.save') }}</UiButton>
          <UiButton variant="ghost" data-test="glossary-admin-cancel" @click="cancel">{{ t('content.cancel') }}</UiButton>
        </div>
      </form>
    </template>
  </section>
</template>

<script setup>
import { computed, ref } from 'vue'
import { createAdminGlossaryTerm, getAdminGlossary, removeAdminGlossaryTerm, reviewAdminGlossaryTerm, updateAdminGlossaryTerm } from '../services/adminContentApi'
import { adminErrorMessage, glossaryForms } from './adminContent'
import { filterGlossary } from '../glossarySearch'
import { t, tn } from '../i18n'
import '../adminMessages'
import UiAlert from './ui/UiAlert.vue'
import UiBadge from './ui/UiBadge.vue'
import UiButton from './ui/UiButton.vue'
import UiField from './ui/UiField.vue'

const ORIGIN_TONES = { FILE: 'neutral', EDITED: 'warning', ONLINE: 'primary' }
const ORIGINS = {
  FILE: () => t('content.glossary.originFile'),
  EDITED: () => t('content.glossary.originEdited'),
  ONLINE: () => t('content.glossary.originOnline')
}
const originLabel = (origin) => (ORIGINS[origin] || ORIGINS.FILE)()
// Story #148 : points de relecture (noms du serveur = GLOSSARY_CHECKLIST de scripts/translation-review.py).
const CHECK_LABELS = {
  french: () => t('content.glossary.check.french'),
  meaning: () => t('content.glossary.check.meaning'),
  'technical-terms': () => t('content.glossary.check.technicalTerms'),
  english: () => t('content.glossary.check.english')
}
const checkLabel = (point) => (CHECK_LABELS[point] ?? (() => point))()

const terms = ref(null)
const query = ref('')
const draft = ref(null)
const error = ref('')
const saved = ref('')
const fieldErrors = ref({})
const busy = ref(false)
const pendingReviews = ref(0)
const reviewRequired = ref(false)
const checklist = ref([])
const reviewing = ref(null)
const reviewChecked = ref([])

// Recherche anglais + français de l'écran Glossaire (src/glossarySearch.js).
const shown = computed(() => filterGlossary((terms.value ?? []).map((x) => ({ ...x, frenchTerm: x.frenchForms[0] })), query.value))

async function load() {
  error.value = ''
  busy.value = true
  try {
    const list = await getAdminGlossary()
    terms.value = list.terms
    pendingReviews.value = list.pendingReviews ?? 0
    reviewRequired.value = Boolean(list.reviewRequired)
    checklist.value = list.checklist ?? []
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}

function startNew() {
  saved.value = ''
  fieldErrors.value = {}
  draft.value = { id: null, term: '', english: '', french: '', definitionEn: '', definitionFr: '' }
}

function edit(term) {
  saved.value = ''
  fieldErrors.value = {}
  draft.value = {
    id: term.id,
    term: term.term,
    english: term.englishForms.join('\n'),
    french: term.frenchForms.join('\n'),
    definitionEn: term.definitionEn ?? '',
    definitionFr: term.definitionFr ?? ''
  }
}

function cancel() {
  draft.value = null
  fieldErrors.value = {}
  error.value = ''
}

async function save() {
  error.value = ''
  saved.value = ''
  fieldErrors.value = {}
  busy.value = true
  const body = {
    englishForms: glossaryForms(draft.value.english),
    frenchForms: glossaryForms(draft.value.french),
    definitionEn: draft.value.definitionEn,
    definitionFr: draft.value.definitionFr
  }
  try {
    const written = draft.value.id
      ? await updateAdminGlossaryTerm(draft.value.id, body)
      : await createAdminGlossaryTerm(body)
    draft.value = null
    saved.value = t('content.glossary.saved', { term: written.term })
    await load()
  } catch (e) {
    fieldErrors.value = e?.fieldErrors ?? {}
    error.value = Object.keys(fieldErrors.value).length ? e.message : adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}

async function remove(term) {
  error.value = ''
  saved.value = ''
  busy.value = true
  try {
    await removeAdminGlossaryTerm(term.id)
    if (draft.value?.id === term.id) draft.value = null
    saved.value = term.origin === 'ONLINE'
      ? t('content.glossary.removed', { term: term.term })
      : t('content.glossary.reverted', { term: term.term })
    await load()
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}

function startReview(term) {
  saved.value = ''
  error.value = ''
  reviewChecked.value = []
  reviewing.value = term
}

async function submitReview() {
  error.value = ''
  saved.value = ''
  busy.value = true
  try {
    await reviewAdminGlossaryTerm(reviewing.value.id, reviewing.value.fingerprint, reviewChecked.value)
    saved.value = t('content.glossary.reviewed', { term: reviewing.value.term })
    reviewing.value = null
    await load()
  } catch (e) {
    error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}
</script>
