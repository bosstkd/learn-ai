// Story #119 : page de référence de la charte /styleguide, réservée aux environnements de TEST : présente en
// développement et sous Vitest (commande « serve »), et dans un build seulement avec STYLEGUIDE=true (image de
// l'environnement de test docker-compose.devpilot.yml, piles e2e). vite.config.js en fait la constante de
// compilation __LEARNAI_STYLEGUIDE__ : en production, la route et son morceau sont absents du build (vérifié par
// scripts/check-bundle.mjs).
export function styleguideEnabled(command, env = process.env) {
  return command === 'serve' || env.STYLEGUIDE === 'true'
}
