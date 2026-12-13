// Administration (banque d'examen, administrateurs, adresse publique, relecture experte ; rôle administrateur) :
// module chargé avec l'écran d'administration seulement, HORS du bundle d'entrée (story #115, contrôlé par
// scripts/check-bundle.mjs). Le contenu pédagogique a son propre module (adminContentApi.js).
import { request } from './api'

// --- Administration de la banque d'examen (story #102, rôle administrateur : ADMIN_EMAILS) ---

const adminQuestionPath = (courseId, questionId) =>
  `admin/exams/questions/${encodeURIComponent(courseId)}/${encodeURIComponent(questionId)}`
const adminConflictPath = (courseId, questionId) =>
  `admin/exams/conflicts/${encodeURIComponent(courseId)}/${encodeURIComponent(questionId)}`

/** Modifications faites en base à reporter dans les fichiers relus : {count, edits[]} (export de `adopt`). */
export function getAdminExamEdits() {
  return request('admin/exams/edits', { method: 'GET' })
}

/** Conflits de fusion à arbitrer : [{courseId, questionId, detectedAt, current, fields[{name, file, database}]}]. */
export function getAdminExamConflicts() {
  return request('admin/exams/conflicts', { method: 'GET' })
}

/** Arbitre un conflit : champs dont la version faite en base est rétablie ; renvoie la question. */
export function resolveAdminExamConflict(courseId, questionId, keepDatabase) {
  return request(adminConflictPath(courseId, questionId), { method: 'POST', body: JSON.stringify({ keepDatabase }) })
}

/** Écarte un conflit (le fichier relu reste ; la version faite en base reste au journal). */
export function dismissAdminExamConflict(courseId, questionId) {
  return request(adminConflictPath(courseId, questionId), { method: 'DELETE' })
}

/** Question en base (format fichier), son empreinte et ses versions journalisées. */
export function getAdminExamQuestion(courseId, questionId) {
  return request(adminQuestionPath(courseId, questionId), { method: 'GET' })
}

/** Enregistre une nouvelle version (journalisée) ; 409 si la version affichée (`fingerprint`) a changé. */
export function saveAdminExamQuestion(courseId, questionId, fingerprint, question) {
  return request(adminQuestionPath(courseId, questionId), {
    method: 'PUT', body: JSON.stringify({ fingerprint, question })
  })
}

// --- Gestion des administrateurs (story #103) ---

/** Administrateurs : [{email, owner, grantedBy, grantedAt}] (owner = ADMIN_EMAILS, non retirable). */
export function getAdmins() {
  return request('admin/admins', { method: 'GET' })
}

/** Accorde le rôle administrateur au compte `email` (404 si aucun compte). */
export function grantAdmin(email) {
  return request('admin/admins', { method: 'POST', body: JSON.stringify({ email }) })
}

/** Retire le rôle accordé (409 pour un propriétaire ou soi-même). */
export function revokeAdmin(email) {
  return request(`admin/admins/${encodeURIComponent(email)}`, { method: 'DELETE' })
}

// --- Adresse publique des liens des emails (story #96) ---

/** {configured, configuredLocalOnly, stored|null {url, setBy, setAt}, effective, effectiveLocalOnly}. */
export function getPublicUrl() {
  return request('admin/public-url', { method: 'GET' })
}

/** Enregistre l'adresse publique (URL http(s) absolue) ; 400 errors.url sinon. */
export function savePublicUrl(url) {
  return request('admin/public-url', { method: 'PUT', body: JSON.stringify({ url }) })
}

/** Revient à APP_PUBLIC_URL. */
export function resetPublicUrl() {
  return request('admin/public-url', { method: 'DELETE' })
}

/** Adresse publique de l'interface telle que le navigateur la voit (origine + préfixe BASE_HREF). */
export function currentPublicUrl() {
  const base = import.meta.env.BASE_URL
  return window.location.origin + (base.startsWith('/') ? base : `/${base}`)
}

// --- Relecture experte en ligne (story #103) : vrai/faux et liens question -> section ---

/** Éléments à confirmer : {pending, confirmedOnline, items[{kind, courseId, questionId, sha256, ...}]}. */
export function getExpertReviewItems(courseId = null) {
  const query = courseId ? `?courseId=${encodeURIComponent(courseId)}` : ''
  return request(`admin/reviews/items${query}`, { method: 'GET' })
}

/** Confirme (ou retire la confirmation d') un élément affiché avec son empreinte ; 409 s'il a changé. */
export function confirmExpertReviewItem(item, confirmed) {
  const path = `admin/reviews/items/${encodeURIComponent(item.kind)}/${encodeURIComponent(item.courseId)}/` +
    encodeURIComponent(item.questionId)
  return request(path, { method: 'PUT', body: JSON.stringify({ sha256: item.sha256, confirmed }) })
}

/** Fiche cochée de mes confirmations : {fileName, content} (pour course-review.py confirm --sheet). */
export function getExpertReviewSheet() {
  return request('admin/reviews/sheet', { method: 'GET' })
}

/**
 * Story #121 : banques de rappel modifiées en ligne absentes des fichiers livrés : {fileName, format,
 * edits[{courseId, fingerprint, fileFingerprint, updatedAt, base|null, edited}]} (pour course-review.py adopt-recall).
 */
export function getRecallEdits() {
  return request('admin/recall/edits', { method: 'GET' })
}

/**
 * Story #125 : durées des séances de révision enregistrées et budget par carte calibré : {secondsPerCard, measured,
 * sessions, learners, cards, medianSecondsPerCard|null, p90SecondsPerCard|null, targetSessions,
 * targetSessionsWithinTarget, ignoredSessions, since}.
 */
export function getReviewTiming() {
  return request('admin/review-timing', { method: 'GET' })
}

/**
 * Story #138 : seuils du calibrage revus par un administrateur ({minSessions, minLearners, maxSecondsPerCard}),
 * appliqués tout de suite ; renvoie le nouveau calibrage (+ `configuredThresholds`, `thresholdsReview`).
 */
export function saveReviewTimingThresholds(thresholds) {
  return request('admin/review-timing/thresholds', { method: 'PUT', body: JSON.stringify(thresholds) })
}

/** Story #138 : retour aux seuils de la configuration (variables d'environnement). */
export function resetReviewTimingThresholds() {
  return request('admin/review-timing/thresholds', { method: 'DELETE' })
}
