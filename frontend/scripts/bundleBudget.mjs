// Budget du bundle (story #124), SANS dépendance : utilisé par check-bundle.mjs, testé par tests/bundleBudget.test.js.
// - LIMITS : poids gzip maximal de l'entrée et de la page de cours (CourseView + ses imports statiques) ;
// - budget() : dépassement => erreur ; marge < MARGIN_WARNING_KB => avertissement, pour l'entrée ET la page de cours ;
// - staticClosure() : morceaux chargés avec une page = elle + ses imports STATIQUES (morceaux partagés, ex. UiBadge
//   commun à la roadmap paresseuse), hors morceau d'entrée (déjà chargé) et hors imports dynamiques (KaTeX, langages).

export const LIMITS = { courseViewGzipKb: 72, entryGzipKb: 100 }

// Story #125 : TOUTES les pages sont chargées à la demande, y compris le tableau de bord (page d'accueil) : le
// bundle d'entrée ne contient que la coque (App, routeur, stores, i18n, composants de base).
export const LAZY_PAGES = ['DashboardView', 'RoadmapView', 'LoginView', 'RegisterView', 'CourseView', 'ExamView',
  'FlashcardReviewView', 'ReviewQuizView', 'WeeklyQuizView', 'GlossaryView', 'ProfileView', 'UnsubscribeView']

// Composants de base dont le CSS doit rester dans l'entrée, AVANT les feuilles d'écran (src/style.css) : chargé plus
// tard avec une page, il écraserait les règles d'écran de même spécificité (ex. marges de .auth-card).
export const ENTRY_BASE_COMPONENTS = ['UiAlert', 'UiButton', 'UiCard']

/** Composants de ENTRY_BASE_COMPONENTS non importés par main.js avant './style.css' (pur ; doit être vide). */
export function baseComponentsMissingBeforeStyles(mainSource) {
  const styles = mainSource.indexOf("import './style.css'")
  return ENTRY_BASE_COMPONENTS.filter((name) => {
    const at = mainSource.indexOf(`import './components/ui/${name}.vue'`)
    return at < 0 || styles < 0 || at > styles
  })
}

/** Pages importées STATIQUEMENT par le routeur (pur : source de src/router/index.js) ; doit être vide. */
export function staticViewImports(routerSource) {
  return [...routerSource.matchAll(/^\s*import\s+(\w+)\s+from\s+["']\.\.\/views\/[\w/]+\.vue["']/gm)].map((m) => m[1])
}
export const MARGIN_WARNING_KB = 3

/** Constat (pur) sur le poids `sizeKb` d'un morceau limité à `limitKb` : {error} | {warning} | {}. */
export function budget(name, sizeKb, limitKb, advice) {
  if (sizeKb > limitKb) return { error: `${name} is ${sizeKb.toFixed(1)} kB gzip (max ${limitKb})` }
  const margin = limitKb - sizeKb
  if (margin < MARGIN_WARNING_KB) {
    return { warning: `${name}: margin ${margin.toFixed(1)} kB below ${MARGIN_WARNING_KB} kB, ${advice}` }
  }
  return {}
}

/** Morceaux chargés avec `start` (pur) : `files` = noms des morceaux, `read(file)` = leur code. */
export function staticClosure(start, files, read) {
  const seen = new Set()
  const pending = [start]
  while (pending.length) {
    const file = pending.pop()
    if (seen.has(file)) continue
    seen.add(file)
    for (const m of read(file).matchAll(/(?:\bfrom\s*|\bimport\s*)["']\.\/([\w.-]+\.js)["']/g)) {
      if (!/^index-/.test(m[1]) && files.includes(m[1])) pending.push(m[1])
    }
  }
  return [...seen]
}

/**
 * Story #138 : début (64 caractères) de la table de décodage des entités HTML du paquet « entities » (source du
 * fichier generated/decode-data-html.js) ; null si introuvable. markdown-it utilise src/domEntities.js à la place
 * (frontend/domEntities.mjs) : ce marqueur ne doit plus apparaître dans la page de cours (~13 kB gzip gagnés).
 */
export function entitiesTableMarker(generatedSource) {
  const m = /decodeTrieDict\(\s*"((?:[^"\\]|\\.){64})/.exec(generatedSource ?? '')
  return m ? m[1] : null
}

// Story #149 : budgets de la charte v2, contrôlés par check-bundle.mjs (CI + devpilot-verify) :
// - feuille de style PRINCIPALE (index-*.css du build) <= 60 Ko compressés (gzip) ;
// - polices de la charte (dist/assets/fonts/*.woff2, deux familles au plus) <= 120 Ko au total.
export const CSS_BUDGET_GZIP_KB = 60
export const FONT_BUDGET_BYTES = 120 * 1024
/** Dossier des polices de la charte dans le build (vite.config.js assetFileNames ; Nginx : cache immutable). */
export const FONTS_DIR = 'assets/fonts'

/** Polices de la charte du build (pur : noms de fichiers relatifs à dist/assets/fonts). */
export function charterFonts(fontFiles) {
  return fontFiles.filter((f) => f.endsWith('.woff2'))
}

/** Constat sur les polices (pur) : {error} | {}. `sizes` = {fichier: octets}. */
export function fontBudget(sizes) {
  const files = Object.keys(sizes)
  const total = Object.values(sizes).reduce((sum, n) => sum + n, 0)
  if (!files.length) return { error: `no charter font in dist/${FONTS_DIR}`, total }
  const families = new Set(files.map((f) => f.replace(/-latin-.*$/, '')))
  if (families.size > 2) return { error: `${families.size} font families (max 2): ${[...families].join(', ')}`, total }
  if (total > FONT_BUDGET_BYTES) return { error: `fonts weigh ${(total / 1024).toFixed(1)} kB (max ${FONT_BUDGET_BYTES / 1024})`, total }
  return { total }
}

/** Adresses EXTERNES chargées par un texte CSS/HTML (pur) : url(//…), url(http…), @import distant, <link>/<script> distants. */
export function externalUrls(text) {
  const found = []
  for (const m of String(text).matchAll(/url\(\s*['"]?((?:https?:)?\/\/[^'")\s]+)/gi)) found.push(m[1])
  for (const m of String(text).matchAll(/<(?:link|script|img)\b[^>]*\b(?:href|src)=["']((?:https?:)?\/\/[^"']+)/gi)) found.push(m[1])
  for (const m of String(text).matchAll(/@import\s+["']((?:https?:)?\/\/[^"']+)/gi)) found.push(m[1])
  return found
}

/**
 * Script anti-flash (pur : source de dist/index.html) : il doit être en ligne, dans <head>, AVANT toute feuille de
 * style et tout script module. Renvoie la liste des problèmes (vide = conforme).
 */
export function themeBootProblems(html) {
  const problems = []
  const boot = /<script data-theme-boot>([\s\S]*?)<\/script>/.exec(html)
  if (!boot) return ['inline theme script (data-theme-boot) missing from index.html']
  const at = boot.index
  const head = html.indexOf('</head>')
  if (head < 0 || at > head) problems.push('theme script is not in <head>')
  const firstStyle = html.search(/<link[^>]+rel=["']stylesheet|<style\b/)
  if (firstStyle >= 0 && firstStyle < at) problems.push('a stylesheet is loaded before the theme script')
  const firstModule = html.search(/<script[^>]+type=["']module/)
  if (firstModule >= 0 && firstModule < at) problems.push('a module script runs before the theme script')
  if (!boot[1].includes("setAttribute('data-theme'")) problems.push('theme script does not set data-theme')
  return problems
}
