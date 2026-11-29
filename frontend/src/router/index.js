import { createRouter, createWebHistory } from 'vue-router'
import LoginView from '../views/LoginView.vue'
import RegisterView from '../views/RegisterView.vue'
import RoadmapView from '../views/RoadmapView.vue'
import ProfileView from '../views/ProfileView.vue'
import PlacementView from '../views/PlacementView.vue'
import { useAuthStore } from '../stores/auth'
import { useRoadmapStore } from '../stores/roadmap'
import { onTokenRenewed } from '../services/api'

// Page de cours chargée à la demande : markdown-it, highlight.js et KaTeX restent hors du bundle initial.
const CourseView = () => import('../views/CourseView.vue')

export const routes = [
  { path: '/', redirect: { name: 'roadmap' } },
  { path: '/login', name: 'login', component: LoginView, meta: { guestOnly: true } },
  { path: '/register', name: 'register', component: RegisterView, meta: { guestOnly: true } },
  { path: '/roadmap', name: 'roadmap', component: RoadmapView, meta: { requiresAuth: true } },
  { path: '/profile', name: 'profile', component: ProfileView, meta: { requiresAuth: true } },
  { path: '/placement', name: 'placement', component: PlacementView, meta: { requiresAuth: true } },
  { path: '/courses/:courseId', name: 'course', component: CourseView, meta: { requiresAuth: true } },
  { path: '/:pathMatch(.*)*', redirect: '/' }
]

/** N'accepte qu'un chemin interne (évite les redirections ouvertes après connexion). */
export function safeRedirect(value) {
  return typeof value === 'string' && value.startsWith('/') && !value.startsWith('//') ? value : null
}

export function installGuards(router, pinia) {
  // Session glissante : chaque jeton renouvelé par le backend remplace le jeton courant.
  onTokenRenewed((token, previousToken) => useAuthStore(pinia).renewToken(token, previousToken))
  router.beforeEach((to) => {
    const auth = useAuthStore(pinia)
    if (to.meta.requiresAuth && !auth.isAuthenticated) {
      if (auth.token) {
        // Jeton expiré : on nettoie la session locale et les données de l'apprenant.
        auth.logout()
        useRoadmapStore(pinia).clear()
      }
      return { name: 'login', query: to.fullPath !== '/roadmap' ? { redirect: to.fullPath } : {} }
    }
    if (to.meta.guestOnly && auth.isAuthenticated) return { name: 'roadmap' }
    return true
  })
  return router
}

export function createAppRouter(history = createWebHistory(import.meta.env.BASE_URL), pinia) {
  return installGuards(createRouter({ history, routes }), pinia)
}
