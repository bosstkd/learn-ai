// Langue de l'interface (story #116). Priorité : langue du profil, puis choix local (localStorage
// LOCALE_STORAGE_KEY), puis langue du navigateur, puis anglais (src/i18n.js resolveLocale/initialLocale).
// - visiteur : le choix est gardé localement (retrouvé après fermeture du navigateur) et retenu comme « choix
//   explicite » jusqu'à la connexion ;
// - connecté : le choix est aussi enregistré sur le compte (PATCH /api/me/locale -> User.locale) ; échec => choix
//   local conservé + bandeau « Langue non enregistrée sur votre compte. Réessayer » (saveFailed, retry()) ;
// - à la connexion (signedIn) : choix explicite fait avant => il met à jour le profil ; sinon langue du profil
//   appliquée, avec le message « Langue de votre compte appliquée : … Changer » si elle diffère de la langue
//   locale ; profil vide => il prend la langue locale.
// Changer de langue ne recharge rien : les textes sont réactifs (src/i18n.js), l'état des pages est conservé.
import { defineStore } from 'pinia'
import { changeLocale, currentLocale, isLocaleLoaded, isSupportedLocale, setLocale, storeLocale } from '../i18n'
import * as api from '../services/api'
import { useAuthStore } from './auth'

export const useLocaleStore = defineStore('locale', {
  state: () => ({
    locale: currentLocale(),
    /** Choix fait par un visiteur depuis le chargement de la page (écran de connexion…) : il prime sur le profil. */
    explicitChoice: false,
    /** Langue du compte appliquée à la connexion : {locale, previous} (message affiché dans la langue précédente). */
    notice: null,
    /** Dernier enregistrement sur le compte en échec (le choix local est conservé). */
    saveFailed: false,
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
      this.saving = true
      try {
        await api.saveLocale(locale)
        if (this.locale === locale) this.saveFailed = false
        useAuthStore().updateUser({ locale })
      } catch (e) {
        if (this.locale === locale) this.saveFailed = e?.status !== 401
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
      const explicit = this.explicitChoice
      this.explicitChoice = false
      this.notice = null
      this.saveFailed = false
      if (explicit || profile === null) {
        if (profile !== this.locale) await this.save()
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
     * langue, ou choix en cours d'enregistrement : rien.
     */
    async profileRefreshed(profile) {
      if (!isSupportedLocale(profile) || profile === this.locale || this.saving) return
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
      this.notice = null
      this.saveFailed = false
      this.explicitChoice = false
    }
  }
})
