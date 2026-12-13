// Story #149 : thème de l'interface (clair / sombre). Préférence = 'system' (suivre prefers-color-scheme, défaut),
// 'light' ou 'dark'. Le thème EFFECTIF ('light'|'dark') est posé sur <html data-theme> ; le CSS ne fait que
// surcharger les jetons sous [data-theme='dark'] (src/styles/tokens.css).
// AUCUN FLASH : index.html contient un script EN LIGNE, exécuté avant le premier rendu, qui applique la même règle
// que resolveTheme(storedPreference(), systemPrefersDark()) (équivalence vérifiée par tests/themeBoot.test.js).
// Priorités : connecté, la préférence du COMPTE (User.theme : light|dark|null = système) prime et est recopiée dans
// localStorage (src/stores/theme.js) ; visiteur, le choix local ; sinon le système.

/** Clé localStorage (lue aussi par le script en ligne d'index.html : ne pas renommer sans lui). */
export const THEME_STORAGE_KEY = 'learnai.theme'
/** Préférences, dans l'ordre de la bascule. */
export const THEME_PREFERENCES = ['system', 'light', 'dark']
/** Requête média du thème du système. */
export const DARK_QUERY = '(prefers-color-scheme: dark)'

export function isThemePreference(value) {
  return THEME_PREFERENCES.includes(value)
}

/** Valeur du compte (light|dark|null) => préférence ; inconnue => 'system'. */
export function preferenceOfAccount(theme) {
  return theme === 'light' || theme === 'dark' ? theme : 'system'
}

/** Préférence => valeur du compte (null = système). */
export function accountValueOf(preference) {
  return preference === 'light' || preference === 'dark' ? preference : null
}

/** Thème effectif (pur). */
export function resolveTheme(preference, prefersDark) {
  if (preference === 'light' || preference === 'dark') return preference
  return prefersDark ? 'dark' : 'light'
}

export function systemPrefersDark() {
  try {
    return typeof window !== 'undefined' && typeof window.matchMedia === 'function' && window.matchMedia(DARK_QUERY).matches
  } catch {
    return false
  }
}

/** Préférence mémorisée dans ce navigateur ('system' si absente ou invalide). */
export function storedPreference() {
  try {
    const value = localStorage.getItem(THEME_STORAGE_KEY)
    return value === 'light' || value === 'dark' ? value : 'system'
  } catch {
    return 'system'
  }
}

/** Mémorise la préférence ('system' = clé retirée : le script en ligne suit alors le système). */
export function storePreference(preference) {
  try {
    if (preference === 'light' || preference === 'dark') localStorage.setItem(THEME_STORAGE_KEY, preference)
    else localStorage.removeItem(THEME_STORAGE_KEY)
  } catch {
    // stockage indisponible (navigation privée stricte) : le thème vaut pour la page seulement
  }
}

/** Thème posé sur <html> (celui du script en ligne au chargement). */
export function currentTheme() {
  return document.documentElement.getAttribute('data-theme') === 'dark' ? 'dark' : 'light'
}

/** Applique un thème effectif à <html>. */
export function applyTheme(theme) {
  document.documentElement.setAttribute('data-theme', theme === 'dark' ? 'dark' : 'light')
}

/** Rappelle `fn(prefersDark)` quand le thème du système change ; renvoie la fonction de désabonnement. */
export function watchSystemTheme(fn) {
  if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return () => {}
  const query = window.matchMedia(DARK_QUERY)
  const listener = (event) => fn(Boolean(event.matches))
  if (typeof query.addEventListener === 'function') {
    query.addEventListener('change', listener)
    return () => query.removeEventListener('change', listener)
  }
  if (typeof query.addListener === 'function') {
    query.addListener(listener)
    return () => query.removeListener(listener)
  }
  return () => {}
}
