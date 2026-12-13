<!-- Story #120 : écran d'accès sur la charte (carte, champs, alertes, boutons de src/components/ui/).
     Story #150 : charte v2, présentation publique (AuthHero : illustration d'accueil) à côté du formulaire. -->
<template>
  <section class="auth-page auth-page--hero">
    <AuthHero />
    <UiCard class="auth-card">
      <h1 class="auth-title ui-gradient-title">{{ t('register.title') }}</h1>
      <p class="auth-intro">{{ t('register.intro') }}</p>

      <div v-if="registered" class="auth-inbox" data-test="check-inbox">
        <h2 class="auth-subtitle">{{ t('register.checkInbox') }}</h2>
        <UiAlert v-if="registered.verificationEmailSent" tone="success">
          <span data-test="email-sent">
            {{ t('register.emailSentBefore') }} <strong data-test="registered-email">{{ registered.email }}</strong>{{ t('register.emailSentAfter') }}
            <span data-test="existing-account-hint">{{ t('register.existingAccountHint') }}</span>
          </span>
        </UiAlert>
        <UiAlert v-else tone="error">
          <span data-test="email-not-sent">
            {{ t('register.emailNotSentBefore') }}
            <strong data-test="registered-email">{{ registered.email }}</strong>{{ t('register.emailNotSentAfter') }}
          </span>
        </UiAlert>
        <p><RouterLink :to="{ name: 'verify-email' }" data-test="enter-code">{{ t('register.enterCode') }}</RouterLink></p>
        <ResendVerification :email="registered.email" />
        <p class="auth-switch"><RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('register.goToLogin') }}</RouterLink></p>
      </div>

      <UiAlert v-if="globalError" tone="error"><span data-test="global-error">{{ globalError }}</span></UiAlert>

      <form v-if="!registered" novalidate @submit.prevent="submit">
        <UiField
          id="email"
          v-model="email"
          :label="t('common.email')"
          type="email"
          autocomplete="email"
          :error="errors.email || ''"
          test-id="email"
          @blur="touch('email')"
        />
        <UiField
          id="password"
          v-model="password"
          :label="t('common.password')"
          type="password"
          autocomplete="new-password"
          :hint="t('common.passwordHint', { min: PASSWORD_MIN_LENGTH })"
          :error="errors.password || ''"
          test-id="password"
          @blur="touch('password')"
        />
        <UiButton type="submit" block :disabled="submitting" data-test="submit">
          {{ submitting ? t('register.submitting') : t('register.submit') }}
        </UiButton>
      </form>
      <p v-if="!registered" class="auth-switch">{{ t('register.haveAccount') }} <RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('register.toLogin') }}</RouterLink></p>
    </UiCard>
  </section>
</template>

<script setup>
import { reactive, ref, watch } from 'vue'
import AuthHero from '../components/AuthHero.vue'
import ResendVerification from '../components/ResendVerification.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import UiField from '../components/ui/UiField.vue'
import { useAuthStore } from '../stores/auth'
import { t } from '../i18n'
import '../accessMessages'
import { PASSWORD_MIN_LENGTH, validateEmail, validatePassword } from '../validation'

const auth = useAuthStore()
const email = ref('')
const password = ref('')
const errors = reactive({ email: null, password: null })
const touched = reactive({ email: false, password: false })
const globalError = ref(null)
const submitting = ref(false)
/** Réponse d'inscription : compte créé, en attente de confirmation de l'email. */
const registered = ref(null)

const validators = { email: () => validateEmail(email.value), password: () => validatePassword(password.value) }

function touch(field) {
  touched[field] = true
  errors[field] = validators[field]()
}

// Revalide en direct un champ déjà visité.
watch(email, () => { if (touched.email) errors.email = validators.email() })
watch(password, () => { if (touched.password) errors.password = validators.password() })

async function submit() {
  globalError.value = null
  touch('email')
  touch('password')
  if (errors.email || errors.password) return

  submitting.value = true
  try {
    // Compte inactif tant que l'email n'est pas confirmé : pas de session, lien envoyé par email.
    // L'évaluation initiale (/placement) suit le clic sur ce lien (VerifyEmailView).
    registered.value = await auth.register(email.value.trim(), password.value)
    password.value = ''
  } catch (e) {
    const fieldErrors = { ...(e.fieldErrors || {}) }
    errors.email = fieldErrors.email || null
    errors.password = fieldErrors.password || null
    if (!fieldErrors.email && !fieldErrors.password) globalError.value = e.message
  } finally {
    submitting.value = false
  }
}
</script>
