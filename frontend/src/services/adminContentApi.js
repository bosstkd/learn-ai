// Gestion du contenu pédagogique (story #30, rôle administrateur) : module chargé avec l'écran d'administration du
// contenu seulement (hors du bundle d'entrée).
import { request } from './api'

const adminCoursePath = (courseId) => `admin/courses/${encodeURIComponent(courseId)}`

/** Structure complète d'une roadmap (cours non publiés compris) : {roadmapId, roadmapTitle, roadmaps, steps[]}. */
export function getAdminContent(roadmapId = null) {
  return request(roadmapId ? `admin/courses?roadmapId=${encodeURIComponent(roadmapId)}` : 'admin/courses', { method: 'GET' })
}

/** Cours à éditer : méta, Markdown source, publication, blocages de publication. */
export function getAdminCourse(courseId) {
  return request(adminCoursePath(courseId), { method: 'GET' })
}

/** Crée un cours (non publié) : {id, stepId, title, summary, markdown}. */
export function createAdminCourse(course) {
  return request('admin/courses', { method: 'POST', body: JSON.stringify(course) })
}

/** Modifie un cours : {stepId, title, summary, markdown}. */
export function updateAdminCourse(courseId, course) {
  return request(adminCoursePath(courseId), { method: 'PUT', body: JSON.stringify(course) })
}

/** Publie le cours (409 sans examen ou sans contenu). */
export function publishAdminCourse(courseId) {
  return request(`${adminCoursePath(courseId)}/publish`, { method: 'POST' })
}

/** Dépublie le cours (invisible des apprenants). */
export function unpublishAdminCourse(courseId) {
  return request(`${adminCoursePath(courseId)}/unpublish`, { method: 'POST' })
}

/** Supprime un cours créé en ligne et non publié. */
export function deleteAdminCourse(courseId) {
  return request(adminCoursePath(courseId), { method: 'DELETE' })
}

/**
 * Aperçu du Markdown : {sections[{order, title, markdown, keyTakeaways}], readingMinutes, practiceMinutes,
 * languageIssues} ; 400 errors.markdown. `courseId` (cours existant) : exceptions de langue du cours (story #115).
 */
export function previewAdminCourse(markdown, courseId = null) {
  const body = courseId ? { markdown, courseId } : { markdown }
  return request('admin/courses/preview', { method: 'POST', body: JSON.stringify(body) })
}

/** Crée une étape : {id, roadmapId, title, description, prerequisites (null = étape précédente)}. */
export function createAdminStep(step) {
  return request('admin/steps', { method: 'POST', body: JSON.stringify(step) })
}

/** Modifie une étape : {title, description, prerequisites}. */
export function updateAdminStep(stepId, step) {
  return request(`admin/steps/${encodeURIComponent(stepId)}`, { method: 'PUT', body: JSON.stringify(step) })
}

/** Story #153 : publie le module (409 CONTENT_STEP_NOT_PUBLISHABLE sans cours publié). */
export function publishAdminStep(stepId) {
  return request(`admin/steps/${encodeURIComponent(stepId)}/publish`, { method: 'POST' })
}

/** Story #153 : retire le module (masqué des apprenants avec ses cours). */
export function unpublishAdminStep(stepId) {
  return request(`admin/steps/${encodeURIComponent(stepId)}/unpublish`, { method: 'POST' })
}

/** Supprime une étape créée en ligne, sans cours. */
export function deleteAdminStep(stepId) {
  return request(`admin/steps/${encodeURIComponent(stepId)}`, { method: 'DELETE' })
}

/** Examen entier d'un cours : {courseId, fingerprint, valid, published, questionsPerAttempt, questions[]}. */
export function getAdminExam(courseId) {
  return request(`admin/exams/courses/${encodeURIComponent(courseId)}`, { method: 'GET' })
}

/** Remplace l'examen entier (409 si `fingerprint` a changé, 400 errors.questions). */
export function saveAdminExam(courseId, fingerprint, questions) {
  return request(`admin/exams/courses/${encodeURIComponent(courseId)}`, {
    method: 'PUT', body: JSON.stringify({ fingerprint, questions })
  })
}

/** Supprime l'examen d'un cours non publié. */
export function deleteAdminExam(courseId) {
  return request(`admin/exams/courses/${encodeURIComponent(courseId)}`, { method: 'DELETE' })
}

/** Flashcards d'un cours : {courseId, served, cards[{id, flashcardId, source, editable, front, back, explanation}]}. */
export function getAdminFlashcards(courseId) {
  return request(`admin/flashcards?courseId=${encodeURIComponent(courseId)}`, { method: 'GET' })
}

/** Crée une flashcard : {courseId, id?, front, back, explanation}. */
export function createAdminFlashcard(card) {
  return request('admin/flashcards', { method: 'POST', body: JSON.stringify(card) })
}

/** Modifie une flashcard saisie en ligne. */
export function updateAdminFlashcard(courseId, cardId, card) {
  return request(`admin/flashcards/${encodeURIComponent(courseId)}/${encodeURIComponent(cardId)}`, {
    method: 'PUT', body: JSON.stringify(card)
  })
}

/** Supprime une flashcard saisie en ligne. */
export function deleteAdminFlashcard(courseId, cardId) {
  return request(`admin/flashcards/${encodeURIComponent(courseId)}/${encodeURIComponent(cardId)}`, { method: 'DELETE' })
}

/** Story #114 : rend le cours à ses fichiers livrés (409 si créé en ligne ou absent des fichiers). */
export function revertAdminCourse(courseId) {
  return request(`${adminCoursePath(courseId)}/revert`, { method: 'POST' })
}

/** Story #114 : rend l'étape à son fichier livré. */
export function revertAdminStep(stepId) {
  return request(`admin/steps/${encodeURIComponent(stepId)}/revert`, { method: 'POST' })
}

/** Story #114 : relecture humaine de la version affichée (`contentSha256`) d'un cours géré en ligne. */
export function reviewAdminCourse(courseId, contentSha256, checked) {
  return request(`${adminCoursePath(courseId)}/review`, { method: 'POST', body: JSON.stringify({ contentSha256, checked }) })
}

/** Story #114 : export {courseId, markdown, exam} pour scripts/online-content-check.py (LanguageTool). */
export function exportAdminCourse(courseId) {
  return request(`${adminCoursePath(courseId)}/export`, { method: 'GET' })
}

const adminRecallPath = (courseId) => `admin/recall/courses/${encodeURIComponent(courseId)}`

/**
 * Story #111 : banque de rappel d'un cours, en base : {courseId, fingerprint, editedOnline, fromFiles,
 * fileUpdatePending, published, sections[{order, title}], questions[], languageIssues[]}.
 */
export function getAdminRecall(courseId) {
  return request(adminRecallPath(courseId), { method: 'GET' })
}

/** Remplace la banque de rappel (409 si `fingerprint` a changé, 400 errors.questions). */
export function saveAdminRecall(courseId, fingerprint, questions) {
  return request(adminRecallPath(courseId), { method: 'PUT', body: JSON.stringify({ fingerprint, questions }) })
}

/** Rend la banque de rappel au fichier livré (409 sans fichier). */
export function revertAdminRecall(courseId) {
  return request(`${adminRecallPath(courseId)}/revert`, { method: 'POST' })
}

/** Journal des versions : [{fingerprint, origin FILE|DATABASE, recordedAt, recordedBy, current, questions}]. */
export function getAdminRecallRevisions(courseId) {
  return request(`${adminRecallPath(courseId)}/revisions`, { method: 'GET' })
}

// Story #145 : glossaire modifiable en ligne (termes livrés + ajoutés ; collection glossary_terms côté serveur).
const adminGlossaryPath = (id) => `admin/glossary/${encodeURIComponent(id)}`

/** Termes servis avec leur provenance : {total, terms[{id, term, englishForms, frenchForms, definitionEn, definitionFr, origin, shipped}]}. */
export function getAdminGlossary() {
  return request('admin/glossary', { method: 'GET' })
}

/** Ajoute un terme : {englishForms[], frenchForms[], definitionEn, definitionFr}. */
export function createAdminGlossaryTerm(term) {
  return request('admin/glossary', { method: 'POST', body: JSON.stringify(term) })
}

/** Modifie un terme (livré ou ajouté) ; sa 1re forme anglaise ne change pas. */
export function updateAdminGlossaryTerm(id, term) {
  return request(adminGlossaryPath(id), { method: 'PUT', body: JSON.stringify(term) })
}

/** Retire un terme ajouté (null) ou rétablit le fichier d'un terme livré modifié (terme rétabli). */
export function removeAdminGlossaryTerm(id) {
  return request(adminGlossaryPath(id), { method: 'DELETE' })
}

/** Story #148 : relecture humaine d'une saisie en ligne : {fingerprint (empreinte lue), checked[points]}. */
export function reviewAdminGlossaryTerm(id, fingerprint, checked) {
  return request(`${adminGlossaryPath(id)}/review`, { method: 'PUT', body: JSON.stringify({ fingerprint, checked }) })
}

// Story #249 : tests CACHÉS des exercices de code (jamais servis aux apprenants).
const adminHiddenTestsPath = (courseId) => `admin/exercises/${encodeURIComponent(courseId)}/hidden-tests`

/** Exercices de code : [{courseId, exerciseId, title, hiddenTests (nombre)}]. */
export function getAdminExercises() {
  return request('admin/exercises', { method: 'GET' })
}

/**
 * Tests cachés de l'exercice du cours : {courseId, exerciseId, title, tests (noms visibles), hiddenTests[{name,
 * labelEn, labelFr, code}], fingerprint, maxHiddenTests, maxCodeLength, updatedAt, updatedBy} ; 404 sans exercice.
 */
export function getAdminHiddenTests(courseId) {
  return request(adminHiddenTestsPath(courseId), { method: 'GET' })
}

/** Remplace la liste (ordre compris) : 400 errors[`hiddenTests[i].champ`], 409 si `fingerprint` a changé. */
export function saveAdminHiddenTests(courseId, body) {
  return request(adminHiddenTestsPath(courseId), { method: 'PUT', body: JSON.stringify(body) })
}
