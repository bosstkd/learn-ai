// Story #157 : tranches de temps d'apprentissage dont l'envoi a ÉCHOUÉ (réseau coupé, serveur ou base
// indisponibles) gardées dans le navigateur (localStorage, survit à la fermeture de la page) puis RENVOYÉES avant
// la tranche suivante. Le serveur (StudyTime.allowance) crédite une tranche renvoyée tant qu'elle a moins de
// MAX_PENDING_AGE_MS, sans jamais dépasser le temps réel. Refus définitif (400, 401, 403, 404) => tranche oubliée.
// Module pur : envoi, stockage, horloge et compte injectés.

export const PENDING_STORAGE_KEY = 'learnai.studyTime.pending'

/** Âge maximal d'une tranche renvoyée (= StudyTime.MAX_ALLOWANCE du serveur, 15 min). */
export const MAX_PENDING_AGE_MS = 15 * 60_000

/** Plus grand nombre de tranches gardées. */
export const MAX_PENDING = 50

/** Plus longue tranche acceptée par le serveur. */
const MAX_SECONDS = 300

/** Échec à retenter : réseau (pas de statut), délai, trop de requêtes, erreur serveur. */
export function isRetriable(error) {
  const status = error?.status
  if (status === undefined || status === null || status === 0) return true
  return status === 408 || status === 429 || status >= 500
}

/** Même cible (lecture d'une section, ou activité) : tranches fusionnables. */
export function sliceKey(slice) {
  return slice.kind === 'reading' ? `reading|${slice.courseId}|${slice.section}` : `activity|${slice.activity}`
}

/**
 * Tranches à renvoyer (pur) : celles du compte `userId`, de moins de `maxAgeMs`, fusionnées par cible (secondes
 * additionnées, découpées en tranches de 300 s au plus).
 */
export function slicesToResend(pending, userId, now, maxAgeMs = MAX_PENDING_AGE_MS) {
  const merged = new Map()
  for (const p of pending ?? []) {
    if (!p || p.userId !== userId || !(p.seconds > 0) || !(now - p.at < maxAgeMs) || p.at > now) continue
    const key = sliceKey(p)
    const prev = merged.get(key)
    if (prev) {
      prev.seconds += p.seconds
      prev.at = Math.min(prev.at, p.at)
    } else {
      merged.set(key, { ...p })
    }
  }
  const out = []
  for (const slice of merged.values()) {
    let left = slice.seconds
    while (left > 0) {
      const part = Math.min(left, MAX_SECONDS)
      out.push({ ...slice, seconds: part })
      left -= part
    }
  }
  return out
}

function read(storage) {
  try {
    const list = JSON.parse(storage?.getItem(PENDING_STORAGE_KEY) ?? '[]')
    return Array.isArray(list) ? list : []
  } catch {
    return []
  }
}

function write(storage, list) {
  try {
    if (list.length) storage?.setItem(PENDING_STORAGE_KEY, JSON.stringify(list.slice(-MAX_PENDING)))
    else storage?.removeItem(PENDING_STORAGE_KEY)
  } catch {
    // stockage plein ou interdit : la tranche est perdue
  }
}

/**
 * @param {{send: (slice: object, options?: object) => Promise<unknown>, storage?: Storage, now?: () => number,
 *          userId: () => (string|null|undefined)}} deps
 */
export function createStudyTimeOutbox({ send, storage = globalThis.localStorage, now = () => Date.now(), userId }) {
  let retrying = false

  function keep(slice) {
    write(storage, [...read(storage), slice])
  }

  /** Envoie une tranche ; échec à retenter => gardée. Renvoie true si envoyée. */
  async function deliver(slice, options) {
    try {
      await send(slice, options)
      return true
    } catch (e) {
      if (isRetriable(e)) keep(slice)
      return false
    }
  }

  /** Renvoie les tranches gardées du compte actuel (les autres et les trop vieilles sont oubliées). */
  async function retry(options) {
    if (retrying) return 0
    const id = userId()
    const all = read(storage)
    if (!id || all.length === 0) return 0
    retrying = true
    try {
      write(storage, [])
      let sent = 0
      for (const slice of slicesToResend(all, id, now())) {
        if (await deliver(slice, options)) sent++
      }
      return sent
    } finally {
      retrying = false
    }
  }

  return {
    retry,
    /**
     * Déclare une tranche : les tranches gardées partent d'abord. Envoi lancé SANS attendre (départ de la page :
     * la requête keepalive doit partir tout de suite) ; la promesse dit si la tranche a été envoyée.
     */
    report(slice, options) {
      const id = userId()
      if (!id) return Promise.resolve(false)
      const resent = retry(options)
      const current = deliver({ ...slice, userId: id, at: now() }, options)
      return Promise.all([resent, current]).then(([, ok]) => ok)
    },
    /** Tranches gardées (tests). */
    pending: () => read(storage)
  }
}
