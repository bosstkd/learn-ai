<template>
  <section class="card">
    <h1>{{ t('changePassword.title') }}</h1>
    <p data-test="change-password-reason">
      {{ t('changePassword.reason', { min: PASSWORD_MIN_LENGTH }) }}
    </p>

    <div v-if="globalError" class="alert" role="alert" data-test="global-error">{{ globalError }}</div>

    <form novalidate @submit.prevent="submit">
      <div class="field">
        <label for="email">{{ t('common.email') }}</label>
        <input id="email" v-model="email" type="email" autocomplete="username" data-test="email" />
        <span v-if="errors.email" class="error" data-test="email-error">{{ errors.email }}</span>
      </div>

      <div class="field">
        <label for="current-password">{{ t('common.currentPassword') }}</label>
        <input id="current-password" v-model="currentPassword" type="password" autocomplete="current-password" data-test="current-password" />
        <span v-if="errors.currentPassword" class="error" data-test="current-password-error">{{ errors.currentPassword }}</span>
      </div>

      <div class="field">
        <label for="new-password">{{ t('common.newPassword') }}</label>
        <input id="new-password" v-model="newPassword" type="password" autocomplete="new-password" aria-describedby="new-password-hint" data-test="new-password" />
        <span id="new-password-hint" class="hint">{{ t('common.passwordHint', { min: PASSWORD_MIN_LENGTH }) }}</span>
        <span v-if="errors.newPassword" class="error" data-test="new-password-error">{{ errors.newPassword }}</span>
      </div>

      <div class="field">
        <label for="confirm-password">{{ t('common.confirmNewPassword') }}</label>
        <input id="confirm-password" v-model="confirmPassword" type="password" autocomplete="new-password" data-test="confirm-password" />
        <span v-if="errors.confirmPassword" class="error" data-test="confirm-password-error">{{ errors.confirmPassword }}</span>
      </div>

      <button type="submit" :disabled="submitting" data-test="submit">
        {{ submitting ? t('common.saving') : t('changePassword.submit') }}
      </button>
    </form>
    <p class="switch"><RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('common.backToLogin') }}</RouterLink></p>
  </section>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { safeRedirect } from '../router'
import { t } from '../i18n'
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
    errors.newPassword = t('validation.passwordUnchanged')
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
    await router.push(safeRedirect(route.query.redirect) || { name: 'roadmap' })
  } catch (e) {
    if (e.fieldErrors?.newPassword) errors.newPassword = e.fieldErrors.newPassword
    else globalError.value = e.message
    currentPassword.value = ''
  } finally {
    submitting.value = false
  }
}
</script>
