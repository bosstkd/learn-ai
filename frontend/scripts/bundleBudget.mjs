// Budget du bundle (story #124), SANS dépendance : utilisé par check-bundle.mjs, testé par tests/bundleBudget.test.js.
// - LIMITS : poids gzip maximal de l'entrée et de la page de cours (CourseView + ses imports statiques) ;
// - budget() : dépassement => erreur ; marge < MARGIN_WARNING_KB => avertissement, pour l'entrée ET la page de cours ;
// - staticClosure() : morceaux chargés avec une page = elle + ses imports STATIQUES (morceaux partagés, ex. UiBadge
//   commun à la roadmap paresseuse), hors morceau d'entrée (déjà chargé) et hors imports dynamiques (KaTeX, langages).

export const LIMITS = { courseViewGzipKb: 72, entryGzipKb: 100 }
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
