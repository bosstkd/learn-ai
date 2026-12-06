<template>
  <section class="admin-block" data-test="public-address">
    <h2>{{ t('admin.publicUrl.title') }}</h2>
    <p class="muted">{{ t('admin.publicUrl.intro') }}</p>
    <button v-if="!view" type="button" data-test="public-address-load" :disabled="busy" @click="load">
      {{ t('admin.publicUrl.show') }}
    </button>
    <template v-else>
      <p data-test="public-address-effective">{{ t('admin.publicUrl.effective', { url: view.effective }) }}</p>
      <p v-if="view.effectiveLocalOnly" class="error" data-test="public-address-local-only">
        {{ t('admin.publicUrl.localOnly') }}
      </p>
      <p class="muted" data-test="public-address-configured">{{ t('admin.publicUrl.configured', { url: view.configured }) }}</p>
      <p v-if="view.stored" class="muted" data-test="public-address-stored">
        {{ t('admin.publicUrl.stored', { email: view.stored.setBy || '?', date: formatDateTime(view.stored.setAt) }) }}
      </p>
      <p data-test="public-address-current">{{ t('admin.publicUrl.current', { url: current }) }}</p>
      <button v-if="current !== view.effective" type="button" data-test="public-address-use-current" :disabled="busy"
              @click="useCurrent">{{ t('admin.publicUrl.useCurrent') }}</button>
      <button v-if="view.stored" type="button" class="link-button" data-test="public-address-reset" :disabled="busy"
              @click="reset">{{ t('admin.publicUrl.reset') }}</button>
      <p v-if="saved" class="muted" role="status" data-test="public-address-saved">{{ t('admin.publicUrl.saved') }}</p>
    </template>
    <p v-if="error" class="error" role="alert" data-test="public-address-error">{{ error }}</p>
  </section>
</template>

<script setup>
import '../adminMessages'
import { ref } from 'vue'
import { ApiError } from '../services/api'
import { currentPublicUrl, getPublicUrl, resetPublicUrl, savePublicUrl } from '../services/adminApi'
import { formatDateTime } from './statuses'
import { t } from '../i18n'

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
