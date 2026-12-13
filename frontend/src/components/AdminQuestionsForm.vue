<!--
  Story #131 : questions d'examen ou de rappel saisies dans les deux langues. Par question : identifiant, type,
  bonne réponse, section et identifiants des options saisis UNE seule fois ; énoncé, libellés des options,
  explication et réponses acceptées (une par ligne) en anglais et en français côte à côte (LocalizedTextField).
  Le code (blocs ```) reste identique dans les deux langues : le serveur refuse une variante qui le change.
  data-test : `<prefix>-question-<i>`, `<prefix>-q<i>-id|correct|section|prompt|explanation|accepted|option-<o>`
  (+ `-fr` pour le français), `<prefix>-questions-missing` (nombre de textes français absents).
-->
<template>
  <div class="admin-questions" :data-test="`${prefix}-questions`">
    <p class="muted" :data-test="`${prefix}-questions-missing`" :data-count="missing">
      {{ missing ? tn('content.missingFrench', missing) : t('content.translated') }}
    </p>
    <fieldset v-for="(q, i) in questions" :key="i" class="admin-question" :data-test="`${prefix}-question-${i}`">
      <legend>{{ t('content.questions.heading', { n: i + 1, id: q.id || '?' }) }}</legend>
      <div class="admin-question-common">
        <UiField :model-value="q.id || ''" :label="t('content.questions.id')" code :spellcheck="false" :test-id="`${prefix}-q${i}-id`"
                 @update:model-value="common(i, 'id', $event)" />
        <p class="admin-question-type" :data-test="`${prefix}-q${i}-type`">{{ typeLabel(q) }}</p>
        <UiField v-if="questionType(q) !== 'SHORT_ANSWER'" :model-value="q.correctOptionId || ''" :label="t('content.questions.correct')"
                 :options="correctChoices(q)" :test-id="`${prefix}-q${i}-correct`" @update:model-value="common(i, 'correctOptionId', $event)" />
        <UiField :model-value="q.section ?? ''" type="number" :label="t('content.questions.section')" :test-id="`${prefix}-q${i}-section`"
                 @update:model-value="common(i, 'section', $event)" />
      </div>
      <LocalizedTextField :label="t('content.questions.prompt')" multiline :rows="2" :en="questionText(q, 'prompt', 'en')"
                          :fr="questionText(q, 'prompt', 'fr')" :test-id="`${prefix}-q${i}-prompt`"
                          @update:en="text(i, 'prompt', 'en', $event)" @update:fr="text(i, 'prompt', 'fr', $event)" />
      <template v-if="questionType(q) === 'CHOICE'">
        <LocalizedTextField v-for="o in q.options || []" :key="o.id" :label="t('content.questions.option', { id: o.id })"
                            :en="optionLabel(q, o.id, 'en')" :fr="optionLabel(q, o.id, 'fr')" :test-id="`${prefix}-q${i}-option-${o.id}`"
                            @update:en="option(i, o.id, 'en', $event)" @update:fr="option(i, o.id, 'fr', $event)" />
      </template>
      <LocalizedTextField v-if="questionType(q) === 'SHORT_ANSWER'" :label="t('content.questions.accepted')"
                          :hint="t('content.questions.acceptedHint')" multiline :rows="3"
                          :en="acceptedAnswersText(q, 'en')" :fr="acceptedAnswersText(q, 'fr')" :test-id="`${prefix}-q${i}-accepted`"
                          @update:en="accepted(i, 'en', $event)" @update:fr="accepted(i, 'fr', $event)" />
      <LocalizedTextField :label="t('content.questions.explanation')" multiline :rows="2" :en="questionText(q, 'explanation', 'en')"
                          :fr="questionText(q, 'explanation', 'fr')" :test-id="`${prefix}-q${i}-explanation`"
                          @update:en="text(i, 'explanation', 'en', $event)" @update:fr="text(i, 'explanation', 'fr', $event)" />
    </fieldset>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { t, tn } from '../i18n'
import '../adminMessages'
import LocalizedTextField from './LocalizedTextField.vue'
import UiField from './ui/UiField.vue'
import {
  acceptedAnswersText, missingFrenchCount, optionLabel, questionText, questionType, withAcceptedAnswers, withCommonField,
  withOptionLabel, withText
} from './adminQuestions'

const props = defineProps({
  questions: { type: Array, required: true },
  prefix: { type: String, required: true }
})
const emit = defineEmits(['update:questions'])

const missing = computed(() => missingFrenchCount(props.questions))

const TYPES = {
  CHOICE: () => t('content.questions.typeChoice'),
  TRUE_FALSE: () => t('content.questions.typeTrueFalse'),
  SHORT_ANSWER: () => t('content.questions.typeShort')
}
const typeLabel = (q) => (TYPES[questionType(q)] || TYPES.CHOICE)()

function correctChoices(q) {
  if (questionType(q) === 'TRUE_FALSE') {
    return [{ value: 'true', label: t('content.questions.true') }, { value: 'false', label: t('content.questions.false') }]
  }
  return (q.options || []).map((o) => ({ value: o.id, label: o.id }))
}

const text = (i, field, lang, value) => emit('update:questions', withText(props.questions, i, field, lang, value))
const option = (i, id, lang, value) => emit('update:questions', withOptionLabel(props.questions, i, id, lang, value))
const accepted = (i, lang, value) => emit('update:questions', withAcceptedAnswers(props.questions, i, lang, value))
const common = (i, name, value) => emit('update:questions', withCommonField(props.questions, i, name, value))
</script>

<style>
.admin-questions { display: grid; gap: var(--space-3); margin: var(--space-3) 0; }
.admin-question { display: grid; gap: var(--space-3); min-width: 0; margin: 0; padding: var(--space-3); border: var(--border-width-thin) solid var(--color-border-strong); border-radius: var(--radius-sm); }
.admin-question > legend { padding: 0 var(--space-1); font-weight: var(--font-weight-semibold); overflow-wrap: anywhere; }
.admin-question-common { display: grid; grid-template-columns: repeat(auto-fit, minmax(var(--size-label-min), 1fr)); gap: var(--space-3); align-items: end; }
.admin-question-common .ui-field { margin-bottom: 0; }
.admin-question-type { margin: 0; color: var(--color-text-muted); }
</style>
