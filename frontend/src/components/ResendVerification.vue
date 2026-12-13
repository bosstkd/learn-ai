<!-- Story #120 : sur la charte (champ, alerte, bouton secondaire de src/components/ui/). -->
<template>
  <form class="resend" novalidate data-test="resend-form" @submit.prevent="submit">
    <UiField
      v-if="!email"
      id="resend-email"
      v-model="typed"
      :label="t('common.email')"
      type="email"
      autocomplete="email"
      test-id="resend-email"
    />
    <p v-if="error" class="resend-error" role="alert" data-test="resend-error">{{ error }}</p>
    <UiAlert v-if="done" tone="success"><span data-test="resend-done">{{ done }}</span></UiAlert>
    <UiButton type="submit" variant="secondary" block :disabled="sending" data-test="resend">
      {{ sending ? t('resend.sending') : t('resend.submit') }}
    </UiButton>
  </form>
</template>

<script setup>
import { ref } from 'vue'
import UiAlert from './ui/UiAlert.vue'
import UiButton from './ui/UiButton.vue'
import UiField from './ui/UiField.vue'
import { resendVerification, successMessage } from '../services/api'
import { t } from '../i18n'
import '../accessMessages'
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
    done.value = successMessage(response) ?? t('success.AUTH_VERIFICATION_RESENT')
  } catch (e) {
    error.value = e.message
  } finally {
    sending.value = false
  }
}
</script>
