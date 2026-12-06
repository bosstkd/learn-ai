<template>
  <section class="profile">
    <h1>{{ t('profile.title') }}</h1>
    <div class="placement-card">
      <p><strong>{{ t('profile.email') }}</strong> <span data-test="profile-email">{{ auth.user?.email }}</span></p>
    </div>

    <h2>{{ t('profile.placement') }}</h2>
    <p v-if="loading" data-test="loading">{{ t('profile.loading') }}</p>
    <div v-else-if="error" class="alert" role="alert" data-test="profile-error">
      {{ error }}
      <button type="button" class="retry-button" data-test="retry" @click="load">{{ t('common.retry') }}</button>
    </div>
    <p v-else-if="!placements.length" data-test="no-questionnaire">{{ t('profile.noQuestionnaire') }}</p>
    <template v-else>
      <div
        v-for="entry in placements"
        :key="entry.roadmapId"
        class="placement-card"
        :data-test="`placement-${entry.roadmapId}`"
      >
        <h3 data-test="placement-roadmap-title">{{ entry.roadmapTitle }}</h3>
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
      </div>
    </template>

    <h2>{{ t('profile.security') }}</h2>
    <div class="placement-card" data-test="password-section">
      <h3>{{ t('profile.password.title') }}</h3>
      <p>{{ t('profile.password.intro') }}</p>
      <p v-if="passwordChanged" class="notice" role="status" data-test="password-changed">{{ t('profile.password.changed') }}</p>
      <div v-if="passwordError" class="alert" role="alert" data-test="password-error">{{ passwordError }}</div>
      <form novalidate data-test="password-form" @submit.prevent="changePassword">
        <div class="field">
          <label for="profile-current-password">{{ t('common.currentPassword') }}</label>
          <input id="profile-current-password" v-model="password.current" type="password" autocomplete="current-password" data-test="current-password" />
          <span v-if="passwordErrors.currentPassword" class="error" data-test="current-password-error">{{ passwordErrors.currentPassword }}</span>
        </div>
        <div class="field">
          <label for="profile-new-password">{{ t('common.newPassword') }}</label>
          <input id="profile-new-password" v-model="password.next" type="password" autocomplete="new-password" aria-describedby="profile-new-password-hint" data-test="new-password" />
          <span id="profile-new-password-hint" class="hint">{{ t('common.passwordHint', { min: PASSWORD_MIN_LENGTH }) }}</span>
          <span v-if="passwordErrors.newPassword" class="error" data-test="new-password-error">{{ passwordErrors.newPassword }}</span>
        </div>
        <div class="field">
          <label for="profile-confirm-password">{{ t('common.confirmNewPassword') }}</label>
          <input id="profile-confirm-password" v-model="password.confirm" type="password" autocomplete="new-password" data-test="confirm-password" />
          <span v-if="passwordErrors.confirmPassword" class="error" data-test="confirm-password-error">{{ passwordErrors.confirmPassword }}</span>
        </div>
        <button type="submit" :disabled="changingPassword" data-test="change-password">
          {{ changingPassword ? t('common.saving') : t('profile.password.submit') }}
        </button>
      </form>
    </div>

    <div class="placement-card" data-test="security">
      <p>
        {{ t('profile.logoutAll.intro') }}
      </p>
      <p v-if="logoutAllError" class="alert" role="alert" data-test="logout-all-error">{{ logoutAllError }}</p>
      <button type="button" class="retry-button" data-test="logout-all" :disabled="signingOut" @click="logoutEverywhere">
        {{ t('profile.logoutAll.submit') }}
      </button>
    </div>
  </section>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import PlacementResult from '../components/PlacementResult.vue'
import { formatDay } from '../components/statuses'
import * as api from '../services/api'
import { useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'
import { t } from '../i18n'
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
    passwordErrors.newPassword = t('validation.passwordUnchanged')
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
