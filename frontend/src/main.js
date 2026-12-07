import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import { createAppRouter } from './router'
import { i18n } from './i18n'
import './style.css'

const pinia = createPinia()
// vue-i18n (story #116, API de composition) : langue résolue au chargement par src/i18n.js (profil, choix local,
// navigateur, anglais) ; le sélecteur la change ensuite sans recharger la page.
createApp(App).use(i18n).use(pinia).use(createAppRouter(undefined, pinia)).mount('#app')
