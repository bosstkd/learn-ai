<template>
  <section class="card">
    <h1>Create your account</h1>
    <p>Save your progress on the AI engineer roadmap.</p>

    <div v-if="globalError" class="alert" role="alert" data-test="global-error">{{ globalError }}</div>

    <form novalidate @submit.prevent="submit">
      <div class="field">
        <label for="email">Email</label>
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
        <label for="password">Password</label>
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
        <span id="password-hint" class="hint">At least 12 characters, including a letter and a digit.</span>
        <span v-if="errors.password" id="password-error" class="error" data-test="password-error">{{ errors.password }}</span>
      </div>

      <button type="submit" :disabled="submitting" data-test="submit">
        {{ submitting ? 'Creating account…' : 'Create account' }}
      </button>
    </form>
    <p class="switch">Already have an account? <RouterLink :to="{ name: 'login' }" data-test="to-login">Log in</RouterLink></p>
  </section>
</template>

<script setup>
import { reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { EMAIL_TAKEN_MESSAGE, validateEmail, validatePassword } from '../validation'

const router = useRouter()
const auth = useAuthStore()
const email = ref('')
const password = ref('')
const errors = reactive({ email: null, password: null })
const touched = reactive({ email: false, password: false })
const globalError = ref(null)
const submitting = ref(false)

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
    await auth.register(email.value.trim(), password.value)
    // Après l'inscription : évaluation initiale (questionnaire de positionnement).
    await router.push({ name: 'placement' })
  } catch (e) {
    const fieldErrors = { ...(e.fieldErrors || {}) }
    if (e.status === 409) fieldErrors.email = EMAIL_TAKEN_MESSAGE
    errors.email = fieldErrors.email || null
    errors.password = fieldErrors.password || null
    if (!fieldErrors.email && !fieldErrors.password) globalError.value = e.message
  } finally {
    submitting.value = false
  }
}
</script>
