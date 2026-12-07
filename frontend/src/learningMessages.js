// Textes des écrans chargés à la demande (cours, points clés, quiz de rappel, bouton de copie des blocs de code) : catalogues src/locales/learning/{en,fr}.json,
// ajoutés à vue-i18n à l'import. Ils restent hors du bundle d'entrée (story #114, vérifié par check:bundle) ;
// importé par chaque fichier qui utilise ces clés (tests/i18n.test.js le vérifie). Mêmes règles que src/i18n.js.
import { addMessages } from './i18n'
import en from './locales/learning/en.json'
import fr from './locales/learning/fr.json'

export const learningMessages = { en, fr }

addMessages('en', en)
addMessages('fr', fr)
