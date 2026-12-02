<template>
  <section class="card">
    <h1>Log in</h1>
    <p>Continue your AI engineer roadmap.</p>

    <div v-if="globalError" class="alert" role="alert" data-test="global-error">{{ globalError }}</div>
    <ResendVerification v-if="unverifiedEmail" :email="unverifiedEmail" />

    <form novalidate @submit.prevent="submit">
      <div class="field">
        <label for="email">Email</label>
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
        <label for="password">Password</label>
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
        {{ submitting ? 'Logging in…' : 'Log in' }}
      </button>
    </form>
    <p class="switch">New here? <RouterLink :to="{ name: 'register' }" data-test="to-register">Create an account</RouterLink></p>
  </section>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ResendVerification from '../components/ResendVerification.vue'
import { useAuthStore } from '../stores/auth'
import { safeRedirect } from '../router'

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
  errors.email = email.value.trim() ? null : 'Email is required.'
  errors.password = password.value ? null : 'Password is required.'
  if (errors.email || errors.password) return

  submitting.value = true
  try {
    await auth.login(email.value.trim(), password.value)
    await router.push(safeRedirect(route.query.redirect) || { name: 'roadmap' })
  } catch (e) {
    // Message générique du serveur (401) : on ne désigne aucun champ en particulier.
    globalError.value = e.message
    if (e.status === 403) unverifiedEmail.value = email.value.trim()
    password.value = ''
  } finally {
    submitting.value = false
  }
}
</script>
