<!-- Story #120 : résultat du positionnement sur la charte (badges de maîtrise). -->
<template>
  <div class="placement-result" data-test="placement-result">
    <p class="placement-kicker">{{ t('placementResult.kicker') }}</p>
    <h2 class="placement-level" data-test="placement-level" lang="en">{{ result.level.title }}</h2>
    <p data-test="placement-level-description" lang="en">{{ result.level.description }}</p>

    <p v-if="result.startingPoint" class="placement-start" data-test="placement-start">
      {{ t('placementResult.startWith') }}
      <RouterLink :to="{ name: 'course', params: { courseId: result.startingPoint.courseId } }" class="course-link">
        {{ result.startingPoint.courseTitle }}
      </RouterLink>
      <span class="placement-hint"> · {{ t('placementResult.step', { title: result.startingPoint.stepTitle }) }}</span>
    </p>
    <p v-else class="placement-start" data-test="placement-start">{{ t('placementResult.allValidated') }}</p>

    <p v-if="result.masteryThresholdPercent" class="placement-hint" data-test="placement-threshold">
      {{ t('placementResult.threshold', { threshold: formatPercent(result.masteryThresholdPercent) }) }}
    </p>
    <ul class="placement-domains" data-test="placement-domains">
      <li v-for="d in result.domains" :key="d.id" :data-test="`domain-${d.id}`">
        <span class="placement-domain-label" lang="en">{{ d.label }}</span>
        <UiBadge :tone="masteryTone(d.mastery)" :class="`badge--${masteryCss(d.mastery)}`" data-test="domain-mastery">
          {{ masteryLabel(d.mastery) }}
        </UiBadge>
        <span class="placement-hint" data-test="domain-score">
          {{ t('placementResult.score', { score: formatPercent(d.scorePercent), correct: d.correctAnswers, total: d.knowledgeQuestions }) }}
        </span>
      </li>
    </ul>

    <div v-if="result.placementValidatedCourses.length" data-test="placement-courses">
      <p class="placement-subtitle">
        {{ tn('placementResult.courses', result.placementValidatedCourses.length) }}
      </p>
      <ul class="placement-course-list">
        <li v-for="c in result.placementValidatedCourses" :key="c.id">{{ c.title }}</li>
      </ul>
    </div>
    <p v-else class="placement-hint" data-test="placement-no-course">{{ t('placementResult.noCourse') }}</p>

    <p class="placement-goal" data-test="placement-goal">
      <strong>{{ t('placementResult.goal') }}</strong> {{ result.goal.label }}. {{ result.goal.focus }}
    </p>
  </div>
</template>

<script setup>
import UiBadge from './ui/UiBadge.vue'
import { formatPercent, t, tn } from '../i18n'
import '../accountMessages'

defineProps({ result: { type: Object, required: true } })

const MASTERY_LABELS = { MASTERED: () => t('placementResult.mastered'), NONE: () => t('placementResult.toLearn') }
const MASTERY_CSS = { MASTERED: 'validated', NONE: 'locked' }

function masteryLabel(m) {
  return Object.hasOwn(MASTERY_LABELS, m) ? MASTERY_LABELS[m]() : m
}
function masteryTone(m) {
  return m === 'MASTERED' ? 'success' : 'neutral'
}
function masteryCss(m) {
  return MASTERY_CSS[m] ?? 'locked'
}
</script>
