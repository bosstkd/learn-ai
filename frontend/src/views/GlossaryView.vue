<!-- Story #142 : écran GLOSSAIRE (route `glossary` /glossary, lien depuis le tableau de bord). Liste complète lue une
     fois (GET glossary : terme anglais de référence, équivalent français, définition dans la langue affichée) puis
     filtrée dans le navigateur, en anglais ou en français (src/glossarySearch.js) ; `?q=` pré-remplit la recherche.
     Changement de langue => définitions relues, recherche gardée. Ordre ALPHABÉTIQUE du terme anglais (serveur) ;
     story #60 : bouton « Add to my flashcards » par terme (GlossaryAddButton). -->
<template>
  <section class="glossary">
    <h1 data-test="glossary-heading">{{ t('glossary.title') }}</h1>
    <p class="hint">{{ t('glossary.intro') }}</p>

    <UiField v-model="query" type="search" :label="t('glossary.search')" :hint="t('glossary.searchHint')"
             :spellcheck="false" test-id="glossary-search" />

    <p v-if="loading && !terms" data-test="glossary-loading">{{ t('glossary.loading') }}</p>

    <UiAlert v-else-if="error" tone="error" data-test="glossary-error">
      {{ error }}
      <template #actions>
        <UiButton variant="secondary" data-test="glossary-retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>

    <template v-if="terms">
      <p class="hint" role="status" data-test="glossary-count">{{ tn('glossary.count', shown.length) }}</p>
      <p v-if="!shown.length" data-test="glossary-empty">{{ t('glossary.empty') }}</p>
      <dl v-else class="glossary-list">
        <div v-for="term in shown" :key="term.id" class="glossary-entry" :data-test="`glossary-term-${term.id}`">
          <dt class="glossary-term">
            <span lang="en" :data-test="`glossary-english-${term.id}`">{{ term.term }}</span>
            <span v-if="term.frenchTerm" class="glossary-french" lang="fr" :data-test="`glossary-french-${term.id}`">{{ term.frenchTerm }}</span>
          </dt>
          <dd class="glossary-definition">
            <ContentFallbackNotice :localization="localization" :field="`glossary:${term.id}.definition`" />
            <p :lang="contentLang(localization, `glossary:${term.id}.definition`)" :data-test="`glossary-definition-${term.id}`">{{ term.definition }}</p>
            <!-- Story #60 : ajout aux flashcards en un clic. -->
            <GlossaryAddButton :term-id="term.id" :term="term.term" />
          </dd>
        </div>
      </dl>
    </template>
  </section>
</template>

<script setup>
import { useActivityStudyTime } from '../composables/useActivityStudyTime'
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import ContentFallbackNotice from '../components/ContentFallbackNotice.vue'
import GlossaryAddButton from '../components/GlossaryAddButton.vue'
import { glossaryCards, loadAddedTerms } from '../glossaryTooltip'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiField from '../components/ui/UiField.vue'
import * as api from '../services/api'
import { t, tn } from '../i18n'
import '../learningMessages'
import { contentLang, watchContentLanguage } from '../contentLanguage'
import { filterGlossary } from '../glossarySearch'

const route = useRoute()
const query = ref(typeof route.query.q === 'string' ? route.query.q : '')
const terms = ref(null)
const localization = ref(null)
const loading = ref(true)
const error = ref(null)

const shown = computed(() => filterGlossary(terms.value, query.value))

// 401 : interception globale ; autre erreur : message + réessayer (liste précédente gardée au changement de langue).
let latest = 0
async function load() {
  const requestId = ++latest
  loading.value = true
  error.value = null
  try {
    const response = await api.getGlossary()
    if (requestId !== latest) return
    terms.value = response?.terms ?? []
    localization.value = response?.localization ?? null
    if (!glossaryCards.loaded) loadAddedTerms() // story #60 : termes déjà dans mes flashcards
  } catch (e) {
    if (requestId !== latest) return
    if (e.status !== 401 && !terms.value) error.value = e.message
  } finally {
    if (requestId === latest) loading.value = false
  }
}
watchContentLanguage(load)

onMounted(load)

// Story #157 : temps actif passé sur cet écran (tableau de bord « Temps d'apprentissage »).
useActivityStudyTime('GLOSSARY')
</script>
