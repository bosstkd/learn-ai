<template>
  <section class="card">
    <h1>Email confirmation</h1>
    <p v-if="state === 'pending'" data-test="verify-pending">Confirming your email address…</p>
    <template v-else-if="state === 'error'">
      <div class="alert" role="alert" data-test="verify-error">{{ error }}</div>
      <p>Enter your email to receive a new confirmation link.</p>
      <ResendVerification />
      <p class="switch"><RouterLink :to="{ name: 'login' }" data-test="to-login">Back to log in</RouterLink></p>
    </template>
  </section>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ResendVerification from '../components/ResendVerification.vue'
import { useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const roadmap = useRoadmapStore()
const state = ref('pending')
const error = ref(null)

onMounted(async () => {
  const token = typeof route.query.token === 'string' ? route.query.token : ''
  if (!token) {
    state.value = 'error'
    error.value = 'This verification link is invalid or has expired.'
    return
  }
  try {
    await auth.verifyEmail(token)
    // Une éventuelle session précédente (autre compte) ne doit pas laisser ses données affichées.
    roadmap.clear()
    // Compte activé : évaluation initiale (questionnaire de positionnement).
    await router.replace({ name: 'placement' })
  } catch (e) {
    state.value = 'error'
    error.value = e.message
  }
})
</script>
