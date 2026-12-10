<!-- Story #146 : désinscription des rappels de révision par le lien SIGNÉ de l'email, sans connexion. Un GET ne
     désinscrit jamais (les analyseurs de liens ouvrent les URL) : confirmation par un bouton (POST). -->
<template>
  <section class="auth-page">
    <UiCard class="auth-card">
      <h1 class="auth-title">{{ t('unsubscribe.title') }}</h1>
      <UiAlert v-if="done" tone="success"><span data-test="unsubscribe-done">{{ done }}</span></UiAlert>
      <UiAlert v-else-if="!token" tone="warning"><span data-test="unsubscribe-missing">{{ t('unsubscribe.missing') }}</span></UiAlert>
      <template v-else>
        <p class="auth-intro">{{ t('unsubscribe.intro') }}</p>
        <UiAlert v-if="error" tone="error"><span data-test="unsubscribe-error">{{ error }}</span></UiAlert>
        <UiButton block :disabled="submitting" data-test="unsubscribe-confirm" @click="confirm">
          {{ submitting ? t('unsubscribe.confirming') : t('unsubscribe.confirm') }}
        </UiButton>
      </template>
      <p class="auth-switch"><RouterLink :to="{ name: 'profile' }" data-test="unsubscribe-profile">{{ t('unsubscribe.toProfile') }}</RouterLink></p>
    </UiCard>
  </section>
</template>

<script setup>
import { ref } from 'vue'
import { useRoute } from 'vue-router'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import UiCard from '../components/ui/UiCard.vue'
import * as api from '../services/api'
import { t } from '../i18n'
import '../accountMessages'

const route = useRoute()
const token = typeof route.query.token === 'string' && route.query.token ? route.query.token : null
const submitting = ref(false)
const done = ref(null)
const error = ref(null)

async function confirm() {
  error.value = null
  submitting.value = true
  try {
    const body = await api.unsubscribeReminders(token)
    done.value = api.successMessage(body) ?? t('unsubscribe.done')
  } catch (e) {
    error.value = e.fieldErrors?.token ?? e.message
  } finally {
    submitting.value = false
  }
}
</script>
