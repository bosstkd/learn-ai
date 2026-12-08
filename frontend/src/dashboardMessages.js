// Story #126 : textes du tableau de bord (page chargée à la demande) : catalogues src/locales/dashboard/{en,fr}.json,
// ajoutés à vue-i18n à l'import, hors du bundle d'entrée (vérifié par check:bundle et tests/i18n.test.js). Importé
// par chaque fichier qui utilise ces clés. Mêmes règles que src/i18n.js.
import { registerMessages } from './i18n'
import en from './locales/dashboard/en.json'

export const dashboardMessages = { en }

// Texte français chargé à la demande (morceau séparé), seulement si l'interface est en français.
registerMessages('dashboard', en, { fr: () => import('./locales/dashboard/fr.json') })
