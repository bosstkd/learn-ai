<template>
  <section v-if="attempts.length" class="exam-attempt-history" data-test="exam-attempt-list">
    <h2 class="exam-attempt-history__title">{{ t('exam.historyTitle') }}</h2>
    <ol class="exam-attempt-history__list">
      <li
        v-for="(a, i) in attempts"
        :key="`${a.attemptedAt}-${i}`"
        :class="a.passed ? 'exam-attempt--passed' : 'exam-attempt--failed'"
        :data-test="`attempt-${i}`"
      >
        <time :datetime="a.attemptedAt" data-test="attempt-date">{{ formatDateTime(a.attemptedAt) }}</time>
        <span data-test="attempt-score">{{ t('exam.attemptScore', { score: formatPercent(a.scorePercent), correct: a.correct, total: a.total }) }}</span>
        <span class="hint" data-test="attempt-outcome">{{ a.passed ? t('exam.attemptPassed') : t('exam.attemptFailed') }}</span>
      </li>
    </ol>
  </section>
</template>

<script setup>
// Historique des tentatives d'un examen (story #23) : date et score des dernières tentatives (`history.recent`
// renvoyé par l'API, de la plus récente à la plus ancienne).
import { computed } from 'vue'
import { formatDateTime } from './statuses'
import { formatPercent, t } from '../i18n'
import '../examMessages'

const props = defineProps({ history: { type: Object, default: null } })
const attempts = computed(() => props.history?.recent ?? [])
</script>
