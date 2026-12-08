<template>
  <header class="topbar">
    <span class="brand">{{ t('app.brand') }}</span>
    <!-- story #116 : toujours visible, connecté ou non, en haut à droite (y compris à 375 px, jamais replié) -->
    <LanguageSwitcher />
    <nav v-if="auth.isAuthenticated" class="topbar-nav">
      <RouterLink :to="{ name: 'dashboard' }" class="topbar-link" data-test="nav-dashboard">{{ t('nav.dashboard') }}</RouterLink>
      <RouterLink :to="{ name: 'roadmap' }" class="topbar-link" data-test="nav-roadmap">{{ t('nav.roadmap') }}</RouterLink>
      <RouterLink :to="{ name: 'profile' }" class="topbar-link" data-test="nav-profile">{{ t('nav.profile') }}</RouterLink>
      <RouterLink v-if="auth.user?.admin" :to="{ name: 'admin' }" class="topbar-link" data-test="nav-admin">{{ t('nav.admin') }}</RouterLink>
      <span class="topbar-user" data-test="current-user">{{ auth.user?.email }}</span>
      <button type="button" class="link-button" data-test="logout" @click="logout">{{ t('nav.logout') }}</button>
    </nav>
  </header>
  <!-- Langue du compte appliquée à la connexion : message écrit dans la langue PRÉCÉDENTE (celle que lisait l'utilisateur). -->
  <p v-if="locale.notice" class="language-banner language-banner--applied" role="status" :lang="locale.notice.previous" data-test="language-account-applied">
    {{ t('language.accountApplied', { name: languageName(locale.notice.locale) }, locale.notice.previous) }}
    <button type="button" class="inline-link" data-test="language-account-change" @click="locale.revertNotice()">{{ t('language.change', {}, locale.notice.previous) }}</button>
  </p>
  <p v-if="locale.saveFailed" class="language-banner alert" role="alert" data-test="language-save-failed">
    {{ t('language.saveFailed') }}
    <button type="button" class="inline-link" data-test="language-save-retry" :disabled="locale.saving" @click="locale.retry()">{{ t('language.retry') }}</button>
  </p>
  <main class="content">
    <RouterView />
  </main>
</template>

<script setup>
import { useRouter } from 'vue-router'
import { useAuthStore } from './stores/auth'
import { useRoadmapStore } from './stores/roadmap'
import { useLocaleStore } from './stores/locale'
import LanguageSwitcher from './components/LanguageSwitcher.vue'
import { t } from './i18n'

const auth = useAuthStore()
const router = useRouter()
const roadmap = useRoadmapStore()
const locale = useLocaleStore()

function languageName(code) {
  return code === 'fr' ? t('language.name.fr') : t('language.name.en')
}

async function logout() {
  await auth.logout()
  roadmap.clear()
  await router.push({ name: 'login' })
}
</script>
