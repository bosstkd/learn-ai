<!-- Story #122 : profil sur la charte (UiCard, UiField, UiAlert, UiButton ; styles/screens/account.css). -->
<template>
  <section class="profile">
    <h1>{{ t('profile.title') }}</h1>
    <UiCard class="profile-card">
      <p><strong>{{ t('profile.email') }}</strong> <span data-test="profile-email">{{ auth.user?.email }}</span></p>
    </UiCard>

    <h2>{{ t('profile.placement') }}</h2>
    <p v-if="loading" data-test="loading">{{ t('profile.loading') }}</p>
    <UiAlert v-else-if="error" tone="error" data-test="profile-error">
      {{ error }}
      <template #actions>
        <UiButton variant="secondary" data-test="retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>
    <p v-else-if="!placements.length" data-test="no-questionnaire">{{ t('profile.noQuestionnaire') }}</p>
    <template v-else>
      <UiCard
        v-for="entry in placements"
        :key="entry.roadmapId"
        class="profile-card"
        :data-test="`placement-${entry.roadmapId}`"
      >
        <h3 class="profile-card-title" data-test="placement-roadmap-title">{{ entry.roadmapTitle }}</h3>
        <template v-if="entry.result">
          <PlacementResult :result="entry.result" />
          <p class="hint" data-test="placement-date">{{ t('profile.takenOn', { date: formatDay(entry.result.completedAt) }) }}</p>
          <RouterLink :to="placementLink(entry)" class="button-link" data-test="retake">{{ t('common.retakePlacement') }}</RouterLink>
        </template>
        <template v-else>
          <p data-test="no-placement">
            {{ t('profile.noPlacement') }}
          </p>
          <p v-if="entry.skippedAt" class="hint" data-test="placement-skipped">{{ t('profile.skippedOn', { date: formatDay(entry.skippedAt) }) }}</p>
          <RouterLink :to="placementLink(entry)" class="button-link" data-test="take">{{ t('profile.takePlacement') }}</RouterLink>
        </template>
      </UiCard>
    </template>

    <h2 id="reminders" data-test="reminders-title">{{ t('profile.reminders.title') }}</h2>
    <ReviewReminderSettings />

    <h2>{{ t('profile.security') }}</h2>
    <UiCard class="profile-card" data-test="password-section">
      <h3 class="profile-card-title">{{ t('profile.password.title') }}</h3>
      <p>{{ t('profile.password.intro') }}</p>
      <UiAlert v-if="passwordChanged" tone="success"><span data-test="password-changed">{{ t('profile.password.changed') }}</span></UiAlert>
      <UiAlert v-if="passwordError" tone="error"><span data-test="password-error">{{ passwordError }}</span></UiAlert>
      <form novalidate class="profile-form" data-test="password-form" @submit.prevent="changePassword">
        <UiField
          id="profile-current-password"
          v-model="password.current"
          :label="t('common.currentPassword')"
          type="password"
          autocomplete="current-password"
          :error="passwordErrors.currentPassword || ''"
          test-id="current-password"
        />
        <UiField
          id="profile-new-password"
          v-model="password.next"
          :label="t('common.newPassword')"
          type="password"
          autocomplete="new-password"
          :hint="t('common.passwordHint', { min: PASSWORD_MIN_LENGTH })"
          :error="passwordErrors.newPassword || ''"
          test-id="new-password"
        />
        <UiField
          id="profile-confirm-password"
          v-model="password.confirm"
          :label="t('common.confirmNewPassword')"
          type="password"
          autocomplete="new-password"
          :error="passwordErrors.confirmPassword || ''"
          test-id="confirm-password"
        />
        <UiButton type="submit" :disabled="changingPassword" data-test="change-password">
          {{ changingPassword ? t('common.saving') : t('profile.password.submit') }}
        </UiButton>
      </form>
    </UiCard>

    <UiCard class="profile-card" data-test="security">
      <p>
        {{ t('profile.logoutAll.intro') }}
      </p>
      <UiAlert v-if="logoutAllError" tone="error"><span data-test="logout-all-error">{{ logoutAllError }}</span></UiAlert>
      <UiButton variant="danger" data-test="logout-all" :disabled="signingOut" @click="logoutEverywhere">
        {{ t('profile.logoutAll.submit') }}
      </UiButton>
    </UiCard>
  </section>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import PlacementResult from '../components/PlacementResult.vue'
import ReviewReminderSettings from '../components/ReviewReminderSettings.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import UiField from '../components/ui/UiField.vue'
import { formatDay } from '../components/statuses'
import * as api from '../services/api'
import { useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'
import { t } from '../i18n'
import '../accessMessages'
import '../accountMessages'
import { PASSWORD_MIN_LENGTH, validatePassword } from '../validation'

const auth = useAuthStore()
const roadmap = useRoadmapStore()
const router = useRouter()
const placements = ref([])
const loading = ref(false)
const error = ref(null)
const signingOut = ref(false)
const logoutAllError = ref(null)
const password = reactive({ current: '', next: '', confirm: '' })
const passwordErrors = reactive({ currentPassword: null, newPassword: null, confirmPassword: null })
const passwordError = ref(null)
const passwordChanged = ref(false)
const changingPassword = ref(false)

function validatePasswordForm() {
  passwordErrors.currentPassword = password.current ? null : t('validation.currentPasswordRequired')
  passwordErrors.newPassword = validatePassword(password.next)
  if (!passwordErrors.newPassword && password.next === password.current) {
    passwordErrors.newPassword = t('errors.AUTH_PASSWORD_UNCHANGED')
  }
  passwordErrors.confirmPassword = password.confirm === password.next ? null : t('validation.passwordsDiffer')
  return !Object.values(passwordErrors).some(Boolean)
}

/**
 * Changement volontaire : même endpoint que le changement imposé à la connexion. Le serveur ferme toutes les
 * sessions puis en ouvre une nouvelle pour cet appareil (le store la reprend).
 */
async function changePassword() {
  passwordError.value = null
  passwordChanged.value = false
  if (!validatePasswordForm()) return
  changingPassword.value = true
  try {
    await auth.changePassword(auth.user.email, password.current, password.next)
    password.current = ''
    password.next = ''
    password.confirm = ''
    passwordChanged.value = true
  } catch (e) {
    if (e.fieldErrors?.newPassword) passwordErrors.newPassword = e.fieldErrors.newPassword
    else passwordError.value = e.message
    password.current = ''
  } finally {
    changingPassword.value = false
  }
}

async function logoutEverywhere() {
  signingOut.value = true
  logoutAllError.value = null
  try {
    await auth.logoutEverywhere()
    roadmap.clear()
    await router.push({ name: 'login' })
  } catch (e) {
    logoutAllError.value = t('profile.logoutAll.error', { message: e.message })
  } finally {
    signingOut.value = false
  }
}

/** Questionnaire de la roadmap de cette carte (paramètre ?roadmap= hors roadmap par défaut, comme RoadmapView). */
function placementLink(entry) {
  return entry.defaultRoadmap
    ? { name: 'placement' }
    : { name: 'placement', query: { roadmap: entry.roadmapId } }
}

/** Positionnements de toutes les roadmaps qui ont un questionnaire (roadmap par défaut d'abord). */
async function load() {
  loading.value = true
  error.value = null
  try {
    placements.value = await api.getPlacements()
  } catch (e) {
    // 401 : traité par l'interception globale (installGuards).
    if (e.status === 401) {
      placements.value = []
    } else {
      error.value = e.message
    }
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
