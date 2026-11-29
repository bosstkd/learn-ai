// Store de la roadmap (Pinia) : chargée depuis l'API, à recharger après chaque cours validé.
import { defineStore } from 'pinia'
import * as api from '../services/api'
import { useAuthStore } from './auth'

export const useRoadmapStore = defineStore('roadmap', {
  state: () => ({ roadmap: null, loading: false, error: null }),
  getters: {
    percent: (state) => state.roadmap?.progress?.percent ?? 0
  },
  actions: {
    /** Recharge la roadmap ; en cas de 401, la session locale est fermée et l'erreur relancée. */
    async load() {
      const auth = useAuthStore(this.$pinia)
      this.loading = true
      this.error = null
      try {
        this.roadmap = await api.getRoadmap(auth.token)
      } catch (e) {
        if (e.status === 401) {
          auth.logout()
          this.roadmap = null
          throw e
        }
        this.error = e.message
      } finally {
        this.loading = false
      }
    },
    clear() {
      this.roadmap = null
      this.error = null
    }
  }
})
