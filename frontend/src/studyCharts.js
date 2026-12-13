// Story #63 : calculs PURS des graphiques du tableau de bord des compétences.

/** Heures et minutes (arrondies à la minute inférieure) d'une durée en secondes. */
export function durationParts(seconds) {
  const total = Math.max(0, Math.floor(Number(seconds) || 0))
  const minutes = Math.floor(total / 60)
  return { hours: Math.floor(minutes / 60), minutes: minutes % 60, totalMinutes: minutes, seconds: total }
}

/**
 * Barres du temps par jour : hauteur en % du jour le plus chargé (0 si rien), au moins 2 % pour un jour non vide
 * (visible). `days` = [{day, seconds}] de l'API.
 */
export function dayBars(days) {
  const list = Array.isArray(days) ? days : []
  const max = list.reduce((m, d) => Math.max(m, Number(d.seconds) || 0), 0)
  return list.map(d => {
    const seconds = Math.max(0, Number(d.seconds) || 0)
    const percent = max === 0 || seconds === 0 ? 0 : Math.max(2, Math.round((seconds * 100) / max))
    return { day: d.day, seconds, percent }
  })
}

/** Largeur (0..100) de la barre d'un score de module ; null (aucune tentative) => 0. */
export function scoreWidth(averageScorePercent) {
  if (averageScorePercent === null || averageScorePercent === undefined) return 0
  return Math.min(100, Math.max(0, Math.round(Number(averageScorePercent) || 0)))
}
