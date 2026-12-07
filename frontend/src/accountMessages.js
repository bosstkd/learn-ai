// Textes des écrans chargés à la demande (questionnaire de positionnement et profil) : catalogues src/locales/account/{en,fr}.json,
// ajoutés à vue-i18n à l'import. Ils restent hors du bundle d'entrée (story #114, vérifié par check:bundle) ;
// importé par chaque fichier qui utilise ces clés (tests/i18n.test.js le vérifie). Mêmes règles que src/i18n.js.
import { addMessages } from './i18n'
import en from './locales/account/en.json'
import fr from './locales/account/fr.json'

export const accountMessages = { en, fr }

addMessages('en', en)
addMessages('fr', fr)
