<!-- Story #122 : changement de mot de passe imposé, sur la charte (comme les écrans d'accès, styles/screens/access.css). -->
<template>
  <section class="auth-page">
    <UiCard class="auth-card">
      <h1 class="auth-title">{{ t('changePassword.title') }}</h1>
      <p class="auth-intro" data-test="change-password-reason">
        {{ t('changePassword.reason', { min: PASSWORD_MIN_LENGTH }) }}
      </p>

      <UiAlert v-if="globalError" tone="error"><span data-test="global-error">{{ globalError }}</span></UiAlert>

      <form novalidate @submit.prevent="submit">
        <UiField id="email" v-model="email" :label="t('common.email')" type="email" autocomplete="username" :error="errors.email || ''" test-id="email" />
        <UiField
          id="current-password"
          v-model="currentPassword"
          :label="t('common.currentPassword')"
          type="password"
          autocomplete="current-password"
          :error="errors.currentPassword || ''"
          test-id="current-password"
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
          {{ submitting ? t('common.saving') : t('changePassword.submit') }}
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
import { HOME, safeRedirect } from '../router'
import { t } from '../i18n'
import '../accessMessages'
import { PASSWORD_MIN_LENGTH, validateEmail, validatePassword } from '../validation'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const email = ref(typeof route.query.email === 'string' ? route.query.email : '')
const currentPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const errors = reactive({ email: null, currentPassword: null, newPassword: null, confirmPassword: null })
const globalError = ref(null)
const submitting = ref(false)

function validate() {
  errors.email = validateEmail(email.value)
  errors.currentPassword = currentPassword.value ? null : t('validation.currentPasswordRequired')
  errors.newPassword = validatePassword(newPassword.value)
  if (!errors.newPassword && newPassword.value === currentPassword.value) {
    errors.newPassword = t('errors.AUTH_PASSWORD_UNCHANGED')
  }
  errors.confirmPassword = confirmPassword.value === newPassword.value ? null : t('validation.passwordsDiffer')
  return !Object.values(errors).some(Boolean)
}

async function submit() {
  globalError.value = null
  if (!validate()) return
  submitting.value = true
  try {
    await auth.changePassword(email.value.trim(), currentPassword.value, newPassword.value)
    await router.push(safeRedirect(route.query.redirect) || HOME)
  } catch (e) {
    if (e.fieldErrors?.newPassword) errors.newPassword = e.fieldErrors.newPassword
    else globalError.value = e.message
    currentPassword.value = ''
  } finally {
    submitting.value = false
  }
}
</script>
