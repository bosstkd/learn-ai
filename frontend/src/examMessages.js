// Textes des écrans chargés à la demande (examen et révision des flashcards) : catalogues src/locales/exam/{en,fr}.json,
// ajoutés à vue-i18n à l'import. Ils restent hors du bundle d'entrée (story #114, vérifié par check:bundle) ;
// importé par chaque fichier qui utilise ces clés (tests/i18n.test.js le vérifie). Mêmes règles que src/i18n.js.
import { registerMessages } from './i18n'
import en from './locales/exam/en.json'

export const examMessages = { en }

// Story #122 : texte français chargé à la demande (morceau séparé), seulement si l'interface est en français.
registerMessages('exam', en, { fr: () => import('./locales/exam/fr.json') })
