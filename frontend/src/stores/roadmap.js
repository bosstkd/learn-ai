// Store de la roadmap (Pinia) : chargée depuis l'API, à recharger après chaque cours validé.
// Roadmap choisie (sélecteur de RoadmapView) : `selectedId` (null = roadmap par défaut du serveur), mémorisée
// dans le localStorage (clé learnai.roadmap) ; `load()` sans argument recharge la roadmap choisie.
import { defineStore } from 'pinia'
import * as api from '../services/api'

export const SELECTED_ROADMAP_KEY = 'learnai.roadmap'

function readSelected() {
  try {
    return localStorage.getItem(SELECTED_ROADMAP_KEY) || null
  } catch {
    return null
  }
}

function writeSelected(id) {
  try {
    if (id) localStorage.setItem(SELECTED_ROADMAP_KEY, id)
    else localStorage.removeItem(SELECTED_ROADMAP_KEY)
  } catch {
    // stockage indisponible : le choix ne survit pas au rechargement
  }
}

export const useRoadmapStore = defineStore('roadmap', {
  state: () => ({ roadmap: null, loading: false, error: null, selectedId: readSelected(), roadmaps: [] }),
  getters: {
    percent: (state) => state.roadmap?.progress?.percent ?? 0,
    /** Identifiant à passer aux appels de positionnement (null = roadmap par défaut). */
    roadmapId: (state) => state.roadmap?.id ?? state.selectedId
  },
  actions: {
    /**
     * Recharge la roadmap choisie. Un 401 est traité par l'interception globale (installGuards : fin de session,
     * clear() et retour à la connexion) : ici, la roadmap est seulement vidée, sans message d'erreur.
     * Roadmap choisie disparue (404) : retour à la roadmap par défaut.
     */
    async load() {
      this.loading = true
      this.error = null
      try {
        this.roadmap = await api.getRoadmap(this.selectedId || undefined)
      } catch (e) {
        if (e.status === 401) {
          this.roadmap = null
        } else if (e.status === 404 && this.selectedId) {
          this.select(null)
          return this.load()
        } else {
          this.error = e.message
        }
      } finally {
        this.loading = false
      }
    },
    /** Liste des roadmaps disponibles (sélecteur) ; un échec laisse la liste vide (sélecteur masqué). */
    async loadRoadmaps() {
      try {
        const list = await api.getRoadmaps()
        this.roadmaps = Array.isArray(list) ? list : []
      } catch {
        this.roadmaps = []
      }
    },
    /** Choisit la roadmap affichée (null = défaut) ; à suivre de load(). */
    select(id) {
      this.selectedId = id || null
      writeSelected(this.selectedId)
    },
    clear() {
      this.roadmap = null
      this.error = null
      this.roadmaps = []
      this.select(null)
    }
  }
})
