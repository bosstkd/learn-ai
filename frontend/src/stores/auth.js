// Store d'authentification (Pinia) : jeton JWT + utilisateur, persistés dans le localStorage.
import { defineStore } from 'pinia'
import * as api from '../services/api'

export const STORAGE_KEY = 'learnai.session'

function load() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    const data = raw ? JSON.parse(raw) : null
    return data?.token ? data : null
  } catch {
    return null
  }
}

/** Date d'expiration (ms) lue dans le jeton, sans vérifier la signature (rôle du backend). */
export function tokenExpiry(token) {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')
    const { exp } = JSON.parse(atob(payload))
    return typeof exp === 'number' ? exp * 1000 : null
  } catch {
    return null
  }
}

export const useAuthStore = defineStore('auth', {
  state: () => {
    const saved = load()
    return { token: saved?.token ?? null, user: saved?.user ?? null }
  },
  getters: {
    isAuthenticated: (state) => {
      if (!state.token) return false
      const exp = tokenExpiry(state.token)
      return exp === null || exp > Date.now()
    }
  },
  actions: {
    startSession({ token, user }) {
      this.token = token
      this.user = user
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ token, user }))
    },
    /**
     * Remplace le jeton par celui renouvelé par le backend (activité => session prolongée de 7 jours).
     * Ignoré si la session a changé entre-temps (déconnexion, autre compte).
     */
    renewToken(token, previousToken) {
      if (!this.token || (previousToken && previousToken !== this.token)) return
      this.startSession({ token, user: this.user })
    },
    async login(email, password) {
      this.startSession(await api.login(email, password))
    },
    async register(email, password) {
      this.startSession(await api.register(email, password))
    },
    logout() {
      this.token = null
      this.user = null
      localStorage.removeItem(STORAGE_KEY)
    }
  }
})
