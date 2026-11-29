import { createRouter, createWebHistory } from 'vue-router'
import RegisterView from '../views/RegisterView.vue'
import RoadmapView from '../views/RoadmapView.vue'
import { isAuthenticated } from '../services/session'

export const routes = [
  { path: '/', redirect: () => (isAuthenticated() ? { name: 'roadmap' } : { name: 'register' }) },
  { path: '/register', name: 'register', component: RegisterView, meta: { guestOnly: true } },
  { path: '/roadmap', name: 'roadmap', component: RoadmapView, meta: { requiresAuth: true } },
  { path: '/:pathMatch(.*)*', redirect: '/' }
]

export function installGuards(router) {
  router.beforeEach((to) => {
    if (to.meta.requiresAuth && !isAuthenticated()) return { name: 'register' }
    if (to.meta.guestOnly && isAuthenticated()) return { name: 'roadmap' }
    return true
  })
  return router
}

export function createAppRouter(history = createWebHistory(import.meta.env.BASE_URL)) {
  return installGuards(createRouter({ history, routes }))
}
