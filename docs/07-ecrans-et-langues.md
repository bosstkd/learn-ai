# Écrans de l'application et langues de l'interface

Ce document recense les écrans réellement routés de l'interface (fichier `frontend/src/router/index.js`) et décrit la règle de langue : interface en français ou en anglais au choix de l'apprenant, contenu pédagogique toujours en anglais.

## Routes actives

Les écrans de l'apprenant sont tous traduits (français et anglais). Les routes sont relatives au préfixe d'URL du déploiement (`/` en recette, `/test/learn-ai/` dans l'environnement de test).

| Route | Nom | Écran (vue) | Accès | Domaine de textes |
|---|---|---|---|---|
| `/` | — | redirige vers `/dashboard` | — | — |
| `/register` | `register` | Inscription (`RegisterView`) | invité | `register.*` (auth) |
| `/login` | `login` | Connexion (`LoginView`) | invité | `login.*` (auth) |
| `/verify-email` | `verify-email` | Vérification de l'email, lien ou code (`VerifyEmailView`) | libre | `verify.*` (auth) |
| `/forgot-password` | `forgot-password` | Mot de passe oublié (`ForgotPasswordView`) | invité | `forgotPassword.*` (auth) |
| `/reset-password` | `reset-password` | Nouveau mot de passe (`ResetPasswordView`) | libre | `resetPassword.*` (auth) |
| `/unsubscribe` | `unsubscribe` | Arrêt des rappels de révision par le lien signé de l'email, confirmation par un bouton (`UnsubscribeView`) | libre | `unsubscribe.*` (account) |
| `/change-password` | `change-password` | Changement obligatoire du mot de passe (`ChangePasswordView`) | libre | `changePassword.*` (auth) |
| `/placement` | `placement` | Questionnaire de positionnement et résultat (`PlacementView`) | connecté | `placement.*`, `placementResult.*` (onboarding) |
| `/dashboard` | `dashboard` | Tableau de bord, page d'accueil (`DashboardView`) | connecté | `dashboard.*` |
| `/roadmap` | `roadmap` | Roadmap (`RoadmapView` + `RoadmapStep`) | connecté | `roadmap.*`, `step.*`, `status.*` |
| `/courses/:courseId` | `course` | Lecture d'un cours + quiz de rappel de fin de section (`CourseView`, `SectionRecall`) | connecté | `course.*`, `recall.*`, `markdown.*` |
| `/courses/:courseId/takeaways` | `course-takeaways` | Points clés du cours (`CourseTakeawaysView`) | connecté | `takeaways.*` |
| `/courses/:courseId/exam` | `exam` | Examen et correction (`ExamView`) | connecté | `exam.*` |
| `/reviews` | `reviews` | Révisions espacées des flashcards (`FlashcardReviewView`) | connecté | `reviews.*` |
| `/reviews/quiz` | `review-quiz` | Quiz de révision mixte des cours validés (`ReviewQuizView` + `RecallQuizQuestion`) | connecté | `reviewQuiz.*`, `recall.*` |
| `/reviews/weekly` | `weekly-quiz` | Quiz de rappel de la semaine (5 questions d'au moins 2 modules validés, bilan par module ; `WeeklyQuizView` + `RecallQuizQuestion`) | connecté | `weeklyQuiz.*`, `recall.*` |
| `/glossary` | `glossary` | Glossaire des termes techniques par ordre alphabétique, recherche en anglais ou en français, ajout d'un terme aux flashcards (`GlossaryView`), lien depuis le tableau de bord et depuis l'infobulle des cours | connecté | `glossary.*` |
| `/profile` | `profile` | Profil (`ProfileView`) | connecté | `profile.*` |
| `/admin` | `admin` | Administration des examens (`AdminView`) | administrateur | `admin.*` |
| `/admin/content` | `admin-content` | Gestion du contenu (`AdminContentView`) | administrateur | `content.*` |
| `/styleguide` | `styleguide` | Page de référence de la charte : tokens et composants de base (`StyleguideView`) ; builds de test seulement (`STYLEGUIDE=true`) | libre | `styleguide.*`, `ui.*` |
| toute autre adresse | — | redirige vers `/` | — | — |

Le quiz de révision mixte (`/reviews/quiz`) suit la langue affichée : énoncés, options, titres des cours et corrections relus en place au changement de langue (`GET /api/reviews/quiz/questions`, correction relue avec `reread`), réponses et score conservés, mention de repli par question. Le quiz de rappel de la semaine (`/reviews/weekly`) est rechargé au changement de langue (`GET /api/reviews/weekly-quiz` : même tirage, corrections déjà enregistrées relues dans la nouvelle langue). Le glossaire (`/glossary`) lit la liste complète (`GET /api/glossary`) puis filtre dans le navigateur, en anglais comme en français (casse, accents et tirets ignorés ; `?q=` pré-remplit la recherche) ; le terme anglais reste la référence (`lang="en"`), l'équivalent français et la définition suivent la langue affichée (définitions relues au changement de langue, recherche gardée, mention de repli par définition). Dans un cours, l'infobulle d'un terme du glossaire montre la définition ANGLAISE (`lang="en"`) dans l'interface de la langue affichée (libellés `glossary.*` : équivalent français, ajout aux flashcards, lien vers le glossaire). Le quiz mixte et le glossaire ont leurs captures de référence et leur contrôle axe dans `e2e/tests/charter.spec.mjs` (questions du quiz FIXÉES par le test : le tirage est aléatoire). La révision des flashcards (`/reviews`) et le quiz de rappel de fin de section suivent la langue affichée, avec la mention de repli par carte ou par question ; la correction d'une question de rappel déjà répondue est relue dans la nouvelle langue (`GET .../recall/corrections`). Un lien d'email `…?lang=fr|en` ouvre la page dans la langue du compte (paramètre retiré de l'adresse ; ignoré par `/styleguide`, qui a son propre `?lang=`). Les textes partagés (navigation, boutons Précédent/Suivant, durées, badge « Contenu en anglais ») sont sous `common.*`, `nav.*`, `duration.*`.

## Ce qui est traduit et ce qui reste en anglais

- Traduits : navigation, titres d'écran, boutons, consignes (dont celles de l'examen : nombre de questions, seuil de réussite, boutons), états vides, messages d'erreur et de confirmation, bouton **Copier** des blocs de code (texte, nom accessible « Copier le code », messages « Copié ! » et « Copie impossible, sélectionnez le code »).
- Toujours en anglais, dans les deux langues : contenu des cours, titres de cours et de sections, points clés, questions et options d'examen et de quiz, corrections et explications, cartes de révision, questions du positionnement.
- Dans l'interface française, un badge **Contenu en anglais** s'affiche près du titre du cours (page du cours, points clés, examen).
- Tout bloc de contenu anglais porte l'attribut `lang="en"` (leçons `MarkdownContent`, textes courts `InlineText`, titres de cours et de sections, questions du positionnement) : les lecteurs d'écran le prononcent avec la bonne voix.

## Dates, nombres, pourcentages et pluriels

- Dates et heures : formats Intl de vue-i18n (`en-GB` pour l'anglais, `fr-FR` pour le français), dans le **fuseau du profil** (champ `timeZone` du compte, renvoyé à la connexion et par `GET /api/me`, retenu à la première visite du tableau de bord), sinon celui du navigateur. Exemple : une échéance à 23 h 30 UTC s'affiche le lendemain pour un apprenant en Europe/Paris.
- Pourcentages : « 75 % » en français, « 75% » en anglais ; nombres avec le séparateur de milliers de la langue.
- Pluriels : règles CLDR de chaque langue (`Intl.PluralRules`) : en français 0 et 1 sont au singulier (« 0 carte à réviser aujourd'hui », « 1 carte… », « 2 cartes… »), en anglais seul 1 l'est.

## Pseudo-langue allongée

Pour vérifier qu'un texte plus long que l'anglais tient dans l'interface, la page de référence `/styleguide?lang=pseudo` (ou son bouton « Pseudo-language (+40%) ») passe toute l'interface chargée en pseudo-langue `en-XA` : chaque texte anglais est accentué, encadré « ⟦ ⟧ » et allongé d'au moins 40 % par des mots de remplissage (`frontend/src/pseudoLocale.js`). Les écrans ouverts ensuite (chargés à la demande) sont eux aussi en pseudo-langue : leurs textes anglais sont transformés à leur arrivée. Elle n'existe que dans les environnements de test et cesse en quittant la page.

## Contrôles automatiques

- ESLint `@intlify/vue-i18n/no-raw-text` et `no-missing-keys` (`npm run lint:i18n`, CI et `devpilot-verify.sh`) : aucun texte d'interface en dur, aucune clé absente des catalogues.
- `tests/i18n.test.js` (clés inutilisées, catalogues paresseux), `scripts/check-locales.mjs` (mêmes clés en français et en anglais).
- Textes français chargés à la demande (morceaux séparés, `src/i18n.js` `loadLocale`) : `tests/localeLoading.test.js` ; `npm run check:bundle` refuse tout texte français dans le bundle d'entrée et la page de cours.
- `tests/formats.test.js` : pluriels 0/1/2, dates dans le fuseau du profil, pourcentages.
- Test de bout en bout `e2e/tests/bilingual.spec.mjs` : chaque écran ci-dessus (hors administration et profil) parcouru en français puis en anglais, à 1280 et 375 px, sans clé brute affichée, avec `lang="en"` sur tout contenu pédagogique en français.
- Test de bout en bout `e2e/tests/charter.spec.mjs` : écrans refondus sur la charte (inscription, connexion, vérification, positionnement, roadmap, cours, points clés) sans violation axe-core en anglais et en français à 1280 et 375 px ; en pseudo-langue (crochet `window.__learnaiPseudoLocale()` des builds de test), aucun défilement horizontal à 375 px ; captures de référence de chaque écran dans les deux langues et aux deux tailles.
- Test de bout en bout `e2e/tests/styleguide.spec.mjs` : page de référence en anglais et en français sans violation axe-core (WCAG AA, contraste compris), puis en pseudo-langue sans troncature, chevauchement ni défilement horizontal, à 1280 et 375 px.
- Test navigateur réel `tests-browser/CodeBlockLayout.browser.test.js` : bouton Copier traduit, même position et fonctionnement dans les deux langues, à 1280 et 375 px.
