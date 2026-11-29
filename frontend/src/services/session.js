// Session de l'apprenant : jeton JWT + utilisateur, persistés dans le localStorage.
import { reactive } from 'vue'

const STORAGE_KEY = 'learnai.session'

function load() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    return raw ? JSON.parse(raw) : null
  } catch {
    return null
  }
}

const initial = load()

export const session = reactive({
  token: initial?.token ?? null,
  user: initial?.user ?? null
})

export function isAuthenticated() {
  return Boolean(session.token)
}

export function startSession({ token, user }) {
  session.token = token
  session.user = user
  localStorage.setItem(STORAGE_KEY, JSON.stringify({ token, user }))
}

export function endSession() {
  session.token = null
  session.user = null
  localStorage.removeItem(STORAGE_KEY)
}
