<template>
  <section class="admin-block" data-test="public-address">
    <h2>{{ t('admin.publicUrl.title') }}</h2>
    <p class="muted">{{ t('admin.publicUrl.intro') }}</p>
    <UiButton v-if="!view" variant="secondary" data-test="public-address-load" :disabled="busy" @click="load">
      {{ t('admin.publicUrl.show') }}
    </UiButton>
    <template v-else>
      <p data-test="public-address-effective">{{ t('admin.publicUrl.effective', { url: view.effective }) }}</p>
      <UiAlert v-if="view.effectiveLocalOnly" tone="error">
        <span data-test="public-address-local-only">{{ t('admin.publicUrl.localOnly') }}</span>
      </UiAlert>
      <p class="muted" data-test="public-address-configured">{{ t('admin.publicUrl.configured', { url: view.configured }) }}</p>
      <p v-if="view.stored" class="muted" data-test="public-address-stored">
        {{ t('admin.publicUrl.stored', { email: view.stored.setBy || '?', date: formatDateTime(view.stored.setAt) }) }}
      </p>
      <p data-test="public-address-current">{{ t('admin.publicUrl.current', { url: current }) }}</p>
      <div class="admin-actions">
        <UiButton v-if="current !== view.effective" data-test="public-address-use-current" :disabled="busy"
                  @click="useCurrent">{{ t('admin.publicUrl.useCurrent') }}</UiButton>
        <UiButton v-if="view.stored" variant="ghost" data-test="public-address-reset" :disabled="busy"
                  @click="reset">{{ t('admin.publicUrl.reset') }}</UiButton>
      </div>
      <UiAlert v-if="saved" tone="success"><span data-test="public-address-saved">{{ t('admin.publicUrl.saved') }}</span></UiAlert>
    </template>
    <UiAlert v-if="error" tone="error"><span data-test="public-address-error">{{ error }}</span></UiAlert>
  </section>
</template>

<script setup>
import '../adminMessages'
import { ref } from 'vue'
import { ApiError } from '../services/api'
import { currentPublicUrl, getPublicUrl, resetPublicUrl, savePublicUrl } from '../services/adminApi'
import { formatDateTime } from './statuses'
import { t } from '../i18n'
import UiAlert from './ui/UiAlert.vue'
import UiButton from './ui/UiButton.vue'

const view = ref(null)
const busy = ref(false)
const error = ref('')
const saved = ref(false)
const current = currentPublicUrl()

async function run(action, done = false) {
  busy.value = true
  error.value = ''
  saved.value = false
  try {
    view.value = await action()
    saved.value = done
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    error.value = e?.fieldErrors?.url || e?.message || t('api.unexpected')
  } finally {
    busy.value = false
  }
}

const load = () => run(getPublicUrl)
const useCurrent = () => run(() => savePublicUrl(current), true)
const reset = () => run(resetPublicUrl)
</script>
