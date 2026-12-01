<template>
  <form class="resend" novalidate data-test="resend-form" @submit.prevent="submit">
    <div v-if="!email" class="field">
      <label for="resend-email">Email</label>
      <input id="resend-email" v-model="typed" type="email" autocomplete="email" data-test="resend-email" />
    </div>
    <span v-if="error" class="error" role="alert" data-test="resend-error">{{ error }}</span>
    <p v-if="done" class="notice" role="status" data-test="resend-done">
      If this account still needs to be confirmed, a new link is on its way. Check your inbox (and your spam folder).
    </p>
    <button type="submit" class="secondary" :disabled="sending" data-test="resend">
      {{ sending ? 'Sending…' : 'Resend the confirmation email' }}
    </button>
  </form>
</template>

<script setup>
import { ref } from 'vue'
import { resendVerification } from '../services/api'
import { validateEmail } from '../validation'

const props = defineProps({ email: { type: String, default: '' } })
const typed = ref('')
const sending = ref(false)
const done = ref(false)
const error = ref(null)

async function submit() {
  const address = (props.email || typed.value).trim()
  error.value = validateEmail(address)
  done.value = false
  if (error.value) return
  sending.value = true
  try {
    await resendVerification(address)
    done.value = true
  } catch (e) {
    error.value = e.message
  } finally {
    sending.value = false
  }
}
</script>
