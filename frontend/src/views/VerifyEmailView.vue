<template>
  <section class="card">
    <h1>{{ t('verify.title') }}</h1>
    <p v-if="state === 'pending'" data-test="verify-pending">{{ t('verify.pending') }}</p>
    <template v-else>
      <div v-if="error" class="alert" role="alert" data-test="verify-error">{{ error }}</div>
      <!-- Code = jeton du lien, recopié dans l'email : utilisable même si l'adresse du lien est fausse
           (APP_PUBLIC_URL d'un autre environnement). -->
      <p>{{ t('verify.codeIntro') }}</p>
      <form novalidate data-test="verify-code-form" @submit.prevent="submitCode">
        <div class="field">
          <label for="verify-code">{{ t('verify.code') }}</label>
          <input id="verify-code" v-model="code" type="text" autocomplete="one-time-code" spellcheck="false" data-test="verify-code" />
          <span v-if="codeError" class="error" data-test="verify-code-error">{{ codeError }}</span>
        </div>
        <button type="submit" :disabled="submitting" data-test="verify-code-submit">{{ t('verify.codeSubmit') }}</button>
      </form>
      <p>{{ t('verify.resendIntro') }}</p>
      <ResendVerification />
      <p class="switch"><RouterLink :to="{ name: 'login' }" data-test="to-login">{{ t('common.backToLogin') }}</RouterLink></p>
    </template>
  </section>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ResendVerification from '../components/ResendVerification.vue'
import { useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'
import { t } from '../i18n'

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
