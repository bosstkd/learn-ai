// Story #149 : préférence de thème (system | light | dark), comme la langue (src/stores/locale.js) :
// - visiteur : choix gardé dans localStorage (THEME_STORAGE_KEY) ; sans choix, le système décide ;
// - connecté : la préférence du COMPTE (User.theme, null = système) PRIME sur localStorage et y est recopiée ;
//   un choix est enregistré par PATCH /api/me/theme ($set ciblé côté serveur) ; échec (hors 401) => choix local gardé,
//   message `theme-save-failed` ;
// - à la connexion (signedIn) : choix explicite fait avant sur cette page ET compte sans préférence => il est
//   enregistré sur le compte ; sinon la préférence du compte est appliquée.
import { defineStore } from 'pinia'
import {
  accountValueOf, applyTheme, isThemePreference, preferenceOfAccount, resolveTheme, storePreference, storedPreference,
  systemPrefersDark, watchSystemTheme
} from '../theme'
import * as api from '../services/api'
import { useAuthStore } from './auth'

let unwatch = null

export const useThemeStore = defineStore('theme', {
  state: () => ({
    preference: storedPreference(),
    theme: resolveTheme(storedPreference(), systemPrefersDark()),
    explicitChoice: false,
    saveFailed: false,
    saving: false
  }),
  actions: {
    /** Applique une préférence à la page et la recopie dans localStorage (sans appel à l'API). */
    apply(preference) {
      if (!isThemePreference(preference)) return
      this.preference = preference
      storePreference(preference)
      this.refresh()
    },
    /** Recalcule le thème effectif (préférence ou système) et le pose sur <html>. */
    refresh() {
      this.theme = resolveTheme(this.preference, systemPrefersDark())
      applyTheme(this.theme)
    },
    /** Suit les changements du système tant que la préférence est « système » (un seul abonnement). */
    watchSystem() {
      if (unwatch) unwatch()
      unwatch = watchSystemTheme(() => {
        if (this.preference === 'system') this.refresh()
      })
    },
    /** Choix dans la bascule. */
    async choose(preference) {
      if (!isThemePreference(preference)) return
      this.apply(preference)
      if (useAuthStore().isAuthenticated) {
        await this.save()
      } else {
        this.explicitChoice = true
        this.saveFailed = false
      }
    },
    /** Enregistre la préférence affichée sur le compte. */
    async save() {
      const preference = this.preference
      this.saving = true
      try {
        await api.saveTheme(accountValueOf(preference))
        if (this.preference === preference) this.saveFailed = false
        useAuthStore().updateUser({ theme: accountValueOf(preference) })
      } catch (e) {
        if (this.preference === preference) this.saveFailed = e?.status !== 401
      } finally {
        this.saving = false
      }
    },
    retry() {
      return this.save()
    },
    /** Session ouverte : la préférence du compte prime (sauf choix explicite fait avant avec un compte sans préférence). */
    async signedIn(user) {
      const account = user?.theme === 'light' || user?.theme === 'dark' ? user.theme : null
      const explicit = this.explicitChoice
      this.explicitChoice = false
      this.saveFailed = false
      if (explicit && account === null && this.preference !== 'system') return this.save()
      this.apply(preferenceOfAccount(account))
    },
    /** Profil relu au chargement (auth.refreshProfile) : préférence du compte appliquée si elle a changé. */
    profileRefreshed(theme) {
      if (this.saving || this.saveFailed) return
      const preference = preferenceOfAccount(theme)
      if (preference !== this.preference) this.apply(preference)
    },
    /** Préférence changée dans un autre onglet (événement storage) : appliquée ici, sans enregistrement. */
    syncFromStorage() {
      const preference = storedPreference()
      if (preference !== this.preference) {
        this.preference = preference
        this.refresh()
      }
    }
  }
})
