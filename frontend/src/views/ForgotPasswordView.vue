<template>
  <section class="card">
    <h1>{{ t('forgotPassword.title') }}</h1>
    <template v-if="sent">
      <!-- Message identique que le compte existe ou non (aucune énumération). -->
      <p class="notice" role="status" data-test="forgot-sent">{{ t('forgotPassword.sent', { email: sentTo }) }}</p>
      <p class="hint">{{ t('forgotPassword.sentHint') }}</p>
      <p><RouterLink :to="{ name: 'reset-password' }" data-test="enter-code">{{ t('forgotPassword.enterCode') }}</RouterLink></p>
    </template>
    <template v-else>
      <p>{{ t('forgotPassword.intro') }}</p>
      <div v-if="globalError" class="alert" role="alert" data-test="global-error">{{ globalError }}</div>
      <form novalidate data-test="forgot-form" @submit.prevent="submit">
        <div class="field">
          <label for="email">{{ t('common.email') }}</label>
          <input id="email" v-model="email" type="email" autocomplete="username" data-test="email" />
          <span v-if="emailError" class="error" data-test="email-error">{{ emailError }}</span>
        </div>
        <button type="submit" :disabled="submitting" data-test="submit">
          {{ submitting ? t('forgotPassword.submitting') : t('forgotPassword.submit') }}
        </button>
      </form>
    </template>
    <p class="switch"><RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('common.backToLogin') }}</RouterLink></p>
  </section>
</template>

<script setup>
import { ref } from 'vue'
import { useRoute } from 'vue-router'
import * as api from '../services/api'
import { t } from '../i18n'
import { validateEmail } from '../validation'

const route = useRoute()
const email = ref(typeof route.query.email === 'string' ? route.query.email : '')
const emailError = ref(null)
const globalError = ref(null)
const submitting = ref(false)
const sent = ref(false)
const sentTo = ref('')

async function submit() {
  globalError.value = null
  emailError.value = validateEmail(email.value)
  if (emailError.value) return
  submitting.value = true
  try {
    await api.forgotPassword(email.value.trim())
    sentTo.value = email.value.trim()
    sent.value = true
  } catch (e) {
    if (e.fieldErrors?.email) emailError.value = e.fieldErrors.email
    else globalError.value = e.message
  } finally {
    submitting.value = false
  }
}
</script>
