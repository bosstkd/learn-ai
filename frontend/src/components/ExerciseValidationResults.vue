<!--
  Story #251 : résultat de « Validate » (tests cachés d'un exercice) test par test : libellé dans la langue de
  l'apprenant (repli anglais signalé par ContentFallbackNotice), statut réussi/échoué porté par une ICÔNE et un TEXTE
  (CorrectionMark, charte v2 #151, jamais la couleur seule), type d'erreur générique (assertion, exception, délai…).
  Bilan, réussite enregistrée (cours validé, modules débloqués). Aucun code, nom technique ni valeur attendue.
-->
<template>
  <div
    class="exercise-validation"
    :class="`exercise-validation--${result.status === 'PASSED' ? 'passed' : 'failed'}`"
    role="status"
    data-test="validation-result"
    :data-status="result.status"
    :data-passed="String(result.passedTests)"
    :data-total="String(result.total)"
  >
    <p class="exercise-validation-summary" data-test="validation-summary">
      <CorrectionMark :correct="result.status === 'PASSED'">{{ summaryText(result) }}</CorrectionMark>
    </p>
    <ContentFallbackNotice :localization="localization" :field="`exercise:${courseId}.hiddenTests`" />
    <ol class="exercise-validation-tests" data-test="validation-tests">
      <li
        v-for="(test, i) in result.tests"
        :key="test.index"
        class="exercise-validation-test"
        :class="isPassed(test) ? 'exercise-validation-test--passed' : 'exercise-validation-test--failed'"
        :data-test="`validation-test-${i}`"
        :data-passed="String(isPassed(test))"
      >
        <span class="exercise-validation-test-status" :data-test="`validation-test-status-${i}`">
          <CorrectionMark :correct="isPassed(test)">{{ isPassed(test) ? t('exercise.validation.passed') : t('exercise.validation.failed') }}</CorrectionMark>
        </span>
        <span class="exercise-validation-test-label" :lang="contentLang(localization, testLabelField(courseId, i))" :data-test="`validation-test-label-${i}`">{{ test.label }}</span>
        <span v-if="!isPassed(test)" class="exercise-validation-test-error" :data-test="`validation-test-error-${i}`">{{ errorText(test.error) }}</span>
      </li>
    </ol>
    <p v-if="result.recorded" class="exercise-validation-recorded" data-test="validation-recorded">{{ t('exercise.validation.recorded') }}</p>
    <p v-else-if="result.status === 'PASSED'" class="exercise-validation-recorded" data-test="validation-already-recorded">{{ t('exercise.validation.alreadyRecorded') }}</p>
    <div v-if="result.unlockedSteps?.length" data-test="validation-unlocked">
      <p>{{ t('exercise.validation.unlocked') }}</p>
      <ul>
        <li v-for="step in result.unlockedSteps" :key="step.id" :data-test="`validation-unlocked-${step.id}`">{{ step.title }}</li>
      </ul>
    </div>
  </div>
</template>

<script setup>
import { t } from '../i18n'
import '../examMessages'
import { contentLang } from '../contentLanguage'
import { isPassed, summaryKey, testErrorKey, testLabelField } from '../exerciseValidation'
import ContentFallbackNotice from './ContentFallbackNotice.vue'
import CorrectionMark from './CorrectionMark.vue'

defineProps({
  result: { type: Object, required: true },
  courseId: { type: String, required: true },
  // rapport `localization` de la réponse (libellés servis en repli anglais)
  localization: { type: Object, default: null },
})

// Clés LITTÉRALES (tests/i18n.test.js) : summaryKey/testErrorKey ramènent tout statut inconnu à INTERRUPTED.
function summaryText(result) {
  const params = { passed: result.passedTests, total: result.total, seconds: result.timeoutSeconds }
  switch (summaryKey(result)) {
    case 'exercise.validation.summary.PASSED': return t('exercise.validation.summary.PASSED', params)
    case 'exercise.validation.summary.FAILED': return t('exercise.validation.summary.FAILED', params)
    case 'exercise.validation.summary.SYNTAX_ERROR': return t('exercise.validation.summary.SYNTAX_ERROR', params)
    case 'exercise.validation.summary.LOAD_ERROR': return t('exercise.validation.summary.LOAD_ERROR', params)
    case 'exercise.validation.summary.TIMEOUT': return t('exercise.validation.summary.TIMEOUT', params)
    case 'exercise.validation.summary.MEMORY_LIMIT': return t('exercise.validation.summary.MEMORY_LIMIT', params)
    default: return t('exercise.validation.summary.INTERRUPTED', params)
  }
}

function errorText(error) {
  switch (testErrorKey(error)) {
    case 'exercise.validation.error.ASSERTION': return t('exercise.validation.error.ASSERTION')
    case 'exercise.validation.error.EXCEPTION': return t('exercise.validation.error.EXCEPTION')
    case 'exercise.validation.error.TIMEOUT': return t('exercise.validation.error.TIMEOUT')
    case 'exercise.validation.error.MEMORY_LIMIT': return t('exercise.validation.error.MEMORY_LIMIT')
    case 'exercise.validation.error.SYNTAX_ERROR': return t('exercise.validation.error.SYNTAX_ERROR')
    default: return t('exercise.validation.error.INTERRUPTED')
  }
}
</script>
