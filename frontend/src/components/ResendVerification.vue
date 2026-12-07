<template>
  <form class="resend" novalidate data-test="resend-form" @submit.prevent="submit">
    <div v-if="!email" class="field">
      <label for="resend-email">{{ t('common.email') }}</label>
      <input id="resend-email" v-model="typed" type="email" autocomplete="email" data-test="resend-email" />
    </div>
    <span v-if="error" class="error" role="alert" data-test="resend-error">{{ error }}</span>
    <p v-if="done" class="notice" role="status" data-test="resend-done">
      {{ done }}
    </p>
    <button type="submit" class="secondary" :disabled="sending" data-test="resend">
      {{ sending ? t('resend.sending') : t('resend.submit') }}
    </button>
  </form>
</template>

<script setup>
import { ref } from 'vue'
import { resendVerification, successMessage } from '../services/api'
import { t } from '../i18n'
import { validateEmail } from '../validation'

const props = defineProps({ email: { type: String, default: '' } })
const typed = ref('')
const sending = ref(false)
// Texte de succès : code renvoyé par l'API (story #117), sinon texte de l'interface.
const done = ref(null)
const error = ref(null)

async function submit() {
  const address = (props.email || typed.value).trim()
  error.value = validateEmail(address)
  done.value = null
  if (error.value) return
  sending.value = true
  try {
    const response = await resendVerification(address)
    done.value = successMessage(response) ?? t('resend.done')
  } catch (e) {
    error.value = e.message
  } finally {
    sending.value = false
  }
}
</script>
