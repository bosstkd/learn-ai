// Story #158 : textes de la présentation PUBLIQUE et des écrans d'accès (connexion, inscription, vérification de
// l'email, mot de passe oublié/réinitialisé/changé, renvoi du lien, règles de saisie) : catalogues
// src/locales/access/{en,fr}.json, ajoutés à vue-i18n à l'import. Tous ces écrans sont chargés à la demande : leurs
// textes restent hors du bundle d'entrée (marge du budget, vérifié par check:bundle et tests/i18n.test.js).
// Importé par chaque fichier qui utilise ces clés. Mêmes règles que src/i18n.js.
import { registerMessages } from './i18n'
import en from './locales/access/en.json'

export const accessMessages = { en }

// Texte français chargé à la demande (morceau séparé), seulement si l'interface est en français.
registerMessages('access', en, { fr: () => import('./locales/access/fr.json') })
