<template>
  <section class="admin-block" data-test="admin-roles">
    <h2>{{ t('admin.roles.title') }}</h2>
    <p class="muted">{{ t('admin.roles.intro') }}</p>
    <UiButton v-if="!loaded" variant="secondary" data-test="admin-roles-load" :disabled="busy" @click="load">
      {{ t('admin.roles.show') }}
    </UiButton>
    <template v-else>
      <ul class="admin-list" data-test="admin-roles-list">
        <li v-for="admin in admins" :key="admin.email" :data-test="`admin-role-${admin.email}`">
          <span>{{ admin.email }}</span>
          <UiBadge v-if="admin.owner" tone="primary" data-test="admin-role-owner">{{ t('admin.roles.owner') }}</UiBadge>
          <template v-else>
            <span class="muted">{{ t('admin.roles.grantedBy', { email: admin.grantedBy || '?', date: formatDateTime(admin.grantedAt) }) }}</span>
            <UiButton variant="danger" data-test="admin-role-remove" :disabled="busy"
                      @click="remove(admin)">{{ t('admin.roles.remove') }}</UiButton>
          </template>
        </li>
      </ul>
      <form class="admin-load" data-test="admin-grant-form" @submit.prevent="grant">
        <UiField v-model.trim="email" type="email" :label="t('admin.roles.email')" required test-id="admin-grant-email" />
        <UiButton type="submit" data-test="admin-grant-submit" :disabled="busy">{{ t('admin.roles.grant') }}</UiButton>
      </form>
    </template>
    <UiAlert v-if="error" tone="error"><span data-test="admin-roles-error">{{ error }}</span></UiAlert>
  </section>
</template>

<script setup>
import '../adminMessages'
import { ref } from 'vue'
import { ApiError } from '../services/api'
import { getAdmins, grantAdmin, revokeAdmin } from '../services/adminApi'
import { formatDateTime } from './statuses'
import { t } from '../i18n'
import UiAlert from './ui/UiAlert.vue'
import UiBadge from './ui/UiBadge.vue'
import UiButton from './ui/UiButton.vue'
import UiField from './ui/UiField.vue'

const admins = ref([])
const loaded = ref(false)
const busy = ref(false)
const error = ref('')
const email = ref('')

async function run(action) {
  busy.value = true
  error.value = ''
  try {
    await action()
    admins.value = await getAdmins()
    loaded.value = true
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    error.value = e?.message || t('api.unexpected')
  } finally {
    busy.value = false
  }
}

const load = () => run(async () => {})

function grant() {
  return run(async () => {
    await grantAdmin(email.value)
    email.value = ''
  })
}

const remove = (admin) => run(() => revokeAdmin(admin.email))
</script>
