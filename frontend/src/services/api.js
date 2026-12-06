// Client HTTP de l'API. Les chemins sont relatifs au préfixe de l'application (BASE_HREF).
// Authentification : le JWT est dans un cookie HttpOnly posé par le backend, envoyé automatiquement
// par le navigateur (même origine) ; il n'est jamais lisible ni stocké par le JavaScript.
import { t } from '../i18n'

export class ApiError extends Error {
  /**
   * fieldErrors : erreurs par champ ({champ: message}) ;
   * missingPrerequisites : 403 « cours verrouillé », [{stepId, stepTitle, courseId, courseTitle}] (sinon []) ;
   * unreadSections : 403 « examen avant la fin de la lecture », [{order, title}] (sinon []) ;
   * retryAvailableAt : 429 « examen repassé trop tôt après un échec », date ISO de fin du délai (sinon null).
   */
  constructor(status, message, fieldErrors = {}, missingPrerequisites = [], unreadSections = [], retryAvailableAt = null) {
    super(message)
    this.retryAvailableAt = retryAvailableAt
    this.status = status
    this.fieldErrors = fieldErrors
    this.missingPrerequisites = missingPrerequisites
    this.unreadSections = unreadSections
  }
}

/** En-tête donnant la nouvelle expiration de la session quand le backend la prolonge (session glissante). */
export const SESSION_EXPIRES_HEADER = 'X-Session-Expires'

let sessionRenewedListener = null

/** Enregistre la fonction appelée (avec la nouvelle date d'expiration, ISO) quand la session est prolongée. */
export function onSessionRenewed(listener) {
  sessionRenewedListener = listener
}

let unauthorizedListener = null

/**
 * Enregistre la fonction appelée quand l'API répond 401 à une requête authentifiée (session expirée,
 * révoquée ou jeton refusé, par exemple après un changement de clé de signature). Les routes `auth/*`
 * (connexion, inscription…) sont exclues : leur 401 signifie « identifiants invalides ».
 */
export function onUnauthorized(listener) {
  unauthorizedListener = listener
}

export function apiUrl(path) {
  return `${import.meta.env.BASE_URL}api/${path.replace(/^\/+/, '')}`
}

// Protection CSRF (« double submit ») : le backend pose le cookie lisible XSRF-TOKEN ; toute requête qui modifie
// l'état doit en recopier la valeur dans l'en-tête X-XSRF-TOKEN (un autre site ne peut ni lire ce cookie ni
// poser cet en-tête). Sans cookie (premier appel), le jeton est demandé à GET /api/auth/csrf.
export const CSRF_COOKIE = 'XSRF-TOKEN'
export const CSRF_HEADER = 'X-XSRF-TOKEN'
/** En-tête du 403 « jeton CSRF absent ou faux » : le jeton est redemandé et la requête rejouée une fois. */
export const CSRF_REJECTED_HEADER = 'X-CSRF-Rejected'
const SAFE_METHODS = ['GET', 'HEAD', 'OPTIONS']

export function readCookie(name) {
  const prefix = `${name}=`
  const entry = (typeof document === 'undefined' ? '' : document.cookie)
    .split(';')
    .map((part) => part.trim())
    .find((part) => part.startsWith(prefix))
  return entry ? decodeURIComponent(entry.slice(prefix.length)) : null
}

async function fetchCsrfToken() {
  try {
    const response = await fetch(apiUrl('auth/csrf'), {
      method: 'GET',
      credentials: 'same-origin',
      cache: 'no-store',
      headers: { Accept: 'application/json' }
    })
    const data = response.ok ? await response.json().catch(() => null) : null
    return data?.token || readCookie(CSRF_COOKIE)
  } catch {
    return null
  }
}

async function send(path, options, csrfToken) {
  const headers = { 'Content-Type': 'application/json', Accept: 'application/json', ...(options.headers || {}) }
  if (csrfToken) headers[CSRF_HEADER] = csrfToken
  try {
    return await fetch(apiUrl(path), { ...options, credentials: 'same-origin', cache: 'no-store', headers })
  } catch {
    throw new ApiError(0, t('api.unreachable'))
  }
}

/** Requête JSON vers l'API (CSRF, session glissante, 401, ApiError) ; exportée pour les modules chargés à la demande. */
export async function request(path, options = {}) {
  const unsafe = !SAFE_METHODS.includes((options.method || 'GET').toUpperCase())
  let response = await send(path, options, unsafe ? readCookie(CSRF_COOKIE) || await fetchCsrfToken() : null)
  if (unsafe && response.status === 403 && response.headers?.get?.(CSRF_REJECTED_HEADER)) {
    // Cookie effacé ou jeton périmé : nouveau jeton, puis une seule nouvelle tentative.
    response = await send(path, options, await fetchCsrfToken())
  }
  const renewedUntil = response.headers?.get?.(SESSION_EXPIRES_HEADER)
  if (renewedUntil && response.ok && sessionRenewedListener) sessionRenewedListener(renewedUntil)
  const data = response.status === 204 ? null : await response.json().catch(() => null)
  if (response.status === 401 && unauthorizedListener && !path.replace(/^\/+/, '').startsWith('auth/')) {
    unauthorizedListener()
  }
  if (!response.ok) {
    throw new ApiError(
      response.status,
      data?.message || t('api.unexpected'),
      data?.errors || {},
      Array.isArray(data?.missingPrerequisites) ? data.missingPrerequisites : [],
      Array.isArray(data?.unreadSections) ? data.unreadSections : [],
      typeof data?.retryAvailableAt === 'string' ? data.retryAvailableAt : null
    )
  }
  return data
}

/**
 * Crée le compte, inactif tant que l'email n'est pas confirmé (aucune session ouverte).
 * Renvoie {email, verificationRequired, verificationEmailSent}.
 */
export function register(email, password, proof = null) {
  return request('auth/register', { method: 'POST', body: JSON.stringify({ email, password, proof }) })
}

/** Défi de preuve de travail à résoudre avant l'inscription : {challenge, difficulty, expiresAt} (0 = désactivé). */
export function getRegisterChallenge() {
  return request('auth/register-challenge')
}

/** Confirme l'email avec le jeton du lien reçu et ouvre la session ; 400 si lien invalide/expiré. Renvoie {user, expiresAt}. */
export function verifyEmail(token) {
  return request('auth/verify-email', { method: 'POST', body: JSON.stringify({ token }) })
}

/** Redemande un lien de vérification (202, même si l'email est inconnu ou déjà vérifié). */
export function resendVerification(email) {
  return request('auth/resend-verification', { method: 'POST', body: JSON.stringify({ email }) })
}

/**
 * Ouvre la session (cookie) ; 401 identifiants invalides, 403 email non confirmé, 429 compte bloqué.
 * Renvoie {user, expiresAt}.
 */
export function login(email, password) {
  return request('auth/login', { method: 'POST', body: JSON.stringify({ email, password }) })
}

/**
 * Change le mot de passe avec les identifiants actuels (obligatoire après un 403 « Password change required »
 * au login) ; ferme les autres sessions et ouvre la session. 400 errors.newPassword, 401, 429. Renvoie {user, expiresAt}.
 */
export function changePassword(email, currentPassword, newPassword) {
  return request('auth/change-password', {
    method: 'POST',
    body: JSON.stringify({ email, currentPassword, newPassword })
  })
}

/** Demande un lien de réinitialisation du mot de passe (202, même si l'email est inconnu). */
export function forgotPassword(email) {
  return request('auth/forgot-password', { method: 'POST', body: JSON.stringify({ email }) })
}

/**
 * Nouveau mot de passe depuis le lien reçu par email : ferme toutes les sessions et ouvre la session.
 * 400 errors.token (lien invalide/expiré/déjà utilisé) ou errors.newPassword. Renvoie {user, expiresAt}.
 */
export function resetPassword(token, newPassword) {
  return request('auth/reset-password', { method: 'POST', body: JSON.stringify({ token, newPassword }) })
}

/** Révoque la session côté serveur et efface le cookie. */
export function logout() {
  return request('auth/logout', { method: 'POST' })
}

/** Ferme toutes les sessions de l'utilisateur, sur tous les appareils (jeton volé compris). */
export function logoutAll() {
  return request('auth/logout-all', { method: 'POST' })
}

/** Roadmap (par défaut AI engineer, sinon `roadmapId`) avec les statuts propres à l'apprenant ; 404 si inconnue. */
export function getRoadmap(roadmapId) {
  const query = roadmapId ? `?roadmapId=${encodeURIComponent(roadmapId)}` : ''
  return request(`roadmap${query}`, { method: 'GET' })
}

/** Roadmaps disponibles : [{id, title, description, defaultRoadmap}]. */
export function getRoadmaps() {
  return request('roadmaps', { method: 'GET' })
}

/** Marque le cours comme commencé (idempotent) ; renvoie {courseId, status, started}. */
export function startCourse(courseId) {
  return request(`courses/${encodeURIComponent(courseId)}/start`, { method: 'POST' })
}

/**
 * Section ouverte (story #25) : enregistrée comme dernière section du cours (bouton « Continue » de la roadmap) et
 * marquée lue ; le cours devient commencé s'il était disponible. Renvoie
 * {courseId, status, started, lastSection, readSections, totalSections, allSectionsRead}.
 */
export function saveCourseProgress(courseId, section, scroll = null) {
  // Story #110 : `scroll` = défilement dans la section (0..100), absent = haut de la section.
  const body = Number.isInteger(scroll) ? { section, scroll } : { section }
  return request(`progress/${encodeURIComponent(courseId)}`, { method: 'PUT', body: JSON.stringify(body) })
}

/**
 * Récapitulatif d'un cours (points clés de chaque section, sans le Markdown) : {id, stepId, stepTitle, order, title,
 * status, sections: [{order, title, keyTakeaways}], readSections} ; 403/404 comme le cours. N'enregistre aucune lecture.
 */
export function getCourseTakeaways(courseId) {
  return request(`courses/${encodeURIComponent(courseId)}/takeaways`, { method: 'GET' })
}

/** Cours et ses sections Markdown ; 403 (ApiError.missingPrerequisites = cours prérequis manquants) si verrouillé, 404 s'il n'existe pas. */
export function getCourse(courseId) {
  return request(`courses/${encodeURIComponent(courseId)}`, { method: 'GET' })
}

/**
 * Examen du cours, sans les bonnes réponses : {courseId, courseTitle, passThresholdPercent, questions, history}
 * (questions : {id, type: CHOICE|TRUE_FALSE|SHORT_ANSWER, prompt, options, maxAnswerLength?} ; ratées la dernière fois en
 * premier, ordre mélangé ; history = tentatives et prochaine révision). 403/404 comme le cours, et 403
 * (ApiError.unreadSections) tant qu'une section du cours n'a pas été lue.
 */
export function getExam(courseId) {
  return request(`exams/${encodeURIComponent(courseId)}`, { method: 'GET' })
}

/**
 * Envoie les réponses ({questionId: optionId ou texte de la réponse courte}) ; renvoie {correct, total,
 * scorePercent, passed, corrections, validation, history} (corrections : {questionId, answer, correctOptionId,
 * expectedAnswer, correct, explanation} ; validation = {stepValidated, unlockedSteps} si l'examen est réussi, sinon
 * null ; history = tentatives, cette tentative comprise, et prochaine révision espacée). Chaque envoi corrigé est
 * conservé.
 */
export function submitExam(courseId, answers) {
  return request(`exams/${encodeURIComponent(courseId)}/attempts`, { method: 'POST', body: JSON.stringify({ answers }) })
}

/** Questions du positionnement (sans les bonnes réponses) ; roadmapId omis = roadmap par défaut (idem pour les fonctions placement suivantes). */
export function getPlacementQuestionnaire(roadmapId) {
  return request(withRoadmap('placement/questionnaire', roadmapId), { method: 'GET' })
}

/** Ajoute ?roadmapId= (positionnement d'une autre roadmap que celle par défaut). */
function withRoadmap(path, roadmapId) {
  return roadmapId ? `${path}?roadmapId=${encodeURIComponent(roadmapId)}` : path
}

/** Dernier résultat de positionnement ; 404 si l'apprenant ne l'a jamais passé. */
export function getPlacement(roadmapId) {
  return request(withRoadmap('placement', roadmapId), { method: 'GET' })
}

/**
 * Positionnements sur toutes les roadmaps qui ont un questionnaire (profil) :
 * [{roadmapId, roadmapTitle, defaultRoadmap, result|null, skippedAt|null}], roadmap par défaut d'abord.
 */
export function getPlacements() {
  return request('placement/all', { method: 'GET' })
}

/** Enregistre côté serveur le choix d'ignorer le questionnaire (l'invitation disparaît de la roadmap). */
export function skipPlacement(roadmapId) {
  return request(withRoadmap('placement/skip', roadmapId), { method: 'POST' })
}

/** Envoie les réponses ({questionId: optionId}) et renvoie le niveau de départ attribué. */
export function submitPlacement(answers, roadmapId) {
  return request(withRoadmap('placement', roadmapId), { method: 'POST', body: JSON.stringify({ answers }) })
}

/**
 * Historique des tentatives d'examen d'un cours : {attempts, passedAttempts, bestScorePercent, lastScorePercent,
 * averageScorePercent, lastAttemptAt, reviewLevel, nextReviewAt, reviewDue, recent[]}. 404 si pas d'examen.
 */
export function getExamHistory(courseId) {
  return request(`exams/${encodeURIComponent(courseId)}/attempts`, { method: 'GET' })
}

/**
 * Session de révision du jour (flashcards des cours validés de la roadmap, SM-2) : {roadmapId, dueCount, newCount,
 * validatedCourses, cards} (cards : {id, courseId, courseTitle, front, back, explanation, isNew, state,
 * nextIntervals {AGAIN, HARD, GOOD, EASY}} ; seules les cartes dont la date de révision est atteinte).
 */
export function getDueFlashcards(roadmapId) {
  return request(withRoadmap('reviews/due', roadmapId), { method: 'GET', headers: timeZoneHeaders() })
}

/**
 * Tableau de bord de progression (story #29) de la roadmap choisie (défaut si absente) : {roadmapId, roadmapTitle,
 * courses {validatedCourses, totalCourses, percent}, exams {attempts, passedAttempts, coursesAttempted,
 * averageScorePercent|null, averageBestScorePercent|null}, streak {current, longest, activeToday, totalActiveDays,
 * lastActiveDay|null, week [{day, active}]}, timeZone, flashcardsDue, examReviewsDue}. Le fuseau du navigateur
 * définit « aujourd'hui ».
 */
export function getDashboard(roadmapId) {
  return request(withRoadmap('dashboard', roadmapId), { method: 'GET', headers: timeZoneHeaders() })
}

/** En-tête portant le fuseau IANA du navigateur : il définit le « jour » des révisions de l'apprenant. */
export const TIME_ZONE_HEADER = 'X-Time-Zone'

/** Fuseau IANA du navigateur (ex. « Europe/Paris ») ; null s'il est inconnu. */
export function browserTimeZone() {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || null
  } catch {
    return null
  }
}

function timeZoneHeaders() {
  const zone = browserTimeZone()
  return zone ? { [TIME_ZONE_HEADER]: zone } : {}
}

/**
 * Auto-évaluation d'une carte (AGAIN | HARD | GOOD | EASY) ; renvoie {cardId, rating, repetitions, intervalDays,
 * easeFactor, dueAt, reviewedAt, repeatToday, card} (repeatToday : la carte revient en fin de séance, card = la
 * carte à remettre dans la file, repeat: true). 409 si la carte n'est plus due (déjà révisée ailleurs), 403 si son cours n'est
 * pas validé.
 */
export function reviewFlashcard(cardId, rating) {
  return request(`reviews/${encodeURIComponent(cardId)}`, {
    method: 'POST', body: JSON.stringify({ rating }), headers: timeZoneHeaders()
  })
}

/**
 * Mini-quiz de fin de section (story #56/#28) : {courseId, section, sectionTitle, questions: [{id, prompt,
 * options, type, maxAnswerLength?}] (2 à 3), answeredBefore, skippedBefore, questionsInSection,
 * countsTowardsExam: false} ; 404 si la section n'a pas de question de rappel.
 */
export function getSectionRecall(courseId, section) {
  return request(`courses/${encodeURIComponent(courseId)}/sections/${encodeURIComponent(section)}/recall`)
}

/**
 * Réponse à la question de rappel (identifiant d'option ou texte) : {questionId, givenAnswer, correct,
 * expectedAnswer, expectedLabel, explanation, review: {cardId, scheduled, rating, intervalDays, dueAt}} ;
 * enregistrée et reportée dans la répétition espacée. 409 si la question n'est plus celle de la section.
 */
export function answerSectionRecall(courseId, section, questionId, answer) {
  return request(`courses/${encodeURIComponent(courseId)}/sections/${encodeURIComponent(section)}/recall`, {
    method: 'POST', body: JSON.stringify({ questionId, answer }), headers: timeZoneHeaders()
  })
}

/** Passer le mini-quiz (story #28) : questions laissées sans réponse ; le choix est enregistré. 409 si le quiz a changé. */
export function skipSectionRecall(courseId, section, questionIds) {
  return request(`courses/${encodeURIComponent(courseId)}/sections/${encodeURIComponent(section)}/recall/skip`, {
    method: 'POST', body: JSON.stringify({ questionIds })
  })
}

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
