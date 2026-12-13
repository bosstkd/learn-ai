// Contrôle du découpage du bundle (après « npm run build ») : la page de cours ne doit embarquer ni KaTeX
// ni les langages de coloration (tous ceux de highlight.js), chargés à la demande dans des morceaux séparés.
// Usage : node scripts/check-bundle.mjs [dossier dist]
import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join } from 'node:path'
import { gzipSync } from 'node:zlib'
import { createRequire } from 'node:module'
import {
  CSS_BUDGET_GZIP_KB, FONTS_DIR, LAZY_PAGES, LIMITS, baseComponentsMissingBeforeStyles, budget, charterFonts, entitiesTableMarker,
  externalUrls, fontBudget, staticClosure, staticViewImports, themeBootProblems
} from './bundleBudget.mjs'

// Story #115 : entrée ~75 kB gzip (outils de développement Vue retirés du build, API d'administration à part).
// Story #116 : + vue-i18n (build runtime, ~14 kB gzip) et les textes français (~3 kB) => entrée ~93 kB, page de cours
// ~70,6 kB (catalogue français du cours) : limites relevées à 100 / 72.
// Story #122 : catalogue français chargé à la demande (entrée et écrans), vue-i18n 11 (+4 kB par rapport à la v9),
// page roadmap paresseuse => entrée ~94,2 kB, page de cours ~71,1 kB (UiBadge, partagé avec la roadmap, compté). Limites inchangées, mais une marge de l'entrée inférieure
// à MARGIN_WARNING_KB est signalée (avertissement) : à surveiller quand l'entrée grossit.
// Story #123 : cœur de highlight.js chargé à la demande (seulement si un bloc de code a un langage connu) => page de
// cours ~62,8 kB (marge ~9 kB) ; une marge de la page de cours inférieure à MARGIN_WARNING_KB est signalée aussi.
// Story #124 : limites, marge et calcul des morceaux de la page dans bundleBudget.mjs (pur, testé).
// Story #138 : table des entités HTML de markdown-it remplacée par le décodeur du navigateur => page de cours ~53 kB.
const warnings = []
// Catalogues de textes des écrans chargés à la demande : aucun de leurs textes ne doit finir dans le bundle d'entrée.
// Story #116 : catalogues JSON src/locales/<écran>/{en,fr}.json (importés par src/*Messages.js).
const LAZY_CATALOGS = ['admin', 'learning', 'exam', 'account', 'styleguide', 'dashboard', 'access'].flatMap((d) => ['en', 'fr'].map((l) => `src/locales/${d}/${l}.json`))
// Story #122 : textes français (langue inactive par défaut), chargés à la demande, jamais dans l'entrée ni la page de cours.
const FRENCH_CATALOGS = ['src/locales/fr.json', ...['admin', 'learning', 'exam', 'account', 'styleguide', 'dashboard', 'access'].map((d) => `src/locales/${d}/fr.json`)]
/** Textes assez longs pour être caractéristiques (les plus courts, « Save »…, existent aussi ailleurs). */
function lazyTexts(file) {
  return Object.values(JSON.parse(readFileSync(file, 'utf8')))
    .filter((text) => text.length >= 25 && !text.includes('{'))
}
const dir = join(process.argv[2] || 'dist', 'assets')
const files = readdirSync(dir)
const errors = []
const gzipKb = (file) => gzipSync(readFileSync(join(dir, file))).length / 1024

// Morceau « <nom>-<empreinte Vite de 8 caractères><ext> » (python-XXXXXXXX.js, pas python-repl-XXXXXXXX.js).
function only(prefix, ext) {
  const found = files.filter((f) => f.startsWith(prefix) && f.endsWith(ext) && /^[\w-]{8}$/.test(f.slice(prefix.length, -ext.length)))
  if (found.length !== 1) errors.push(`expected one ${prefix}*${ext} chunk, found ${found.length}`)
  return found[0]
}

const course = only('CourseView-', '.js')
const katex = only('katex-', '.js')
const entry = files.find((f) => /^index-.*\.js$/.test(f) && readFileSync(join(dir, f), 'utf8').includes('CourseView-'))

if (course) {
  const loaded = staticClosure(course, files, (f) => readFileSync(join(dir, f), 'utf8'))
  const code = loaded.map((f) => readFileSync(join(dir, f), 'utf8')).join('\n')
  // Le code d'analyse du plugin @vscode/markdown-it-katex (quelques ko) y est, sans KaTeX, pour détecter les
  // formules (frontend/mathRules.mjs) ; la bibliothèque KaTeX elle-même (« KaTeX parse error ») ne doit pas y être.
  if (code.includes('KaTeX parse error')) errors.push(`${course} embeds KaTeX`)
  if (!code.includes('math_inline')) errors.push(`${course} does not contain the formula detection rules`)
  if (code.includes('nonlocal')) errors.push(`${course} embeds the Python highlighting language`)
  // Story #138 : la table des entités HTML (~13 kB gzip) est remplacée par le décodeur du navigateur.
  const tableFile = join(createRequire(import.meta.url).resolve('markdown-it').replace(/[\\/]dist[\\/].*$|[\\/]index\.c?js$/, ''),
    'node_modules', 'entities', 'dist', 'generated', 'decode-data-html.js')
  let marker = null
  try { marker = entitiesTableMarker(readFileSync(tableFile, 'utf8')) } catch { marker = null }
  if (!marker) errors.push(`HTML entities table not found in ${tableFile} (update scripts/check-bundle.mjs)`)
  else if (code.includes(marker)) errors.push(`${course} embeds the HTML entities table (markdown-it must use src/domEntities.js)`)
  if (code.includes('highlightAuto')) errors.push(`${course} embeds the highlight.js core (load it on demand, src/markdown.js)`)
  for (const catalog of FRENCH_CATALOGS) {
    const leaked = lazyTexts(catalog).filter((text) => code.includes(text))
    if (leaked.length) errors.push(`${course} embeds ${leaked.length} French text(s) of ${catalog}, e.g. "${leaked[0]}"`)
  }
  const size = loaded.reduce((sum, f) => sum + gzipKb(f), 0)
  const found = budget(course, size, LIMITS.courseViewGzipKb, 'load the next addition on demand')
  if (found.error) errors.push(found.error)
  if (found.warning) warnings.push(found.warning)
  console.log(`${loaded.join(' + ')}: ${loaded.reduce((sum, f) => sum + statSync(join(dir, f)).size, 0)} bytes, ${size.toFixed(1)} kB gzip (max ${LIMITS.courseViewGzipKb}, margin ${(LIMITS.courseViewGzipKb - size).toFixed(1)} kB)`)
  const cores = files.filter((f) => f.endsWith('.js') && readFileSync(join(dir, f), 'utf8').includes('highlightAuto'))
  if (cores.length !== 1 || loaded.includes(cores[0])) errors.push(`expected the highlight.js core in one separate chunk, found ${cores.join(', ') || 'none'}`)
}
if (katex && !readFileSync(join(dir, katex), 'utf8').includes('KaTeX parse error')) errors.push(`${katex} does not contain KaTeX`)
if (!entry) errors.push('entry chunk not found')
else {
  const size = gzipKb(entry)
  const found = budget(entry, size, LIMITS.entryGzipKb, 'move code out of the entry')
  if (found.error) errors.push(found.error)
  if (found.warning) warnings.push(found.warning)
  const code = readFileSync(join(dir, entry), 'utf8')
  if (code.includes('KaTeX parse error')) errors.push(`${entry} embeds KaTeX`)
  // Story #114 : les textes des écrans chargés à la demande restent dans leurs catalogues (src/*Messages.js).
  for (const catalog of [...LAZY_CATALOGS, 'src/locales/fr.json']) {
    const leaked = lazyTexts(catalog).filter((text) => code.includes(text))
    if (leaked.length) errors.push(`${entry} embeds ${leaked.length} text(s) of ${catalog}, e.g. "${leaked[0]}"`)
  }
  // Story #115 : les fonctions d'API d'administration (src/services/adminApi.js, adminContentApi.js) restent hors de
  // l'entrée, et les outils de développement Vue (@vue/devtools-kit, importé par Pinia) hors du build.
  const adminPaths = [...new Set([...code.matchAll(/["'`]admin\/[\w/-]*/g)].map((m) => m[0].slice(1)))]
  if (adminPaths.length) errors.push(`${entry} embeds administration API calls: ${adminPaths.join(', ')}`)
  if (code.includes('__VUE_DEVTOOLS_KIT')) errors.push(`${entry} embeds @vue/devtools-kit (devtoolsApiStub.mjs alias)`)
  // le catalogue français de l'entrée est un morceau séparé, importé dynamiquement
  const french = files.filter((f) => f.endsWith('.js') && lazyTexts('src/locales/fr.json').slice(0, 5)
    .every((text) => readFileSync(join(dir, f), 'utf8').includes(text)))
  if (french.length !== 1) errors.push(`expected one chunk with the French entry catalog, found ${french.length}`)
  console.log(`${entry}: ${size.toFixed(1)} kB gzip (max ${LIMITS.entryGzipKb}, margin ${(LIMITS.entryGzipKb - size).toFixed(1)} kB)`)
}
// Story #125 : chaque page dans son propre morceau (le tableau de bord n'est plus dans l'entrée).
for (const page of LAZY_PAGES) only(`${page}-`, '.js')
const eager = staticViewImports(readFileSync(new URL('../src/router/index.js', import.meta.url), 'utf8'))
const lateBase = baseComponentsMissingBeforeStyles(readFileSync(new URL('../src/main.js', import.meta.url), 'utf8'))
if (lateBase.length) errors.push(`base components whose CSS must precede the screen styles in the entry: ${lateBase.join(', ')}`)
const entryCss = files.find((f) => /^index-.*\.css$/.test(f))
const css = entryCss ? readFileSync(join(dir, entryCss), 'utf8') : ''
if (!(css.indexOf('.ui-card{') >= 0 && css.indexOf('.ui-card{') < css.indexOf('.auth-card{'))) {
  errors.push('entry CSS: .ui-card must come before the screen styles (.auth-card)')
}
if (eager.length) errors.push(`pages imported statically by the router (load them on demand): ${eager.join(', ')}`)
// Story #119 : la page de référence /styleguide n'existe que dans un build de test (STYLEGUIDE=true, même variable
// que le build vérifié) ; jamais dans un build de production.
const styleguideChunks = files.filter((f) => /^StyleguideView-[\w-]{8}\.js$/.test(f))
if (process.env.STYLEGUIDE === 'true') {
  if (styleguideChunks.length !== 1) errors.push(`expected one StyleguideView-*.js chunk (STYLEGUIDE=true), found ${styleguideChunks.length}`)
} else if (styleguideChunks.length || files.some((f) => f.endsWith('.js') && readFileSync(join(dir, f), 'utf8').includes('styleguide.intro'))) {
  errors.push('the /styleguide reference page is in a production build (build without STYLEGUIDE=true)')
}
// Story #120 : le crochet de pseudo-langue des tests Playwright (window.__learnaiPseudoLocale) suit la même règle.
const pseudoHook = files.some((f) => f.endsWith('.js') && readFileSync(join(dir, f), 'utf8').includes('__learnaiPseudoLocale'))
if (process.env.STYLEGUIDE === 'true' ? !pseudoHook : pseudoHook) {
  errors.push(`pseudo-language test hook ${pseudoHook ? 'present in a production build' : 'missing from the STYLEGUIDE=true build'}`)
}
// Tous les langages de highlight.js sont disponibles (pas de liste fermée), chacun dans son morceau.
for (const lang of ['python', 'sql', 'yaml', 'haskell', 'lua', 'elixir']) only(`${lang}-`, '.js')
const katexCss = files.filter((f) => f.endsWith('.css') && readFileSync(join(dir, f), 'utf8').includes('KaTeX_AMS'))
if (!katexCss.length) errors.push('KaTeX CSS chunk not found')
if (katexCss.some((f) => f.startsWith('CourseView-') || f.startsWith('index-'))) errors.push('KaTeX CSS is not split')

// Story #149 : budget CSS (feuille principale <= 60 Ko gzip), polices de la charte (<= 120 Ko, 2 familles au plus),
// aucune ressource externe (CSS, page), script anti-flash du thème en ligne avant tout style.
if (!entryCss) errors.push('entry CSS (index-*.css) not found')
else {
  const cssKb = gzipKb(entryCss)
  if (cssKb > CSS_BUDGET_GZIP_KB) errors.push(`${entryCss} is ${cssKb.toFixed(1)} kB gzip (max ${CSS_BUDGET_GZIP_KB})`)
  console.log(`${entryCss}: ${cssKb.toFixed(1)} kB gzip (max ${CSS_BUDGET_GZIP_KB}, margin ${(CSS_BUDGET_GZIP_KB - cssKb).toFixed(1)} kB)`)
}
const distRoot = process.argv[2] || 'dist'
let fontFiles = []
try { fontFiles = charterFonts(readdirSync(join(distRoot, FONTS_DIR))) } catch { fontFiles = [] }
const fonts = fontBudget(Object.fromEntries(fontFiles.map((f) => [f, statSync(join(distRoot, FONTS_DIR, f)).size])))
if (fonts.error) errors.push(fonts.error)
else console.log(`charter fonts (${fontFiles.join(', ')}): ${(fonts.total / 1024).toFixed(1)} kB (max 120)`)
const html = readFileSync(join(distRoot, 'index.html'), 'utf8')
for (const problem of themeBootProblems(html)) errors.push(`index.html: ${problem}`)
for (const file of files.filter((f) => f.endsWith('.css')).concat('../index.html')) {
  const external = externalUrls(readFileSync(join(dir, file), 'utf8'))
  if (external.length) errors.push(`${file} loads external resources: ${external.join(', ')}`)
}

for (const warning of warnings) console.warn(`WARNING (bundle margin): ${warning}`)
if (errors.length) {
  console.error(`Bundle check failed:\n- ${errors.join('\n- ')}`)
  process.exit(1)
}
console.log('Bundle check OK: KaTeX and highlighting languages are loaded on demand.')
