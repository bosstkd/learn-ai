// Client HTTP de l'API. Les chemins sont relatifs au préfixe de l'application (BASE_HREF).
// Authentification : le JWT est dans un cookie HttpOnly posé par le backend, envoyé automatiquement
// par le navigateur (même origine) ; il n'est jamais lisible ni stocké par le JavaScript.
import { codeText, currentLocale, t } from '../i18n'
import { contentLanguage } from '../contentLanguage'

/** Story #129 : en-tête de la langue de contenu voulue (`fr`|`en`), lu par le serveur avant la langue du compte. */
export const CONTENT_LANGUAGE_HEADER = 'X-Content-Language'

export class ApiError extends Error {
  /**
   * fieldErrors : erreurs par champ ({champ: message}) ;
   * missingPrerequisites : 403 « cours verrouillé », [{stepId, stepTitle, courseId, courseTitle}] (sinon []) ;
   * unreadSections : 403 « examen avant la fin de la lecture », [{order, title}] (sinon []) ;
   * retryAvailableAt : 429 « examen repassé trop tôt après un échec », date ISO de fin du délai (sinon null) ;
   * code : code stable renvoyé par l'API (story #117, ex. EXAM_NOT_FOUND ; null sans réponse du serveur) ;
   * serverMessage : message anglais de secours du serveur (journalisation ; jamais affiché s'il y a un code) ;
   * params : paramètres du message (story #163, ex. {min} de REVIEW_QUIZ_EMPTY ; {} sinon).
   */
  constructor(status, message, fieldErrors = {}, missingPrerequisites = [], unreadSections = [], retryAvailableAt = null,
    code = null, serverMessage = null, params = {}) {
    super(message)
    this.params = params
    this.code = code
    this.serverMessage = serverMessage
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
  // Story #129 : langue de CONTENU = langue affichée par l'interface (prioritaire côté serveur sur celle du compte)
  const headers = {
    'Content-Type': 'application/json', Accept: 'application/json', [CONTENT_LANGUAGE_HEADER]: contentLanguage(),
    ...(options.headers || {})
  }
  if (csrfToken) headers[CSRF_HEADER] = csrfToken
  try {
    return await fetch(apiUrl(path), { ...options, credentials: 'same-origin', cache: 'no-store', headers })
  } catch {
    throw new ApiError(0, t('api.unreachable'))
  }
}

/**
 * Story #117 (intercepteur) : message d'erreur affiché = traduction de `errors.<code>` dans la langue active ;
 * code inconnu => message générique traduit (jamais le texte anglais brut) ; réponse SANS code (intermédiaire,
 * réponse non JSON) => message éventuel du serveur, sinon api.unexpected.
 */
export function errorMessage(data) {
  if (!data?.code) return data?.message || t('api.unexpected')
  return codeText('errors', data.code, data.params) ?? t('errors.generic')
}

/** Erreurs par champ traduites d'après `fieldCodes`/`fieldParams` (même règle que errorMessage). */
export function fieldErrorMessages(data) {
  const errors = data?.errors && typeof data.errors === 'object' ? data.errors : {}
  const codes = data?.fieldCodes && typeof data.fieldCodes === 'object' ? data.fieldCodes : {}
  const params = data?.fieldParams && typeof data.fieldParams === 'object' ? data.fieldParams : {}
  const translated = {}
  for (const [field, message] of Object.entries(errors)) {
    translated[field] = codes[field]
      ? codeText('errors', codes[field], params[field]) ?? t('errors.generic')
      : message
  }
  return translated
}

/** Message de succès traduit (`success.<code>`), null sans code connu : l'appelant garde son propre texte. */
export function successMessage(data) {
  return codeText('success', data?.code)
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
      errorMessage(data),
      fieldErrorMessages(data),
      Array.isArray(data?.missingPrerequisites) ? data.missingPrerequisites : [],
      Array.isArray(data?.unreadSections) ? data.unreadSections : [],
      typeof data?.retryAvailableAt === 'string' ? data.retryAvailableAt : null,
      typeof data?.code === 'string' ? data.code : null,
      typeof data?.message === 'string' ? data.message : null,
      data?.params && typeof data.params === 'object' ? data.params : {}
    )
  }
  return data
}

/**
 * Crée le compte, inactif tant que l'email n'est pas confirmé (aucune session ouverte).
 * Renvoie {email, verificationRequired, verificationEmailSent}.
 */
export function register(email, password, proof = null) {
  // Story #117 : langue de l'interface et fuseau du navigateur => langue et dates de l'email de confirmation.
  return request('auth/register', {
    method: 'POST',
    headers: timeZoneHeaders(),
    body: JSON.stringify({ email, password, proof, locale: currentLocale() })
  })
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

/**
 * Story #146 : désactive les rappels de révision avec le jeton signé du lien de l'email (sans session).
 * 200 {code: REVIEW_REMINDERS_UNSUBSCRIBED}, 400 errors.token (lien invalide).
 */
export function unsubscribeReminders(token) {
  return request(`reminders/unsubscribe?token=${encodeURIComponent(token)}`, { method: 'POST' })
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
export function saveCourseProgress(courseId, section, scroll = null, anchor = null, reachedEnd = false) {
  // Story #110 : `scroll` = défilement dans la section (0..100), absent = haut de la section.
  // Story #112 : `anchor` = {block, blockKey, blockOffset} (bloc en haut de la fenêtre), restauré en priorité.
  // Story #156 : `reachedEnd` = la fin de la section a été vue (section TERMINÉE pour la série).
  const body = Number.isInteger(scroll) ? { section, scroll } : { section }
  if (reachedEnd) body.reachedEnd = true
  if (anchor && Number.isInteger(anchor.block)) {
    body.block = anchor.block
    if (anchor.blockKey) body.blockKey = anchor.blockKey
    body.blockOffset = anchor.blockOffset ?? 0
  }
  return request(`progress/${encodeURIComponent(courseId)}`, {
    method: 'PUT', body: JSON.stringify(body), headers: viewHeaders()
  })
}

/**
 * Story #126 : identifiant de l'ONGLET, envoyé avec les sections affichées et le démarrage d'un rappel « livre
 * fermé » : le serveur sait si la section est ouverte dans un AUTRE onglet.
 * Story #138 : identifiant propre à CHAQUE document. Un onglet DUPLIQUÉ reçoit une copie du sessionStorage de
 * l'original : l'identifiant mémorisé n'est donc repris QUE pour un rechargement de la page (même onglet), sinon un
 * nouvel identifiant est tiré (et mémorisé pour le prochain rechargement).
 */
export const VIEW_ID_HEADER = 'X-View-Id'
const VIEW_ID_STORAGE_KEY = 'learnai.viewId'
const VIEW_ID_PATTERN = /^[A-Za-z0-9_-]{8,64}$/
let documentViewId = null

function newViewId() {
  return globalThis.crypto?.randomUUID?.() ?? `v${Date.now().toString(36)}${Math.random().toString(36).slice(2, 10)}`
}

/** Type de chargement du document (`navigate`, `reload`, `back_forward`…), null si inconnu. */
export function navigationType() {
  try {
    return globalThis.performance?.getEntriesByType?.('navigation')?.[0]?.type ?? null
  } catch {
    return null
  }
}

/** Identifiant à utiliser (pur) : le mémorisé seulement s'il est valide ET que la page a été rechargée. */
export function chooseViewId(stored, navigation, fresh) {
  return navigation === 'reload' && VIEW_ID_PATTERN.test(stored ?? '') ? stored : fresh
}

export function viewId() {
  if (documentViewId) return documentViewId
  let stored = null
  try {
    stored = sessionStorage.getItem(VIEW_ID_STORAGE_KEY)
  } catch {
    stored = null
  }
  documentViewId = chooseViewId(stored, navigationType(), newViewId())
  try {
    sessionStorage.setItem(VIEW_ID_STORAGE_KEY, documentViewId)
  } catch {
    // sans sessionStorage : identifiant gardé pour ce document seulement
  }
  return documentViewId
}

function viewHeaders() {
  const id = viewId()
  return id ? { [VIEW_ID_HEADER]: id } : {}
}

/**
 * Story #138 : battement de l'onglet qui affiche toujours la section `section` du cours, toutes les
 * `VIEW_HEARTBEAT_MS` : un onglet fermé sans signal de départ cesse de compter après 3 minutes (serveur). Échec à
 * ignorer par l'appelant.
 */
export const VIEW_HEARTBEAT_MS = 60_000

/**
 * Story #63 : secondes de lecture ACTIVE de la section `section` depuis la déclaration précédente (1..300) ;
 * `keepalive` pour partir aussi pendant la fermeture de la page. Réponse {courseId, section, creditedSeconds}.
 */
export function reportStudyTime(courseId, section, seconds, { keepalive = false } = {}) {
  return request(`progress/${encodeURIComponent(courseId)}/time`, {
    method: 'POST', body: JSON.stringify({ section, seconds }), keepalive
  })
}

/** Story #157 : temps actif d'une activité sans mesure serveur (quiz, glossaire, exercice de code). */
export function reportActivityTime(activity, seconds, { keepalive = false } = {}) {
  return request('study-time/activity', {
    method: 'POST', body: JSON.stringify({ activity, seconds }), keepalive
  })
}

export function keepCourseView(courseId, section) {
  return request(`courses/${encodeURIComponent(courseId)}/view`, {
    method: 'PUT', body: JSON.stringify({ section }), headers: viewHeaders()
  })
}

/**
 * Story #126 : l'onglet quitte le cours (page fermée ou autre page) : il n'affiche plus de section. `keepalive`
 * pour partir aussi pendant la fermeture de la page ; échec ignoré.
 */
export function leaveCourseView(courseId) {
  return request(`courses/${encodeURIComponent(courseId)}/view`, {
    method: 'DELETE', headers: viewHeaders(), keepalive: true
  })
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
 * Story #130 : textes du tirage EN COURS dans la langue affichée (langue changée avant l'envoi), sans nouveau tirage :
 * mêmes identifiants de questions et d'options. 409 s'il n'y a plus de tirage.
 */
export function getExamDraw(courseId) {
  return request(`exams/${encodeURIComponent(courseId)}/draw`, { method: 'GET' })
}

/**
 * Envoie les réponses ({questionId: optionId ou texte de la réponse courte}) ; renvoie {correct, total,
 * scorePercent, passed, corrections, validation, history} (corrections : {questionId, answer, correctOptionId,
 * expectedAnswer, correct, explanation} ; validation = {stepValidated, unlockedSteps} si l'examen est réussi, sinon
 * null ; history = tentatives, cette tentative comprise, et prochaine révision espacée). Chaque envoi corrigé est
 * conservé. Story #112 : le fuseau du navigateur programme les flashcards des questions posées.
 */
export function submitExam(courseId, answers) {
  return request(`exams/${encodeURIComponent(courseId)}/attempts`, { method: 'POST', body: JSON.stringify({ answers }), headers: timeZoneHeaders() })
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
 * Story #113 : correction de la DERNIÈRE tentative, conservée côté serveur : {exam, answers, result, attemptedAt}
 * (même forme que la correction gardée par l'onglet). 404 s'il n'y en a pas (aucune tentative, ou plus ancienne).
 */
export function getLatestExamCorrection(courseId) {
  return request(`exams/${encodeURIComponent(courseId)}/attempts/latest`, { method: 'GET' })
}

/**
 * Story #61 : exercice de code de l'examen (si `exam.codeExercise`) : {courseId, exerciseId, title, prompt (Markdown),
 * starterCode, tests (noms), timeoutSeconds, maxCodeLength, sandboxAvailable, best, last ({passed, total, at} | null),
 * lastCode, runs, localization}. Mêmes 403/404 que l'examen ; 404 CODE_EXERCISE_NOT_FOUND sans exercice.
 */
export function getCodeExercise(courseId) {
  return request(`exams/${encodeURIComponent(courseId)}/exercise`, { method: 'GET' })
}

/**
 * Story #61 : exécute le code dans le bac à sable (10 s au plus) : {status OK|TIMEOUT|ERROR, passed, total, allPassed,
 * tests [{name, passed, message}], error, output, outputTruncated, durationMs, timeoutSeconds, best}. 400 code vide ou
 * trop long, 429 exécution précédente en cours, 503 bac à sable arrêté ou saturé.
 */
export function runCodeExercise(courseId, code) {
  return request(`exams/${encodeURIComponent(courseId)}/exercise/runs`, { method: 'POST', body: JSON.stringify({ code }) })
}

/**
 * Story #250 : bouton « Run » d'un exercice : exécute le code TEL QUEL dans le service d'exécution Python isolé.
 * 200 => {exerciseId, status OK|SYNTAX_ERROR|RUNTIME_ERROR|TIMEOUT|MEMORY_LIMIT|OUTPUT_TRUNCATED, code (errors.<code>
 * traduit, null si OK), params, exitCode, stdout, stderr, stdoutTruncated, stderrTruncated, durationMs, timeoutSeconds,
 * error {type, line, message}|null} ; 400 code vide ou > 20 Ko, 429 trop d'exécutions (params.seconds) ou exécution en
 * cours, 503 CODE_RUNNER_BUSY|CODE_RUNNER_UNAVAILABLE.
 */
export function runExerciseCode(exerciseId, code) {
  return request(`exercises/${encodeURIComponent(exerciseId)}/run`, { method: 'POST', body: JSON.stringify({ code }) })
}

/**
 * Story #251 : fait passer le code aux tests CACHÉS de l'exercice : {exerciseId, courseId, status, passedTests, total,
 * tests[{index, label, passed, error}], recorded, exercisePassedAt, courseValidated, unlockedSteps, localization}.
 * 409 CODE_VALIDATION_NOT_AVAILABLE, 429 (même quota que « Run »), 503 CODE_RUNNER_BUSY|UNAVAILABLE.
 */
export function validateExerciseCode(exerciseId, code) {
  return request(`exercises/${encodeURIComponent(exerciseId)}/validate`, { method: 'POST', body: JSON.stringify({ code }) })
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
/**
 * Story #125/#126 : séance de révision terminée, enregistrée côté serveur (calibrage du budget par carte). La séance
 * est ouverte par `getDueFlashcards` (`sessionId`) ; durée et nombre de notes sont MESURÉS PAR LE SERVEUR :
 * {reviewedCards, verifiedCards, durationMs, secondsPerCard}.
 */
export function recordReviewSession(sessionId) {
  return request('reviews/sessions', { method: 'POST', body: JSON.stringify({ sessionId }) })
}

/**
 * Story #132 : textes des cartes `ids` dans la langue affichée (en-tête X-Content-Language), sans nouvelle séance ni
 * écriture : {roadmapId, cards [{id, courseId, courseTitle, front, back, explanation}], localization}.
 */
export function getFlashcardTexts(ids, roadmapId) {
  const query = `ids=${(ids ?? []).map(encodeURIComponent).join(',')}`
  const path = withRoadmap('reviews/cards', roadmapId)
  return request(`${path}${path.includes('?') ? '&' : '?'}${query}`, { method: 'GET' })
}

/**
 * Story #142 : glossaire complet ({query, total, terms[{id, term, englishForms, frenchTerm, definition}],
 * localization}) : terme anglais de référence, définition dans la langue affichée (X-Content-Language).
 */
export function getGlossary() {
  return request('glossary', { method: 'GET' })
}

/** Story #60 : ids des termes du glossaire déjà ajoutés aux flashcards de l'apprenant ({termIds}). */
export function getGlossaryFlashcards() {
  return request('glossary/flashcards', { method: 'GET' })
}

/**
 * Story #60 : ajoute le terme `term` (id ou forme anglaise) aux flashcards de l'apprenant, en un clic (idempotent) :
 * {termId, cardId, added, addedAt} ; 404 GLOSSARY_TERM_NOT_FOUND.
 */
export function addGlossaryFlashcard(term) {
  return request('glossary/flashcards', { method: 'POST', body: JSON.stringify({ term }) })
}

/** Story #145 : retire un terme du glossaire des flashcards de l'apprenant (idempotent ; état de révision gardé). */
export function removeGlossaryFlashcard(termId) {
  return request(`glossary/flashcards/${encodeURIComponent(termId)}`, { method: 'DELETE' })
}

/**
 * Story #140 : quiz de révision MIXTE (questions des examens de tous les cours validés, alternées) :
 * {roadmapId, validatedCourses, countsTowardsExam, questions[{id: courseId:questionId, courseId, courseTitle,
 * question: {id, prompt, options, type, maxAnswerLength}}], localization}. 404 REVIEW_QUIZ_EMPTY sans cours validé.
 */
export function getReviewQuiz(roadmapId) {
  return request(withRoadmap('reviews/quiz', roadmapId), { method: 'GET' })
}

/** Story #140 : textes des questions `ids` du quiz mixte dans la langue affichée (rien écrit). */
export function getReviewQuizTexts(ids, roadmapId) {
  const query = `ids=${(ids ?? []).map(encodeURIComponent).join(',')}`
  const path = withRoadmap('reviews/quiz/questions', roadmapId)
  return request(`${path}${path.includes('?') ? '&' : '?'}${query}`, { method: 'GET' })
}

/**
 * Story #140 : correction d'une question du quiz mixte ({id, courseId, questionId, givenAnswer, correct,
 * expectedAnswer, expectedLabel, explanation, section}) ; `reread` = correction relue dans une autre langue.
 */
export function answerReviewQuiz(questionId, answer, reread = false) {
  return request('reviews/quiz/answers', {
    method: 'POST', body: JSON.stringify(reread ? { questionId, answer, reread: true } : { questionId, answer })
  })
}

/**
 * Story #48 : quiz de rappel HEBDOMADAIRE (5 questions d'au moins 2 modules validés, créé au premier appel de la
 * semaine puis figé) : {roadmapId, weekStart, nextWeekStart, reviewThresholdPercent, completed, summary|null,
 * questions[{id, stepId, stepTitle, courseId, courseTitle, question, correction|null}], localization}.
 * 404 WEEKLY_QUIZ_LOCKED avec moins de 2 modules validés.
 */
export function getWeeklyQuiz(roadmapId) {
  return request(withRoadmap('reviews/weekly-quiz', roadmapId), { method: 'GET', headers: timeZoneHeaders() })
}

/**
 * Story #48 : correction d'une question du quiz hebdomadaire (une seule réponse par question ; renvoyée de nouveau
 * ensuite) ; `completed` + `summary` (scores par module, flashcards remises en révision) à la dernière.
 */
export function answerWeeklyQuiz(questionId, answer, roadmapId) {
  return request(withRoadmap('reviews/weekly-quiz/answers', roadmapId), {
    method: 'POST', body: JSON.stringify({ questionId, answer }), headers: timeZoneHeaders()
  })
}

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
 * Story #139 : corrections ({questionId, expectedAnswer, expectedLabel, explanation}) des questions de rappel `ids`
 * DÉJÀ répondues de la section, dans la langue affichée (après un changement de langue) ; rien n'est écrit.
 */
export function getRecallCorrections(courseId, section, ids) {
  const query = `ids=${(ids ?? []).map(encodeURIComponent).join(',')}`
  return request(`courses/${encodeURIComponent(courseId)}/sections/${encodeURIComponent(section)}/recall/corrections?${query}`)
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

/**
 * Story #125 : démarre le rappel « livre fermé » de la section ({courseId, section, startedAt, closedBook,
 * openElsewhere}). Le serveur ne compte une réponse « livre fermé » que si la section n'est pas réaffichée ensuite
 * (même dans un autre onglet), si le cours n'est pas relu par l'API, et (story #126) si aucun autre onglet ne
 * l'affiche au démarrage (`openElsewhere`).
 */
export function startSectionRecall(courseId, section) {
  return request(`courses/${encodeURIComponent(courseId)}/sections/${encodeURIComponent(section)}/recall/start`, {
    method: 'POST', headers: viewHeaders()
  })
}

/** Passer le mini-quiz (story #28) : questions laissées sans réponse ; le choix est enregistré. 409 si le quiz a changé. */
export function skipSectionRecall(courseId, section, questionIds) {
  return request(`courses/${encodeURIComponent(courseId)}/sections/${encodeURIComponent(section)}/recall/skip`, {
    method: 'POST', body: JSON.stringify({ questionIds })
  })
}

/**
 * Langue de l'interface du compte connecté (story #116) : PATCH /api/me/locale {locale: 'fr'|'en'} => {locale}.
 * 400 errors{locale} si la langue n'est pas prise en charge.
 */
export function saveLocale(locale) {
  return request('me/locale', { method: 'PATCH', body: JSON.stringify({ locale }) })
}

/**
 * Story #149 : thème de l'interface du compte connecté : PATCH /api/me/theme {theme: 'light'|'dark'|null (système)}
 * => {theme}. 400 errors{theme} si la valeur n'est pas prise en charge.
 */
export function saveTheme(theme) {
  return request('me/theme', { method: 'PATCH', body: JSON.stringify({ theme }) })
}

/**
 * Story #32 : préférences de rappel de révision du compte : {enabled, hour (heure locale 0..23), timeZone,
 * lastSentDay (AAAA-MM-JJ | null)}.
 */
export function getReviewReminders() {
  return request('me/review-reminders', { method: 'GET' })
}

/** Story #32 : enregistre {enabled, hour} ; renvoie les préférences enregistrées. */
export function saveReviewReminders(enabled, hour) {
  return request('me/review-reminders', { method: 'PUT', body: JSON.stringify({ enabled, hour }) })
}

/** Utilisateur connecté : {id, email, admin, locale} (locale null tant qu'aucune langue n'est enregistrée). */
export function getMe() {
  return request('me')
}
