<template>
  <section class="card">
    <h1>{{ t('register.title') }}</h1>
    <p>{{ t('register.intro') }}</p>

    <div v-if="registered" data-test="check-inbox">
      <h2>{{ t('register.checkInbox') }}</h2>
      <p v-if="registered.verificationEmailSent" data-test="email-sent">
        {{ t('register.emailSentBefore') }} <strong data-test="registered-email">{{ registered.email }}</strong>{{ t('register.emailSentAfter') }}
        <span data-test="existing-account-hint">{{ t('register.existingAccountHint') }}</span>
      </p>
      <div v-else class="alert" role="alert" data-test="email-not-sent">
        {{ t('register.emailNotSentBefore') }}
        <strong data-test="registered-email">{{ registered.email }}</strong>{{ t('register.emailNotSentAfter') }}
      </div>
      <p><RouterLink :to="{ name: 'verify-email' }" data-test="enter-code">{{ t('register.enterCode') }}</RouterLink></p>
      <ResendVerification :email="registered.email" />
      <p class="switch"><RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('register.goToLogin') }}</RouterLink></p>
    </div>

    <div v-if="globalError" class="alert" role="alert" data-test="global-error">{{ globalError }}</div>

    <form v-if="!registered" novalidate @submit.prevent="submit">
      <div class="field">
        <label for="email">{{ t('common.email') }}</label>
        <input
          id="email"
          v-model="email"
          type="email"
          autocomplete="email"
          :aria-invalid="Boolean(errors.email)"
          aria-describedby="email-error"
          data-test="email"
          @blur="touch('email')"
        />
        <span v-if="errors.email" id="email-error" class="error" data-test="email-error">{{ errors.email }}</span>
      </div>

      <div class="field">
        <label for="password">{{ t('common.password') }}</label>
        <input
          id="password"
          v-model="password"
          type="password"
          autocomplete="new-password"
          :aria-invalid="Boolean(errors.password)"
          aria-describedby="password-hint password-error"
          data-test="password"
          @blur="touch('password')"
        />
        <span id="password-hint" class="hint">{{ t('common.passwordHint', { min: PASSWORD_MIN_LENGTH }) }}</span>
        <span v-if="errors.password" id="password-error" class="error" data-test="password-error">{{ errors.password }}</span>
      </div>

      <button type="submit" :disabled="submitting" data-test="submit">
        {{ submitting ? t('register.submitting') : t('register.submit') }}
      </button>
    </form>
    <p v-if="!registered" class="switch">{{ t('register.haveAccount') }} <RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('register.toLogin') }}</RouterLink></p>
  </section>
</template>

<script setup>
import { reactive, ref, watch } from 'vue'
import ResendVerification from '../components/ResendVerification.vue'
import { useAuthStore } from '../stores/auth'
import { t } from '../i18n'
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
