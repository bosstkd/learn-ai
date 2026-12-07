// Textes de la page de référence /styleguide (story #119, environnements de test seulement) : catalogues
// src/locales/styleguide/{en,fr}.json, ajoutés à vue-i18n à l'import, hors du bundle d'entrée. Mêmes règles que src/i18n.js.
import { registerMessages } from './i18n'
import en from './locales/styleguide/en.json'

export const styleguideMessages = { en }

// Story #122 : texte français chargé à la demande (morceau séparé), seulement si l'interface est en français.
registerMessages('styleguide', en, { fr: () => import('./locales/styleguide/fr.json') })
