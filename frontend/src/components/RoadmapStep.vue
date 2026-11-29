<template>
  <li class="step" :class="`step--${cssStatus}`" :data-test="`step-${step.id}`" :data-status="step.status">
    <div class="step-marker" aria-hidden="true">{{ step.status === 'VALIDATED' ? '✓' : step.order }}</div>
    <article class="step-body">
      <header class="step-header">
        <h2 class="step-title" data-test="step-title">Step {{ step.order }} · {{ step.title }}</h2>
        <span class="badge" :class="`badge--${cssStatus}`" data-test="step-status">{{ statusLabel(step.status) }}</span>
      </header>
      <p class="step-description" data-test="step-description">{{ step.description }}</p>
      <p class="step-progress" data-test="step-progress">
        {{ step.progress.validatedCourses }} / {{ step.progress.totalCourses }} courses validated
      </p>
      <ol class="course-list">
        <li
          v-for="course in step.courses"
          :key="course.id"
          class="course"
          :class="`course--${css(course.status)}`"
          :data-test="`course-${course.id}`"
          :data-status="course.status"
        >
          <div class="course-text">
            <span class="course-title" data-test="course-title">{{ course.title }}</span>
            <span class="course-summary">{{ course.summary }}</span>
          </div>
          <span class="course-meta">
            <span class="course-duration">{{ course.durationMinutes }} min</span>
            <span class="badge badge--small" :class="`badge--${css(course.status)}`" data-test="course-status">
              {{ statusLabel(course.status) }}
            </span>
          </span>
        </li>
      </ol>
    </article>
  </li>
</template>

<script setup>
import { computed } from 'vue'
import { statusLabel } from './statuses'

const props = defineProps({ step: { type: Object, required: true } })

function css(status) {
  return String(status).toLowerCase().replace('_', '-')
}

const cssStatus = computed(() => css(props.step.status))
</script>
