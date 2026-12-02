// Statistiques du test navigateur (sans dépendance : aussi testé par deploy-tests/e2e.test.mjs).

/** Médiane d'une liste de durées (moyenne des deux valeurs centrales si la liste est paire). */
export function median(values) {
  if (!values.length) throw new Error('no measurement')
  const sorted = [...values].sort((a, b) => a - b)
  const middle = Math.floor(sorted.length / 2)
  return sorted.length % 2 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2
}
