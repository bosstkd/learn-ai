<!-- Story #120 : roadmap sur la charte (cartes, badges d'état, barre de progression de src/components/ui/). -->
<template>
  <section class="roadmap">
    <h1 class="roadmap-heading ui-gradient-title" data-test="roadmap-heading">{{ heading }}</h1>

    <div v-if="store.roadmaps.length > 1" class="roadmap-picker">
      <UiField
        id="roadmap-select"
        :label="t('roadmap.picker')"
        :model-value="roadmap?.id ?? ''"
        :options="roadmapOptions"
        test-id="roadmap-select"
        @update:model-value="choose"
      />
    </div>

    <p v-if="store.loading && !roadmap" role="status" data-test="loading">{{ t('roadmap.loading') }}</p>

    <UiAlert v-else-if="store.error" tone="error" data-test="roadmap-error">
      {{ store.error }}
      <template #actions>
        <UiButton variant="secondary" data-test="retry" @click="reload">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>

    <template v-if="roadmap">
      <p class="roadmap-description" data-test="roadmap-description" :lang="contentLang(roadmap.localization, `roadmap:${roadmap.id}.description`)">{{ roadmap.description }}</p>
      <ContentFallbackNotice :localization="roadmap.localization" :field="`roadmap:${roadmap.id}.description`" />

      <UiCard class="roadmap-progress" tone="success" data-test="overall-progress">
        <UiProgress :label="t('roadmap.overallProgress')" :value="roadmap.progress.percent" tone="success" value-test="progress-percent" />
        <p class="roadmap-hint" data-test="progress-count">
          {{ t('roadmap.progressCount', { validated: roadmap.progress.validatedCourses, total: roadmap.progress.totalCourses }) }}
        </p>
      </UiCard>

      <UiCard v-if="roadmap.placement" class="roadmap-banner" tone="primary">
        <p data-test="placement-summary">
          {{ t('roadmap.startingLevel') }} <strong>{{ roadmap.placement.levelTitle }}</strong>.
          <RouterLink v-if="isDefault" :to="{ name: 'profile' }" class="course-link">{{ t('roadmap.retakeFromProfile') }}</RouterLink>
          <RouterLink v-else :to="placementRoute" class="course-link" data-test="placement-retake">{{ t('common.retakePlacement') }}</RouterLink>
        </p>
      </UiCard>
      <UiCard v-else-if="roadmap.placementAvailable !== false && !roadmap.placementSkippedAt" class="roadmap-banner" tone="primary">
        <p data-test="placement-invite">
          {{ t('roadmap.invite.before') }}
          <RouterLink :to="placementRoute" class="course-link" data-test="placement-link">{{ t('roadmap.invite.link') }}</RouterLink>
          {{ t('roadmap.invite.after') }}
        </p>
      </UiCard>

      <UiCard v-if="roadmap.resume" class="roadmap-banner resume" tone="primary" :level="2" :title="t('roadmap.resume.title')" data-test="resume">
        <p>
          <strong data-test="resume-course" :lang="contentLang(roadmap.localization, `course:${roadmap.resume.courseId}.title`)">{{ roadmap.resume.courseTitle }}</strong> ·
          <span data-test="resume-section">{{ resumeSection }}</span>
        </p>
        <template #footer>
          <RouterLink :to="resumeRoute(roadmap.resume.courseId, roadmap.resume.section)" class="continue-button" data-test="continue">{{ t('roadmap.resume.continue') }}</RouterLink>
        </template>
      </UiCard>

      <UiCard v-if="showFlashcards" class="roadmap-banner flashcards-due" tone="primary" :level="2" :title="t('roadmap.flashcards.title')" data-test="flashcards-due">
        <p data-test="flashcards-count">{{ tn('roadmap.flashcards.due', roadmap.flashcardsDue) }}</p>
        <RouterLink v-if="roadmap.flashcardsDue > 0" :to="{ name: 'reviews' }" class="course-link" data-test="start-flashcards">{{ t('roadmap.flashcards.start') }}</RouterLink>
        <p v-else class="roadmap-hint" data-test="flashcards-none">{{ t('roadmap.flashcards.none') }}</p>
        <!-- Story #65 : quiz mixte ouvert à partir de reviewQuizMinCourses cours validés (seuil envoyé par le serveur, story #163), bouton désactivé avant. -->
        <RouterLink v-if="quizUnlocked" :to="{ name: 'review-quiz' }" class="course-link" data-test="start-review-quiz">{{ t('roadmap.flashcards.quiz') }}</RouterLink>
        <template v-else-if="roadmap.progress.validatedCourses > 0">
          <UiButton variant="secondary" disabled aria-describedby="review-quiz-locked" data-test="start-review-quiz">{{ t('roadmap.flashcards.quiz') }}</UiButton>
          <p id="review-quiz-locked" class="roadmap-hint" data-test="review-quiz-locked">{{ t('roadmap.flashcards.quizLocked', { min: quizMin, count: roadmap.progress.validatedCourses }) }}</p>
        </template>
      </UiCard>

      <UiCard v-if="roadmap.reviews?.length" class="roadmap-banner reviews-due" tone="warning" :level="2" :title="t('roadmap.reviews.title')" data-test="reviews-due">
        <p class="roadmap-hint">{{ t('roadmap.reviews.intro') }}</p>
        <ul>
          <li v-for="r in roadmap.reviews" :key="r.courseId" :data-test="`review-${r.courseId}`">
            <RouterLink :to="{ name: 'exam', params: { courseId: r.courseId } }" class="course-link">{{ r.courseTitle }}</RouterLink>
            <span class="roadmap-hint"> ({{ t('roadmap.reviews.detail', { score: formatPercent(r.lastScorePercent), date: formatDay(r.dueAt) }) }})</span>
          </li>
        </ul>
      </UiCard>

      <!-- Story #150 : roadmap sans module = état vide illustré. -->
      <EmptyState v-if="!roadmap.steps?.length" test-id="roadmap-empty">{{ t('roadmap.empty') }}</EmptyState>
      <ol v-else class="step-path" data-test="steps" :aria-label="t('roadmap.journey')">
        <RoadmapStep v-for="step in roadmap.steps" :key="step.id" :step="step" :localization="roadmap.localization ?? null" />
      </ol>
    </template>
  </section>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import RoadmapStep from '../components/RoadmapStep.vue'
import EmptyState from '../components/EmptyState.vue'
import ContentFallbackNotice from '../components/ContentFallbackNotice.vue'
import { contentLang, watchContentLanguage } from '../contentLanguage'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import UiField from '../components/ui/UiField.vue'
import UiProgress from '../components/ui/UiProgress.vue'
import { formatDay, resumeRoute } from '../components/statuses'
import { quizMinCourses, quizUnlockedFor } from '../reviewQuizThemes'
import { useRoadmapStore } from '../stores/roadmap'
import { formatPercent, t, tn } from '../i18n'

const store = useRoadmapStore()
const roadmap = computed(() => store.roadmap)
const defaultId = computed(() => store.roadmaps.find((r) => r.defaultRoadmap)?.id ?? 'ai-engineer')
const isDefault = computed(() => !roadmap.value || roadmap.value.id === defaultId.value)
// Flashcards : compteur affiché dès qu'un cours de la roadmap est validé (son paquet n'est plus vide).
const showFlashcards = computed(() =>
  typeof roadmap.value?.flashcardsDue === 'number' && (roadmap.value.flashcardsDue > 0 || roadmap.value.progress.validatedCourses > 0))
const quizMin = computed(() => quizMinCourses(roadmap.value))
const quizUnlocked = computed(() => quizUnlockedFor(roadmap.value?.progress?.validatedCourses, quizMin.value))
// Cours à reprendre (story #25) : « Section 2 of 4 » (nombre de sections inconnu : « Section 2 »).
const resumeSection = computed(() => {
  const resume = roadmap.value?.resume
  if (!resume) return ''
  return resume.totalSections > 0
    ? t('roadmap.resume.section', { section: resume.section, total: resume.totalSections })
    : t('roadmap.resume.sectionOnly', { section: resume.section })
})
const heading = computed(() => (isDefault.value ? t('roadmap.defaultHeading') : roadmap.value.title))
// Positionnement de la roadmap affichée (paramètre omis pour la roadmap par défaut).
const placementRoute = computed(() =>
  isDefault.value ? { name: 'placement' } : { name: 'placement', query: { roadmap: roadmap.value.id } })

// 401 : traité par l'interception globale (installGuards) ; rien à faire ici.
async function reload() {
  await store.load()
}

// Story #126 : sélecteur de la charte (UiField `options`), plus de select natif.
const roadmapOptions = computed(() => store.roadmaps.map((r) => ({ value: r.id, label: r.title })))

async function choose(id) {
  store.select(id === defaultId.value ? null : id)
  await store.load()
}

// Rechargée à chaque affichage : le pourcentage reflète les derniers cours validés. La liste des roadmaps
// (sélecteur, affiché s'il y en a plusieurs) est demandée ensuite, une fois par session.
// Story #129 : langue changée => titres et descriptions des modules relus dans la nouvelle langue (progression et
// déblocage inchangés : seule la langue des textes diffère). La roadmap affichée reste visible pendant le rechargement.
watchContentLanguage(async () => {
  await store.load()
  if (store.roadmaps.length) await store.loadRoadmaps()
})

onMounted(async () => {
  await reload()
  if (store.roadmap && !store.roadmaps.length) await store.loadRoadmaps()
})
</script>
