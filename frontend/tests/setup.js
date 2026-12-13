// Chargé avant chaque fichier de test (vite.config.js) : cookie CSRF présent, comme dans le navigateur après
// la première réponse de l'API. Les tests du jeton CSRF eux-mêmes l'effacent (tests/csrf.test.js).
import { afterEach } from 'vitest'
import { LOCALE_STORAGE_KEY, PENDING_LOCALE_STORAGE_KEY, addMessages, missingKeys, setLocale, setProfileTimeZone } from '../src/i18n'
import fr from '../src/locales/fr.json'
import learningFr from '../src/locales/learning/fr.json'
import examFr from '../src/locales/exam/fr.json'
import accountFr from '../src/locales/account/fr.json'
import adminFr from '../src/locales/admin/fr.json'
import styleguideFr from '../src/locales/styleguide/fr.json'
import dashboardFr from '../src/locales/dashboard/fr.json'
import accessFr from '../src/locales/access/fr.json'

// Story #122 : en production, le français est chargé à la demande (morceaux séparés, src/i18n.js loadLocale) ;
// les tests l'ont tout de suite (setLocale('fr') synchrone, comme avant). Le chargement à la demande lui-même est
// vérifié par tests/localeLoading.test.js (module i18n neuf, sans ce préchargement).
for (const [part, messages] of Object.entries({
  entry: fr, learning: learningFr, exam: examFr, account: accountFr, admin: adminFr, styleguide: styleguideFr, dashboard: dashboardFr, access: accessFr
})) addMessages('fr', messages, part)

document.cookie = 'XSRF-TOKEN=test-csrf-token; path=/'

afterEach(() => {
  // Story #116 : une clé de traduction manquante fait échouer le test (gestionnaire « missing » de vue-i18n, qui lève
  // aussi une erreur au moment de l'appel), même si l'erreur a été avalée par un gestionnaire d'erreurs de Vue.
  const missing = missingKeys.splice(0)
  // langue remise à l'anglais entre deux tests (la langue active est globale au module i18n)
  setLocale('en')
  // story #118 : fuseau du profil oublié entre deux tests (dates dans le fuseau de la machine, comme avant)
  setProfileTimeZone(null)
  localStorage.removeItem(LOCALE_STORAGE_KEY)
  localStorage.removeItem(PENDING_LOCALE_STORAGE_KEY)
  // story #149 : thème oublié entre deux tests
  localStorage.removeItem('learnai.theme')
  localStorage.removeItem('learnai.studyTime.pending') // story #157 : file de renvoi du temps d'apprentissage
  document.documentElement.removeAttribute('data-theme')
  if (missing.length) throw new Error(`Missing translation(s): ${missing.join(', ')}`)
})
