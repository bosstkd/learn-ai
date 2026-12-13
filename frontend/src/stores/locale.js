// Langue de l'interface (story #116). Priorité : langue du profil, puis choix local (localStorage
// LOCALE_STORAGE_KEY), puis langue du navigateur, puis anglais (src/i18n.js resolveLocale/initialLocale).
// - visiteur : le choix est gardé localement (retrouvé après fermeture du navigateur) et retenu comme « choix
//   explicite » jusqu'à la connexion ;
// - connecté : le choix est aussi enregistré sur le compte (PATCH /api/me/locale -> User.locale) ; échec => choix
//   local conservé + bandeau « Langue non enregistrée sur votre compte. Réessayer » (saveFailed, retry()) ;
// - à la connexion (signedIn) : choix explicite fait avant => il met à jour le profil ; sinon langue du profil
//   appliquée, avec le message « Langue de votre compte appliquée : … Changer » si elle diffère de la langue
//   locale ; profil vide => il prend la langue locale.
// - story #124 : un choix d'utilisateur connecté dont l'enregistrement a échoué est gardé comme « en attente »
//   (PENDING_LOCALE_STORAGE_KEY, lié au compte) : plus récent que le profil, il l'emporte au rechargement (bandeau
//   d'échec réaffiché) et l'enregistrement est retenté quand le profil est relu (profileRefreshed) ou à la connexion.
// Changer de langue ne recharge rien : les textes sont réactifs (src/i18n.js), l'état des pages est conservé.
import { defineStore } from 'pinia'
import {
  changeLocale, clearPendingLocale, currentLocale, isLocaleLoaded, isSupportedLocale, pendingLocale, sessionPendingLocale,
  setLocale, storeLocale, storePendingLocale
} from '../i18n'
import * as api from '../services/api'
import { useAuthStore } from './auth'

export const useLocaleStore = defineStore('locale', {
  state: () => ({
    locale: currentLocale(),
    /** Choix fait par un visiteur depuis le chargement de la page (écran de connexion…) : il prime sur le profil. */
    explicitChoice: false,
    /** Langue du compte appliquée à la connexion : {locale, previous} (message affiché dans la langue précédente). */
    notice: null,
    /** Dernier enregistrement sur le compte en échec (le choix local est conservé, même après rechargement). */
    saveFailed: sessionPendingLocale() !== null,
    saving: false
  }),
  actions: {
    /**
     * Applique une langue à l'interface et la mémorise localement (sans appel à l'API). Story #122 : le catalogue de
     * la langue est chargé d'abord s'il ne l'est pas encore (morceau séparé) ; le choix le plus récent l'emporte.
     */
    async apply(locale) {
      if (!isSupportedLocale(locale)) return
      this.locale = locale
      storeLocale(locale)
      if (isLocaleLoaded(locale)) return setLocale(locale) // déjà chargé : changement immédiat
      const applied = await changeLocale(locale)
      if (this.locale !== locale) changeLocale(this.locale) // choix plus récent pendant le chargement
      return applied
    },
    /**
     * Story #132 : lien d'email (`?lang=fr|en`, langue du compte destinataire, `EmailLinks` côté serveur) : la page
     * s'ouvre dans cette langue, connexion comprise. Ce n'est PAS un choix explicite (rien n'est enregistré sur le
     * compte) ; connecté avec une langue de profil, le profil l'emporte (déjà appliqué).
     */
    async fromLink(locale) {
      if (!isSupportedLocale(locale)) return
      const profile = useAuthStore().isAuthenticated ? useAuthStore().user?.locale : null
      if (isSupportedLocale(profile)) return
      if (locale !== this.locale) {
        this.notice = null
        await this.apply(locale)
      }
    },
    /** Choix de l'utilisateur dans le sélecteur. */
    async choose(locale) {
      if (!isSupportedLocale(locale) || locale === this.locale) return
      const applying = this.apply(locale)
      this.notice = null
      await applying
      if (useAuthStore().isAuthenticated) {
        await this.save()
      } else {
        this.explicitChoice = true
        this.saveFailed = false
      }
    },
    /** Enregistre la langue active sur le compte ; échec (hors 401, traité globalement) => bandeau de relance. */
    async save() {
      const locale = this.locale
      const userId = useAuthStore().user?.id
      this.saving = true
      try {
        await api.saveLocale(locale)
        if (this.locale === locale) {
          this.saveFailed = false
          clearPendingLocale()
        }
        useAuthStore().updateUser({ locale })
      } catch (e) {
        if (this.locale === locale) {
          this.saveFailed = e?.status !== 401
          if (this.saveFailed && userId) storePendingLocale(userId, locale)
        }
      } finally {
        this.saving = false
      }
    },
    /** Lien « Réessayer » du bandeau d'échec. */
    retry() {
      return this.save()
    },
    /** Session ouverte (connexion, vérification d'email, changement ou réinitialisation du mot de passe). */
    async signedIn(user) {
      const profile = isSupportedLocale(user?.locale) ? user.locale : null
      // choix non enregistré de CE compte (story #124) : aussi explicite qu'un choix fait avant la connexion
      const pending = pendingLocale(user?.id)
      if (pending && pending !== this.locale) await this.apply(pending)
      const explicit = this.explicitChoice || pending !== null
      this.explicitChoice = false
      this.notice = null
      this.saveFailed = false
      if (explicit || profile === null) {
        if (profile !== this.locale) await this.save()
        else if (pending) clearPendingLocale() // déjà la langue du profil
        return
      }
      if (profile !== this.locale) {
        const previous = this.locale
        this.notice = { locale: profile, previous }
        await this.apply(profile)
      }
    },
    /**
     * Story #122 : langue du profil relue au chargement de la page (auth.refreshProfile) : appliquée si elle diffère
     * de la langue affichée (changée depuis un autre appareil), sans nouvel enregistrement ni message. Profil sans
     * langue, ou choix en cours d'enregistrement : rien. Story #124 : choix non enregistré de ce compte => il garde la
     * priorité (plus récent que le profil) et son enregistrement est retenté ; le profil n'est pas appliqué.
     */
    async profileRefreshed(profile) {
      if (this.saving) return
      const pending = pendingLocale(useAuthStore().user?.id)
      if (pending) {
        if (pending === profile) {
          clearPendingLocale()
          this.saveFailed = false
          return
        }
        if (pending !== this.locale) await this.apply(pending)
        return this.save()
      }
      if (!isSupportedLocale(profile) || profile === this.locale) return
      this.notice = null
      this.saveFailed = false
      await this.apply(profile)
    },
    /** Lien « Changer » du message : revient à la langue précédente (et l'enregistre sur le compte). */
    async revertNotice() {
      const previous = this.notice?.previous
      this.notice = null
      if (previous) await this.choose(previous)
    },
    /** Langue changée dans un autre onglet (événement storage) : appliquée ici, sans nouvel enregistrement. */
    async syncFromStorage(locale) {
      if (isSupportedLocale(locale) && locale !== this.locale) {
        this.locale = locale
        this.notice = null
        if (isLocaleLoaded(locale)) setLocale(locale)
        else await changeLocale(locale)
      }
    },
    /** Fin de session : messages liés au compte effacés, la langue locale reste. */
    signedOut() {
      clearPendingLocale()
      this.notice = null
      this.saveFailed = false
      this.explicitChoice = false
    }
  }
})
