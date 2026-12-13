<!-- Story #120 : lecture de cours sur la charte (alertes, boutons de src/components/ui/, variables de tokens.css) ;
  le bouton Copier des blocs de code (CodeBlock.vue) est inchangé. -->
<template>
  <section class="course-page">
    <RouterLink :to="{ name: 'roadmap' }" class="back-link" data-test="back-to-roadmap">← {{ t('common.backToRoadmap') }}</RouterLink>
    <!-- Story #27 : section ouverte depuis la correction d'un examen => retour à cette correction. -->
    <RouterLink v-if="fromExam" :to="correctionRoute(route.params.courseId)" class="back-link" data-test="back-to-correction">← {{ t('course.backToCorrection') }}</RouterLink>

    <p v-if="loading" data-test="loading">{{ t('course.loading') }}</p>

    <UiAlert v-else-if="error" tone="error" :title="error.message" data-test="course-error">
      <template v-if="error.status === 403">
        <p>{{ t('common.validateFirst') }}</p>
        <ul data-test="course-prerequisites">
          <li v-for="p in error.missingPrerequisites" :key="prerequisiteKey(p)" :data-test="`missing-${prerequisiteKey(p)}`">{{ prerequisiteLabel(p) }}<span v-if="!isEmptyStepPrerequisite(p)"> ({{ p.stepTitle }})</span></li>
        </ul>
      </template>
      <template v-if="error.status !== 403 && error.status !== 404" #actions>
        <UiButton variant="secondary" data-test="retry" @click="load">{{ t('common.retry') }}</UiButton>
      </template>
    </UiAlert>

    <template v-else-if="course">
      <header class="course-header" data-test="course-header">
        <p class="course-step" :lang="contentLang(course.localization, `step:${course.stepId}.title`)">{{ course.stepTitle }}</p>
        <div class="course-title-row">
          <h1 class="ui-gradient-title" data-test="course-heading" :lang="contentLang(course.localization, `course:${course.id}.title`)">{{ course.title }}</h1>
          <EnglishContentBadge :localization="course.localization" :scope="[`course:${course.id}`]" />
        </div>
        <p class="course-summary-text" :lang="contentLang(course.localization, `course:${course.id}.summary`)">{{ course.summary }}</p>
        <!-- Story #129 : mention de repli À L'ENDROIT du bloc servi en anglais (titre, résumé, section, points…). -->
        <ContentFallbackNotice :localization="course.localization" :field="[`course:${course.id}.title`, `course:${course.id}.summary`]" />
        <p class="course-facts">
          <!-- Durée = lecture + pratique (contenu) + examen : la même que dans la roadmap, détaillée ici. -->
          <span v-if="course.durationMinutes > 0" data-test="course-duration">⏱ {{ t('course.duration', { duration: formatDuration(course.durationMinutes) }) }}<span
            v-if="breakdown" class="course-facts-detail" data-test="course-duration-breakdown"> ({{ breakdown }})</span></span>
          <span v-if="sections.length" data-test="course-reading">
            {{ tn('course.sections', sections.length) }}
          </span>
          <RouterLink v-if="hasTakeaways && !recallClosedBook" :to="takeawaysRoute" data-test="course-takeaways-link">{{ t('course.allTakeaways') }}</RouterLink>
        </p>
      </header>

      <!-- Relecture éditoriale de la version actuelle : signalée tant qu'un expert humain ne l'a pas relue. -->
      <p v-if="reviewNotice" class="course-notice course-review-notice" role="note" data-test="course-review-notice">{{ reviewNotice }}</p>

      <EmptyState v-if="!sections.length" test-id="course-empty">{{ t('course.empty') }}</EmptyState>

      <!-- Position de lecture restaurée (story #55) : le cours rouvert sans ?section reprend à la dernière section. -->
      <p v-if="resumed" class="course-notice course-resumed" role="status" data-test="course-resumed">
        {{ t('course.resumed', { index: index + 1, total: sections.length }) }}
        <UiButton variant="secondary" class="restart-button" data-test="restart-course" @click="goTo(0)">{{ t('course.restart') }}</UiButton>
      </p>
      <!-- Story #110 : la page revient aussi à l'endroit où la lecture s'était arrêtée DANS la section. -->
      <p v-if="scrollRestored" class="course-notice" role="status" data-test="course-scroll-restored">{{ t('course.scrollRestored') }}</p>

      <div v-if="sections.length" class="course-layout">
        <nav class="course-toc" :aria-label="t('course.toc')" data-test="course-toc">
          <ol>
            <li v-for="(s, i) in sections" :key="s.order">
              <button
                type="button"
                class="toc-item"
                :class="{ 'toc-item--current': i === index, 'toc-item--read': readSet.has(s.order) }"
                :aria-current="i === index ? 'step' : undefined"
                :disabled="recallClosedBook && i !== index"
                :data-test="`toc-${s.order}`"
                @click="goTo(i)"
              >
                <span class="toc-title" :lang="contentLang(course.localization, `course:${course.id}.section:${s.order}.title`)">{{ s.title }}</span>
                <span class="toc-time">{{ t('duration.minutes', { minutes: s.readingMinutes }) }}<span
                  v-if="readSet.has(s.order)" class="toc-read" :data-test="`toc-read-${s.order}`"> · {{ t('course.sectionRead') }}</span></span>
              </button>
            </li>
          </ol>
        </nav>

        <article ref="sectionEl" class="course-section" data-test="course-section" :aria-labelledby="`section-title-${current.order}`">
          <p class="section-position" data-test="section-position">{{ t('course.position', { index: index + 1, total: sections.length, minutes: current.readingMinutes }) }}</p>
          <div class="section-progress" aria-hidden="true">
            <div class="section-progress-fill" :style="{ width: `${((index + 1) * 100) / sections.length}%` }"></div>
          </div>
          <h2 :id="`section-title-${current.order}`" data-test="section-title" :lang="contentLang(course.localization, `course:${course.id}.section:${current.order}.title`)">{{ current.title }}</h2>
          <!-- Story #43 : quiz de rappel commencé => section masquée (réponse de mémoire) jusqu'à la dernière réponse. -->
          <p v-if="recallClosedBook" class="course-notice" role="status" data-test="section-hidden">{{ t('course.sectionHidden') }}</p>
          <template v-else>
            <ContentFallbackNotice :localization="course.localization" :field="[`course:${course.id}.section:${current.order}.title`, `course:${course.id}.section:${current.order}.markdown`]" />
            <!-- Story #60 : termes du glossaire mis en évidence (survol, focus ou tap => infobulle GlossaryTooltip). -->
            <div ref="contentEl" v-glossary="course.glossary ?? []" class="course-glossary-scope" data-test="course-glossary-scope">
              <MarkdownContent :source="current.markdown" :lang="contentLang(course.localization, `course:${course.id}.section:${current.order}.markdown`)" @rendered="onRendered" />
              <KeyTakeaways :points="current.keyTakeaways ?? []" :heading-id="`takeaways-${current.order}`" :localization="course.localization" :field="`course:${course.id}.section:${current.order}.keyTakeaways`" />
            </div>
          </template>
          <!-- Mini-quiz de rappel (story #56/#28), après les points clés et avant de passer à la section suivante. -->
          <SectionRecall
            ref="recallEl"
            :key="`${course.id}-${current.order}`"
            :course-id="course.id"
            :section="current.order"
            @update:pending="recallPending = $event"
            @update:closed-book="recallClosedBook = $event"
          />

          <div v-if="isLast && !recallClosedBook" class="course-end" data-test="course-end">
            <p>{{ t('course.end') }}</p>
            <!-- Story #41 : résumé de la leçon, affiché avant l'accès à l'examen. -->
            <LessonSummary :points="course.lessonSummary ?? []" heading-id="lesson-summary-end" intro :localization="course.localization" :field="`course:${course.id}.lessonSummary`" />
            <p v-if="hasTakeaways">
              <RouterLink :to="takeawaysRoute" data-test="review-takeaways">{{ t('course.reviewTakeaways') }} →</RouterLink>
            </p>
            <RouterLink v-if="examOpen" :to="{ name: 'exam', params: { courseId: course.id } }" class="exam-link" data-test="take-exam">
              {{ course.status === 'VALIDATED' ? t('course.retakeExam') : t('course.takeExam') }} →
            </RouterLink>
            <p v-else class="course-hint exam-locked" data-test="exam-locked">
              {{ t('course.examLocked', { read: readCount, total: sections.length }) }}
            </p>
          </div>

          <div class="course-nav">
            <UiButton variant="secondary" data-test="previous-section" :disabled="index === 0 || recallClosedBook" @click="goTo(index - 1)">
              ← {{ t('common.previous') }}
            </UiButton>
            <UiButton data-test="next-section" :disabled="isLast || recallClosedBook" @click="next">
              {{ t('common.next') }} →
            </UiButton>
          </div>
          <p v-if="recallClosedBook" class="course-hint" role="note" data-test="navigation-locked">{{ t('course.navigationLocked') }}</p>
          <p v-else-if="recallBlocked && recallPending" class="course-hint recall-required" role="alert" data-test="recall-required">{{ t('recall.required') }}</p>
        </article>
      </div>
      <GlossaryTooltip />
    </template>
  </section>
</template>

<script setup>
import EmptyState from '../components/EmptyState.vue'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import MarkdownContent from '../components/MarkdownContent.vue'
import KeyTakeaways from '../components/KeyTakeaways.vue'
import LessonSummary from '../components/LessonSummary.vue'
import EnglishContentBadge from '../components/EnglishContentBadge.vue'
import ContentFallbackNotice from '../components/ContentFallbackNotice.vue'
import { contentLang, watchContentLanguage } from '../contentLanguage'
import SectionRecall from '../components/SectionRecall.vue'
import GlossaryTooltip from '../components/GlossaryTooltip.vue'
import { vGlossary } from '../directives/glossary'
import UiAlert from '../components/ui/UiAlert.vue'
import UiButton from '../components/ui/UiButton.vue'
import * as api from '../services/api'
import { createStudyTimer } from '../studyTimer'
import { reportReadingTime } from '../studyTimeReporter'
import { useRoadmapStore } from '../stores/roadmap'
import { correctionRoute, durationBreakdown, formatDuration, isEmptyStepPrerequisite, prerequisiteKey, prerequisiteLabel, sectionEndReached, sectionScrollPercent, sectionScrollY, sectionsWithTakeaways, readingAnchor, anchorScrollY } from '../components/statuses'
import { t, tn } from '../i18n'
import '../learningMessages'

const route = useRoute()
const router = useRouter()
// Story #27 : cours ouvert depuis un lien de correction d'examen.
const fromExam = computed(() => route.query.from === 'exam')
const roadmap = useRoadmapStore()

const course = ref(null)
const loading = ref(false)
const error = ref(null)
const sectionEl = ref(null)
const contentEl = ref(null)
const recallEl = ref(null)
// Question de rappel de la section (story #56) : tant qu'elle attend une première réponse, « Next » la montre au
// lieu de changer de section (le sommaire reste libre).
const recallPending = ref(false)
const recallBlocked = ref(false)
// Story #43 : quiz de rappel commencé et pas fini => section masquée, navigation entre sections bloquée.
const recallClosedBook = ref(false)

const sections = computed(() => course.value?.sections ?? [])
// Sections lues (numéros) : l'examen n'est accessible (côté serveur aussi) qu'une fois toutes les sections lues.
const readSet = ref(new Set())
const readCount = computed(() => sections.value.filter((s) => readSet.value.has(s.order)).length)
const examOpen = computed(() => course.value?.status === 'VALIDATED' || readCount.value === sections.value.length)
const breakdown = computed(() => durationBreakdown(course.value?.duration))
const reviewNotice = computed(() => {
  const kind = course.value?.review?.kind
  if (kind === 'AI_ASSISTED') return t('course.reviewPending')
  if (kind === 'NOT_REVIEWED') return t('course.reviewMissing')
  return ''
})
// Page récapitulative des points clés (story #26), proposée si au moins une section en a.
const hasTakeaways = computed(() => sectionsWithTakeaways(course.value).length > 0)
const takeawaysRoute = computed(() => ({ name: 'course-takeaways', params: { courseId: course.value?.id } }))

// La section affichée est portée par l'URL (?section=2) : rechargement et partage gardent la position.
// Sans ?section valide, le cours reprend à la position de lecture enregistrée (story #55 : `lastSection` du
// serveur = dernière section ouverte), sinon à la première section.
const requestedIndex = computed(() => {
  const n = Number.parseInt(route.query.section, 10)
  return Number.isInteger(n) && n >= 1 && n <= sections.value.length ? n - 1 : null
})
const savedIndex = computed(() => {
  const last = course.value?.lastSection
  const i = last == null ? -1 : sections.value.findIndex((s) => s.order === last)
  return i > 0 ? i : null
})
const index = computed(() => requestedIndex.value ?? savedIndex.value ?? 0)
// Message de reprise : affiché tant que l'apprenant n'a pas changé de section.
const resumed = computed(() => requestedIndex.value === null && savedIndex.value !== null)
const current = computed(() => sections.value[index.value])
const isLast = computed(() => index.value === sections.value.length - 1)

async function goTo(i) {
  if (i < 0 || i >= sections.value.length) return
  if (i === index.value && requestedIndex.value !== null) return
  if (recallClosedBook.value) return // réponse de mémoire en cours : pas de retour à la lecture
  recallBlocked.value = false
  pendingRestore.value = null
  scrollRestored.value = false
  await router.replace({ query: { ...route.query, section: String(i + 1) } })
  sectionEl.value?.scrollIntoView?.({ behavior: 'smooth', block: 'start' })
}

function next() {
  if (recallPending.value) {
    recallBlocked.value = true
    recallEl.value?.focus?.()
    return
  }
  goTo(index.value + 1)
}

async function load() {
  loading.value = true
  error.value = null
  course.value = null
  try {
    course.value = await api.getCourse(route.params.courseId)
    readSet.value = new Set(course.value.readSections ?? [])
    // Story #110 : défilement enregistré dans la dernière section, restauré si le cours rouvre CETTE section.
    // Story #112 : l'ancre de lecture (bloc + décalage) est restaurée en priorité, le pourcentage sert de repli.
    const scroll = Number.isInteger(course.value.lastSectionScroll) ? course.value.lastSectionScroll : 0
    const anchor = toAnchor(course.value.lastSectionAnchor)
    pendingRestore.value = requestedIndex.value === null && (scroll > 0 || anchor) && current.value?.order === course.value.lastSection
      ? { order: course.value.lastSection, percent: scroll, anchor }
      : null
    // Un cours avec des sections est commencé par l'enregistrement de la section affichée (saveSection).
    if (course.value.status === 'AVAILABLE' && !sections.value.length) markStarted(course.value.id)
  } catch (e) {
    // 401 : l'interception globale (installGuards) ferme la session et renvoie à la connexion.
    if (e.status !== 401) error.value = e
  } finally {
    loading.value = false
  }
}

// Ouvrir un cours disponible l'enregistre comme commencé (course_progress), puis la roadmap est rechargée
// pour afficher « In progress ». Un échec n'empêche pas la lecture (401 : géré par le client API).
async function markStarted(courseId) {
  try {
    const result = await api.startCourse(courseId)
    if (course.value?.id === courseId) course.value = { ...course.value, status: result.status }
    if (result.started) await roadmap.load()
  } catch {
    // progression non enregistrée : sans effet sur l'affichage du cours
  }
}

// Chaque section affichée est enregistrée (story #25) : dernière section ouverte (bouton « Continue » de la
// roadmap) et section lue. Un cours disponible devient alors commencé : la roadmap est rechargée. Un échec
// n'empêche pas la lecture (nouvel envoi au prochain changement de section ; 401 : géré par le client API).
async function saveSection(courseId, order, scroll = null, anchor = null, reachedEnd = false) {
  try {
    const result = await api.saveCourseProgress(courseId, order, scroll, anchor, reachedEnd)
    if (course.value?.id !== courseId) return null
    readSet.value = Array.isArray(result?.readSections)
      ? new Set(result.readSections)
      : new Set([...readSet.value, order])
    if (result?.status) course.value = { ...course.value, status: result.status }
    if (result?.started) await roadmap.load()
    return result ?? null
  } catch {
    // position non enregistrée : sans effet sur l'affichage
    return null
  }
}

watch(() => route.params.courseId, (id, previous) => {
  if (previous && previous !== id) leaveView(previous)
  if (id) load()
}, { immediate: true })
watch(() => [course.value?.id, current.value?.order], ([courseId, order], previous) => {
  if (!courseId || order === undefined) return
  if (previous && previous[0] === courseId && previous[1] === order) return
  clearTimeout(scrollTimer)
  scrollTimer = null
  // Section rouverte à son défilement enregistré : il est conservé (sinon la section s'ouvre en haut).
  const restore = pendingRestore.value?.order === order ? pendingRestore.value : null
  lastSentScroll = positionKey(restore?.percent ?? 0, restore?.anchor ?? null)
  saveSection(courseId, order, restore ? restore.percent : null, restore?.anchor ?? null)
})

// --- Story #129 : langue changée au milieu d'une leçon => texte rechargé dans la nouvelle langue, MÊME section et
// même endroit de la section (ancre de lecture), sans retour au début, sans écran de chargement ni nouvel
// enregistrement de progression (la section affichée ne change pas). Échec : le texte actuel reste affiché.
let languageReload = 0
async function reloadForLanguage() {
  const previous = course.value
  if (!previous || loading.value) return
  const ticket = ++languageReload
  const order = current.value?.order
  const markdown = current.value?.markdown
  const position = recallClosedBook.value ? null : { percent: currentScrollPercent() ?? 0, anchor: currentAnchor() }
  try {
    const fresh = await api.getCourse(previous.id)
    if (ticket !== languageReload || course.value?.id !== previous.id) return
    // Sans ?section, la section affichée reste celle-ci (même si la position enregistrée n'a pas suivi).
    const lastSection = requestedIndex.value === null && order !== undefined ? order : fresh.lastSection
    readSet.value = new Set([...readSet.value, ...(fresh.readSections ?? [])])
    const freshSection = (fresh.sections ?? []).find((s) => s.order === order)
    // Le contenu change de hauteur : retour au même bloc une fois le nouveau texte rendu (rendered).
    pendingRestore.value = position && freshSection && freshSection.markdown !== markdown
      ? { order, percent: position.percent, anchor: position.anchor, silent: true }
      : null
    course.value = { ...fresh, lastSection }
  } catch {
    // texte précédent conservé (401 : géré par le client API)
  }
}
watchContentLanguage(reloadForLanguage)

// --- Story #110 : défilement DANS la section, enregistré et restauré ---
const pendingRestore = ref(null)
const scrollRestored = ref(false)
// Délai sans défilement avant d'enregistrer la position (une requête par pause de lecture, pas par pixel).
const SCROLL_SAVE_DELAY_MS = 1000
let scrollTimer = null
let lastSentScroll = positionKey(0, null)

// Ancre reçue du serveur ({block, key, offset}) -> forme de l'interface ({block, blockKey, blockOffset}).
function toAnchor(a) {
  return a && Number.isInteger(a.block) ? { block: a.block, blockKey: a.key ?? null, blockOffset: a.offset ?? 0 } : null
}

function positionKey(percent, anchor) {
  return JSON.stringify([percent, anchor ? [anchor.block, anchor.blockKey, anchor.blockOffset] : null])
}

function currentScrollPercent() {
  const el = sectionEl.value
  if (!el?.getBoundingClientRect) return null
  return sectionScrollPercent(el.getBoundingClientRect(), window.innerHeight)
}

// Blocs du contenu rendu de la section (enfants directs du Markdown) : paragraphes, titres, listes, code…
function contentBlocks() {
  const root = sectionEl.value?.querySelector?.('[data-test="markdown"]')
  return root ? [...root.children] : []
}

// Story #112 : bloc en haut de la fenêtre + partie de ce bloc déjà lue.
function currentAnchor() {
  return readingAnchor(contentBlocks().map((b) => {
    const r = b.getBoundingClientRect()
    return { top: r.top, height: r.height, text: b.textContent }
  }))
}

function saveScroll() {
  scrollTimer = null
  // Story #125 : pendant le rappel « livre fermé », aucun envoi (le serveur y verrait la section réaffichée).
  if (recallClosedBook.value) return
  const percent = currentScrollPercent()
  const courseId = course.value?.id
  const order = current.value?.order
  if (percent === null || !courseId || order === undefined) return
  const anchor = currentAnchor()
  const key = positionKey(percent, anchor)
  if (key === lastSentScroll) return
  lastSentScroll = key
  saveSection(courseId, order, percent, anchor)
}

// Story #156 : section TERMINÉE (série) quand la fin de son contenu (dernier point clé) est visible, une fois par
// section et par affichage du cours ; jamais pendant le rappel « livre fermé » (contenu masqué).
const endsSent = new Set()
// Story #161 : le serveur ne termine la section qu'avec assez de temps de lecture ACTIF crédité sur elle. Le temps
// accumulé est donc déclaré (et attendu) AVANT la fin vue ; fin vue trop tôt (défilement rapide) => renvoyée après
// le temps manquant (`completionAvailableInSeconds`), seulement si de la lecture active a eu lieu entre-temps.
let lastReadingReport = Promise.resolve()
let readSinceEndAttempt = 0
let endRetryTimer = null
function cancelEndRetry() {
  clearTimeout(endRetryTimer)
  endRetryTimer = null
}
async function sendSectionEnd(courseId, order, percent, anchor) {
  studyTimer.flush()
  readSinceEndAttempt = 0
  await lastReadingReport
  const result = await saveSection(courseId, order, percent, anchor, true)
  const wait = result?.completionAvailableInSeconds
  if (result?.sectionCompleted === false && Number.isInteger(wait) && wait > 0) scheduleEndRetry(courseId, order, wait)
}
function scheduleEndRetry(courseId, order, seconds) {
  cancelEndRetry()
  endRetryTimer = setTimeout(() => {
    endRetryTimer = null
    if (course.value?.id !== courseId || current.value?.order !== order || recallClosedBook.value) return
    // aucune lecture active depuis la dernière tentative (page laissée ouverte) : rien envoyé, nouvelle attente
    if (readSinceEndAttempt + studyTimer.pendingSeconds() < 1) return scheduleEndRetry(courseId, order, seconds)
    const percent = currentScrollPercent()
    const anchor = currentAnchor()
    lastSentScroll = positionKey(percent ?? 0, anchor)
    sendSectionEnd(courseId, order, percent, anchor)
  }, seconds * 1000)
}
function checkSectionEnd() {
  if (recallClosedBook.value) return
  const courseId = course.value?.id
  const order = current.value?.order
  const el = contentEl.value
  if (!courseId || order === undefined || !el?.getBoundingClientRect) return
  const key = `${courseId}|${order}`
  if (endsSent.has(key) || !sectionEndReached(el.getBoundingClientRect(), window.innerHeight)) return
  endsSent.add(key)
  const percent = currentScrollPercent()
  const anchor = currentAnchor()
  lastSentScroll = positionKey(percent ?? 0, anchor)
  sendSectionEnd(courseId, order, percent, anchor)
}

// Contenu rendu : retour à la position enregistrée, puis fin de section peut-être déjà visible (section courte).
function onRendered() {
  restoreScroll()
  checkSectionEnd()
}

function onScroll() {
  studyTimer.touch()
  checkSectionEnd()
  if (pendingRestore.value) return // la page n'est pas encore revenue à la position enregistrée
  clearTimeout(scrollTimer)
  scrollTimer = setTimeout(saveScroll, SCROLL_SAVE_DELAY_MS)
}

// Contenu de la section rendu (hauteur connue) : la page revient au défilement enregistré, une seule fois.
function restoreScroll() {
  const restore = pendingRestore.value
  const el = sectionEl.value
  if (!restore || restore.order !== current.value?.order || !el?.getBoundingClientRect) return
  pendingRestore.value = null
  const scrollY = window.scrollY || 0
  // Story #112 : l'ancre (même bloc, même partie du bloc) prime ; bloc introuvable => pourcentage de la section.
  const byAnchor = anchorScrollY(contentBlocks().map((b) => {
    const r = b.getBoundingClientRect()
    return { top: r.top + scrollY, height: r.height, text: b.textContent }
  }), restore.anchor)
  const rect = el.getBoundingClientRect()
  const y = byAnchor ?? sectionScrollY(rect.top + scrollY, rect.height, window.innerHeight, restore.percent)
  window.scrollTo?.({ top: y, behavior: 'auto' })
  if (!restore.silent) scrollRestored.value = true
}

function flushScroll() {
  if (scrollTimer) {
    clearTimeout(scrollTimer)
    saveScroll()
  }
}

// Story #126 : l'onglet quitte le cours => le serveur oublie la section qu'il affichait (rappel « livre fermé » :
// une section ouverte dans un AUTRE onglet au démarrage n'est pas « livre fermé »). Échec ignoré.
function leaveView(courseId = course.value?.id) {
  if (courseId) api.leaveCourseView(courseId).catch(() => {})
}

function onPageHide() {
  studyTimer.flush({ keepalive: true })
  flushScroll()
  leaveView()
}

// Story #138 : battement de l'onglet (section toujours affichée) : sans lui, un onglet fermé sans signal de départ
// (pagehide perdu) compterait comme « ouvert » ; le serveur l'oublie après quelques battements manqués.
let heartbeatTimer = null
function heartbeat() {
  const courseId = course.value?.id
  const order = current.value?.order
  if (courseId && Number.isInteger(order)) api.keepCourseView(courseId, order).catch(() => {})
  studyTimer.flush()
}

// Story #63 : temps ACTIF passé sur chaque section (onglet visible, interaction récente), déclaré à chaque battement,
// au changement de section, au départ de la page. Story #157 : tranche en échec gardée puis renvoyée (file).
const studyTimer = createStudyTimer({
  send: (courseId, section, seconds, options) => {
    readSinceEndAttempt += seconds
    lastReadingReport = reportReadingTime(courseId, section, seconds, options)
  }
})
watch(() => [course.value?.id, current.value?.order], ([courseId, order]) => {
  cancelEndRetry() // story #161 : la fin vue en attente ne concerne que la section affichée
  if (courseId && Number.isInteger(order)) studyTimer.start(courseId, order)
  else studyTimer.stop()
}, { immediate: true })
function onActivity() {
  studyTimer.touch()
}
function onVisibility() {
  studyTimer.setVisible(document.visibilityState !== 'hidden')
}

// Page revenue du cache de navigation : la vue a été oubliée au départ (pagehide), elle est redéclarée.
function onPageShow(event) {
  if (event.persisted) heartbeat()
}

onMounted(() => {
  window.addEventListener('scroll', onScroll, { passive: true })
  window.addEventListener('pagehide', onPageHide)
  window.addEventListener('pageshow', onPageShow)
  window.addEventListener('keydown', onActivity)
  window.addEventListener('pointerdown', onActivity)
  document.addEventListener('visibilitychange', onVisibility)
  heartbeatTimer = setInterval(heartbeat, api.VIEW_HEARTBEAT_MS)
})
onBeforeUnmount(() => {
  window.removeEventListener('scroll', onScroll)
  window.removeEventListener('pagehide', onPageHide)
  window.removeEventListener('pageshow', onPageShow)
  window.removeEventListener('keydown', onActivity)
  window.removeEventListener('pointerdown', onActivity)
  document.removeEventListener('visibilitychange', onVisibility)
  clearInterval(heartbeatTimer)
  cancelEndRetry()
  studyTimer.stop({ keepalive: true })
  flushScroll() // quitter la page enregistre la dernière position
  leaveView()
})
</script>
