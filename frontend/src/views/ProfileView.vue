<template>
  <section class="profile">
    <h1>My profile</h1>
    <div class="placement-card">
      <p><strong>Email:</strong> <span data-test="profile-email">{{ auth.user?.email }}</span></p>
    </div>

    <h2>Placement</h2>
    <p v-if="loading" data-test="loading">Loading your placement…</p>
    <div v-else-if="error" class="alert" role="alert" data-test="profile-error">
      {{ error }}
      <button type="button" class="retry-button" data-test="retry" @click="load">Retry</button>
    </div>
    <div v-else class="placement-card">
      <template v-if="result">
        <PlacementResult :result="result" />
        <p class="hint" data-test="placement-date">Taken on {{ formatDate(result.completedAt) }}.</p>
        <RouterLink :to="{ name: 'placement' }" class="button-link" data-test="retake">Retake the placement questionnaire</RouterLink>
      </template>
      <template v-else>
        <p data-test="no-placement">
          You have not taken the placement questionnaire yet. In less than 5 minutes, it finds your starting level
          and marks the courses you already master.
        </p>
        <RouterLink :to="{ name: 'placement' }" class="button-link" data-test="take">Take the placement questionnaire</RouterLink>
      </template>
    </div>

    <h2>Security</h2>
    <div class="placement-card" data-test="security">
      <p>
        Lost a device or signed in on a shared computer? Sign out everywhere: every session, on every device,
        is closed and you will need to log in again.
      </p>
      <p v-if="logoutAllError" class="alert" role="alert" data-test="logout-all-error">{{ logoutAllError }}</p>
      <button type="button" class="retry-button" data-test="logout-all" :disabled="signingOut" @click="logoutEverywhere">
        Sign out on all devices
      </button>
    </div>
  </section>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PlacementResult from '../components/PlacementResult.vue'
import * as api from '../services/api'
import { useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'

const auth = useAuthStore()
const roadmap = useRoadmapStore()
const router = useRouter()
const route = useRoute()
const result = ref(null)
const loading = ref(false)
const error = ref(null)
const signingOut = ref(false)
const logoutAllError = ref(null)

async function logoutEverywhere() {
  signingOut.value = true
  logoutAllError.value = null
  try {
    await auth.logoutEverywhere()
    roadmap.clear()
    await router.push({ name: 'login' })
  } catch (e) {
    logoutAllError.value = `Could not sign you out everywhere: ${e.message}`
  } finally {
    signingOut.value = false
  }
}

function formatDate(iso) {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric' })
}

async function load() {
  loading.value = true
  error.value = null
  try {
    result.value = await api.getPlacement()
  } catch (e) {
    if (e.status === 401) {
      auth.endSession()
      roadmap.clear()
      await router.push({ name: 'login', query: { redirect: route.fullPath } })
      return
    }
    if (e.status === 404) {
      result.value = null
    } else {
      error.value = e.message
    }
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
