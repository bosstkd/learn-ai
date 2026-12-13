<!--
  Story #32 : préférences de rappel de révision dans le profil (activer/désactiver, heure locale d'envoi).
  GET /api/me/review-reminders au montage, PUT à l'enregistrement. Le serveur envoie au plus un email par jour,
  jamais un jour déjà révisé, à partir de l'heure choisie dans le fuseau de l'apprenant (affiché).
-->
<template>
  <UiCard class="profile-card" data-test="reminders-section">
    <p>{{ t('profile.reminders.intro') }}</p>
    <p v-if="loading" data-test="reminders-loading">{{ t('profile.reminders.loading') }}</p>
    <UiAlert v-else-if="loadError" tone="error">
      <span data-test="reminders-error">{{ loadError }}</span>
      <template #actions>
        <UiButton variant="secondary" data-test="reminders-retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>
    <form v-else novalidate class="profile-form" data-test="reminders-form" @submit.prevent="save">
      <label class="profile-checkbox">
        <input v-model="form.enabled" type="checkbox" data-test="reminders-enabled" @change="saved = false">
        <span>{{ t('profile.reminders.enabled') }}</span>
      </label>
      <UiField
        id="profile-reminder-hour"
        v-model="form.hour"
        :label="t('profile.reminders.hour')"
        :options="hourOptions"
        :hint="t('profile.reminders.hourHint', { zone: timeZone })"
        :disabled="!form.enabled"
        test-id="reminders-hour"
        @change="saved = false"
      />
      <p v-if="lastSentDay" class="hint" data-test="reminders-last-sent">
        {{ t('profile.reminders.lastSent', { date: formatCalendarDay(lastSentDay) }) }}
      </p>
      <UiAlert v-if="saved" tone="success"><span data-test="reminders-saved">{{ t('profile.reminders.saved') }}</span></UiAlert>
      <UiAlert v-if="saveError" tone="error"><span data-test="reminders-save-error">{{ saveError }}</span></UiAlert>
      <UiButton type="submit" :disabled="saving" data-test="reminders-save">
        {{ saving ? t('common.saving') : t('profile.reminders.save') }}
      </UiButton>
    </form>
  </UiCard>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import UiAlert from './ui/UiAlert.vue'
import UiButton from './ui/UiButton.vue'
import UiCard from './ui/UiCard.vue'
import UiField from './ui/UiField.vue'
import * as api from '../services/api'
import { formatCalendarDay, t } from '../i18n'
import '../accountMessages'

/** Heures 0..23 affichées « 07:00 » (valeur = chaîne, convertie à l'envoi). */
const hourOptions = Array.from({ length: 24 }, (_, h) => ({ value: String(h), label: `${String(h).padStart(2, '0')}:00` }))

const loading = ref(true)
const loadError = ref(null)
const saving = ref(false)
const saved = ref(false)
const saveError = ref(null)
const timeZone = ref('')
const lastSentDay = ref(null)
const form = reactive({ enabled: false, hour: '18' })

function apply(settings) {
  form.enabled = !!settings.enabled
  form.hour = String(settings.hour ?? 18)
  timeZone.value = settings.timeZone || ''
  lastSentDay.value = settings.lastSentDay || null
}

async function load() {
  loading.value = true
  loadError.value = null
  try {
    apply(await api.getReviewReminders())
  } catch (e) {
    // 401 : traité par l'interception globale (installGuards).
    if (e.status !== 401) loadError.value = t('profile.reminders.error', { message: e.message })
  } finally {
    loading.value = false
  }
}

async function save() {
  saving.value = true
  saved.value = false
  saveError.value = null
  try {
    apply(await api.saveReviewReminders(form.enabled, Number(form.hour)))
    saved.value = true
  } catch (e) {
    if (e.status !== 401) saveError.value = t('profile.reminders.saveError', { message: e.message })
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>
