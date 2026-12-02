<template>
  <section class="card">
    <h1>{{ t('login.title') }}</h1>
    <p>{{ t('login.intro') }}</p>

    <div v-if="globalError" class="alert" role="alert" data-test="global-error">{{ globalError }}</div>
    <ResendVerification v-if="unverifiedEmail" :email="unverifiedEmail" />

    <form novalidate @submit.prevent="submit">
      <div class="field">
        <label for="email">{{ t('common.email') }}</label>
        <input
          id="email"
          v-model="email"
          type="email"
          autocomplete="username"
          :aria-invalid="Boolean(errors.email)"
          aria-describedby="email-error"
          data-test="email"
        />
        <span v-if="errors.email" id="email-error" class="error" data-test="email-error">{{ errors.email }}</span>
      </div>

      <div class="field">
        <label for="password">{{ t('common.password') }}</label>
        <input
          id="password"
          v-model="password"
          type="password"
          autocomplete="current-password"
          :aria-invalid="Boolean(errors.password)"
          aria-describedby="password-error"
          data-test="password"
        />
        <span v-if="errors.password" id="password-error" class="error" data-test="password-error">{{ errors.password }}</span>
      </div>

      <button type="submit" :disabled="submitting" data-test="submit">
        {{ submitting ? t('login.submitting') : t('login.submit') }}
      </button>
    </form>
    <p class="switch"><RouterLink :to="{ name: 'forgot-password', query: email.trim() ? { email: email.trim() } : {} }" data-test="to-forgot">{{ t('login.forgotPassword') }}</RouterLink></p>
    <p class="switch">{{ t('login.newHere') }} <RouterLink :to="{ name: 'register' }" data-test="to-register">{{ t('login.toRegister') }}</RouterLink></p>
  </section>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ResendVerification from '../components/ResendVerification.vue'
import { useAuthStore } from '../stores/auth'
import { safeRedirect } from '../router'
import { t } from '../i18n'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const email = ref('')
const password = ref('')
const errors = reactive({ email: null, password: null })
const globalError = ref(null)
const submitting = ref(false)
/** Email du compte non confirmé (403) : proposer de renvoyer le lien. */
const unverifiedEmail = ref(null)

async function submit() {
  globalError.value = null
  unverifiedEmail.value = null
  errors.email = email.value.trim() ? null : t('validation.emailRequired')
  errors.password = password.value ? null : t('validation.passwordRequired')
  if (errors.email || errors.password) return

  submitting.value = true
  try {
    await auth.login(email.value.trim(), password.value)
    await router.push(safeRedirect(route.query.redirect) || { name: 'roadmap' })
  } catch (e) {
    // Message générique du serveur (401) : on ne désigne aucun champ en particulier.
    password.value = ''
    // 403 + errors.password : mot de passe antérieur à la règle actuelle, à changer avant d'ouvrir une session.
    if (e.status === 403 && e.fieldErrors?.password) {
      const query = { email: email.value.trim() }
      const redirect = safeRedirect(route.query.redirect)
      if (redirect) query.redirect = redirect
      await router.push({ name: 'change-password', query })
      return
    }
    globalError.value = e.message
    if (e.status === 403) unverifiedEmail.value = email.value.trim()
  } finally {
    submitting.value = false
  }
}
</script>
