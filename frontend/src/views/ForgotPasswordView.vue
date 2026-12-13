<!-- Story #122 : mot de passe oublié, sur la charte (comme les écrans d'accès, styles/screens/access.css). -->
<template>
  <section class="auth-page">
    <UiCard class="auth-card">
      <h1 class="auth-title">{{ t('forgotPassword.title') }}</h1>
      <template v-if="sent">
        <!-- Message identique que le compte existe ou non (aucune énumération). -->
        <UiAlert tone="success"><span data-test="forgot-sent">{{ t('forgotPassword.sent', { email: sentTo }) }}</span></UiAlert>
        <p class="auth-intro">{{ t('forgotPassword.sentHint') }}</p>
        <p class="auth-switch"><RouterLink :to="{ name: 'reset-password' }" data-test="enter-code">{{ t('forgotPassword.enterCode') }}</RouterLink></p>
      </template>
      <template v-else>
        <p class="auth-intro">{{ t('forgotPassword.intro') }}</p>
        <UiAlert v-if="globalError" tone="error"><span data-test="global-error">{{ globalError }}</span></UiAlert>
        <form novalidate data-test="forgot-form" @submit.prevent="submit">
          <UiField id="email" v-model="email" :label="t('common.email')" type="email" autocomplete="username" :error="emailError || ''" test-id="email" />
          <UiButton type="submit" block :disabled="submitting" data-test="submit">
            {{ submitting ? t('forgotPassword.submitting') : t('forgotPassword.submit') }}
          </UiButton>
        </form>
      </template>
      <p class="auth-switch"><RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('common.backToLogin') }}</RouterLink></p>
    </UiCard>
  </section>
</template>

<script setup>
import { ref } from 'vue'
import { useRoute } from 'vue-router'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import UiField from '../components/ui/UiField.vue'
import * as api from '../services/api'
import { t } from '../i18n'
import '../accessMessages'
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
