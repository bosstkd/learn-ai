<!-- Story #122 : nouveau mot de passe, sur la charte (comme les écrans d'accès, styles/screens/access.css). -->
<template>
  <section class="auth-page">
    <UiCard class="auth-card">
      <h1 class="auth-title">{{ t('resetPassword.title') }}</h1>
      <p class="auth-intro">{{ t('resetPassword.intro') }}</p>
      <!-- Sans jeton dans l'adresse : code recopié depuis l'email (lien inutilisable, p. ex. mauvais hôte). -->
      <p v-if="!linkToken" class="auth-intro" data-test="reset-code-intro">{{ t('resetPassword.codeIntro') }}</p>
      <UiAlert v-if="globalError" tone="error" data-test="global-error">
        {{ globalError }}
        <RouterLink v-if="linkRejected" :to="{ name: 'forgot-password' }" class="course-link" data-test="to-forgot">{{ t('resetPassword.requestNew') }}</RouterLink>
      </UiAlert>
      <form novalidate data-test="reset-form" @submit.prevent="submit">
        <UiField
          v-if="!linkToken"
          id="reset-code"
          v-model="code"
          :label="t('resetPassword.code')"
          autocomplete="one-time-code"
          :spellcheck="false"
          :error="errors.code || ''"
          test-id="reset-code"
        />
        <UiField
          id="new-password"
          v-model="newPassword"
          :label="t('common.newPassword')"
          type="password"
          autocomplete="new-password"
          :hint="t('common.passwordHint', { min: PASSWORD_MIN_LENGTH })"
          :error="errors.newPassword || ''"
          test-id="new-password"
        />
        <UiField
          id="confirm-password"
          v-model="confirmPassword"
          :label="t('common.confirmNewPassword')"
          type="password"
          autocomplete="new-password"
          :error="errors.confirmPassword || ''"
          test-id="confirm-password"
        />
        <UiButton type="submit" block :disabled="submitting" data-test="submit">
          {{ submitting ? t('common.saving') : t('resetPassword.submit') }}
        </UiButton>
      </form>
      <p class="auth-switch"><RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('common.backToLogin') }}</RouterLink></p>
    </UiCard>
  </section>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import UiField from '../components/ui/UiField.vue'
import { useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'
import { t } from '../i18n'
import '../accessMessages'
import { PASSWORD_MIN_LENGTH, validatePassword } from '../validation'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const roadmap = useRoadmapStore()

const linkToken = typeof route.query.token === 'string' ? route.query.token : ''
const code = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const errors = reactive({ code: null, newPassword: null, confirmPassword: null })
const globalError = ref(null)
const linkRejected = ref(false)
const submitting = ref(false)

async function submit() {
  globalError.value = null
  linkRejected.value = false
  const token = linkToken || code.value.trim()
  errors.code = token ? null : t('resetPassword.codeRequired')
  errors.newPassword = validatePassword(newPassword.value)
  errors.confirmPassword = confirmPassword.value === newPassword.value ? null : t('validation.passwordsDiffer')
  if (errors.code || errors.newPassword || errors.confirmPassword) return
  submitting.value = true
  try {
    await auth.resetPassword(token, newPassword.value)
    // Une éventuelle session précédente (autre compte) ne doit pas laisser ses données affichées.
    roadmap.clear()
    await router.replace({ name: 'dashboard' })
  } catch (e) {
    if (e.fieldErrors?.newPassword) {
      errors.newPassword = e.fieldErrors.newPassword
    } else {
      globalError.value = e.message
      linkRejected.value = Boolean(e.fieldErrors?.token)
    }
  } finally {
    submitting.value = false
  }
}
</script>
