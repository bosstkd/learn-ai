// Textes de la page de référence /styleguide (story #119, environnements de test seulement) : catalogues
// src/locales/styleguide/{en,fr}.json, ajoutés à vue-i18n à l'import, hors du bundle d'entrée. Mêmes règles que src/i18n.js.
import { addMessages } from './i18n'
import en from './locales/styleguide/en.json'
import fr from './locales/styleguide/fr.json'

export const styleguideMessages = { en, fr }

addMessages('en', en)
addMessages('fr', fr)
