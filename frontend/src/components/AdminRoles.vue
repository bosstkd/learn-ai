<template>
  <section class="admin-block" data-test="admin-roles">
    <h2>{{ t('admin.roles.title') }}</h2>
    <p class="muted">{{ t('admin.roles.intro') }}</p>
    <button v-if="!loaded" type="button" data-test="admin-roles-load" :disabled="busy" @click="load">
      {{ t('admin.roles.show') }}
    </button>
    <template v-else>
      <ul class="admin-list" data-test="admin-roles-list">
        <li v-for="admin in admins" :key="admin.email" :data-test="`admin-role-${admin.email}`">
          <span>{{ admin.email }}</span>
          <span v-if="admin.owner" class="muted" data-test="admin-role-owner">{{ t('admin.roles.owner') }}</span>
          <template v-else>
            <span class="muted">{{ t('admin.roles.grantedBy', { email: admin.grantedBy || '?', date: formatDateTime(admin.grantedAt) }) }}</span>
            <button type="button" class="link-button" data-test="admin-role-remove" :disabled="busy"
                    @click="remove(admin)">{{ t('admin.roles.remove') }}</button>
          </template>
        </li>
      </ul>
      <form class="admin-load" data-test="admin-grant-form" @submit.prevent="grant">
        <label>{{ t('admin.roles.email') }}
          <input v-model.trim="email" type="email" required data-test="admin-grant-email">
        </label>
        <button type="submit" data-test="admin-grant-submit" :disabled="busy">{{ t('admin.roles.grant') }}</button>
      </form>
    </template>
    <p v-if="error" class="error" role="alert" data-test="admin-roles-error">{{ error }}</p>
  </section>
</template>

<script setup>
import '../adminMessages'
import { ref } from 'vue'
import { ApiError } from '../services/api'
import { getAdmins, grantAdmin, revokeAdmin } from '../services/adminApi'
import { formatDateTime } from './statuses'
import { t } from '../i18n'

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
