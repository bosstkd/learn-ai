<template>
  <!-- Page récapitulative d'un cours (story #26) : les points clés de toutes ses sections. Charte : story #120. -->
  <section class="course-page takeaways-page">
    <RouterLink :to="{ name: 'course', params: { courseId: route.params.courseId } }" class="back-link" data-test="back-to-course">← {{ t('takeaways.backToCourse') }}</RouterLink>

    <p v-if="loading" data-test="loading">{{ t('takeaways.loading') }}</p>

    <UiAlert v-else-if="error" tone="error" :title="error.message" data-test="takeaways-error">
      <template v-if="error.status === 403">
        <p>{{ t('common.validateFirst') }}</p>
        <ul data-test="course-prerequisites">
          <li v-for="p in error.missingPrerequisites" :key="prerequisiteKey(p)" :data-test="`missing-${prerequisiteKey(p)}`">{{ prerequisiteLabel(p) }}</li>
        </ul>
      </template>
      <template v-if="error.status !== 403 && error.status !== 404" #actions>
        <UiButton variant="secondary" data-test="retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>

    <template v-else-if="course">
      <header class="course-header" data-test="takeaways-header">
        <p class="course-step" :lang="contentLang(course.localization, `step:${course.stepId}.title`)">{{ course.stepTitle }}</p>
        <div class="course-title-row">
          <h1 class="ui-gradient-title" data-test="takeaways-heading">{{ t('takeaways.heading', { course: course.title }) }}</h1>
          <EnglishContentBadge :localization="course.localization" :scope="[`course:${course.id}`]" />
        </div>
        <p class="course-hint">{{ t('takeaways.intro') }}</p>
      </header>

      <!-- Story #41 : résumé de la leçon en tête du récapitulatif. -->
      <LessonSummary :points="course.lessonSummary ?? []" heading-id="lesson-summary-recap" :localization="course.localization" :field="`course:${course.id}.lessonSummary`" />

      <EmptyState v-if="!sections.length" test-id="takeaways-empty">{{ t('takeaways.empty') }}</EmptyState>

      <template v-else>
        <article v-for="s in sections" :key="s.order" class="takeaways-section" :data-test="`takeaways-section-${s.order}`">
          <h2 class="takeaways-section-title">
            <RouterLink :to="{ name: 'course', params: { courseId: course.id }, query: { section: String(s.order) } }" :data-test="`takeaways-open-${s.order}`">
              {{ t('takeaways.sectionTitle', { index: s.order, title: s.title }) }}
            </RouterLink>
          </h2>
          <ContentFallbackNotice :localization="course.localization" :field="`course:${course.id}.section:${s.order}.title`" />
          <KeyTakeaways :points="s.keyTakeaways" :heading-id="`takeaways-${s.order}`" :localization="course.localization" :field="`course:${course.id}.section:${s.order}.keyTakeaways`" />
        </article>

        <div class="course-end" data-test="takeaways-end">
          <RouterLink v-if="examOpen" :to="{ name: 'exam', params: { courseId: course.id } }" class="exam-link" data-test="take-exam">
            {{ course.status === 'VALIDATED' ? t('course.retakeExam') : t('course.takeExam') }} →
          </RouterLink>
          <p v-else class="course-hint exam-locked" data-test="exam-locked">
            {{ t('course.examLocked', { read: readCount, total: allSections.length }) }}
          </p>
        </div>
      </template>
    </template>
  </section>
</template>

<script setup>
import EmptyState from '../components/EmptyState.vue'
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import KeyTakeaways from '../components/KeyTakeaways.vue'
import LessonSummary from '../components/LessonSummary.vue'
import EnglishContentBadge from '../components/EnglishContentBadge.vue'
import ContentFallbackNotice from '../components/ContentFallbackNotice.vue'
import { contentLang, watchContentLanguage } from '../contentLanguage'
import * as api from '../services/api'
import { prerequisiteKey, prerequisiteLabel, sectionsWithTakeaways } from '../components/statuses'
import { t } from '../i18n'
import '../learningMessages'

const route = useRoute()
const course = ref(null)
const loading = ref(false)
const error = ref(null)

const allSections = computed(() => course.value?.sections ?? [])
const sections = computed(() => sectionsWithTakeaways(course.value))
// Récapitulatif léger (GET /api/courses/:id/takeaways) : titres et points clés, sans le Markdown des sections.
// Même règle que la page du cours : l'examen exige d'avoir lu toutes les sections (sauf cours validé). Consulter
// le récapitulatif ne marque aucune section comme lue.
const readCount = computed(() => {
  const read = new Set(course.value?.readSections ?? [])
  return allSections.value.filter((s) => read.has(s.order)).length
})
const examOpen = computed(() => course.value?.status === 'VALIDATED' || readCount.value === allSections.value.length)

async function load() {
  loading.value = true
  error.value = null
  course.value = null
  try {
    course.value = await api.getCourseTakeaways(route.params.courseId)
  } catch (e) {
    // 401 : l'interception globale (installGuards) ferme la session et renvoie à la connexion.
    if (e.status !== 401) error.value = e
  } finally {
    loading.value = false
  }
}

watch(() => route.params.courseId, (id) => id && load(), { immediate: true })

// Story #129 : langue changée => points clés relus dans la nouvelle langue, sans écran de chargement (échec : texte
// précédent conservé). Rien n'est enregistré.
watchContentLanguage(async () => {
  const id = course.value?.id
  if (!id || loading.value) return
  try {
    const fresh = await api.getCourseTakeaways(id)
    if (course.value?.id === id) course.value = fresh
  } catch {
    // texte précédent conservé
  }
})
</script>
