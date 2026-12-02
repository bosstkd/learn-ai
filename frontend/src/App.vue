<template>
  <header class="topbar">
    <span class="brand">Learn AI</span>
    <nav v-if="auth.isAuthenticated" class="topbar-nav">
      <RouterLink :to="{ name: 'roadmap' }" class="topbar-link" data-test="nav-roadmap">Roadmap</RouterLink>
      <RouterLink :to="{ name: 'profile' }" class="topbar-link" data-test="nav-profile">Profile</RouterLink>
      <span class="topbar-user" data-test="current-user">{{ auth.user?.email }}</span>
      <button type="button" class="link-button" data-test="logout" @click="logout">Log out</button>
    </nav>
  </header>
  <main class="content">
    <RouterView />
  </main>
</template>

<script setup>
import { useRouter } from 'vue-router'
import { useAuthStore } from './stores/auth'
import { useRoadmapStore } from './stores/roadmap'

const auth = useAuthStore()
const router = useRouter()
const roadmap = useRoadmapStore()

async function logout() {
  await auth.logout()
  roadmap.clear()
  await router.push({ name: 'login' })
}
</script>
