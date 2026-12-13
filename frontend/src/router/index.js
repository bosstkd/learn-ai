import { createRouter, createWebHistory } from 'vue-router'
import { scrollBehavior } from './scrollToHash'
const LoginView = () => import('../views/LoginView.vue')
// Story #120 : connexion et inscription chargées à la demande (bundle d'entrée < 100 kB avec les composants de la charte).
const RegisterView = () => import('../views/RegisterView.vue')
// Story #122 : page roadmap détaillée chargée à la demande (l'accueil est le tableau de bord) : marge du bundle d'entrée.
const RoadmapView = () => import('../views/RoadmapView.vue')
// Story #125 : tableau de bord (page d'accueil) chargé à la demande aussi : marge du bundle d'entrée.
const DashboardView = () => import('../views/DashboardView.vue')
import { STORAGE_KEY, useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'
import { useThemeStore } from '../stores/theme'
import { THEME_STORAGE_KEY } from '../theme'
import { useLocaleStore } from '../stores/locale'
import { LOCALE_STORAGE_KEY, messagesReady } from '../i18n'
import { onSessionRenewed, onUnauthorized } from '../services/api'

// Page de cours chargée à la demande : markdown-it, highlight.js et KaTeX restent hors du bundle initial.
const CourseView = () => import('../views/CourseView.vue')
// Story #114 : pages hors du parcours d'arrivée (profil, positionnement) chargées à la demande, avec leurs textes
// (src/accountMessages.js) : le bundle d'entrée garde de la marge sous sa limite (scripts/check-bundle.mjs).
const ProfileView = () => import('../views/ProfileView.vue')
const PlacementView = () => import('../views/PlacementView.vue')
// Pages ouvertes depuis un email ou en cas d'oubli : rarement visitées, chargées à la demande (story #114).
const VerifyEmailView = () => import('../views/VerifyEmailView.vue')
const ChangePasswordView = () => import('../views/ChangePasswordView.vue')
const ForgotPasswordView = () => import('../views/ForgotPasswordView.vue')
const ResetPasswordView = () => import('../views/ResetPasswordView.vue')
// Story #146 : désinscription des rappels de révision en un clic (lien signé de l'email, sans connexion).
const UnsubscribeView = () => import('../views/UnsubscribeView.vue')
const ExamView = () => import('../views/ExamView.vue')
const CourseTakeawaysView = () => import('../views/CourseTakeawaysView.vue')
const FlashcardReviewView = () => import('../views/FlashcardReviewView.vue')
const ReviewQuizView = () => import('../views/ReviewQuizView.vue')
const WeeklyQuizView = () => import('../views/WeeklyQuizView.vue')
// Story #142 : glossaire des termes techniques (API du glossaire, story #140).
const GlossaryView = () => import('../views/GlossaryView.vue')
const AdminView = () => import('../views/AdminView.vue')
const AdminContentView = () => import('../views/AdminContentView.vue')

/**
 * Story #119 : page de référence de la charte (/styleguide), environnements de TEST seulement (constante de
 * compilation, vite.config.js : dev, Vitest, build avec STYLEGUIDE=true). En production, route et morceau absents.
 */
export const STYLEGUIDE_ENABLED = __LEARNAI_STYLEGUIDE__ === true
const styleguideRoutes = STYLEGUIDE_ENABLED
  ? [{ path: '/styleguide', name: 'styleguide', component: () => import('../views/StyleguideView.vue') }]
  : []
/**
 * Story #120 : mêmes environnements de TEST : `window.__learnaiPseudoLocale()` passe l'écran AFFICHÉ en pseudo-langue
 * allongée de 40 % (src/pseudoLocale.js, textes de l'écran, et story #123 ceux des écrans ouverts ensuite), pour les tests Playwright de mise en page
 * (e2e/tests/charter.spec.mjs). Absent des builds de production (constante fausse => code retiré).
 */
if (STYLEGUIDE_ENABLED && typeof window !== 'undefined') {
  window.__learnaiPseudoLocale = () => import('../pseudoLocale').then((m) => m.enablePseudoLocale())
}

export const routes = [
  // Page d'accueil de l'apprenant connecté (story #29) : tableau de bord de progression.
  { path: '/', redirect: { name: 'dashboard' } },
  { path: '/login', name: 'login', component: LoginView, meta: { guestOnly: true } },
  { path: '/register', name: 'register', component: RegisterView, meta: { guestOnly: true } },
  // Lien reçu par email : accessible connecté ou non (le jeton fait foi).
  { path: '/verify-email', name: 'verify-email', component: VerifyEmailView },
  // Mot de passe oublié : demande du lien (invités), puis page du lien reçu (sans garde : le jeton fait foi).
  { path: '/forgot-password', name: 'forgot-password', component: ForgotPasswordView, meta: { guestOnly: true } },
  { path: '/reset-password', name: 'reset-password', component: ResetPasswordView },
  // Story #146 : lien « se désabonner » des rappels : sans garde (le jeton signé fait foi), confirmation par un bouton.
  { path: '/unsubscribe', name: 'unsubscribe', component: UnsubscribeView },
  { path: '/dashboard', name: 'dashboard', component: DashboardView, meta: { requiresAuth: true } },
  { path: '/roadmap', name: 'roadmap', component: RoadmapView, meta: { requiresAuth: true } },
  { path: '/profile', name: 'profile', component: ProfileView, meta: { requiresAuth: true } },
  { path: '/placement', name: 'placement', component: PlacementView, meta: { requiresAuth: true } },
  // Mot de passe antérieur à la règle actuelle (403 au login) : à changer avant d'ouvrir une session.
  { path: '/change-password', name: 'change-password', component: ChangePasswordView },
  { path: '/courses/:courseId', name: 'course', component: CourseView, meta: { requiresAuth: true } },
  // Récapitulatif des points clés de toutes les sections d'un cours (story #26).
  { path: '/courses/:courseId/takeaways', name: 'course-takeaways', component: CourseTakeawaysView, meta: { requiresAuth: true } },
  { path: '/courses/:courseId/exam', name: 'exam', component: ExamView, meta: { requiresAuth: true } },
  // Révision du jour des flashcards (répétition espacée SM-2) de la roadmap choisie.
  { path: '/reviews', name: 'reviews', component: FlashcardReviewView, meta: { requiresAuth: true } },
  { path: '/reviews/quiz', name: 'review-quiz', component: ReviewQuizView, meta: { requiresAuth: true } },
  { path: '/reviews/weekly', name: 'weekly-quiz', component: WeeklyQuizView, meta: { requiresAuth: true } },
  { path: '/glossary', name: 'glossary', component: GlossaryView, meta: { requiresAuth: true } },
  // Administration de la banque d'examen (story #102) : comptes administrateurs seulement (le serveur vérifie aussi).
  { path: '/admin', name: 'admin', component: AdminView, meta: { requiresAuth: true, requiresAdmin: true } },
  // Gestion du contenu pédagogique (story #30) : étapes, cours (éditeur Markdown + aperçu), examens, flashcards.
  { path: '/admin/content', name: 'admin-content', component: AdminContentView, meta: { requiresAuth: true, requiresAdmin: true } },
  // Story #119 : charte et composants de base, sans connexion (tests seulement, voir STYLEGUIDE_ENABLED).
  ...styleguideRoutes,
  { path: '/:pathMatch(.*)*', redirect: '/' }
]

/** Page d'accueil après la connexion (story #29). */
export const HOME = { name: 'dashboard' }

/** Pages d'accueil : inutile de les mémoriser comme destination après reconnexion. */
function loginQuery(fullPath) {
  return fullPath !== '/roadmap' && fullPath !== '/dashboard' ? { redirect: fullPath } : {}
}

/** N'accepte qu'un chemin interne (évite les redirections ouvertes après connexion). */
export function safeRedirect(value) {
  return typeof value === 'string' && value.startsWith('/') && !value.startsWith('//') ? value : null
}

let storageListener = null

/**
 * Déconnexion/connexion synchronisée entre onglets : le localStorage (STORAGE_KEY) est partagé, et l'événement
 * `storage` prévient les AUTRES onglets de chaque modification. Un onglet resté ouvert sur une page protégée
 * quitte aussitôt l'affichage de l'apprenant (au lieu d'attendre le 401 de sa prochaine requête).
 */
function syncSessionAcrossTabs(router, pinia) {
  if (typeof window === 'undefined') return
  if (storageListener) window.removeEventListener('storage', storageListener)
  storageListener = (event) => {
    // Langue choisie dans un autre onglet (story #116) : appliquée ici aussi, sans rechargement.
    if (event.key === LOCALE_STORAGE_KEY) {
      useLocaleStore(pinia).syncFromStorage(event.newValue)
      return
    }
    // Story #149 : thème choisi dans un autre onglet.
    if (event.key === THEME_STORAGE_KEY) {
      useThemeStore(pinia).syncFromStorage()
      return
    }
    if (event.key !== STORAGE_KEY && event.key !== null) return // null : localStorage.clear()
    const change = useAuthStore(pinia).syncFromStorage()
    const current = router.currentRoute.value
    if (change === 'ended' || change === 'switched') useRoadmapStore(pinia).clear()
    if (change === 'ended' && current.meta.requiresAuth) {
      router.replace({ name: 'login', query: loginQuery(current.fullPath) })
    } else if (change === 'switched') {
      router.replace(HOME)
    } else if (change === 'started' && current.meta.guestOnly) {
      router.replace(safeRedirect(current.query.redirect) || HOME)
    }
  }
  window.addEventListener('storage', storageListener)
}

export function installGuards(router, pinia) {
  syncSessionAcrossTabs(router, pinia)
  // Story #149 : thème déjà posé par le script en ligne d'index.html ; le store suit ensuite le système.
  useThemeStore(pinia).refresh()
  useThemeStore(pinia).watchSystem()
  // Session glissante : le backend prolonge le cookie et indique la nouvelle expiration.
  onSessionRenewed((expiresAt) => useAuthStore(pinia).extendSession(expiresAt))
  // Tout 401 d'une requête authentifiée ferme la session locale et renvoie vers la connexion,
  // quelle que soit la page qui a fait l'appel (jeton refusé par le serveur).
  onUnauthorized(() => {
    const auth = useAuthStore(pinia)
    if (!auth.user) return
    auth.endSession()
    useRoadmapStore(pinia).clear()
    const current = router.currentRoute.value
    if (current.meta.requiresAuth) {
      router.replace({ name: 'login', query: loginQuery(current.fullPath) })
    }
  })
  // Chaque navigation (y compris retour arrière/avant du navigateur) repasse par cette garde :
  // après déconnexion, aucune page protégée n'est réaffichée.
  // Story #132 : lien d'email portant la langue du compte (`?lang=fr|en`) : langue appliquée (avant la connexion
  // comprise) puis paramètre retiré de l'adresse (jeton et autres paramètres gardés). La page de référence garde
  // son propre `?lang=fr|en|pseudo`.
  router.beforeEach(async (to) => {
    if (typeof to.query.lang !== 'string' || to.name === 'styleguide') return true
    const { lang, ...query } = to.query
    await useLocaleStore(pinia).fromLink(lang)
    return { path: to.path, query, hash: to.hash, replace: true }
  })
  router.beforeEach((to) => {
    const auth = useAuthStore(pinia)
    if (to.meta.requiresAuth && !auth.isAuthenticated) {
      if (auth.user) {
        // Session expirée : on nettoie la session locale et les données de l'apprenant.
        auth.endSession()
        useRoadmapStore(pinia).clear()
      }
      return { name: 'login', query: loginQuery(to.fullPath) }
    }
    if (to.meta.guestOnly && auth.isAuthenticated) return HOME
    if (to.meta.requiresAdmin && !auth.user?.admin) return { name: 'roadmap' }
    return true
  })
  // Story #122 : composants de la page résolus (leurs catalogues src/*Messages.js enregistrés) : en français, la
  // page attend l'arrivée de ses textes (morceau séparé) au lieu de s'afficher un instant en anglais.
  router.beforeResolve(() => messagesReady())
  return router
}

export function createAppRouter(history = createWebHistory(import.meta.env.BASE_URL), pinia) {
  // Story #156 : un lien à ancre (/profile#reminders) défile jusqu'à sa section.
  return installGuards(createRouter({ history, routes, scrollBehavior }), pinia)
}
