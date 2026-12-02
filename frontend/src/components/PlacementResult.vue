<template>
  <div class="placement-result" data-test="placement-result">
    <p class="placement-kicker">Your starting level</p>
    <h2 class="placement-level" data-test="placement-level">{{ result.level.title }}</h2>
    <p data-test="placement-level-description">{{ result.level.description }}</p>

    <p v-if="result.startingPoint" class="placement-start" data-test="placement-start">
      Start with
      <RouterLink :to="{ name: 'course', params: { courseId: result.startingPoint.courseId } }" class="course-link">
        {{ result.startingPoint.courseTitle }}
      </RouterLink>
      <span class="hint"> · Step {{ result.startingPoint.stepTitle }}</span>
    </p>
    <p v-else class="placement-start" data-test="placement-start">Every course of the roadmap is already validated.</p>

    <p v-if="result.masteryThresholdPercent" class="hint" data-test="placement-threshold">
      A module is validated when you score {{ result.masteryThresholdPercent }}% or more on its theme.
    </p>
    <ul class="placement-domains" data-test="placement-domains">
      <li v-for="d in result.domains" :key="d.id" :data-test="`domain-${d.id}`">
        <span class="placement-domain-label">{{ d.label }}</span>
        <span class="badge badge--small" :class="`badge--${masteryCss(d.mastery)}`" data-test="domain-mastery">
          {{ masteryLabel(d.mastery) }}
        </span>
        <span class="hint" data-test="domain-score">
          {{ d.scorePercent }}% ({{ d.correctAnswers }} / {{ d.knowledgeQuestions }} correct answers)
        </span>
      </li>
    </ul>

    <div v-if="result.placementValidatedCourses.length" data-test="placement-courses">
      <p class="placement-subtitle">
        {{ result.placementValidatedCourses.length }} course(s) marked “Validated by placement” — they stay open
        whenever you want to review them:
      </p>
      <ul class="placement-course-list">
        <li v-for="c in result.placementValidatedCourses" :key="c.id">{{ c.title }}</li>
      </ul>
    </div>
    <p v-else class="hint" data-test="placement-no-course">No course was validated by placement.</p>

    <p class="placement-goal" data-test="placement-goal">
      <strong>Your goal:</strong> {{ result.goal.label }}. {{ result.goal.focus }}
    </p>
  </div>
</template>

<script setup>
defineProps({ result: { type: Object, required: true } })

// PARTIAL : uniquement dans les résultats enregistrés avant le seuil de score.
const MASTERY_LABELS = { MASTERED: 'Mastered', PARTIAL: 'Partly known', NONE: 'To learn' }
const MASTERY_CSS = { MASTERED: 'validated', PARTIAL: 'in-progress', NONE: 'locked' }

function masteryLabel(m) {
  return MASTERY_LABELS[m] ?? m
}
function masteryCss(m) {
  return MASTERY_CSS[m] ?? 'locked'
}
</script>
