// Textes des écrans chargés à la demande (écrans d'administration) : catalogues src/locales/admin/{en,fr}.json,
// ajoutés à vue-i18n à l'import. Ils restent hors du bundle d'entrée (story #114, vérifié par check:bundle) ;
// importé par chaque fichier qui utilise ces clés (tests/i18n.test.js le vérifie). Mêmes règles que src/i18n.js.
import { addMessages } from './i18n'
import en from './locales/admin/en.json'
import fr from './locales/admin/fr.json'

export const adminMessages = { en, fr }

addMessages('en', en)
addMessages('fr', fr)
