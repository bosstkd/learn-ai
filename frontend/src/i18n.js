// Textes de l'interface (story #116 : vue-i18n v9, API de composition, interface BILINGUE fr/en ; le contenu
// pédagogique (cours, examens) reste en anglais et ne passe pas par ces catalogues).
// TOUT texte visible de l'interface passe par t(clé, params) (ou tn pour un pluriel) et vit dans les catalogues
// src/locales/en.json + fr.json (bundle d'entrée) et src/locales/<écran>/{en,fr}.json (écrans chargés à la demande,
// ajoutés par addMessages depuis src/*Messages.js) : textes des gabarits .vue (nœuds texte et attributs
// placeholder/title/aria-label/alt/label), chaînes affichées depuis les <script setup>, libellés de
// components/statuses.js, messages d'erreur produits par le client. Seules les données venues de l'API (cours,
// examens, questionnaires, messages d'erreur du serveur) ne passent pas par les catalogues.
// Clés PLATES hiérarchiques par écran (`login.submit`, `profile.title`…), `common.*` pour les textes partagés ;
// paramètres `{nom}`. Pluriel : deux clés `<clé>.one` / `<clé>.other`, choisies par tn().
// Toujours des clés littérales (`t('x.y')`) : tests/i18n.test.js vérifie que chaque clé utilisée existe, qu'aucune
// clé n'est inutilisée et qu'aucun gabarit ne contient de texte en dur ; scripts/check-locales.mjs (CI) que
// fr.json et en.json de chaque dossier ont exactement les mêmes clés, sans valeur vide.
//
// Story #122 : vue-i18n 11 (build « runtime », alias dans vite.config.js), SANS compilateur de messages : chaque texte
// des catalogues JSON est transformé au chargement en FONCTION DE MESSAGE (fonctionnalité stable de vue-i18n,
// `messageFunction` ci-dessous) ; ni compilateur dans le bundle, ni `new Function` (CSP), ni option expérimentale
// `messageCompiler`. La syntaxe se limite à `{nom}` (aucun caractère spécial : `@` et `|` sont du texte).
// Story #122 : seul le catalogue ANGLAIS (langue de repli) est dans le bundle d'entrée et dans les écrans ; celui
// de la langue inactive (français) est un morceau séparé chargé à la demande (`loadLocale`), au démarrage si c'est la
// langue initiale (main.js attend ce chargement avant de monter l'application) ou au changement de langue. Les
// catalogues des écrans paresseux (src/*Messages.js, `registerMessages`) suivent la même règle : la garde
// `beforeResolve` du routeur attend `messagesReady()` avant d'afficher l'écran.
// Les textes sont RÉACTIFS : t() lit la langue active (ref), un gabarit qui l'appelle est redessiné au changement
// de langue, sans rechargement ni perte d'état. Une chaîne calculée une fois dans un setup ne l'est pas.
import { ref } from 'vue'
import { createI18n } from 'vue-i18n'
import en from './locales/en.json'

export const DEFAULT_LOCALE = 'en'
/** Langues de l'interface, dans l'ordre du sélecteur « FR | EN ». */
export const SUPPORTED_LOCALES = ['fr', 'en']
/** Choix local (visiteur ou utilisateur), gardé après fermeture du navigateur. */
export const LOCALE_STORAGE_KEY = 'learnai.locale'
/**
 * Story #124 : choix d'un utilisateur connecté dont l'enregistrement sur le compte a ÉCHOUÉ ({userId, locale}) : il
 * est plus récent que la langue du profil, il l'emporte donc au rechargement (puis l'enregistrement est retenté).
 */
export const PENDING_LOCALE_STORAGE_KEY = 'learnai.locale.pending'
/** Session locale (src/stores/auth.js) : l'utilisateur mémorisé porte la langue de son profil. */
const SESSION_STORAGE_KEY = 'learnai.session'

export function isSupportedLocale(value) {
  return SUPPORTED_LOCALES.includes(value)
}

/** Langue du navigateur : « fr » si elle commence par fr (fr, fr-FR, fr-CA…), sinon « en ». */
export function browserLocale(language = typeof navigator === 'undefined' ? '' : navigator.language) {
  return typeof language === 'string' && language.toLowerCase().startsWith('fr') ? 'fr' : 'en'
}

/**
 * Règle de priorité (pure) : choix NON ENREGISTRÉ de l'utilisateur de la session (story #124), puis langue du
 * profil, puis choix local, puis langue du navigateur, puis anglais.
 */
export function resolveLocale({ pending, profile, stored, browser } = {}) {
  return [pending, profile, stored, browser].find(isSupportedLocale) ?? DEFAULT_LOCALE
}

/** Choix non enregistré de l'utilisateur `userId` (null s'il n'y en a pas, ou s'il est celui d'un autre compte). */
export function pendingLocale(userId) {
  try {
    const value = JSON.parse(localStorage.getItem(PENDING_LOCALE_STORAGE_KEY) || 'null')
    return userId && value?.userId === userId && isSupportedLocale(value.locale) ? value.locale : null
  } catch {
    return null
  }
}

export function storePendingLocale(userId, locale) {
  try {
    localStorage.setItem(PENDING_LOCALE_STORAGE_KEY, JSON.stringify({ userId, locale }))
  } catch {
    // stockage indisponible : le choix vaut pour cette page seulement
  }
}

export function clearPendingLocale() {
  try {
    localStorage.removeItem(PENDING_LOCALE_STORAGE_KEY)
  } catch {
    // rien à effacer
  }
}

/** Choix local mémorisé (null si aucun ou illisible). */
export function storedLocale() {
  try {
    const value = localStorage.getItem(LOCALE_STORAGE_KEY)
    return isSupportedLocale(value) ? value : null
  } catch {
    return null
  }
}

export function storeLocale(locale) {
  try {
    localStorage.setItem(LOCALE_STORAGE_KEY, locale)
  } catch {
    // stockage indisponible (navigation privée stricte) : le choix vaut pour cette page seulement
  }
}

/** Utilisateur de la session mémorisée (null sans session). */
function sessionUser() {
  try {
    return JSON.parse(localStorage.getItem(SESSION_STORAGE_KEY) || 'null')?.user ?? null
  } catch {
    return null
  }
}

/** Story #124 : choix non enregistré de l'utilisateur de la session mémorisée (null sinon). */
export function sessionPendingLocale() {
  return pendingLocale(sessionUser()?.id)
}

/** Langue au chargement de la page (aucun appel réseau). */
export function initialLocale() {
  const user = sessionUser()
  const profile = isSupportedLocale(user?.locale) ? user.locale : null
  return resolveLocale({ pending: pendingLocale(user?.id), profile, stored: storedLocale(), browser: browserLocale() })
}

const PARAMETER = /^\{\w+\}$/

/**
 * Fonction de message vue-i18n d'un texte (pure) : `{nom}` remplacé par le paramètre `nom` (laissé tel quel s'il
 * manque), tout le reste recopié à l'identique.
 */
export function messageFunction(message) {
  const parts = String(message).split(/(\{\w+\})/)
  if (parts.length === 1) return () => parts[0]
  return (ctx) => parts.map((part) => {
    if (!PARAMETER.test(part)) return part
    const value = ctx.named(part.slice(1, -1))
    return value === undefined ? part : String(value)
  }).join('')
}

/** Catalogue plat de textes -> catalogue de fonctions de message (pure). */
function messageFunctions(messages) {
  return Object.fromEntries(Object.entries(messages).map(([key, text]) => [key, messageFunction(text)]))
}

/** Vrai sous Vitest : une clé manquante fait ÉCHOUER le test au lieu d'afficher la clé. */
const STRICT_MISSING = import.meta.env?.MODE === 'test'
/** Clés manquantes rencontrées (lues par tests/setup.js, qui fait échouer le test même si l'erreur a été avalée). */
export const missingKeys = []

/**
 * Story #118 : locale Intl de chaque langue de l'interface (formats de date et de nombre de vue-i18n). L'anglais de
 * l'application est britannique (« 3 December 2026 », 14:05), comme les cours ; le français est celui de France
 * (« 3 décembre 2026 », « 75 % » avec espace insécable).
 */
export const INTL_LOCALES = { en: 'en-GB', fr: 'fr-FR' }

/** Formats de date nommés (Intl.DateTimeFormat), identiques dans les deux langues : seule la locale change. */
const DATETIME_FORMATS = {
  day: { day: 'numeric', month: 'long', year: 'numeric' },
  time: { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' },
  weekday: { weekday: 'short' }
}
/** Formats de nombre nommés (Intl.NumberFormat) : pourcentage entier et nombre entier (séparateur de milliers). */
const NUMBER_FORMATS = {
  percent: { style: 'percent', maximumFractionDigits: 0 },
  integer: { maximumFractionDigits: 0 }
}

export const i18n = createI18n({
  legacy: false,
  globalInjection: false,
  locale: initialLocale(),
  fallbackLocale: DEFAULT_LOCALE,
  messages: { en: messageFunctions(en) },
  // formats rangés sous la locale Intl (en-GB, fr-FR) : vue-i18n crée le formateur Intl avec cette locale
  datetimeFormats: Object.fromEntries(Object.values(INTL_LOCALES).map((l) => [l, DATETIME_FORMATS])),
  numberFormats: Object.fromEntries(Object.values(INTL_LOCALES).map((l) => [l, NUMBER_FORMATS])),
  missingWarn: false,
  fallbackWarn: false,
  warnHtmlMessage: false,
  missing(locale, key) {
    // appelé pour chaque langue où la clé manque (y compris avant le repli sur l'anglais)
    if (!STRICT_MISSING) return undefined
    missingKeys.push(`${locale}:${key}`)
    throw new Error(`Missing translation: ${key} (${locale})`)
  }
})

const composer = i18n.global

function applyDocumentLang(locale) {
  if (typeof document !== 'undefined') document.documentElement.lang = locale
}
applyDocumentLang(composer.locale.value)

/** Textes BRUTS chargés, par langue (catalogue(lang)) : vue-i18n, lui, reçoit des fonctions de message. */
const texts = { [DEFAULT_LOCALE]: { ...en } }
/** Parties de catalogue chargées par langue : 'entry' (src/locales/<lang>.json) et chaque écran enregistré. */
const loadedParts = { [DEFAULT_LOCALE]: new Set(['entry']) }
/** Catalogues des langues autres que l'anglais, chargés à la demande (un morceau par langue). */
const ENTRY_LOADERS = { fr: () => import('./locales/fr.json') }
/** Écrans paresseux enregistrés : nom -> {langue: chargeur}. */
const screens = new Map()
/** Chargements en cours (clé `langue:partie`). */
const inflight = new Map()

/**
 * Story #123 : langues DÉRIVÉES de l'anglais (pseudo-langue de test) : langue -> transformation (pure) d'un catalogue
 * plat. Tout texte anglais ajouté ENSUITE (écran paresseux importé après l'activation) y est transformé aussi : un
 * écran ouvert après coup n'affiche plus ses textes anglais.
 */
const derivedLocales = new Map()

/** Ajoute des textes à une langue (`part` = partie de catalogue désormais chargée). */
export function addMessages(lang, messages, part) {
  texts[lang] = { ...(texts[lang] ?? {}), ...messages }
  composer.mergeLocaleMessage(lang, messageFunctions(messages))
  if (part) (loadedParts[lang] ??= new Set()).add(part)
  if (lang === DEFAULT_LOCALE) {
    for (const [derived, transform] of derivedLocales) addMessages(derived, transform(messages), part)
  }
}

/**
 * Langue dérivée de l'anglais (story #123) : catalogue = `transform(textes anglais chargés)`, puis tenu à jour à
 * chaque ajout de textes anglais (addMessages). Renvoie `lang`.
 */
export function deriveLocale(lang, transform) {
  derivedLocales.set(lang, transform)
  setLocaleMessages(lang, transform(catalog(DEFAULT_LOCALE)))
  loadedParts[lang] = new Set(loadedParts[DEFAULT_LOCALE])
  return lang
}

/** Remplace tout le catalogue d'une langue (pseudo-langue de test, src/pseudoLocale.js). */
export function setLocaleMessages(lang, messages) {
  texts[lang] = { ...messages }
  composer.setLocaleMessage(lang, messageFunctions(messages))
}

function loaderOf(lang, part) {
  return part === 'entry' ? ENTRY_LOADERS[lang] : screens.get(part)?.[lang]
}

function loadPart(lang, part) {
  const loader = loaderOf(lang, part)
  if (!loader || loadedParts[lang]?.has(part)) return Promise.resolve()
  const key = `${lang}:${part}`
  if (!inflight.has(key)) {
    inflight.set(key, Promise.resolve()
      .then(loader)
      .then((module) => addMessages(lang, module.default ?? module, part))
      .catch((error) => {
        // réseau coupé, morceau introuvable après un déploiement… : textes anglais (repli), nouvel essai plus tard
        console.warn(`[i18n] ${key} catalog could not be loaded`, error)
      })
      .finally(() => inflight.delete(key)))
  }
  return inflight.get(key)
}

/** Vrai si tous les catalogues connus de cette langue (entrée + écrans enregistrés) sont chargés. */
export function isLocaleLoaded(lang) {
  return ['entry', ...screens.keys()].every((part) => !loaderOf(lang, part) || loadedParts[lang]?.has(part))
}

/**
 * Charge les catalogues de `lang` (entrée + écrans déjà enregistrés) ; promesse résolue une fois chargés (ou en
 * échec : textes anglais). Anglais ou langue inconnue : rien à charger.
 */
export function loadLocale(lang) {
  if (!isSupportedLocale(lang)) return Promise.resolve()
  return Promise.all(['entry', ...screens.keys()].map((part) => loadPart(lang, part))).then(() => undefined)
}

/**
 * Catalogue d'un écran chargé à la demande (src/*Messages.js) : anglais (`en`) fourni tout de suite, autres langues
 * par `loaders` ({fr: () => import(...)}), chargées seulement si la langue active n'est pas l'anglais (sinon au
 * prochain loadLocale).
 */
export function registerMessages(part, english, loaders = {}) {
  addMessages(DEFAULT_LOCALE, english, part)
  screens.set(part, loaders)
  const active = composer.locale.value
  if (active !== DEFAULT_LOCALE) loadPart(active, part)
}

/** Promesse résolue quand plus aucun catalogue n'est en cours de chargement (garde beforeResolve du routeur). */
export function messagesReady() {
  return Promise.all([...inflight.values()]).then(() => undefined)
}

/** Catalogue (clés plates, textes bruts) d'une langue, tel que chargé à cet instant. */
export function catalog(lang) {
  return texts[lang] ?? {}
}

/**
 * Change la langue active (sans rechargement) et l'attribut lang de <html> ; une langue inconnue est ignorée.
 * Synchrone : si le catalogue n'est pas encore chargé, les textes passent par l'anglais jusqu'à son arrivée
 * (utiliser changeLocale pour attendre le chargement).
 */
export function setLocale(next) {
  if (isSupportedLocale(next)) {
    if (!isLocaleLoaded(next)) loadLocale(next)
    composer.locale.value = next
    applyDocumentLang(next)
  }
  return composer.locale.value
}

/** Charge le catalogue de `next` PUIS l'active (aucun texte anglais affiché entre-temps). */
export async function changeLocale(next) {
  if (!isSupportedLocale(next)) return composer.locale.value
  await loadLocale(next)
  return setLocale(next)
}

/** Langue active (réactive : lue dans un gabarit ou un computed, elle est suivie). */
export function currentLocale() {
  return composer.locale.value
}

/** Texte de la clé dans la langue active (ou `locale` si précisée) ; {nom} est remplacé par params.nom. */
export function t(key, params = {}, locale) {
  return locale ? composer.t(key, params, { locale }) : composer.t(key, params)
}

/**
 * Catégorie de pluriel CLDR d'un nombre dans une langue (Intl.PluralRules) ramenée à nos deux formes : « one » ou
 * « other ». Français : 0 et 1 => one (« 0 carte », « 1 carte », « 2 cartes ») ; anglais : 1 seul => one
 * (« 0 cards », « 1 card », « 2 cards »). Les catégories « many » (fr : 1 000 000) et autres => other.
 */
export function pluralForm(count, locale = composer.locale.value) {
  const rules = new Intl.PluralRules(INTL_LOCALES[locale] ?? INTL_LOCALES[DEFAULT_LOCALE])
  return rules.select(Number(count)) === 'one' ? 'one' : 'other'
}

/**
 * Texte au pluriel : clé `<key>.one` ou `<key>.other` selon la règle de la langue active (pluralForm) ; {count} vaut
 * count, écrit au format de la langue (séparateur de milliers). Ex. tn('course.sections', 3) -> « 3 sections ».
 */
export function tn(key, count, params = {}) {
  const value = Number(count)
  const shown = Number.isFinite(value) ? formatNumber(value) : count
  return t(`${key}.${pluralForm(value)}`, { ...params, count: shown })
}

// ---------------------------------------------------------------------------------------------------------------
// Story #118 : dates, nombres et pourcentages par les formats Intl de vue-i18n (d, n), dans la langue active et le
// FUSEAU DU PROFIL (champ `timeZone` du compte, renvoyé à la connexion et par GET /api/me), sinon celui du navigateur.

/** Fuseau du profil de l'utilisateur connecté (null = inconnu : fuseau du navigateur). */
const profileZone = ref(sessionTimeZone())

function isValidZone(zone) {
  if (typeof zone !== 'string' || !zone) return false
  try {
    new Intl.DateTimeFormat('en', { timeZone: zone })
    return true
  } catch {
    return false
  }
}

/** Fuseau du compte de la session mémorisée (null sans session, sans fuseau ou fuseau invalide). */
function sessionTimeZone() {
  try {
    const zone = JSON.parse(localStorage.getItem(SESSION_STORAGE_KEY) || 'null')?.user?.timeZone
    return isValidZone(zone) ? zone : null
  } catch {
    return null
  }
}

/** Retient le fuseau du profil (appelé à l'ouverture/la fin de session) ; valeur invalide => null. */
export function setProfileTimeZone(zone) {
  profileZone.value = isValidZone(zone) ? zone : null
  return profileZone.value
}

/** Fuseau d'affichage des dates : celui du profil, sinon celui du navigateur (undefined = défaut d'Intl). */
export function displayTimeZone() {
  if (profileZone.value) return profileZone.value
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || undefined
  } catch {
    return undefined
  }
}

function intlLocale(locale = composer.locale.value) {
  return INTL_LOCALES[locale] ?? INTL_LOCALES[DEFAULT_LOCALE]
}

/** Instant (ISO, nombre ou Date) ; null si illisible. */
function toDate(value) {
  if (value === null || value === undefined || value === '') return null
  const d = value instanceof Date ? value : new Date(value)
  return Number.isNaN(d.getTime()) ? null : d
}

/**
 * Date d'un instant au format nommé `key` (day | time | weekday) dans la langue active et le fuseau `timeZone`
 * (défaut : displayTimeZone()). Valeur illisible renvoyée telle quelle.
 * Ex. formatDate('2026-12-03T23:30:00Z', 'day') -> « 4 December 2026 » en Europe/Paris.
 */
export function formatDate(value, key = 'day', timeZone = displayTimeZone()) {
  const d = toDate(value)
  if (!d) return String(value)
  return composer.d(d, { key, locale: intlLocale(), ...(timeZone ? { timeZone } : {}) })
}

/** Jour civil « AAAA-MM-JJ » (sans fuseau : jamais décalé) au format `key` (day | weekday). */
export function formatCalendarDay(day, key = 'day') {
  const d = /^\d{4}-\d{2}-\d{2}$/.test(String(day)) ? toDate(`${day}T12:00:00Z`) : null
  return d ? formatDate(d, key, 'UTC') : String(day)
}

/** Nombre au format de la langue active (« 1,234 » / « 1 234 ») ; non numérique => texte tel quel. */
export function formatNumber(value) {
  const number = Number(value)
  if (value === null || value === undefined || value === '' || !Number.isFinite(number)) return String(value ?? '')
  return composer.n(number, { key: 'integer', locale: intlLocale() })
}

/**
 * Pourcentage ENTIER venu de l'API (75 = 75 %) au format de la langue active : « 75% » en anglais, « 75 % » en
 * français (espace fine insécable). null/undefined/non numérique => chaîne vide.
 */
export function formatPercent(value) {
  const number = Number(value)
  if (value === null || value === undefined || value === '' || !Number.isFinite(number)) return ''
  return composer.n(number / 100, { key: 'percent', locale: intlLocale() })
}

/** Forme d'un code renvoyé par l'API (story #117) : AUTH_INVALID_CREDENTIALS, EXAM_ATTEMPT_LOCKED… */
const API_CODE = /^[A-Z][A-Z0-9_]*$/

/**
 * Story #117 : texte traduit d'un code renvoyé par l'API, dans la langue active : clé `errors.<CODE>` (namespace
 * 'errors') ou `success.<CODE>` (namespace 'success'), paramètres nommés de la réponse. null si le code est absent,
 * mal formé ou inconnu des catalogues chargés (l'appelant affiche alors le message générique traduit, jamais le
 * texte anglais du serveur). Codes de l'administration : catalogue admin, chargé par les écrans d'administration.
 */
export function codeText(namespace, code, params = {}) {
  if (typeof code !== 'string' || !API_CODE.test(code)) return null
  const key = `${namespace}.${code}`
  // catalogues PLATS : te() de vue-i18n suit un chemin imbriqué, la présence se lit directement dans le catalogue
  const known = (lang) => Object.prototype.hasOwnProperty.call(catalog(lang), key)
  if (!known(composer.locale.value) && !known(DEFAULT_LOCALE)) return null
  return composer.t(key, params && typeof params === 'object' ? params : {})
}
