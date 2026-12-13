<!-- Story #120 : écran d'accès sur la charte (carte, champs, alertes, boutons de src/components/ui/).
     Story #150 : charte v2, présentation publique (AuthHero : illustration d'accueil) à côté du formulaire. -->
<template>
  <section class="auth-page auth-page--hero">
    <AuthHero />
    <UiCard class="auth-card">
      <h1 class="auth-title ui-gradient-title">{{ t('login.title') }}</h1>
      <p class="auth-intro">{{ t('login.intro') }}</p>

      <UiAlert v-if="globalError" tone="error"><span data-test="global-error">{{ globalError }}</span></UiAlert>
      <ResendVerification v-if="unverifiedEmail" :email="unverifiedEmail" />

      <form novalidate @submit.prevent="submit">
        <UiField
          id="email"
          v-model="email"
          :label="t('common.email')"
          type="email"
          autocomplete="username"
          :error="errors.email || ''"
          test-id="email"
        />
        <UiField
          id="password"
          v-model="password"
          :label="t('common.password')"
          type="password"
          autocomplete="current-password"
          :error="errors.password || ''"
          test-id="password"
        />
        <UiButton type="submit" block :disabled="submitting" data-test="submit">
          {{ submitting ? t('login.submitting') : t('login.submit') }}
        </UiButton>
      </form>
      <p class="auth-switch"><RouterLink :to="{ name: 'forgot-password', query: email.trim() ? { email: email.trim() } : {} }" data-test="to-forgot">{{ t('login.forgotPassword') }}</RouterLink></p>
      <p class="auth-switch">{{ t('login.newHere') }} <RouterLink :to="{ name: 'register' }" data-test="to-register">{{ t('login.toRegister') }}</RouterLink></p>
    </UiCard>
  </section>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AuthHero from '../components/AuthHero.vue'
import ResendVerification from '../components/ResendVerification.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import UiField from '../components/ui/UiField.vue'
import { useAuthStore } from '../stores/auth'
import { HOME, safeRedirect } from '../router'
import { t } from '../i18n'
import '../accessMessages'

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
    await router.push(safeRedirect(route.query.redirect) || HOME)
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
