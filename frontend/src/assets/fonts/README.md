# Polices de la charte (story #149)

Auto-hébergées (aucune requête externe), sous-ensemble LATIN, WOFF2, `font-display: swap` (déclarées dans
`src/styles/tokens.css`) :

- `space-grotesk-latin-wght-normal.woff2` : Space Grotesk (variable 300–700), TITRES — paquet npm
  `@fontsource-variable/space-grotesk` 5.3.1, licence SIL OFL 1.1 (`LICENSE-space-grotesk.txt`) ;
- `jetbrains-mono-latin-400-normal.woff2` : JetBrains Mono 400, CODE — paquet npm `@fontsource/jetbrains-mono`
  5.3.1, licence SIL OFL 1.1 (`LICENSE-jetbrains-mono.txt`).

Le texte courant utilise la pile système. Budget contrôlé par `npm run check:bundle` (total <= 120 Ko).
