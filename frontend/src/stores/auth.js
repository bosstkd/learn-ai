// Store d'authentification (Pinia). Le JWT vit dans un cookie HttpOnly inaccessible au JavaScript :
// le store ne garde que l'utilisateur et la date d'expiration de la session (localStorage), pour
// afficher l'interface et protéger les routes sans appel réseau. Le backend reste seul juge (401).
import { defineStore } from 'pinia'
import * as api from '../services/api'
import { solveChallenge } from '../proofOfWork'
import { clearAllCorrections } from '../examCorrections'
import { useLocaleStore } from './locale'
import { useThemeStore } from './theme'
import { setProfileTimeZone } from '../i18n'

export const STORAGE_KEY = 'learnai.session'

function parseTime(value) {
  const time = typeof value === 'string' ? Date.parse(value) : NaN
  return Number.isNaN(time) ? null : time
}

function load() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    const data = raw ? JSON.parse(raw) : null
    return data?.user && parseTime(data.expiresAt) !== null ? data : null
  } catch {
    return null
  }
}

export const useAuthStore = defineStore('auth', {
  state: () => {
    const saved = load()
    return { user: saved?.user ?? null, expiresAt: saved?.expiresAt ?? null }
  },
  getters: {
    isAuthenticated: (state) => {
      const exp = parseTime(state.expiresAt)
      return Boolean(state.user) && exp !== null && exp > Date.now()
    }
  },
  actions: {
    startSession({ user, expiresAt }) {
      this.user = user
      this.expiresAt = expiresAt
      // story #118 : dates affichées dans le fuseau du profil (sinon celui du navigateur)
      setProfileTimeZone(user?.timeZone)
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ user, expiresAt }))
    },
    /**
     * Session ouverte par le serveur ({user, expiresAt}) : mémorisée, puis langue du compte résolue (story #116,
     * src/stores/locale.js signedIn ; l'éventuel enregistrement de la langue n'est pas attendu).
     */
    openSession(data) {
      this.startSession(data)
      useLocaleStore().signedIn(data.user)
      // story #149 : la préférence de thème du compte prime sur le choix local
      useThemeStore().signedIn(data.user)
    },
    /** Champs de l'utilisateur modifiés (ex. langue enregistrée sur le compte), session inchangée. */
    updateUser(patch) {
      if (!this.user) return
      this.startSession({ user: { ...this.user, ...patch }, expiresAt: this.expiresAt })
    },
    /**
     * Story #122 : profil relu au chargement de la page (GET /api/me), au lieu de se fier seulement à l'utilisateur
     * mémorisé dans le navigateur : langue (et fuseau, rôle admin) changés depuis un autre appareil appliqués.
     * Sans session : rien. Erreur réseau : session mémorisée gardée ; 401 : fin de session (interception globale).
     * Renvoie l'utilisateur relu, ou null.
     */
    async refreshProfile() {
      if (!this.isAuthenticated) return null
      const id = this.user.id
      let user
      try {
        user = await api.getMe()
      } catch {
        return null
      }
      // session fermée ou changée pendant l'appel : la réponse ne la concerne plus
      if (!user || !this.user || this.user.id !== id || user.id !== id) return null
      this.updateUser(user)
      useThemeStore().profileRefreshed(user.theme)
      await useLocaleStore().profileRefreshed(user.locale)
      return user
    },
    /** Session prolongée par le backend (activité => 7 jours de plus). Ignoré si déconnecté entre-temps. */
    extendSession(expiresAt) {
      if (!this.user || parseTime(expiresAt) === null) return
      this.startSession({ user: this.user, expiresAt })
    },
    async login(email, password) {
      this.openSession(await api.login(email, password))
    },
    /**
     * Crée le compte sans ouvrir de session (email à confirmer) ; renvoie la réponse du serveur.
     * Résout d'abord la preuve de travail demandée par le serveur (anti-création de comptes en masse).
     */
    async register(email, password) {
      const { challenge, difficulty } = await api.getRegisterChallenge()
      const proof = difficulty > 0 ? { challenge, nonce: await solveChallenge(challenge, difficulty) } : null
      return api.register(email, password, proof)
    },
    /** Mot de passe changé (identifiants actuels requis) : la session est ouverte. */
    async changePassword(email, currentPassword, newPassword) {
      this.openSession(await api.changePassword(email, currentPassword, newPassword))
    },
    /** Mot de passe oublié : lien reçu par email + nouveau mot de passe => session ouverte (autres sessions fermées). */
    async resetPassword(token, newPassword) {
      this.openSession(await api.resetPassword(token, newPassword))
    },
    /** Lien de vérification cliqué : l'email est confirmé et la session ouverte. */
    async verifyEmail(token) {
      this.openSession(await api.verifyEmail(token))
    },
    /** Déconnexion : révocation côté serveur (cookie effacé), puis oubli local même si le serveur est injoignable. */
    async logout() {
      try {
        await api.logout()
      } catch {
        // Session locale fermée quand même ; le jeton expirera de lui-même.
      } finally {
        this.endSession()
      }
    },
    /**
     * Déconnexion de tous les appareils : le serveur refuse toutes les sessions ouvertes jusqu'ici. En cas
     * d'échec (réseau, 5xx), l'erreur est propagée et la session reste ouverte (rien n'a été révoqué) ;
     * un 401 signifie que la session est déjà fermée.
     */
    async logoutEverywhere() {
      try {
        await api.logoutAll()
      } catch (e) {
        if (e.status !== 401) throw e
      }
      this.endSession()
    },
    /**
     * Session modifiée par un autre onglet (événement `storage` sur STORAGE_KEY) : relit le localStorage sans
     * le réécrire. Renvoie 'ended' (déconnexion, y compris de tous les appareils), 'started' (connexion),
     * 'switched' (autre utilisateur), 'renewed' (même utilisateur, expiration prolongée) ou 'unchanged'.
     */
    syncFromStorage() {
      const saved = load()
      const before = this.user
      if (!saved) {
        if (!before) return 'unchanged'
        this.user = null
        this.expiresAt = null
        setProfileTimeZone(null)
        return 'ended'
      }
      this.user = saved.user
      this.expiresAt = saved.expiresAt
      setProfileTimeZone(saved.user?.timeZone)
      if (!before) return 'started'
      return before.id !== saved.user.id ? 'switched' : 'renewed'
    },
    /** Oublie la session locale (session expirée ou refusée par le backend). */
    endSession() {
      this.user = null
      this.expiresAt = null
      localStorage.removeItem(STORAGE_KEY)
      setProfileTimeZone(null)
      clearAllCorrections()
      useLocaleStore().signedOut()
    }
  }
})
