// Calcul d'affichage des statuts et durées de la roadmap (fonctions pures, testées dans statuses.test.js).
// Les libellés viennent du catalogue i18n (src/i18n.js).
import { formatCalendarDay, formatDate, formatPercent, t, tn } from '../i18n'

/** Statuts renvoyés par l'API, dans l'ordre du parcours d'un module. */
export const STATUSES = ['LOCKED', 'AVAILABLE', 'IN_PROGRESS', 'VALIDATED']

// Libellés affichés pour les statuts renvoyés par l'API (clés littérales : vérifiées par tests/i18n.test.js).
const STATUS_LABELS = {
  LOCKED: () => t('status.locked'),
  AVAILABLE: () => t('status.available'),
  IN_PROGRESS: () => t('status.inProgress'),
  VALIDATED: () => t('status.validated')
}

export function statusLabel(status) {
  return Object.hasOwn(STATUS_LABELS, status) ? STATUS_LABELS[status]() : status
}

/**
 * Story #150 : état du module dans le PARCOURS VISUEL de la roadmap (trois états seulement) : réussi (VALIDATED),
 * en cours (AVAILABLE ou IN_PROGRESS : module ouvert, à suivre maintenant), verrouillé (LOCKED ; statut inconnu =>
 * verrouillé, affichage prudent). Chaque état a sa propre icône et son nom accessible (journeyLabel) : il se
 * distingue sans la couleur.
 */
export const JOURNEY_STATES = ['done', 'current', 'locked']
export function journeyState(status) {
  if (status === 'VALIDATED') return 'done'
  if (status === 'AVAILABLE' || status === 'IN_PROGRESS') return 'current'
  return 'locked'
}
const JOURNEY_LABELS = {
  done: () => t('step.state.done'),
  current: () => t('step.state.current'),
  locked: () => t('step.state.locked')
}
/** Nom accessible de l'état du module (FR/EN). */
export function journeyLabel(status) {
  return JOURNEY_LABELS[journeyState(status)]()
}

/** Suffixe de classe CSS : IN_PROGRESS -> in-progress ; statut inconnu => locked (affichage prudent). */
export function statusClass(status) {
  return STATUSES.includes(status) ? status.toLowerCase().replace('_', '-') : 'locked'
}

/** Libellé du badge d'un module (cours) : distingue la validation par positionnement. */
export function courseBadge(course) {
  if (course.status === 'VALIDATED' && course.validatedByPlacement) return t('status.validatedByPlacement')
  return statusLabel(course.status)
}

/** Un module n'est cliquable (lien vers le cours) que s'il n'est pas verrouillé. */
export function isCourseOpenable(course) {
  return STATUSES.includes(course.status) && course.status !== 'LOCKED'
}

/**
 * Bouton « Continue » d'un cours (story #25) : cours commencé, non validé, dont une section a déjà été ouverte.
 */
export function canContinueCourse(course) {
  return Number.isInteger(course?.lastSection) && course.lastSection >= 1 && course.status === 'IN_PROGRESS'
}

/** Route qui ouvre directement la section `section` du cours (page du cours, ?section=n). */
export function resumeRoute(courseId, section) {
  return { name: 'course', params: { courseId }, query: { section: String(section) } }
}

/**
 * Story #44 : route de l'action proposée par le tableau de bord (`DashboardAction` de l'API : kind
 * REVIEW_FLASHCARDS | REVIEW_EXAM | CONTINUE_COURSE | START_COURSE | ROADMAP_COMPLETED | OPEN_ROADMAP) ; action
 * inconnue ou incomplète => la roadmap.
 */
export function dashboardActionRoute(action) {
  const courseId = action?.courseId
  switch (action?.kind) {
    case 'REVIEW_FLASHCARDS':
      return { name: 'reviews' }
    case 'REVIEW_EXAM':
      return courseId ? { name: 'exam', params: { courseId } } : { name: 'roadmap' }
    case 'CONTINUE_COURSE':
      if (courseId && Number.isInteger(action.section) && action.section >= 1) return resumeRoute(courseId, action.section)
      return courseId ? { name: 'course', params: { courseId } } : { name: 'roadmap' }
    case 'START_COURSE':
      return courseId ? { name: 'course', params: { courseId } } : { name: 'roadmap' }
    default:
      return { name: 'roadmap' }
  }
}

/** Story #44 : vrai si l'action est une leçon à ouvrir (et non une révision ou la roadmap). */
export function isLessonAction(action) {
  return Boolean(action?.courseId) && (action.kind === 'CONTINUE_COURSE' || action.kind === 'START_COURSE')
}

/**
 * Indicateur « sections lues » d'un cours de la roadmap : {read, total}, ou null si le cours n'a jamais été
 * ouvert (aucune section connue).
 */
export function sectionsRead(course) {
  const total = Number(course?.totalSections) || 0
  if (total <= 0 || course?.lastSection == null) return null
  return { read: Math.min(total, Math.max(0, Number(course.sectionsRead) || 0)), total }
}

/** Durée estimée lisible : 45 -> « 45 min », 60 -> « 1 h », 90 -> « 1 h 30 min ». */
export function formatDuration(minutes) {
  const total = Math.max(0, Math.round(Number(minutes) || 0))
  const h = Math.floor(total / 60)
  const m = total % 60
  if (h === 0) return t('duration.minutes', { minutes: m })
  return m === 0 ? t('duration.hours', { hours: h }) : t('duration.hoursMinutes', { hours: h, minutes: m })
}

/** Durée estimée totale d'une étape et durée restante (modules non validés), en minutes. */
export function stepDuration(step) {
  const courses = step.courses ?? []
  const minutes = (c) => Math.max(0, Number(c.durationMinutes) || 0)
  return {
    total: courses.reduce((sum, c) => sum + minutes(c), 0),
    remaining: courses.filter((c) => c.status !== 'VALIDATED').reduce((sum, c) => sum + minutes(c), 0)
  }
}

/** Prérequis manquant désignant un module sans cours (aucun cours à valider : le module ne peut pas l'être). */
export function isEmptyStepPrerequisite(p) {
  return Boolean(p?.emptyStep) || p?.courseId == null
}

/** Clé unique d'un prérequis manquant (cours, ou module s'il est vide). */
export function prerequisiteKey(p) {
  return isEmptyStepPrerequisite(p) ? `step:${p.stepId}` : p.courseId
}

/** Libellé d'un prérequis manquant : titre du cours, ou mention explicite d'un module sans cours. */
export function prerequisiteLabel(p) {
  return isEmptyStepPrerequisite(p) ? t('prerequisite.emptyStep', { step: p.stepTitle }) : p.courseTitle
}

/**
 * Détail lisible de la durée d'un cours (`duration` de l'API) : « 12 min reading · 6 min practice · 4 min exam »
 * (parts nulles omises) ; chaîne vide si l'API ne le fournit pas.
 */
export function durationBreakdown(duration) {
  if (!duration) return ''
  const parts = [
    [duration.readingMinutes, (d) => t('duration.reading', { duration: d })],
    [duration.practiceMinutes, (d) => t('duration.practice', { duration: d })],
    [duration.examMinutes, (d) => t('duration.exam', { duration: d })]
  ]
  return parts
    .filter(([minutes]) => Number(minutes) > 0)
    .map(([minutes, label]) => label(formatDuration(minutes)))
    .join(' · ')
}

/**
 * Date d'un instant dans la langue active et le fuseau du profil (story #118, formats Intl de vue-i18n) :
 * « 3 December 2026 » / « 3 décembre 2026 » ; valeur illisible renvoyée telle quelle.
 */
export function formatDay(iso) {
  return formatDate(iso, 'day')
}

/** Date et heure d'une tentative : « 2 December 2026, 14:05 » / « 2 décembre 2026 à 14:05 » (brut si invalide). */
export function formatDateTime(iso) {
  const d = new Date(iso)
  if (iso === null || iso === undefined || Number.isNaN(d.getTime())) return String(iso)
  return t('common.dateAtTime', { date: formatDay(iso), time: formatTime(iso) })
}

/**
 * Changement de fuseau en attente (story #101) : `timeZone` = `DueFlashcards.timeZone` de l'API
 * (`{zone, pendingZone, pendingFrom}`) ; texte à afficher, ou null sans changement en attente.
 */
export function timeZoneChangeLabel(timeZone) {
  if (!timeZone?.pendingZone || !timeZone.pendingFrom) return null
  return t('reviews.timeZonePending', {
    pending: timeZone.pendingZone,
    zone: timeZone.zone,
    from: formatDateTime(timeZone.pendingFrom)
  })
}

/** Heure « 14:05 » dans le fuseau du profil (texte brut si la date est invalide). */
export function formatTime(iso) {
  return formatDate(iso, 'time')
}

/**
 * Délai après un échec (story #23) : « You can try again in 7 minutes (at 14:32). » tant que `retryAvailableAt`
 * (ISO, fourni par l'API) est dans le futur par rapport à `nowMs`, sinon null (nouvelle tentative possible).
 * Minutes arrondies au supérieur.
 */
export function retryWaitLabel(retryAvailableAt, nowMs = Date.now()) {
  const remaining = retryWaitMs(retryAvailableAt, nowMs)
  if (!remaining) return null
  return tn('exam.retryIn', Math.ceil(remaining / 60000), { time: formatTime(retryAvailableAt) })
}

/**
 * Règle du délai après un échec, avec la valeur CONFIGURÉE côté serveur (`history.retryDelaySeconds`,
 * `EXAM_RETRY_DELAY`) : null si aucun délai ou valeur absente (jamais de durée figée dans l'interface).
 */
export function retryRuleLabel(history) {
  const seconds = Number(history?.retryDelaySeconds)
  if (!Number.isFinite(seconds) || seconds <= 0) return null
  return t('exam.retryRule', { delay: formatDelay(seconds) })
}

/** Délai lisible : « 45 seconds », « 10 minutes », « 1 h 30 min » (heures via formatDuration). */
export function formatDelay(seconds) {
  const s = Math.max(0, Math.round(Number(seconds) || 0))
  if (s < 60) return tn('duration.seconds', s)
  const minutes = Math.round(s / 60)
  return minutes < 60 ? tn('duration.minutesLong', minutes) : formatDuration(minutes)
}

/** Millisecondes restantes avant de pouvoir repasser l'examen (0 si possible tout de suite ou date absente). */
export function retryWaitMs(retryAvailableAt, nowMs = Date.now()) {
  if (!retryAvailableAt) return 0
  const at = new Date(retryAvailableAt).getTime()
  return Number.isNaN(at) ? 0 : Math.max(0, at - nowMs)
}

/**
 * Prochaine révision espacée d'un examen (historique renvoyé par l'API) : null si aucune n'est prévue (jamais
 * réussi), « Review due now » si elle est échue, sinon « Next review: <date> ».
 */
export function nextReviewLabel(history) {
  if (!history?.nextReviewAt) return null
  return history.reviewDue ? t('exam.reviewDue') : t('exam.nextReview', { date: formatDay(history.nextReviewAt) })
}

/** Résumé des tentatives : « 3 attempts · best 100% · last 75% » (null sans tentative). */
export function attemptsSummary(history) {
  if (!history?.attempts) return null
  return t('exam.attemptsSummary', {
    attempts: tn('exam.attempts', history.attempts),
    best: formatPercent(history.bestScorePercent),
    last: formatPercent(history.lastScorePercent)
  })
}

/**
 * Texte d'examen découpé en morceaux de texte et de code en ligne (entre accents graves, comme dans les cours) :
 * [{ text, code }]. Un accent grave sans fermeture reste du texte. Rendu par InlineText.vue sans v-html.
 */
/**
 * Découpe un texte d'examen (explication) en prose et blocs de code délimités (```lang ... ```, chacun sur sa
 * ligne) : `[{block: false, text}, {block: true, code, language}]`. Le code garde son contenu exact (tabulations,
 * espaces finaux) suivi d'un saut de ligne, comme un bloc Markdown ; une clôture absente laisse le texte tel quel.
 */
export function codeBlockParts(text) {
  const source = String(text ?? '')
  const parts = []
  const fence = /(^|\n)```([^\n`]*)\n([\s\S]*?\n)?```[ \t]*(?=\n|$)/g
  let last = 0
  for (const match of source.matchAll(fence)) {
    const prose = source.slice(last, match.index + match[1].length).trim()
    if (prose) parts.push({ block: false, text: prose })
    parts.push({ block: true, code: match[3] ?? '', language: match[2].trim() || 'text' })
    last = match.index + match[0].length
  }
  const rest = source.slice(last).trim()
  if (rest || !parts.length) parts.push({ block: false, text: last ? rest : source })
  return parts.filter((p) => p.block || p.text)
}

export function inlineCodeParts(text) {
  const source = String(text ?? '')
  const parts = []
  let rest = source
  for (;;) {
    const open = rest.indexOf('`')
    const close = open === -1 ? -1 : rest.indexOf('`', open + 1)
    if (close === -1) break
    if (open > 0) parts.push({ text: rest.slice(0, open), code: false })
    if (close > open + 1) parts.push({ text: rest.slice(open + 1, close), code: true })
    rest = rest.slice(close + 1)
  }
  if (rest) parts.push({ text: rest, code: false })
  return parts
}

/**
 * Markdown d'une liste de points clés (story #26) : un élément de liste par point (Markdown en ligne : code,
 * gras, formules). Un point qui commencerait comme un marqueur de liste (« 3. », « - ») est échappé pour rester
 * du texte.
 */
// Point clé contenant un bloc de code délimité : ses lignes de suite sont gardées (désindentées puis indentées
// de 2 espaces sous la puce) pour que le bloc s'affiche avec le composant CodeBlock.
function pointWithCodeBlock(point) {
  const [first, ...rest] = point.split('\n')
  const indents = rest.filter((l) => l.trim()).map((l) => l.match(/^[ \t]*/)[0].length)
  const common = indents.length ? Math.min(...indents) : 0
  return [first.trim(), ...rest.map((l) => (l.trim() ? `  ${l.slice(common)}` : ''))].join('\n')
}

export function takeawaysMarkdown(points) {
  return (points ?? [])
    .map((p) => (/\n[ \t]*```/.test(String(p)) ? pointWithCodeBlock(String(p).trim()) : String(p).trim().replace(/\s*\n\s*/g, ' ')))
    .filter((p) => p.length > 0)
    .map((p) => `- ${p.replace(/^(\d+)([.)])/, '$1\\$2').replace(/^([-*+])(\s)/, '\\$1$2')}`)
    .join('\n')
}

/** Sections d'un cours qui ont des points clés (page récapitulative), dans l'ordre du cours. */
export function sectionsWithTakeaways(course) {
  return (course?.sections ?? []).filter((s) => Array.isArray(s.keyTakeaways) && s.keyTakeaways.length > 0)
}

// --- Correction expliquée (story #39) ---------------------------------------------------------------------

/** Libellé d'une option d'une question à choix (identifiant inconnu : l'identifiant lui-même). */
function optionLabel(question, optionId) {
  return question?.options?.find((o) => o.id === optionId)?.label ?? optionId ?? ''
}

/** Réponse donnée, telle qu'affichée à la correction : libellé de l'option choisie ou texte tapé. */
export function givenAnswer(question, correction) {
  if (!correction) return ''
  return question?.type === 'SHORT_ANSWER' ? correction.answer ?? '' : optionLabel(question, correction.answer)
}

/** Bonne réponse : libellé de l'option juste, ou réponse attendue d'une question à réponse courte. */
export function correctAnswer(question, correction) {
  if (!correction) return ''
  return question?.type === 'SHORT_ANSWER'
    ? correction.expectedAnswer ?? ''
    : optionLabel(question, correction.correctOptionId)
}

/**
 * Sections du cours à relire après un examen : celles des questions ratées, sans doublon, dans l'ordre du cours,
 * avec le nombre d'erreurs de chacune : [{order, title, mistakes}].
 */
export function sectionsToReview(corrections) {
  const byOrder = new Map()
  for (const c of corrections ?? []) {
    if (c.correct || !c.section) continue
    const entry = byOrder.get(c.section.order) ?? { order: c.section.order, title: c.section.title, mistakes: 0 }
    entry.mistakes += 1
    byOrder.set(c.section.order, entry)
  }
  return [...byOrder.values()].sort((a, b) => a.order - b.order)
}

/**
 * Story #27 : lien profond d'une correction vers une section du cours. `from=exam` fait proposer au cours un
 * retour vers la correction conservée (`examCorrections.js`).
 */
export function correctionSectionRoute(courseId, order) {
  return { name: 'course', params: { courseId }, query: { section: String(order), from: 'exam' } }
}

/** Retour du cours vers la dernière correction d'examen conservée dans l'onglet. */
export function correctionRoute(courseId) {
  return { name: 'exam', params: { courseId }, query: { correction: '1' } }
}

/** Nombre de questions ratées. */
export function mistakesCount(corrections) {
  return (corrections ?? []).filter((c) => !c.correct).length
}

/**
 * Défilement dans une section (story #110), en pourcentage entier 0..100 de la partie de la section qui peut
 * défiler sous la fenêtre : `rect` = getBoundingClientRect() de la section (top relatif à la fenêtre), `viewport`
 * = hauteur de la fenêtre. Section plus courte que la fenêtre ou haut de section visible => 0.
 */
export function sectionScrollPercent(rect, viewport) {
  const range = (rect?.height ?? 0) - viewport
  if (!(range > 0) || !(rect.top < 0)) return 0
  return Math.max(0, Math.min(100, Math.round((-rect.top * 100) / range)))
}

/**
 * Story #156 : la FIN du contenu de la section (dernier point clé) est-elle visible ? `rect` = rectangle du
 * contenu (Markdown + points clés), `viewport` = hauteur de la fenêtre. Faux tant que le contenu n'a pas de
 * hauteur (pas encore rendu) : la section n'est TERMINÉE que lorsque sa fin a été vue.
 */
export function sectionEndReached(rect, viewport) {
  if (!rect || !(rect.height > 0) || !(viewport > 0)) return false
  return rect.bottom <= viewport && rect.bottom > 0
}

/**
 * Position verticale de la page (window.scrollY) qui ramène la section au défilement `percent` : inverse de
 * `sectionScrollPercent` ; `sectionTop` = haut de la section dans le document (rect.top + scrollY).
 */
export function sectionScrollY(sectionTop, height, viewport, percent) {
  const range = Math.max(0, height - viewport)
  return Math.round(sectionTop + (range * Math.max(0, Math.min(100, percent))) / 100)
}

/**
 * Empreinte (story #112) du texte d'un bloc du contenu : FNV-1a 32 bits du texte aux espaces normalisés, en
 * 8 hexadécimaux. Permet de retrouver le bloc d'une ancre de lecture quand le contenu a changé.
 */
export function blockKey(text) {
  const normalized = String(text ?? '').replace(/\s+/g, ' ').trim()
  let hash = 0x811c9dc5
  for (let i = 0; i < normalized.length; i++) {
    hash ^= normalized.charCodeAt(i)
    hash = Math.imul(hash, 0x01000193) >>> 0
  }
  return hash.toString(16).padStart(8, '0')
}

/**
 * Ancre de lecture (story #112) : premier bloc du contenu (`blocks` = [{top, height, text}], top relatif au haut
 * de la fenêtre, dans l'ordre du document) encore visible en haut de la fenêtre, et partie de CE bloc déjà passée
 * (0..100 % de sa hauteur). Contrairement au pourcentage de la section, elle ne dépend ni de la largeur d'écran
 * (le même paragraphe reste en haut) ni des ajouts ailleurs dans la section. `{ block, blockKey, blockOffset }`,
 * ou null si aucun bloc n'est passé (haut de la section visible).
 */
export function readingAnchor(blocks) {
  const list = blocks ?? []
  const i = list.findIndex((b) => b.top + b.height > 0)
  if (i < 0 || (i === 0 && list[0].top >= 0)) return null
  const b = list[i]
  const blockOffset = b.top < 0 && b.height > 0 ? Math.max(0, Math.min(100, Math.round((-b.top * 100) / b.height))) : 0
  return { block: i, blockKey: blockKey(b.text), blockOffset }
}

/**
 * Position verticale de la page (window.scrollY) d'une ancre de lecture (story #112) : `blocks` = [{top (haut
 * dans le document), height, text}]. Bloc retrouvé par son empreinte (le plus proche de l'index enregistré si
 * plusieurs), sinon par son index s'il existe encore (empreinte absente ou texte modifié) ; null si introuvable
 * (l'appelant se rabat sur le pourcentage).
 */
export function anchorScrollY(blocks, anchor) {
  const list = blocks ?? []
  if (!anchor || !Number.isInteger(anchor.block)) return null
  let found = -1
  if (anchor.blockKey) {
    list.forEach((b, i) => {
      if (blockKey(b.text) === anchor.blockKey && (found < 0 || Math.abs(i - anchor.block) < Math.abs(found - anchor.block))) found = i
    })
  }
  if (found < 0 && anchor.block < list.length) found = anchor.block
  if (found < 0) return null
  const b = list[found]
  return Math.round(b.top + (b.height * Math.max(0, Math.min(100, anchor.blockOffset ?? 0))) / 100)
}

/** Jour civil `AAAA-MM-JJ` (sans fuseau) dans la langue active : « 3 December 2026 » (story #113/#118). */
export function calendarDayLabel(day) {
  return formatCalendarDay(day, 'day')
}

/** Jour de semaine abrégé d'une date « AAAA-MM-JJ » (jour civil, sans fuseau) : « Mon » / « lun. » (brut si invalide). */
export function weekdayLabel(day) {
  return formatCalendarDay(day, 'weekday')
}

// Story #40 : une session de révision de 20 cartes doit tenir en moins de 10 minutes. Budget par carte (recto lu,
// carte retournée, note donnée) PAR DÉFAUT : 25 s => 20 cartes = 500 s, soit 9 min (arrondi supérieur) < 10 min.
// Story #125 : hypothèse de repli seulement ; l'API renvoie le budget calibré sur les séances enregistrées
// (`secondsPerCard` de GET /api/reviews/due).
export const REVIEW_SECONDS_PER_CARD = 25
export const REVIEW_SESSION_TARGET = { cards: 20, minutes: 10 }

/**
 * Durée estimée (minutes entières, arrondi supérieur, au moins 1) d'une séance de `count` cartes, au budget
 * `secondsPerCard` (calibré par le serveur ; absent ou invalide => REVIEW_SECONDS_PER_CARD).
 */
export function reviewEstimateMinutes(count, secondsPerCard) {
  if (!count || count < 1) return 0
  const budget = Number.isFinite(secondsPerCard) && secondsPerCard > 0 ? secondsPerCard : REVIEW_SECONDS_PER_CARD
  return Math.max(1, Math.ceil((count * budget) / 60))
}

/** Raccourci clavier de la séance de révision (pur) : 'flip', une note SM-2, ou null (touche ignorée). */
export function reviewShortcut(event, revealed) {
  if (!event || event.altKey || event.ctrlKey || event.metaKey || event.repeat) return null
  const tag = event.target?.tagName
  if (['INPUT', 'TEXTAREA', 'SELECT'].includes(tag) || event.target?.isContentEditable) return null
  if (!revealed) return event.key === ' ' || event.key === 'Enter' ? 'flip' : null
  return { 1: 'AGAIN', 2: 'HARD', 3: 'GOOD', 4: 'EASY' }[event.key] ?? null
}

/** Durée écoulée d'une séance : « 6 min 05 s » / « 42 s » (traduit). */
export function elapsedLabel(ms) {
  const total = Math.max(0, Math.round((ms ?? 0) / 1000))
  const minutes = Math.floor(total / 60)
  const seconds = total % 60
  if (minutes === 0) return t('reviews.elapsedSeconds', { seconds })
  return t('reviews.elapsed', { minutes, seconds: String(seconds).padStart(2, '0') })
}
