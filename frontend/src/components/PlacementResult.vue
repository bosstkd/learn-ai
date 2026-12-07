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
      <span class="hint"> · {{ t('placementResult.step', { title: result.startingPoint.stepTitle }) }}</span>
    </p>
    <p v-else class="placement-start" data-test="placement-start">{{ t('placementResult.allValidated') }}</p>

    <p v-if="result.masteryThresholdPercent" class="hint" data-test="placement-threshold">
      {{ t('placementResult.threshold', { threshold: formatPercent(result.masteryThresholdPercent) }) }}
    </p>
    <ul class="placement-domains" data-test="placement-domains">
      <li v-for="d in result.domains" :key="d.id" :data-test="`domain-${d.id}`">
        <span class="placement-domain-label" lang="en">{{ d.label }}</span>
        <span class="badge badge--small" :class="`badge--${masteryCss(d.mastery)}`" data-test="domain-mastery">
          {{ masteryLabel(d.mastery) }}
        </span>
        <span class="hint" data-test="domain-score">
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
    <p v-else class="hint" data-test="placement-no-course">{{ t('placementResult.noCourse') }}</p>

    <p class="placement-goal" data-test="placement-goal">
      <strong>{{ t('placementResult.goal') }}</strong> {{ result.goal.label }}. {{ result.goal.focus }}
    </p>
  </div>
</template>

<script setup>
import { formatPercent, t, tn } from '../i18n'
import '../accountMessages'

defineProps({ result: { type: Object, required: true } })

const MASTERY_LABELS = { MASTERED: () => t('placementResult.mastered'), NONE: () => t('placementResult.toLearn') }
const MASTERY_CSS = { MASTERED: 'validated', NONE: 'locked' }

function masteryLabel(m) {
  return Object.hasOwn(MASTERY_LABELS, m) ? MASTERY_LABELS[m]() : m
}
function masteryCss(m) {
  return MASTERY_CSS[m] ?? 'locked'
}
</script>
