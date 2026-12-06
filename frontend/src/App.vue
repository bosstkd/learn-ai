<template>
  <header class="topbar">
    <span class="brand">{{ t('app.brand') }}</span>
    <nav v-if="auth.isAuthenticated" class="topbar-nav">
      <RouterLink :to="{ name: 'dashboard' }" class="topbar-link" data-test="nav-dashboard">{{ t('nav.dashboard') }}</RouterLink>
      <RouterLink :to="{ name: 'roadmap' }" class="topbar-link" data-test="nav-roadmap">{{ t('nav.roadmap') }}</RouterLink>
      <RouterLink :to="{ name: 'profile' }" class="topbar-link" data-test="nav-profile">{{ t('nav.profile') }}</RouterLink>
      <RouterLink v-if="auth.user?.admin" :to="{ name: 'admin' }" class="topbar-link" data-test="nav-admin">{{ t('nav.admin') }}</RouterLink>
      <span class="topbar-user" data-test="current-user">{{ auth.user?.email }}</span>
      <button type="button" class="link-button" data-test="logout" @click="logout">{{ t('nav.logout') }}</button>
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
import { t } from './i18n'

const auth = useAuthStore()
const router = useRouter()
const roadmap = useRoadmapStore()

async function logout() {
  await auth.logout()
  roadmap.clear()
  await router.push({ name: 'login' })
}
</script>
