<!-- Story #120 : écran d'accès sur la charte (carte, champs, alertes, boutons de src/components/ui/). -->
<template>
  <section class="auth-page">
    <UiCard class="auth-card">
      <h1 class="auth-title">{{ t('verify.title') }}</h1>
      <p v-if="state === 'pending'" role="status" data-test="verify-pending">{{ t('verify.pending') }}</p>
      <template v-else>
        <UiAlert v-if="error" tone="error"><span data-test="verify-error">{{ error }}</span></UiAlert>
        <!-- Code = jeton du lien, recopié dans l'email : utilisable même si l'adresse du lien est fausse
             (APP_PUBLIC_URL d'un autre environnement). -->
        <p class="auth-intro">{{ t('verify.codeIntro') }}</p>
        <form novalidate data-test="verify-code-form" @submit.prevent="submitCode">
          <UiField
            id="verify-code"
            v-model="code"
            :label="t('verify.code')"
            autocomplete="one-time-code"
            :spellcheck="false"
            :error="codeError || ''"
            test-id="verify-code"
          />
          <UiButton type="submit" block :disabled="submitting" data-test="verify-code-submit">{{ t('verify.codeSubmit') }}</UiButton>
        </form>
        <p class="auth-intro auth-section">{{ t('verify.resendIntro') }}</p>
        <ResendVerification />
        <p class="auth-switch"><RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('common.backToLogin') }}</RouterLink></p>
      </template>
    </UiCard>
  </section>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ResendVerification from '../components/ResendVerification.vue'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import UiField from '../components/ui/UiField.vue'
import { useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'
import { t } from '../i18n'
import '../accessMessages'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const roadmap = useRoadmapStore()
const state = ref('pending')
const error = ref(null)
const code = ref('')
const codeError = ref(null)
const submitting = ref(false)

async function verify(token) {
  try {
    await auth.verifyEmail(token)
    // Une éventuelle session précédente (autre compte) ne doit pas laisser ses données affichées.
    roadmap.clear()
    // Compte activé : évaluation initiale (questionnaire de positionnement).
    await router.replace({ name: 'placement' })
  } catch (e) {
    state.value = 'form'
    error.value = e.message
  }
}

async function submitCode() {
  codeError.value = null
  const token = code.value.trim()
  if (!token) {
    codeError.value = t('verify.codeRequired')
    return
  }
  error.value = null
  submitting.value = true
  try {
    await verify(token)
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  const token = typeof route.query.token === 'string' ? route.query.token : ''
  if (!token) {
    // Page ouverte sans lien (« saisir le code ») : formulaire seul, sans message d'erreur.
    state.value = 'form'
    return
  }
  await verify(token)
})
</script>
