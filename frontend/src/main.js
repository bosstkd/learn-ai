import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import { createAppRouter } from './router'
import { useAuthStore } from './stores/auth'
import { currentLocale, i18n, loadLocale } from './i18n'
// Story #125 : le tableau de bord est chargé à la demande ; les composants de base qu'il importait (UiAlert, UiButton,
// UiCard) restent dans l'entrée pour que leur CSS précède les feuilles d'écran de style.css : sinon, chargé plus
// tard avec une page, il écraserait leurs règles de même spécificité (ex. marges de .auth-card).
import './components/ui/UiAlert.vue'
import './components/ui/UiButton.vue'
import './components/ui/UiCard.vue'
import './style.css'

const pinia = createPinia()
// vue-i18n (story #116, API de composition) : langue résolue au chargement par src/i18n.js (profil, choix local,
// navigateur, anglais) ; le sélecteur la change ensuite sans recharger la page.
// Story #122 : seul l'anglais est dans le bundle d'entrée ; si la langue initiale est le français, son catalogue
// (morceau séparé) est chargé AVANT le montage (aucun texte anglais affiché le temps du chargement ; en cas d'échec
// réseau, l'interface s'affiche en anglais).
loadLocale(currentLocale()).finally(() => {
  createApp(App).use(i18n).use(pinia).use(createAppRouter(undefined, pinia)).mount('#app')
  // Story #122 : profil relu sur le serveur (langue changée depuis un autre appareil), sans retarder l'affichage.
  useAuthStore(pinia).refreshProfile()
})
