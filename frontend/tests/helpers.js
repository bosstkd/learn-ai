import { mount } from '@vue/test-utils'
import { createMemoryHistory } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import App from '../src/App.vue'
import { createAppRouter } from '../src/router'
import { useAuthStore } from '../src/stores/auth'

export function jsonResponse(status, body) {
  return Promise.resolve({ ok: status >= 200 && status < 300, status, json: () => Promise.resolve(body) })
}

/** Jeton factice (non signé) avec la date d'expiration voulue, en secondes depuis maintenant. */
export function fakeJwt(expiresInSeconds = 24 * 3600) {
  const b64 = (o) => btoa(JSON.stringify(o)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_')
  const now = Math.floor(Date.now() / 1000)
  return `${b64({ alg: 'HS256' })}.${b64({ sub: 'u1', iat: now, exp: now + expiresInSeconds })}.sig`
}

/** Nouvelle instance Pinia (relit le localStorage) + routeur en mémoire, puis monte l'App. */
export async function mountAt(path) {
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push(path)
  await router.isReady()
  const wrapper = mount(App, { global: { plugins: [pinia, router] } })
  return { wrapper, router, auth: useAuthStore(pinia) }
}
