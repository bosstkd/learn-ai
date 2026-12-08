// Story #115 : remplace @vue/devtools-api dans le build de PRODUCTION seulement (vite.config.js, alias en mode build).
// Pinia l'importe statiquement mais ne s'en sert qu'avec les outils de développement Vue (__VUE_PROD_DEVTOOLS__ faux
// en production) : sans cet alias, @vue/devtools-kit (~26 kB gzip) finit dans le bundle d'entrée sans jamais servir.
// npm run dev et Vitest gardent le vrai module (outils de développement disponibles).
export function setupDevtoolsPlugin() {}
