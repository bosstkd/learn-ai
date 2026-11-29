// Client HTTP de l'API. Les chemins sont relatifs au préfixe de l'application (BASE_HREF).

export class ApiError extends Error {
  constructor(status, message, fieldErrors = {}) {
    super(message)
    this.status = status
    this.fieldErrors = fieldErrors
  }
}

/** En-tête par lequel le backend renvoie un jeton renouvelé (session glissante de 7 jours). */
export const RENEWED_TOKEN_HEADER = 'X-Auth-Token'

let tokenRenewedListener = null

/** Enregistre la fonction appelée quand le backend renvoie un jeton renouvelé. */
export function onTokenRenewed(listener) {
  tokenRenewedListener = listener
}

export function apiUrl(path) {
  return `${import.meta.env.BASE_URL}api/${path.replace(/^\/+/, '')}`
}

async function request(path, options = {}) {
  let response
  try {
    response = await fetch(apiUrl(path), {
      ...options,
      headers: { 'Content-Type': 'application/json', Accept: 'application/json', ...(options.headers || {}) }
    })
  } catch {
    throw new ApiError(0, 'Unable to reach the server. Please try again later.')
  }
  const renewed = response.headers?.get?.(RENEWED_TOKEN_HEADER)
  if (renewed && options.headers?.Authorization && tokenRenewedListener) {
    tokenRenewedListener(renewed, options.headers.Authorization.slice('Bearer '.length))
  }
  const data = await response.json().catch(() => null)
  if (!response.ok) {
    throw new ApiError(
      response.status,
      data?.message || 'An unexpected error occurred. Please try again.',
      data?.errors || {}
    )
  }
  return data
}

export function register(email, password) {
  return request('auth/register', { method: 'POST', body: JSON.stringify({ email, password }) })
}

export function login(email, password) {
  return request('auth/login', { method: 'POST', body: JSON.stringify({ email, password }) })
}

/** Roadmap AI engineer avec les statuts propres à l'apprenant authentifié. */
export function getRoadmap(token) {
  return request('roadmap', { method: 'GET', headers: { Authorization: `Bearer ${token}` } })
}

/** Cours et ses sections Markdown ; 403 (ApiError.fieldErrors = prérequis manquants) si verrouillé, 404 s'il n'existe pas. */
export function getCourse(token, courseId) {
  return request(`courses/${encodeURIComponent(courseId)}`, { method: 'GET', headers: { Authorization: `Bearer ${token}` } })
}

/** Questions du positionnement (sans les bonnes réponses). */
export function getPlacementQuestionnaire(token) {
  return request('placement/questionnaire', { method: 'GET', headers: { Authorization: `Bearer ${token}` } })
}

/** Dernier résultat de positionnement ; 404 si l'apprenant ne l'a jamais passé. */
export function getPlacement(token) {
  return request('placement', { method: 'GET', headers: { Authorization: `Bearer ${token}` } })
}

/** Envoie les réponses ({questionId: optionId}) et renvoie le niveau de départ attribué. */
export function submitPlacement(token, answers) {
  return request('placement', {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify({ answers })
  })
}
