<template>
  <section class="card">
    <h1>{{ t('resetPassword.title') }}</h1>
    <template v-if="!token">
      <div class="alert" role="alert" data-test="reset-invalid">{{ t('resetPassword.invalidLink') }}</div>
      <RouterLink :to="{ name: 'forgot-password' }" class="button-link" data-test="to-forgot">{{ t('resetPassword.requestNew') }}</RouterLink>
    </template>
    <template v-else>
      <p>{{ t('resetPassword.intro') }}</p>
      <div v-if="globalError" class="alert" role="alert" data-test="global-error">
        {{ globalError }}
        <RouterLink v-if="linkRejected" :to="{ name: 'forgot-password' }" data-test="to-forgot">{{ t('resetPassword.requestNew') }}</RouterLink>
      </div>
      <form novalidate data-test="reset-form" @submit.prevent="submit">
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
          {{ submitting ? t('common.saving') : t('resetPassword.submit') }}
        </button>
      </form>
    </template>
    <p class="switch"><RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('common.backToLogin') }}</RouterLink></p>
  </section>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'
import { t } from '../i18n'
import { PASSWORD_MIN_LENGTH, validatePassword } from '../validation'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const roadmap = useRoadmapStore()

const token = typeof route.query.token === 'string' ? route.query.token : ''
const newPassword = ref('')
const confirmPassword = ref('')
const errors = reactive({ newPassword: null, confirmPassword: null })
const globalError = ref(null)
const linkRejected = ref(false)
const submitting = ref(false)

async function submit() {
  globalError.value = null
  linkRejected.value = false
  errors.newPassword = validatePassword(newPassword.value)
  errors.confirmPassword = confirmPassword.value === newPassword.value ? null : t('validation.passwordsDiffer')
  if (errors.newPassword || errors.confirmPassword) return
  submitting.value = true
  try {
    await auth.resetPassword(token, newPassword.value)
    // Une éventuelle session précédente (autre compte) ne doit pas laisser ses données affichées.
    roadmap.clear()
    await router.replace({ name: 'roadmap' })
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
