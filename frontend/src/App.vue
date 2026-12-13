<template>
  <header class="topbar">
    <span class="brand"><IconSparkles />{{ t('app.brand') }}</span>
    <!-- story #116 : toujours visible, connecté ou non, en haut à droite (y compris à 375 px, jamais replié) -->
    <!-- story #149 : bascule de thème à côté, mêmes règles -->
    <div class="topbar-preferences">
      <ThemeSwitcher />
      <LanguageSwitcher />
    </div>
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
  <!-- Story #149 : thème non enregistré sur le compte (choix local conservé). -->
  <p v-if="theme.saveFailed" class="language-banner alert" role="alert" data-test="theme-save-failed">
    {{ t('theme.saveFailed') }}
    <button type="button" class="inline-link" data-test="theme-save-retry" :disabled="theme.saving" @click="theme.retry()">{{ t('theme.retry') }}</button>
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
import { useThemeStore } from './stores/theme'
import LanguageSwitcher from './components/LanguageSwitcher.vue'
import ThemeSwitcher from './components/ThemeSwitcher.vue'
import IconSparkles from './components/icons/IconSparkles.vue'
import { t } from './i18n'

const auth = useAuthStore()
const router = useRouter()
const roadmap = useRoadmapStore()
const locale = useLocaleStore()
const theme = useThemeStore()

function languageName(code) {
  return code === 'fr' ? t('language.name.fr') : t('language.name.en')
}

async function logout() {
  await auth.logout()
  roadmap.clear()
  await router.push({ name: 'login' })
}
</script>
