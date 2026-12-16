<!--
  Story #249 : section « Tests cachés » de l'exercice de code d'un cours (administration) : chargée au clic ; ajout,
  modification, ordre (monter/descendre), suppression, puis enregistrement de la liste ENTIÈRE. Chaque test : nom
  technique, libellé EN | FR (LocalizedTextField, repli sur l'anglais), code Python en police à chasse fixe (jamais
  traduit). Erreurs du serveur par champ (`hiddenTests[i].champ`) sous le champ concerné.
-->
<template>
  <section class="admin-panel hidden-tests" data-test="hidden-tests-editor" :aria-labelledby="headingId">
    <h3 :id="headingId">{{ t('content.hiddenTests.title') }}</h3>
    <p class="muted">{{ t('content.hiddenTests.intro') }}</p>
    <UiButton v-if="!view && !absent" variant="secondary" :disabled="busy" data-test="hidden-tests-load" @click="load">{{ t('content.hiddenTests.load') }}</UiButton>
    <p v-if="absent" class="muted" data-test="hidden-tests-none">{{ t('content.hiddenTests.none') }}</p>
    <template v-if="view">
      <p data-test="hidden-tests-exercise">{{ t('content.hiddenTests.exercise', { title: view.title, id: view.exerciseId }) }}</p>
      <p class="muted" data-test="hidden-tests-visible">{{ t('content.hiddenTests.visible', { tests: view.tests.join(' | ') }) }}</p>
      <p class="muted" data-test="hidden-tests-count" :data-count="tests.length">
        {{ tn('content.hiddenTests.count', tests.length) }}
        <UiBadge v-if="frenchMissing" tone="warning" data-test="hidden-tests-fr-missing">{{ tn('content.hiddenTests.frMissing', frenchMissing) }}</UiBadge>
      </p>
      <p v-if="!tests.length" class="muted" data-test="hidden-tests-empty">{{ t('content.hiddenTests.empty') }}</p>
      <ol v-else class="hidden-tests-list">
        <li v-for="(test, i) in tests" :key="keys[i]" class="hidden-test" :data-test="`hidden-test-${i}`">
          <div class="hidden-test-head">
            <span class="hidden-test-number">{{ t('content.hiddenTests.number', { n: i + 1 }) }}</span>
            <div class="admin-actions">
              <UiButton variant="ghost" :disabled="busy || i === 0" :data-test="`hidden-test-${i}-up`"
                        :aria-label="t('content.hiddenTests.moveUpLabel', { n: i + 1 })" @click="move(i, -1)">{{ t('content.hiddenTests.moveUp') }}</UiButton>
              <UiButton variant="ghost" :disabled="busy || i === tests.length - 1" :data-test="`hidden-test-${i}-down`"
                        :aria-label="t('content.hiddenTests.moveDownLabel', { n: i + 1 })" @click="move(i, 1)">{{ t('content.hiddenTests.moveDown') }}</UiButton>
              <UiButton variant="danger" :disabled="busy" :data-test="`hidden-test-${i}-remove`"
                        :aria-label="t('content.hiddenTests.removeLabel', { n: i + 1 })" @click="remove(i)">{{ t('content.hiddenTests.remove') }}</UiButton>
            </div>
          </div>
          <UiField :model-value="test.name" :label="t('content.hiddenTests.name')" :hint="t('content.hiddenTests.nameHint')"
                   required :spellcheck="false" code :error="hiddenTestError(fieldErrors, i, 'name')"
                   :test-id="`hidden-test-${i}-name`" @update:model-value="edit(i, 'name', $event)" />
          <LocalizedTextField :label="t('content.hiddenTests.label')" :en="test.labelEn" :fr="test.labelFr" required
                              :error="hiddenTestError(fieldErrors, i, 'labelEn')" :fr-error="hiddenTestError(fieldErrors, i, 'labelFr')"
                              :test-id="`hidden-test-${i}-label`"
                              @update:en="edit(i, 'labelEn', $event)" @update:fr="edit(i, 'labelFr', $event)" />
          <UiField :model-value="test.code" class="admin-code-field" :label="t('content.hiddenTests.code')"
                   :hint="t('content.hiddenTests.codeHint')" required multiline :rows="6" :spellcheck="false" code lang="en"
                   :error="hiddenTestError(fieldErrors, i, 'code')" :test-id="`hidden-test-${i}-code`"
                   @update:model-value="edit(i, 'code', $event)" />
        </li>
      </ol>
      <UiAlert v-if="fieldErrors.hiddenTests" tone="error"><span data-test="hidden-tests-list-error">{{ fieldErrors.hiddenTests }}</span></UiAlert>
      <UiAlert v-if="saved" tone="success"><span data-test="hidden-tests-saved">{{ t('content.hiddenTests.saved') }}</span></UiAlert>
      <div class="admin-actions">
        <UiButton variant="secondary" :disabled="busy || tests.length >= view.maxHiddenTests" data-test="hidden-tests-add" @click="add">{{ t('content.hiddenTests.add') }}</UiButton>
        <UiButton :disabled="busy" data-test="hidden-tests-save" @click="save">{{ t('content.save') }}</UiButton>
      </div>
    </template>
    <UiAlert v-if="error" tone="error"><span data-test="hidden-tests-error">{{ error }}</span></UiAlert>
  </section>
</template>

<script setup>
import { computed, ref, useId } from 'vue'
import { getAdminHiddenTests, saveAdminHiddenTests } from '../services/adminContentApi'
import { adminErrorMessage } from './adminContent'
import {
  editableHiddenTests, emptyHiddenTest, hiddenTestError, hiddenTestsRequest, missingFrenchLabels, moveHiddenTest,
  removeHiddenTest, withHiddenTestField
} from './hiddenTests'
import { t, tn } from '../i18n'
import '../adminMessages'
import UiAlert from './ui/UiAlert.vue'
import UiBadge from './ui/UiBadge.vue'
import UiButton from './ui/UiButton.vue'
import UiField from './ui/UiField.vue'
import LocalizedTextField from './LocalizedTextField.vue'

const props = defineProps({
  courseId: { type: String, required: true }
})

const headingId = `hidden-tests-${useId()}`
const view = ref(null)
const absent = ref(false)
const tests = ref([])
// Clés stables des lignes (le focus et la saisie suivent le test déplacé).
const keys = ref([])
let nextKey = 0
const fieldErrors = ref({})
const error = ref('')
const saved = ref(false)
const busy = ref(false)

const frenchMissing = computed(() => missingFrenchLabels(tests.value))

function show(loaded) {
  view.value = loaded
  tests.value = editableHiddenTests(loaded.hiddenTests)
  keys.value = tests.value.map(() => nextKey++)
}

function changed() {
  saved.value = false
  // Les erreurs du serveur visent des positions : toute modification de la liste les rend caduques.
  fieldErrors.value = {}
}

function edit(index, field, value) {
  tests.value = withHiddenTestField(tests.value, index, field, value)
  saved.value = false
}

function add() {
  tests.value = [...tests.value, emptyHiddenTest()]
  keys.value = [...keys.value, nextKey++]
  changed()
}

function move(index, delta) {
  tests.value = moveHiddenTest(tests.value, index, delta)
  keys.value = moveHiddenTest(keys.value, index, delta)
  changed()
}

function remove(index) {
  tests.value = removeHiddenTest(tests.value, index)
  keys.value = removeHiddenTest(keys.value, index)
  changed()
}

async function load() {
  error.value = ''
  busy.value = true
  try {
    show(await getAdminHiddenTests(props.courseId))
  } catch (e) {
    if (e?.code === 'CODE_EXERCISE_NOT_FOUND') absent.value = true
    else error.value = adminErrorMessage(e)
  } finally {
    busy.value = false
  }
}

async function save() {
  error.value = ''
  saved.value = false
  fieldErrors.value = {}
  busy.value = true
  try {
    show(await saveAdminHiddenTests(props.courseId, hiddenTestsRequest(view.value.fingerprint, tests.value)))
    saved.value = true
  } catch (e) {
    fieldErrors.value = e?.fieldErrors ?? {}
    error.value = Object.keys(fieldErrors.value).length ? e.message : adminErrorMessage(e)
    if (e?.status === 409) {
      try {
        show(await getAdminHiddenTests(props.courseId))
      } catch {
        // l'erreur affichée reste celle de l'enregistrement
      }
    }
  } finally {
    busy.value = false
  }
}
</script>
