// Copie d'un texte dans le presse-papiers : API Clipboard (contexte sécurisé : HTTPS ou localhost), sinon
// repli execCommand('copy') sur une zone de texte temporaire (HTTP simple, anciens navigateurs).

/** Copie le texte ; renvoie true si la copie a réussi. */
export async function copyText(text) {
  const value = String(text ?? '')
  if (globalThis.navigator?.clipboard?.writeText) {
    try {
      await globalThis.navigator.clipboard.writeText(value)
      return true
    } catch {
      // permission refusée : on tente le repli
    }
  }
  return legacyCopy(value)
}

function legacyCopy(value) {
  if (typeof document === 'undefined' || typeof document.execCommand !== 'function') return false
  const area = document.createElement('textarea')
  area.value = value
  area.setAttribute('readonly', '')
  area.style.position = 'fixed'
  area.style.opacity = '0'
  document.body.appendChild(area)
  area.select()
  try {
    return document.execCommand('copy') === true
  } catch {
    return false
  } finally {
    area.remove()
  }
}
