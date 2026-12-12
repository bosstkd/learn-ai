// Story #149 : contraste WCAG 2.x (pur, sans DOM) : utilisé par les tests de la charte (texte posé sur un dégradé,
// mesuré à chacune de ses extrémités) et par l'export des jetons partagés (scripts/export-tokens.mjs).

/** `#rgb`, `#rrggbb`, `rgb(r, g, b)` ou `rgba(r, g, b, a)` => {r, g, b, a} (0..255, alpha 0..1) ; sinon null. */
export function parseColor(value) {
  const text = String(value ?? '').trim().toLowerCase()
  let m = /^#([0-9a-f]{3})$/.exec(text)
  if (m) {
    const [r, g, b] = m[1].split('').map((c) => parseInt(c + c, 16))
    return { r, g, b, a: 1 }
  }
  m = /^#([0-9a-f]{6})$/.exec(text)
  if (m) return { r: parseInt(m[1].slice(0, 2), 16), g: parseInt(m[1].slice(2, 4), 16), b: parseInt(m[1].slice(4, 6), 16), a: 1 }
  m = /^rgba?\(\s*([\d.]+)[\s,]+([\d.]+)[\s,]+([\d.]+)(?:[\s,/]+([\d.]+%?))?\s*\)$/.exec(text)
  if (m) {
    let a = m[4] === undefined ? 1 : parseFloat(m[4])
    if (m[4]?.endsWith('%')) a /= 100
    return { r: Number(m[1]), g: Number(m[2]), b: Number(m[3]), a }
  }
  return null
}

/** Luminance relative WCAG d'une couleur opaque. */
export function luminance({ r, g, b }) {
  const channel = (v) => {
    const c = v / 255
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  }
  return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
}

/** Couleur translucide posée sur un fond opaque. */
export function over(color, background) {
  const a = color.a ?? 1
  return {
    r: color.r * a + background.r * (1 - a),
    g: color.g * a + background.g * (1 - a),
    b: color.b * a + background.b * (1 - a),
    a: 1
  }
}

/** Rapport de contraste (1..21) entre deux couleurs (chaînes ou objets) ; le premier plan est posé sur le fond. */
export function contrast(foreground, background) {
  const bg = typeof background === 'string' ? parseColor(background) : background
  let fg = typeof foreground === 'string' ? parseColor(foreground) : foreground
  if (!fg || !bg) throw new Error(`Couleur illisible : ${foreground} / ${background}`)
  if ((fg.a ?? 1) < 1) fg = over(fg, bg)
  const [l1, l2] = [luminance(fg), luminance(bg)].sort((x, y) => y - x)
  return (l1 + 0.05) / (l2 + 0.05)
}

/** Seuils WCAG AA : texte courant 4,5:1, grand texte (>= 24 px, ou >= 18,66 px gras) 3:1. */
export const AA_TEXT = 4.5
export const AA_LARGE_TEXT = 3

/** Couleurs d'un `linear-gradient(...)` / `radial-gradient(...)` calculé, dans l'ordre (premier = départ, dernier = arrivée). */
export function gradientStops(value) {
  return [...String(value ?? '').matchAll(/#[0-9a-f]{3,6}\b|rgba?\([^)]*\)/gi)].map((m) => m[0])
}
