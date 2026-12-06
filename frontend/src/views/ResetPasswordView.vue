<template>
  <section class="card">
    <h1>{{ t('resetPassword.title') }}</h1>
    <p>{{ t('resetPassword.intro') }}</p>
    <!-- Sans jeton dans l'adresse : code recopié depuis l'email (lien inutilisable, p. ex. mauvais hôte). -->
    <p v-if="!linkToken" data-test="reset-code-intro">{{ t('resetPassword.codeIntro') }}</p>
    <div v-if="globalError" class="alert" role="alert" data-test="global-error">
      {{ globalError }}
      <RouterLink v-if="linkRejected" :to="{ name: 'forgot-password' }" data-test="to-forgot">{{ t('resetPassword.requestNew') }}</RouterLink>
    </div>
    <form novalidate data-test="reset-form" @submit.prevent="submit">
      <div v-if="!linkToken" class="field">
        <label for="reset-code">{{ t('resetPassword.code') }}</label>
        <input id="reset-code" v-model="code" type="text" autocomplete="one-time-code" spellcheck="false" data-test="reset-code" />
        <span v-if="errors.code" class="error" data-test="reset-code-error">{{ errors.code }}</span>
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
        {{ submitting ? t('common.saving') : t('resetPassword.submit') }}
      </button>
    </form>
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
