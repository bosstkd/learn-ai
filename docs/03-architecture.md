# Architecture

## Composants

| Composant | Technologie | Rôle |
|---|---|---|
| Interface | Vue.js 3, Vite, vue-router, Pinia | Application monopage (pages, validation côté client, session) |
| Serveur web | Nginx | Sert l'interface, relaie `/api/` vers le backend, termine TLS (HTTPS) en recette |
| Backend | Spring Boot 3.5, Java 17 | API REST, validation Bean Validation, sécurité |
| Base de données | MongoDB | Stockage des comptes, de la roadmap et de la progression |

Flux : navigateur → Nginx (`web`) → `/api/*` → Spring Boot (`backend`) → MongoDB (`mongo`).

## Déploiement

| Élément | Fichier | Rôle |
|---|---|---|
| Image backend | `backend/Dockerfile` | Deux étapes : compilation Maven puis JRE 17 seul ; utilisateur non root ; contrôle de santé sur `/api/health` ; `JWT_SECRET_REQUIRED=true` (secret JWT obligatoire) et dossier `/var/lib/learnai` (secret généré) |
| Image web | `frontend/Dockerfile` | Deux étapes : build Vite (argument `BASE_HREF`) puis Nginx avec la configuration de `frontend/nginx/` |
| Configuration Nginx | `frontend/nginx/` | `locations.conf` (interface, fallback SPA, relais `/api/`, inclusion des en-têtes de sécurité générés), `http.conf` (HTTP 8080), `https.conf` (HTTPS 8443 + redirection 8080 → HTTPS, sauf `/.well-known/acme-challenge/`) |
| Choix HTTP/HTTPS | `frontend/nginx/40-learnai-site.sh` | Exécuté au démarrage du conteneur : selon `TLS_ENABLED`, installe `http.conf` ou `https.conf` ; génère un certificat autosigné si aucun n'est fourni ; écrit `/etc/nginx/learnai-security-headers.conf` (HSTS seulement si le certificat est reconnu par une autorité, `TLS_HSTS=auto`) ; lance la surveillance du certificat |
| Surveillance du certificat | `frontend/nginx/learnai-cert-watch.sh` | Processus de fond du conteneur web (HTTPS) : certificat ou clé modifié => configuration régénérée, `nginx -t`, `nginx -s reload` ; paire refusée => nouvel essai au tour suivant |
| Certificat automatique | `acme/` (`Dockerfile`, `learnai-acme.sh`, `learnai-acme-deploy-hook.sh`) | Service `acme` (profil compose) : certbot épinglé, défi HTTP-01 par webroot (volume `acme-webroot` servi par Nginx), copie du certificat dans `web-certs` par le crochet de déploiement, renouvellement toutes les 12 h |
| Recette | `docker-compose.yml` | `mongo` + `backend` + `web` en HTTPS, ports 80/443 publiés, volumes nommés `mongo-data`, `backend-secrets`, `web-certs` ; avec le profil `acme` : service `acme` et volumes `acme-webroot`, `acme-state` |
| Environnement de test | `docker-compose.devpilot.yml` | Même pile en HTTP (port 8080 exposé, sans port publié), derrière le proxy HTTPS de la plateforme, interface sous `/test/learn-ai/` |
| Intégration continue | `.github/workflows/ci.yml` | Tests JUnit (dont vrai MongoDB 7 via Testcontainers et 4.4 via `scripts/real-mongo-tests.sh`, sans Docker), Vitest et de configuration de déploiement, puis construction des images et démarrage de contrôle (`scripts/docker-smoke-test.sh` : santé, HTTPS, redirection, CSRF, pile devpilot) avec `mongo:4.4` et `mongo:7`, et test navigateur de bout en bout (Playwright, job `e2e`) |

Ordre de démarrage : `mongo` (sain quand il répond à `ping`) → `backend` (sain quand `/api/health` renvoie 200) → `web`.

Démarrage du backend : Tomcat accepte des connexions avant la fin des tâches de démarrage (`ApplicationRunner` : contrôle de version MongoDB, chargement de la roadmap puis des cours, migrations de données journalisées, enregistrement du questionnaire). Jusqu'à ce que Spring Boot publie l'état `ACCEPTING_TRAFFIC` (après la dernière tâche), `StartupGateFilter` répond 503 + `Retry-After: 5` à toute requête `/api/**`, santé comprise : aucune requête ne lit de données pas encore migrées et le conteneur n'est déclaré sain qu'une fois prêt.

Migrations de données : chaque migration (`DataMigration`, identifiant `NNN-nom`) est exécutée une seule fois par base puis inscrite dans `schema_migrations` (`_id`, `appliedAt`, `changed`) ; une migration en échec n'est pas inscrite et arrête le démarrage. Retirer une migration du code : vérifier qu'elle figure dans `schema_migrations` de chaque environnement, puis la supprimer (son entrée de journal reste, sans effet). Migrations actuelles : `001-progress-placement-source` (`LegacyPlacementProgressMigration`), `002-placement-result-step-ids` (`PlacementResultStepIdMigration`), `003-placement-result-questionnaire-versions` (`PlacementResultVersionMigration`), `004-revoke-sessions-of-unchecked-passwords` (`auth/UncheckedPasswordSessionsMigration`, voir « Sécurité »).

## Organisation du code

- `backend/src/main/java/com/learnai/`
  - `user/` : document `User` et `UserRepository`.
  - `auth/` : `AuthController`, `AuthService`, DTO (`RegisterRequest`, `LoginRequest`, `AuthResponse`), exceptions métier, `JwtService`, `PasswordPolicy`, `SessionCookies` (cookie HttpOnly), `SessionService` (révocation à la déconnexion, d'une session ou de toutes les sessions d'un utilisateur), `LoginAttemptService` (blocage après échecs), `RegistrationRateLimiter` (limite d'inscriptions par IP), `JwtSecrets` (choix de la clé de signature), `EmailVerificationService` (jeton de vérification d'email : création, renvoi, confirmation), DTO `RegistrationResponse`, `VerifyEmailRequest`, `ResendVerificationRequest`.
  - `mail/` : `VerificationMailer` (interface d'envoi du lien), `SmtpVerificationMailer` (JavaMail), `LoggingVerificationMailer` (repli sans SMTP : lien dans le journal), `VerificationEmail` (texte de l'email, en anglais), `MailConfig` (construction du client SMTP à partir des variables `MAIL_*`).
  - `config/` : `SecurityConfig` (chaîne de sécurité stateless, encodeur BCrypt), `JwtAuthenticationFilter` (lit le JWT du cookie de session, refuse les sessions révoquées, renouvelle le cookie), `JsonAuthenticationEntryPoint` (réponse 401 JSON), `JsonAccessDeniedHandler` (réponse 403 JSON, notamment jeton CSRF absent ou faux).
  - `roadmap/` : documents `Roadmap`, `Step`, `Course` et leurs dépôts, `RoadmapService` (calcul des statuts et de la progression), `RoadmapController` (`GET /api/roadmap`), `RoadmapSeeder` (script d'initialisation lancé au démarrage : charge tous les fichiers `src/main/resources/roadmap/*.json`, un par roadmap, après avoir vérifié l'unicité des identifiants sur l'ensemble) ; données de base dans `src/main/resources/roadmap/ai-engineer.json`.
  - `course/` : `CourseController` (`GET /api/courses/{id}`), `CourseService` (contrôle d'accès : 403 si le cours est verrouillé, 404 s'il est inconnu ; le contenu n'est lu qu'après ce contrôle), `CourseResponse`, exceptions `CourseLockedException` / `CourseNotFoundException`, document `CourseContent` (sections `CourseSection`) et son dépôt, `CourseMarkdown` (découpage en sections, comptage des mots, limite de 800 mots), `CourseContentSeeder` (chargement des fichiers `src/main/resources/courses/*.md` au démarrage).
  - `config/CourseAssetsConfig` : sert les images des cours (`src/main/resources/courses/assets/`) sous `/api/courses/assets/`.
  - `exam/` : `ExamCatalog` (examens `src/main/resources/exams/*.json`, validés au démarrage), `ExamDefinition`, `ExamService` (accès, ordre de présentation, correction, enregistrement de la tentative, validation du cours), `ExamController` (`GET|POST /api/courses/{id}/exam`, `GET .../exam/history`), document `ExamAttempt` et son dépôt, `ExamHistory` (statistiques et répétition espacée, pur), `ExamReviews` (révisions dues, implémente `roadmap/LearnerReviews`), DTO `ExamResponse`, `ExamResult`, exceptions `ExamNotFoundException`, `InvalidExamAnswersException`.
  - `progress/` : document `CourseProgress` (progression d'apprentissage d'un apprenant sur un cours) et son dépôt, `ProgressService` (début d'un cours `start`, validation par examen `validateByExam`), `ProgressController` (`POST /api/courses/{id}/start`), `ProgressRoadmapState` (fournit à la roadmap les statuts d'apprentissage, implémente `roadmap/LearnerProgress`), `CourseStart` (réponse du début de cours), `LegacyPlacementProgressMigration` (conversion au démarrage des documents de l'ancien format, voir plus bas).
  - `placement/` : questionnaire de positionnement. `PlacementDefinition` (modèle des fichiers `src/main/resources/placement/<roadmapId>.json`, un questionnaire par roadmap, validés au démarrage par `PlacementQuestionnaires`), `PlacementRules` (règles d'attribution, fonctions pures), `PlacementService` (application des validations par positionnement, résultat, point de départ), `PlacementController` (`/api/placement`), document `PlacementResult`, `PlacementQuestionnaireRegistry` (versions du questionnaire en base, voir plus bas), `PlacementRoadmapState` (fournit à la roadmap l'état de positionnement d'un apprenant), `PlacementResultStepIdMigration` (migration journalisée : `stepId` des anciens résultats, voir plus bas).
  - `web/` : `ApiExceptionHandler` et format d'erreur commun `ApiError` ; `StartupGateFilter` (503 + `Retry-After` sur `/api/**` tant que les tâches de démarrage ne sont pas terminées).
  - `migration/` : `DataMigration` (migration de données identifiée, idempotente) et `DataMigrationRunner` (exécute au démarrage, dans l'ordre des identifiants, les migrations absentes du journal `schema_migrations`, puis les y inscrit).
  - `health/` : `HealthController` (`GET /api/health`, 200 ou 503 sans détail) et `MongoHealthConfig` (indicateur MongoDB fondé sur la commande `ping`, compatible avec toutes les versions de MongoDB et le serveur en mémoire des tests).
- `frontend/src/`
  - `views/` : `LoginView` (connexion ; si l'email n'est pas confirmé, propose de renvoyer le lien), `RegisterView` (inscription puis écran « Check your inbox »), `VerifyEmailView` (`/verify-email?token=…`, page du lien reçu : confirme l'email, ouvre la session puis redirige vers `/placement`), `RoadmapView` (roadmap : progression globale et parcours d'étapes), `PlacementView` (questionnaire de positionnement : introduction, une question par écran avec barre de progression, résultat), `ProfileView` (profil : email, dernier positionnement, lien pour le refaire, changement volontaire du mot de passe, déconnexion de tous les appareils), `CourseView` (page de cours : en-tête avec durée estimée, sommaire, section courante, boutons précédent/suivant, lien vers l'examen à la dernière section ; section dans l'URL `?section=n` ; chargée à la demande), `ExamView` (`/courses/:id/exam` : questions, correction avec explications, modules débloqués, nouvel essai), `ChangePasswordView` (`/change-password` : changement obligatoire d'un ancien mot de passe court). `src/i18n.js` : catalogue de tous les textes de l'interface (`t`, `tn`).
  - `markdown.js` : rendu Markdown (markdown-it, HTML brut échappé) avec coloration syntaxique (cœur de highlight.js + tous ses langages) et formules KaTeX ; les chemins d'images relatifs sont résolus vers `api/courses/`. Chaque langage et KaTeX (JS, CSS, polices) sont des morceaux séparés, chargés à la demande par `prepareMarkdown` : KaTeX seulement si la section contient une formule, un langage seulement s'il est utilisé. Les langages et leurs alias viennent du module virtuel `virtual:highlight-languages`, généré au build par le plugin Vite `frontend/highlightLanguages.mjs` à partir du highlight.js installé (un import dynamique par langage). La détection des formules (`mathDetection.js`) applique les règles d'analyse du plugin KaTeX (`@vscode/markdown-it-katex`) sur un markdown-it léger, sans KaTeX : code, `$` échappés et montants (« $5 and $10 ») sont ignorés comme au rendu ; un test compare les deux sur un corpus et sur toutes les sections des cours. `components/MarkdownContent.vue` affiche ce rendu (immédiat si tout est déjà chargé, sinon après chargement). Le script `npm run check:bundle` vérifie ce découpage après le build (page de cours ≤ 70 kB gzip, sans KaTeX ni langage).
  - `components/` : `ResendVerification` (bouton de renvoi du lien de vérification, avec saisie de l'email si inconnu), `PlacementResult` (affichage d'un résultat de positionnement), `RoadmapStep` (une étape du parcours avec ses cours et statuts, titres des cours non verrouillés en lien vers leur page ; un clic sur une étape verrouillée affiche ses prérequis manquants), `statuses.js` (calcul d'affichage des statuts et des durées).
  - `stores/roadmap.js` : store Pinia de la roadmap (`load()` recharge depuis l'API ; à appeler après chaque cours validé).
  - `services/api.js` : appels HTTP ; `stores/auth.js` : store Pinia d'authentification (utilisateur et échéance de session, connexion, inscription, déconnexion), persisté dans le `localStorage` (clé `learnai.session`) ; le JWT, lui, reste dans le cookie HttpOnly et n'est jamais accessible au JavaScript.
  - `validation.js` : règles de saisie identiques à celles du backend.
  - `router/` : routes et gardes de navigation (`requiresAuth` renvoie vers `/login?redirect=...`, `guestOnly` renvoie vers la roadmap).

## Données

Collection `users` :

| Champ | Type | Description |
|---|---|---|
| `_id` | ObjectId | Identifiant |
| `email` | string | Email normalisé (sans espaces, en minuscules), index unique `uk_users_email` |
| `passwordHash` | string | Hash BCrypt du mot de passe (le mot de passe en clair n'est jamais stocké) |
| `passwordChangedAt` | date | Dernier changement de mot de passe (absent si jamais changé) |
| `passwordPolicyVersion` | int | Version de la règle de mot de passe (`PasswordPolicy.VERSION`, 2 = 12 caractères) que le mot de passe actuel respecte, constatée à l'inscription, au changement de mot de passe ou à une connexion ; absent = jamais vérifiée |
| `createdAt` | date | Date de création du compte |
| `emailVerified` | bool | `false` : email à confirmer (connexion refusée) ; `true` : confirmé ; absent : compte antérieur à la vérification d'email, considéré comme confirmé |
| `emailVerifiedAt` | date | Date de confirmation |
| `verificationTokenHash` | string | SHA-256 (hexadécimal) du jeton de vérification en cours (index `ix_users_verification_token`, creux) ; effacé une fois l'email confirmé |
| `verificationExpiresAt` | date | Fin de validité du jeton (24 h par défaut) |
| `verificationSentAt` | date | Dernier envoi (un renvoi au plus par minute) |

Collection `login_attempts` (compteurs d'échecs de connexion) : un document par email tenté (existant ou non) et par adresse IP, et un document par adresse IP :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | `acct\|<ip>\|<email normalisé>` (compte depuis une adresse) ou `ip\|<ip>` (adresse, tous comptes) |
| `email` | string | Email normalisé (compteur de compte uniquement ; index creux `ix_login_attempts_email`) |
| `failures` | entier | Compte : échecs consécutifs depuis la dernière réussite ou le dernier blocage. Adresse : échecs depuis le début de la fenêtre |
| `lockedUntil` | date | Fin du blocage en cours (absent si jamais bloqué) |
| `expiresAt` | date | Nettoyage automatique (index TTL `ttl_login_attempts`) : compte, 1 jour après le dernier échec ou la fin du blocage ; adresse, fin de la fenêtre ou du blocage |

Le document d'un compte est supprimé à la première connexion réussie depuis la même adresse, et tous ceux d'un email à la confirmation de cet email.

Collection `registration_attempts` (limitation des inscriptions, un document par adresse IP cliente) :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Adresse IP cliente |
| `count` | entier | Tentatives d'inscription depuis le début de la fenêtre |
| `expiresAt` | date | Fin de la fenêtre ; nettoyage automatique (index TTL `ttl_registration_attempts`). Une fenêtre échue est remise à zéro à la tentative suivante même si l'index TTL ne l'a pas encore supprimée. |

Collection `revoked_sessions` (sessions fermées par une déconnexion ; mise en cache en mémoire par le backend, voir « Sécurité et authentification ») :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Identifiant de session (`sid` du JWT) |
| `expiresAt` | date | Date après laquelle aucun jeton de cette session ne peut plus être valide ; suppression automatique (index TTL `ttl_revoked_sessions`) |

Collection `roadmaps` :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Identifiant stable (slug), `ai-engineer` |
| `title`, `description` | string | Titre et présentation |

Collection `steps` (index `ix_steps_roadmap_order`) :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Slug stable de l'étape (ex. `python`) |
| `roadmapId` | string | Roadmap parente |
| `order` | int | Position dans la roadmap (à partir de 1) |
| `title`, `description` | string | Titre et description |

Collection `courses` (index `ix_courses_roadmap_step_order`) :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Slug stable du cours (ex. `python-basics`) |
| `roadmapId` | string | Roadmap (dénormalisé pour tout charger en une requête) |
| `stepId` | string | Étape parente |
| `order` | int | Position dans l'étape (à partir de 1) |
| `title`, `summary` | string | Titre et résumé |
| (pas de durée) | | La durée d'un cours n'est pas stockée ici : `RoadmapCatalog` additionne les sources `CourseDurations` : contenu (`course_contents` : lecture + pratique) et examen (`ExamCourseDurations` : 1 minute par question) |

Collection `course_contents` (contenu pédagogique, séparé de `courses` pour que le calcul de la roadmap ne charge pas le Markdown) :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Slug du cours |
| `sections` | tableau | Sections ordonnées : `order` (à partir de 1), `title`, `markdown` (corps sans le titre), `wordCount` (au plus 800), `readingMinutes` (mots / 200, arrondi au supérieur) |
| `durationMinutes` | int | Temps de lecture du cours = somme des `readingMinutes` (lu par projection, sans les sections) |
| `practiceMinutes` | int | Temps de pratique = 2 minutes par exemple de code (blocs délimités hors `text`/`plaintext`, `CourseMarkdown.practiceMinutes`) |

Collection `structure_versions` : un document `{_id: "roadmaps", version, changedAt}`, version de la structure des roadmaps partagée par les instances du backend (voir « Performance » plus bas).

Collection `course_progress` (index unique `uk_progress_user_course` sur `userId` + `courseId`) :

| Champ | Type | Description |
|---|---|---|
| `userId` | string | Apprenant |
| `courseId` | string | Cours (slug) |
| `status` | string | `STARTED` (commencé) ou `VALIDATED` (examen réussi) |
| `source` | string | `LEARNING` (ou absent). `PLACEMENT` n'existe que dans l'ancien format |
| `statusBeforePlacement` | string | Ancien format uniquement |

Écritures : `POST /api/courses/{id}/start` insère `STARTED` si le cours est `AVAILABLE` (jamais de rétrogradation ; une insertion concurrente est absorbée par l'index unique) ; `POST /api/courses/{id}/exam` réussi (`ProgressService.validateByExam`) écrit `VALIDATED` par un upsert atomique (`findAndModify` avec upsert : `status`, `source`, `updatedAt`, suppression de `statusBeforePlacement`, sans lecture préalable ; le document précédent est renvoyé pour une éventuelle annulation ; une course d'insertion sur l'index unique est rejouée une fois et devient une mise à jour).

Course avec un nouveau positionnement (pas de transaction) : si l'accès au cours ne tient qu'à des cours validés par positionnement, `validateByExam` relit le positionnement **après** l'écriture (1 requête de plus, seulement dans ce cas). S'il a changé et que le cours est redevenu verrouillé, la validation est annulée par une écriture conditionnelle (document précédent rétabli, ou supprimé s'il n'existait pas, seulement si `updatedAt` est toujours celui écrit) et la réponse est 403 `CourseLockedException`. Un positionnement enregistré après cette relecture est postérieur à la validation, qui est alors conservée comme toute validation par examen. Testé par `ExamValidationQueriesIntegrationTest` (positionnement remplacé entre le contrôle d'accès et l'écriture).

Collection `exam_attempts` (une tentative d'examen corrigée par document, réussie ou non ; index `ix_exam_attempts_user_course_date` sur `userId`, `courseId`, `attemptedAt`) :

| Champ | Type | Description |
|---|---|---|
| `userId` | string | Apprenant |
| `courseId` | string | Cours |
| `attemptedAt` | date | Date de correction |
| `correct`, `total`, `scorePercent` | int | Score |
| `passed` | bool | Examen réussi |
| `missedQuestionIds` | liste | Questions ratées, reposées en premier à la tentative suivante |

Une tentative réussie n'est enregistrée qu'après la validation du cours (pas d'enregistrement si la validation est refusée) ; un envoi invalide (400) ou refusé (403/404) n'est pas enregistré. `ExamHistory` (calcul pur) en tire les statistiques et la répétition espacée (boîtes de Leitner : réussite à l'échéance => intervalle suivant 1, 3, 7, 14, 30, 60, 120 jours ; réussite avant l'échéance sans effet ; échec après une réussite => retour au début, révision le lendemain). Les révisions dues sont fournies à la roadmap par l'interface `roadmap/LearnerReviews` (implémentation `exam/ExamReviews`, 1 requête) et affichées dans `RoadmapResponse.reviews` pour les cours validés. `GET /api/courses/{id}/exam` présente les questions ratées en premier puis mélange questions et options (`ExamService.presentationOrder`).

Les validations par positionnement ne sont pas stockées dans cette collection : elles sont déduites du résultat de positionnement (`placement_results.placementCourses`). Les documents de l'ancien format (`source = PLACEMENT`) sont convertis au démarrage (statut antérieur rétabli, ou document supprimé) ; en attendant, la lecture n'en retient que le statut antérieur.
| `updatedAt` | date | Dernière mise à jour |

Collection `placement_results` (un document par apprenant et par roadmap, remplacé à chaque passage) :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Clé `PlacementResult.key(apprenant, roadmap)` : identifiant de l'apprenant pour la roadmap par défaut (format d'origine, aucune migration nécessaire), `<apprenant>\|<roadmapId>` pour une autre roadmap |
| `roadmapId` | string | Roadmap du positionnement ; absent pour la roadmap par défaut |
| `questionnaireId` | string | Questionnaire utilisé |
| `questionnaireVersion` | string | Version du questionnaire passée (empreinte, voir `placement_questionnaires`) ; présente pour tout résultat (les résultats antérieurs au versionnement en ont reçu une par la migration `003`) |
| `answers` | objet | Réponses : identifiant de question vers identifiant d'option |
| `goalId`, `levelId`, `levelTitle` | string | Objectif choisi, niveau attribué |
| `domains` | tableau | Par thème : `stepId`, `correctAnswers`, `knowledgeQuestions`, `scorePercent`, `mastery` (`NONE` ou `MASTERED`) |
| `placementCourses` | tableau | Cours validés par positionnement lors de ce passage (`id`, `title`), hors cours déjà validés par examen ; seule source de ces validations |
| `startingPoint` | objet | Premier cours à suivre après positionnement |
| `completedAt` | date | Date du passage |

Questionnaires : un fichier par roadmap, `src/main/resources/placement/<roadmapId>.json` (motif `PLACEMENT_PATTERN`), lus et validés au démarrage par `PlacementQuestionnaires` ; celui de la roadmap par défaut est obligatoire. La roadmap ne dépend pas du package `placement` : elle interroge l'interface `LearnerPlacements` (`placementOf(userId, roadmapId)`, `skippedAt(userId, roadmapId)`, `questionnaireAvailable(roadmapId)`).

Les résultats anciens dont les thèmes n'ont pas de `stepId` sont complétés une fois par la migration `002-placement-result-step-ids` (`PlacementResultStepIdMigration`) : le module de chaque thème est lu dans la version du questionnaire passée, à défaut dans le questionnaire courant (un thème inconnu reste sans `stepId`) ; `placementCourses` n'est pas modifié et un résultat remplacé entre-temps n'est pas écrasé. L'ancienne conversion du format antérieur au seuil de score (`PARTIAL`, `scorePercent` absent, `selfLevel`) a été retirée après son exécution dans tous les environnements : si une base en contient encore (restauration d'une très ancienne sauvegarde), le démarrage s'arrête avec un message explicite ; démarrer alors une fois une version antérieure de l’application, qui contient encore cette conversion, avant de redéployer la version courante.

Collection `placement_questionnaires` (une version du questionnaire de positionnement par document, document `PlacementQuestionnaireVersion`) :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Version : empreinte SHA-256 (16 caractères hexadécimaux) du questionnaire relu, indépendante de la mise en forme du fichier |
| `definition` | objet | Copie complète du questionnaire (objectifs, thèmes, questions, niveaux) |
| `registeredAt` | date | Date d'enregistrement |

| `retiredAt` | date | Date à laquelle la version a cessé d'être courante (absent pour une version courante) |

Au démarrage, `PlacementQuestionnaireRegistry` insère la version courante si elle est nouvelle (le contenu d'une version n'est jamais modifié), puis purge (`purgeUnused`) : une version qui n'est plus courante reçoit `retiredAt` (retiré si elle redevient courante) ; elle est supprimée quand elle est retirée depuis plus de `PLACEMENT_VERSION_RETENTION` (30 jours par défaut, délai laissé aux instances encore en service avec l'ancien fichier lors d'un déploiement progressif) et qu'aucun résultat (`placement_results.questionnaireVersion`) ne la référence. La collection ne garde donc que les versions courantes, récentes ou utilisées. Un résultat s'affiche avec les titres de niveau, libellés et conseils d'objectif de la version qu'il référence, même si le fichier JSON a changé depuis.

Résultats antérieurs au versionnement : la migration `003-placement-result-questionnaire-versions` (`PlacementResultVersionMigration`) donne à chacun la version du questionnaire réellement passé. Les versions passées des questionnaires sont conservées dans `src/main/resources/placement-history/<roadmapId>/<AAAA-MM-JJ>.json` (date de mise en service ; motif `PLACEMENT_HISTORY_PATTERN`, lues par `PlacementQuestionnaireHistory`, non soumises aux règles de validation actuelles). Le questionnaire d'un résultat est reconnu à son contenu : mêmes questions que ses réponses, objectif, niveau (titre compris) et thèmes connus ; à égalité, la version la plus récente mise en service au plus tard le jour du passage. Si aucun questionnaire connu ne l'explique, une version figée est créée (questionnaire courant complété du niveau et de l'objectif du résultat, soit l'affichage d'avant) ; chaque version utilisée est enregistrée dans `placement_questionnaires`. Une écriture par résultat, conditionnée par `completedAt` et l'absence de version. Une version introuvable (base incohérente) est signalée dans le journal et le résultat s'affiche alors avec le questionnaire courant.

Collection `placement_skips` (un document par apprenant et par roadmap dont il a choisi d'ignorer le questionnaire, document `PlacementSkip`) :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Même clé que `placement_results` (apprenant, ou `<apprenant>\|<roadmapId>`) |
| `skippedAt` | date | Date du dernier choix d'ignorer (remplacée si l'apprenant ignore de nouveau) |

Ce document n'a aucun effet sur la progression : il sert uniquement à ne plus afficher l'invitation au positionnement sur la roadmap (`RoadmapResponse.placementSkippedAt`). Un résultat de positionnement, s'il existe, reste prioritaire à l'affichage.

## Statuts et progression

Calculés à chaque appel de `GET /api/roadmap`, pour l'utilisateur du jeton et la roadmap demandée (`roadmapId`, défaut `ai-engineer` ; plusieurs roadmaps peuvent coexister dans les collections, filtrées par `roadmapId`, listées par `GET /api/roadmaps`) :

- Étape **VALIDATED** : tous ses cours sont validés et elle en contient au moins un. Une étape sans cours (refusée au chargement, mais possible après une modification directe de la base) n'est jamais validée : elle reste `AVAILABLE` (ou `LOCKED`) et ses étapes dépendantes restent verrouillées, plutôt que d'être débloquées sans examen.
- Étape **LOCKED** : au moins une de ses étapes prérequises (graphe ci-dessous) n'est pas validée.
- Étape **IN_PROGRESS** : au moins un de ses cours est commencé ou validé.
- Étape **AVAILABLE** : sinon.
- Cours : `VALIDATED` ou `IN_PROGRESS` selon sa progression, sinon `LOCKED` si son étape est verrouillée, `AVAILABLE` sinon.
- Prérequis manquants (`missingPrerequisites`, étapes LOCKED uniquement) : pour chaque étape prérequise non validée, ses cours non validés (ou, si elle n'a aucun cours, une entrée « étape sans cours » `emptyStep: true`, `courseId` null) et, si elle est elle-même verrouillée, ses propres prérequis manquants ; sans doublon, dans l'ordre du parcours. Jamais vide pour une étape verrouillée, vide pour une étape non verrouillée. L'interface affiche « <étape> has no course yet » pour une étape vide, et l'étape vide elle-même indique « No course in this step yet ».
- `prerequisites` : étapes requises directement, avec `validated`.
- Contrôle d'accès : `CourseService.requireAccessible` (commun aux cours et aux examens) réutilise ce calcul sur la roadmap qui contient le cours (`RoadmapService.roadmapForCourse`, d'après `Course.roadmapId`) ; un cours `LOCKED` est refusé (403, liste des cours manquants dans le champ dédié `ApiError.missingPrerequisites`, `errors` restant réservé aux erreurs par champ). `GET /api/courses/{id}`, `POST /api/courses/{id}/start`, `GET|POST /api/courses/{id}/exam` et `ProgressService.validateByExam` l'appliquent. Un cours déjà commencé ou validé reste accessible même si son étape est redevenue verrouillée (par exemple après un ajout de cours dans la roadmap).
- Pourcentage global = cours validés / cours de la roadmap, arrondi à l'entier inférieur (100 % uniquement quand tout est validé). Une progression sur un cours supprimé est ignorée.

## Graphe de prérequis entre modules

Un module est une étape de la roadmap. Chaque étape déclare dans `roadmap/ai-engineer.json` le champ `prerequisites` (identifiants d'étapes) ; absent, il vaut l'étape précédente (parcours linéaire) ; `[]` signifie aucun prérequis. `PrerequisiteGraph` (pur) résout et valide ce graphe : un prérequis doit désigner une étape **antérieure** dans le fichier (pas d'étape inconnue, de doublon ni de cycle). L'ordre du fichier est donc un tri topologique, ce qui permet de calculer tous les statuts en un seul passage. Un graphe invalide fait échouer le chargement (`RoadmapSeeder`) avant toute écriture.

| Étape | Prérequis |
|---|---|
| `python` | aucun |
| `mathematics` | `python` |
| `machine-learning` | `python`, `mathematics` |
| `deep-learning` | `machine-learning`, `mathematics` |
| `llm` | `deep-learning` |
| `mlops` | `machine-learning` |

Déblocage à la réussite d'un examen : `ExamService.submit` (endpoint `POST /api/courses/{id}/exam`) charge une seule fois l'état de l'apprenant (`RoadmapService.learnerRoadmapForCourse` : progression + positionnement, 2 requêtes, structure en cache), vérifie l'accès (403/404), corrige (fonction pure `ExamService.grade`, seuil `PASS_THRESHOLD_PERCENT` = 75 %) puis, si l'examen est réussi, appelle `ProgressService.validateByExam(userId, instantané, courseId)` : une écriture atomique (`VALIDATED`, source `LEARNING` ; s'il était validé par positionnement, il l'est désormais par l'examen et le reste au repassage du questionnaire), et l'état « après » est calculé en mémoire (`LearnerRoadmap.withCourseValidated`, même fonction `build`) pour renvoyer `CourseValidation {courseId, stepId, stepValidated, unlockedSteps}` : 3 opérations MongoDB au total (vérifié par `ExamValidationQueriesIntegrationTest`). Les statuts étant recalculés à chaque lecture, le déblocage est immédiat, sans autre écriture.

Examens : un fichier `backend/src/main/resources/exams/<courseId>.json` par cours (`{courseId, questions[{id, prompt, options[{id,label}], correctOptionId, explanation}]}`, 3 à 10 questions ; 4 par cours actuellement), lu et validé au démarrage par `ExamCatalog` (`EXAM_PATTERN`) ; un fichier invalide fait échouer le démarrage. Un test vérifie que chaque cours de la roadmap a un examen rédigé en anglais. Les bonnes réponses ne sont jamais envoyées avant la correction ; les tentatives ne sont pas conservées.

Concurrence sans transaction : début de cours (insertion seule) et validation (upsert conditionnel) sont chacun une opération atomique sur un seul document, protégée par l'index unique `uk_progress_user_course` ; leur ordre est indifférent (une validation n'est jamais rétrogradée par un début de cours). Le contrôle d'accès lit l'état juste avant l'écriture : comme une validation par examen n'est jamais retirée, seul un nouveau positionnement simultané (qui peut retirer des validations par positionnement) pourrait rendre le cours verrouillé entre la lecture et l'écriture ; l'examen ayant été réussi, la validation est alors conservée (choix assumé, documenté). Tests : `ExamValidationQueriesIntegrationTest` (mémoire) et `ExamValidationConcurrencyRealMongoIntegrationTest` (vrai MongoDB, CI).

Collection `steps` : champ supplémentaire `prerequisites` (tableau de slugs d'étapes, absent = étape précédente).

## Positionnement

Banque de questions (`PlacementDefinition`) : une question d'objectif (non notée) puis, par thème (Python, maths, ML, deep learning), des questions de connaissance à choix unique ; chaque thème est rattaché à un module (`stepId`). Contraintes vérifiées au démarrage : au moins 5 questions par thème (`MIN_KNOWLEDGE_PER_DOMAIN`, déduit du seuil : plus petit nombre de questions qui tolère une erreur à 80 %), 10 à 21 questions au total (objectif + 4 thèmes × 5), durée estimée < 10 minutes, un thème par module, `levels` = nombre de thèmes + 1. Le questionnaire livré compte 21 questions (environ 7 minutes).

Règles (`PlacementRules`, fonctions pures), pour chaque thème : score = bonnes réponses / questions du thème (« I don't know » compte comme faux).

- `MASTERED` : score ≥ 80 % (`MASTERY_THRESHOLD_PERCENT`, comparaison exacte en entiers `correct × 100 ≥ 80 × total`, sans arrondi) ; tous les cours du module du thème sont validés par positionnement. Avec 5 questions par thème, 4/5 suffit : une erreur (ou un « I don't know ») est tolérée.
- `NONE` : sinon ; rien n'est validé.
- Niveau de départ = nombre de thèmes `MASTERED` consécutifs depuis le premier (Beginner, Python programmer, Quantitative programmer, Machine learning practitioner, Deep learning practitioner). Un thème maîtrisé après un thème non maîtrisé valide quand même son module.
- Point de départ = premier cours non validé de la première étape non validée, après application.

Application (`PlacementService.submit`) : réponses validées avant toute écriture (400 sinon) ; calcul des cours retenus (sauf ceux déjà validés par examen) et du point de départ (`RoadmapService.roadmapFor(userId, roadmapId, cours)`, roadmap simulée) ; puis **une seule écriture** : le document `placement_results` de l'apprenant est remplacé. La roadmap (`RoadmapService.effectiveProgress`, fonction pure) combine la progression d'apprentissage (`course_progress`) et les cours de ce document : un cours listé et non validé par examen est `VALIDATED` et signalé par `validatedByPlacement`. Il compte comme validé pour le déblocage et la progression, et reste accessible. Refaire le questionnaire remplace le document : les anciennes validations par positionnement disparaissent et le statut d'apprentissage (cours commencé, par exemple) réapparaît.

Atomicité sans transaction : MongoDB est utilisé sans replica set (serveur autonome, 4.4 ou 7), donc sans transaction multi-documents. L'écriture d'un document étant atomique, un positionnement est appliqué entièrement ou pas du tout : en cas d'erreur, le résultat et les validations précédents restent intacts (testé par `PlacementAtomicityIntegrationTest`, qui simule l'échec de l'enregistrement et vérifie qu'un passage, y compris un nouveau passage qui annule et remplace les validations précédentes, ne fait qu'une écriture et n'écrit jamais dans `course_progress`).

Envois simultanés : deux envois du questionnaire par le même apprenant ne touchent pas `course_progress` (pas de conflit sur l'index unique utilisateur + cours) ; ils remplacent le même document `placement_results` (même `_id` : apprenant et roadmap). Si deux premiers envois se heurtent sur `_id` (`DuplicateKeyException`), l'écriture est refaite une fois (`PlacementService.saveConcurrently`, également pour `placement_skips`) : le dernier envoi l'emporte en entier. En dernier recours, toute `DuplicateKeyException` non traitée renvoie 409 `Concurrent update, please retry.` au lieu d'une erreur 500. Testé par `PlacementConcurrencyIntegrationTest` (base en mémoire) et `PlacementConcurrencyRealMongoIntegrationTest` (vrai MongoDB, CI).

Dépendances entre packages : aucun cycle (vérifié par `PackageDependenciesTest`, qui lit les sources). `roadmap` ne dépend ni de `placement`, ni de `progress`, ni de `exam` : `RoadmapService` lit l'état de l'apprenant par trois interfaces définies dans `roadmap` et implémentées ailleurs : `LearnerPlacements` (positionnement : `placement/PlacementRoadmapState`), `LearnerProgress` (statuts d'apprentissage : `progress/ProgressRoadmapState`) et `LearnerReviews` (révisions dues : `exam/ExamReviews`). L'énumération `ProgressStatus` (`STARTED`, `VALIDATED`) est dans `roadmap`. `course` ne dépend pas de `progress` : `POST /api/courses/{id}/start` est servi par `progress/ProgressController`. Sens des dépendances : `exam` -> `progress` -> `course` -> `roadmap`.

Performance : la structure des roadmaps (roadmap, étapes, cours) ne change qu'au chargement ; `RoadmapCatalog` la garde en mémoire (avec l'index cours → roadmap) et la vide à chaque chargement (`RoadmapSeeder.load` et `CourseContentSeeder.load` appellent `evict()`). L'invalidation vaut pour toutes les instances du backend : `evict()` incrémente aussi une version partagée stockée en base (collection `structure_versions`, document `{_id: "roadmaps", version, changedAt}`, `StructureVersions` / `MongoStructureVersions`, un `findAndModify` atomique) ; chaque instance relit cette version au plus une fois par `ROADMAP_CACHE_CHECK_INTERVAL` (10 s, une lecture par clé primaire) et vide son cache si elle a changé. Une modification faite directement en base est prise en compte de la même façon si l'administrateur incrémente la version (`db.structure_versions.updateOne({_id: "roadmaps"}, {$inc: {version: 1}}, {upsert: true})`), sinon au plus tard après `ROADMAP_CACHE_TTL` (5 min, filet de sécurité). Si la version ne peut pas être lue, le cache est conservé et la lecture retentée à l'intervalle suivant. `GET /api/roadmap` ne lit donc à chaque appel que l'état de l'apprenant (progression, positionnement, « Skip »), et le contrôle d'accès d'un cours (`GET /api/courses/{id}`, démarrage, examen) seulement sa progression et son résultat de positionnement (2 requêtes, vérifié par `CourseAccessQueriesIntegrationTest`), quel que soit le nombre de cours ; un cache vide coûte 3 requêtes indexées de plus. Chaque instance du backend a son propre cache, synchronisé par la version partagée ; le critère « tableau de bord en moins de 2 secondes avec 100 modules » est vérifié à trois niveaux : (1) indicatif, sur la base en mémoire (`RoadmapIntegrationTest`) et dans jsdom avec des réponses simulées (`RoadmapView.test.js`) ; (2) sur un vrai serveur HTTP et un vrai MongoDB (`RealDeploymentPerformanceIntegrationTest`, Testcontainers, CI : connexion puis roadmap de 100 modules, cache vide) ; (3) dans un vrai navigateur (Chromium, Playwright, `e2e/tests/dashboard.spec.mjs`) sur la pile Docker complète (Nginx HTTPS, backend, MongoDB 7) avec une roadmap de 100 modules (job CI `e2e`).

Affichage côté interface : `components/statuses.js` regroupe les fonctions pures du calcul d'affichage (libellé et classe CSS de chaque statut, statut inconnu affiché comme verrouillé, badge « Validated by placement », module cliquable sauf s'il est verrouillé, formatage des durées `45 min` / `1 h 30 min`, durée totale et restante d'une étape) ; elles sont testées par `tests/statuses.test.js`.

## Sécurité et authentification

- Mots de passe hachés avec BCrypt (`BCryptPasswordEncoder`, coût 10).
- Règle de mot de passe : 12 à 72 caractères, au moins une lettre et un chiffre ; vérifiée côté client et côté serveur (`PasswordPolicy`). Les comptes créés avec une règle plus faible (10 ou 11 caractères) sont repérés à la connexion (le mot de passe en clair n'est connu qu'à ce moment, le hash BCrypt ne révèle pas sa longueur) : identifiants corrects mais mot de passe non conforme => 403 `PasswordChangeRequiredException`, sans session. `POST /api/auth/change-password` (public, mêmes contrôles que la connexion : blocage, 401 générique, email confirmé) enregistre le nouveau mot de passe (`User.passwordChangedAt`), ferme toutes les sessions existantes (`SessionService.revokeAll`) et ouvre une session démarrant juste après cette révocation. Sessions ouvertes avant ce contrôle : le compte porte `passwordPolicyVersion`, la version de la règle que son mot de passe respecte, constatée sur le mot de passe en clair (inscription, changement, connexion réussie avec un mot de passe conforme). La migration journalisée `004-revoke-sessions-of-unchecked-passwords` a fermé une fois (`revokeAll`) toutes les sessions des comptes dont la conformité n'avait jamais été constatée : leurs titulaires se reconnectent, et un mot de passe court est alors refusé jusqu'à son changement. Si la règle se durcit, incrémenter `PasswordPolicy.VERSION` et ajouter une migration du même type.
- Unicité de l'email garantie par l'index unique MongoDB (y compris en cas d'inscriptions simultanées) ; contrôle préalable pour un message explicite.
- Vérification de l'email : l'inscription crée un compte inactif sans ouvrir de session et envoie un lien `<APP_PUBLIC_URL>verify-email?token=…`. Le jeton (32 octets aléatoires `SecureRandom`, Base64 URL) n'est stocké que sous forme de SHA-256, est à usage unique, expire après 24 h et est remplacé à chaque renvoi. `POST /api/auth/verify-email` le consomme, marque l'email confirmé et ouvre la session. La connexion d'un compte non confirmé est refusée (403) **après** vérification du mot de passe : sans le bon mot de passe, la réponse reste le 401 générique. Le renvoi (`POST /api/auth/resend-verification`) répond toujours 202, que le compte existe ou non. Un échec SMTP n'annule pas l'inscription (`verificationEmailSent: false`, renvoi possible). L'envoi est synchrone (délai maximal `MAIL_TIMEOUT`). Le client SMTP est construit par `MailConfig` (pas l'auto-configuration `spring.mail`) : un serveur d'envoi indisponible ne rend pas l'application « DOWN » dans `/api/health`.
- Lien de vérification : avec `APP_PUBLIC_URL` absolue, l'hôte du lien est fixe ; avec un chemin, il est déduit de la requête (en-têtes `Host` / `X-Forwarded-*`), d'où la recommandation d'une URL absolue en production.
- Connexion (`POST /api/auth/login`) : email normalisé, mot de passe comparé au hash BCrypt. Email inconnu et mot de passe faux donnent la même réponse 401 ; un hash factice est vérifié quand l'email est inconnu pour éviter de révéler l'existence d'un compte par le temps de réponse.
- Session par JWT en cookie HttpOnly : après inscription ou connexion, l'API pose le cookie `LEARNAI_SESSION` contenant un JWT signé HS256 (sujet = id utilisateur, `sid` = identifiant de session aléatoire, validité 7 jours par défaut, `JWT_TTL`). Le cookie est `HttpOnly` (un script injecté ne peut pas voler le jeton), `SameSite=Strict` et `Secure` en HTTPS. Le navigateur l'envoie seul à chaque appel (`fetch` avec `credentials: 'same-origin'`) ; l'en-tête `Authorization` n'est plus utilisé.
- Protection CSRF : jeton « double submit » signé et lié à la session (`auth/SessionBoundCsrfTokens`, dépôt de jetons de Spring Security qui délègue l'écriture du cookie à `CookieCsrfTokenRepository`) : valeur `aléa.HMAC(clé dérivée du secret JWT, sid|aléa)` (`anonymous` sans session valide). Un jeton dont la signature ne correspond pas à la session courante est traité comme absent (nouveau cookie dans la réponse, requête refusée puis rejouée par le front) : un cookie écrit par un sous-domaine compromis ne vaut rien. `AuthController` pose un jeton lié à la nouvelle session à chaque ouverture de session (`rotate`). Jeton exigé sur toute requête POST/PUT/PATCH/DELETE, en plus du cookie de session `SameSite=Strict` (que de vieux navigateurs ignorent) et des corps JSON. Le cookie `XSRF-TOKEN` (lisible par JavaScript, `SameSite=Strict`, même chemin et `Secure` que la session) est posé dès la première réponse de l'API (jeton chargé à chaque requête) ou par `GET /api/auth/csrf` ; le client API (`services/api.js`) recopie sa valeur dans l'en-tête `X-XSRF-TOKEN`, le demande s'il manque, et rejoue une fois une requête refusée (403 + `X-CSRF-Rejected`). Un autre site ne peut ni lire le cookie ni poser l'en-tête. Refus : 403 JSON (`config/JsonAccessDeniedHandler`). Tests backend : le MockMvc auto-configuré joint un jeton valide (`support/CsrfMockMvc`) ; le contrôle est vérifié par `CsrfProtectionIntegrationTest` (contexte dédié).
- Expiration glissante (7 jours d'inactivité) : le filtre `JwtAuthenticationFilter` repose le cookie avec un nouveau jeton de la même session dès que le jeton présenté a plus de `JWT_RENEW_AFTER` (1 h) d'ancienneté, et indique la nouvelle échéance dans l'en-tête `X-Session-Expires`, que le client API transmet au store d'authentification. Sans requête pendant 7 jours, le jeton expire. La précision de l'inactivité est donc de 1 h.
- Durée maximale absolue (30 jours, `JWT_MAX_SESSION_AGE`) : le jeton porte le début de la session (claim `sat`), conservé par les renouvellements ; l'expiration d'un jeton est plafonnée à `sat + 30 jours` et `JwtService.parse` refuse toute session plus ancienne (même si la limite a été réduite après l'émission). Un jeton sans `sat` (émis avant cette règle) prend `iat` comme début.
- Déconnexion (`POST /api/auth/logout`) : le `sid` de la session est inscrit dans `revoked_sessions` jusqu'à l'expiration maximale de ses jetons, et le cookie est effacé. Le filtre refuse ensuite tout jeton de cette session (même copié ou renouvelé) ; les autres appareils restent connectés. Déconnexion de tous les appareils (`POST /api/auth/logout-all`, bouton du profil) : un document `_id = user:<userId>` avec `revokedBefore = maintenant` (conservé 30 jours, durée maximale d'une session) fait refuser toutes les sessions de l'utilisateur ouvertes avant cet instant, y compris un jeton volé et ses renouvellements. Le filtre ne consulte plus cette collection à chaque requête : `SessionService` garde en mémoire, pendant `SESSION_REVOCATION_CACHE_TTL` (30 s, `PT0S` = désactivé), l'état des clés `sid` et `user:<userId>` déjà lues (une lecture par clés primaires au plus par TTL et par session). Les révocations faites par l'instance mettent son cache à jour immédiatement (une lecture plus ancienne ne peut pas les écraser). Plusieurs instances : chaque révocation incrémente ensuite le compteur partagé `session_revocation_versions` (`auth/RevocationVersions`, `MongoRevocationVersions`, `findAndModify` upsert) ; chaque instance le relit au plus une fois par `SESSION_REVOCATION_CHECK_INTERVAL` (1 s) et vide son cache s'il a changé ou s'il est illisible : une révocation faite ailleurs est vue en 1 s au plus (une petite lecture par seconde et par instance au lieu d'une par requête).
- Clé de signature des JWT (`JwtSecrets`) : `JWT_SECRET`, sinon fichier `JWT_SECRET_FILE` (généré aléatoirement au premier démarrage puis réutilisé), sinon refus de démarrer si `JWT_SECRET_REQUIRED=true` (valeur fixée dans l'image Docker) ; la clé aléatoire éphémère n'existe plus qu'en développement et en test.
- Preuve de travail à l'inscription (`RegistrationChallengeService`, « captcha » sans service tiers ni cookie) : `GET /api/auth/register-challenge` renvoie un défi signé HMAC (clé dérivée du secret JWT, donc valable sur toutes les instances, sans état) portant son expiration (10 min) et sa difficulté ; le navigateur (`src/proofOfWork.js`, SHA-256 en JavaScript pur, rend la main au navigateur régulièrement) cherche un nonce donnant `REGISTER_POW_DIFFICULTY` (17) bits à zéro en tête de SHA-256(`défi:nonce`). Le backend vérifie signature, expiration, difficulté (un défi émis avant une hausse est refusé) et empreinte, puis consomme le défi (collection `registration_challenges`, `_id` = aléa, index TTL : usage unique). Chaque compte coûte ainsi environ 2^17 calculs, même quand la création est répartie sur de nombreuses IP.
- Limitation des inscriptions (`RegistrationRateLimiter`) : au plus `REGISTER_MAX_ATTEMPTS` (10) appels à `POST /api/auth/register` par adresse IP cliente et par fenêtre fixe `REGISTER_RATE_WINDOW` (1 h), qu'ils réussissent ou non : les inscriptions avec un email existant comptent aussi, ce qui limite les avis envoyés à son titulaire et la création en masse. Il n'y a pas d'énumération possible : un email existant reçoit la même réponse 201 qu'une création (`AuthService.register`), seul son titulaire est prévenu par email (`EmailVerificationService.notifyExistingAccount`). Compteur dans la collection `registration_attempts` (`_id` = IP, `count`, `expiresAt` + index TTL), incrément atomique `findAndModify` avec upsert, partagé entre instances. Au-delà : 429 + `Retry-After`. L'adresse cliente vient de `X-Forwarded-For`, que Nginx **écrase** avec `$remote_addr` (un client ne peut pas la forger). Derrière un proxy amont déclaré dans `TRUSTED_PROXIES` (environnement de test : plages privées, le conteneur web n'étant joignable que par ce proxy), Nginx calcule `$remote_addr` à partir du `X-Forwarded-For` de ce proxy (`set_real_ip_from`, `real_ip_recursive on`) : chaque visiteur a sa propre limite, la même partout (10).
- Blocage après échecs (`LoginAttemptService`), sans permettre de bloquer le compte d'autrui : 5 échecs consécutifs (`LOGIN_MAX_ATTEMPTS`) pour un email **depuis une adresse IP** bloquent ce couple 15 minutes (`LOGIN_LOCK_DURATION`), réponse 429 ; le titulaire n'est pas gêné depuis une autre adresse. En plus, 20 échecs (`LOGIN_IP_MAX_FAILURES`) d'une même adresse, tous emails confondus, dans une fenêtre fixe de 15 minutes (`LOGIN_IP_WINDOW`) bloquent l'adresse 15 minutes (essai d'une liste de comptes). Incréments atomiques (`findAndModify`), une seule lecture pour vérifier les deux blocages. Pendant un blocage, le mot de passe n'est pas vérifié. Les emails inconnus sont traités à l'identique, pour ne pas révéler l'existence d'un compte. La confirmation de l'email lève tous les blocages du compte. Attaque répartie : 20 échecs (`LOGIN_ACCOUNT_MAX_FAILURES`) sur un compte, toutes adresses confondues, dans une fenêtre de 15 minutes (`LOGIN_ACCOUNT_WINDOW`) bloquent le compte 15 minutes pour les appareils inconnus. Appareil de confiance (`auth/TrustedDevices`, cookie HttpOnly `LEARNAI_DEVICE` = `idAppareil.émisÀ.HMAC(email|idAppareil|émisÀ)` posé à chaque ouverture de session, 90 jours) : seul son compteur propre (`dev|<id>|<email>`, 5 échecs consécutifs) s'applique, ni le blocage d'IP (proxy DevPilot, NAT d'entreprise) ni celui du compte ; ses échecs n'alimentent pas les compteurs partagés. Pas de captcha.
- Toutes les routes API exigent la session, sauf l'inscription, la vérification d'email et son renvoi, la connexion, la déconnexion, les images des cours (`/api/courses/assets/**`) et les sondes de santé (`/api/health`, `/actuator/health`) ; sinon 401 JSON. Les réponses de l'API sont marquées `no-store` (en-têtes par défaut de Spring Security), comme la page `index.html` servie par Nginx, pour qu'aucune page protégée ne soit restaurée depuis le cache après déconnexion.
- Côté interface, le store ne garde que l'utilisateur et l'échéance (`expiresAt`) ; une échéance dépassée est traitée comme une déconnexion. Les gardes du routeur (`requiresAuth`) s'appliquent à chaque navigation, y compris le retour arrière : après déconnexion, toute page protégée renvoie vers `/login` sans requête à l'API. Toute réponse 401 d'une route protégée (session révoquée, expirée ou jeton refusé, par exemple après un changement de clé de signature) est interceptée par le client API (`api.onUnauthorized`, enregistré par le routeur) : la session locale est fermée, les données de la roadmap effacées et l'apprenant renvoyé vers `/login` (avec `redirect` vers la page courante). Les 401 des routes `auth/*` (identifiants invalides) ne sont pas concernés. Synchronisation entre onglets : le routeur écoute l'événement `storage` du navigateur sur la clé `learnai.session` (`auth.syncFromStorage`) : une déconnexion (simple ou de tous les appareils) faite dans un onglet ferme aussitôt la session des autres onglets (données effacées, page protégée remplacée par `/login`), sans attendre leur prochaine requête ; une connexion faite ailleurs fait quitter la page de connexion, un changement d'utilisateur ramène à la roadmap.
- Après connexion, l'apprenant arrive sur son tableau de bord (`/roadmap`) : une seule requête de connexion (BCrypt, environ 0,1 s) puis le chargement de la roadmap ; des tests backend et Vitest (indicatifs, base en mémoire et réseau simulé), un test sur vrai MongoDB et vrai HTTP, et un test navigateur de bout en bout (CI) vérifient un délai inférieur à 2 secondes. Le paramètre `redirect` n'est suivi que s'il désigne un chemin interne (pas de redirection ouverte).

## Choix techniques

- **Interface en une seule langue (anglais), entièrement traduisible** : tout texte visible du front (gabarits `.vue`, libellés de `components/statuses.js`, messages de validation et d'erreur produits par le client) passe par `src/i18n.js` (`t(clé, paramètres)`, `tn(clé, nombre)` pour les pluriels `.one`/`.other`, catalogue `en`, sans dépendance, clés hiérarchiques par écran). Ajouter une langue revient à ajouter un catalogue aux mêmes clés. `tests/i18n.test.js` analyse chaque gabarit (`@vue/compiler-sfc`) et refuse tout texte en dur (nœud texte ou attribut `placeholder`/`title`/`aria-label`/`alt`/`label`), toute clé utilisée absente du catalogue et toute clé inutilisée. Les messages de l'API sont en anglais.
- **Contenu des cours en Markdown versionné** : un fichier par cours dans le dépôt (les 25 cours de la roadmap sont rédigés ; un test vérifie qu'aucun n'en manque), relu et validé (taille des sections) à chaque démarrage, puis stocké dans MongoDB. Langue : un test (`EnglishText`) contrôle la prose de chaque cours, de chaque examen et les textes de la roadmap (hors code et formules) : aucune lettre accentuée, aucun mot-outil français, espagnol, italien, portugais ou allemand, au moins 15 % de mots-outils anglais, et des fautes fréquentes d'anglais (faute d'orthographe connue, mot répété, article « a/an » incohérent, mélange d'orthographes britannique et américaine). Un mot légitime signalé à tort se déclare par cours dans `english-exceptions.properties` (ressource de test). Cette heuristique complète la relecture éditoriale, tracée dans un registre vérifié par les tests (`05-redaction-des-cours.md`). Le serveur renvoie le Markdown brut ; le rendu (code coloré, KaTeX) est fait dans le navigateur, et la page de cours est chargée à la demande pour ne pas alourdir le premier affichage.
- **Ancrage de l'information** : sections courtes (5 minutes au plus), encadrés « Remember » / moyens mnémotechniques et « Key takeaways » en fin de section, rappel des points clés à la fin du cours.

- **Préfixe d'URL** : l'interface est construite avec `BASE_HREF` (base Vite et historique du routeur) et appelle l'API relativement à ce préfixe, ce qui permet de la servir sous un sous-chemin.
- **Tests** : Vitest + Vue Test Utils pour l'interface ; tests d'intégration `@SpringBootTest` + MockMvc pour l'API, sur un serveur MongoDB en mémoire (mongo-java-server) afin de ne dépendre ni de Docker ni d'un service externe. mongo-java-server n'étant qu'une simulation (pas d'index TTL actif, concurrence et commandes serveur différentes), `RealMongoIntegrationTest` rejoue sur un vrai MongoDB (Testcontainers, `mongo:7` par défaut, 4.4 aussi en CI) les points sensibles : index uniques et TTL, index composés `ix_steps_roadmap_order` / `ix_courses_roadmap_step_order` effectivement utilisés par les requêtes de la roadmap (plan d'exécution `IXSCAN`), cycle inscription → vérification → roadmap → déconnexion (révocation), santé, atomicité du compteur d'inscriptions sous concurrence ; `PlacementConcurrencyRealMongoIntegrationTest` (envois simultanés du questionnaire) et `RealDeploymentPerformanceIntegrationTest` (délai réel connexion + roadmap de 100 modules) complètent ce jeu. Ils s'exécutent sur un `mongod` externe (`LEARNAI_TEST_MONGO=hôte:port`) ou, à défaut, via Testcontainers ; ils sont ignorés sans l'un ni l'autre (`devpilot-verify.sh` par défaut). `scripts/real-mongo-tests.sh` les lance sans Docker contre un MongoDB 4.4 local téléchargé (vérifié par SHA-256) : c'est ainsi qu'ils sont exécutés en local et sur MongoDB 4.4 en CI (MongoDB 7 en CI via Testcontainers). `SessionRevocationRealMongoIntegrationTest` vérifie sur ce vrai serveur la déconnexion de tous les appareils : document `user:<id>` de `revoked_sessions` en date BSON couverte par l'index TTL, gardé pendant la durée maximale d'une session, et purge effective par le serveur d'un document expiré (moniteur TTL accéléré par `setParameter ttlMonitorSleepSecs`). Le test navigateur `e2e/` (Playwright, Chromium) s'exécute en local sans Docker (`scripts/e2e.sh`, `E2E=1 ./devpilot-verify.sh`) et en CI sur la pile Docker complète ; il simule un client distant (latence, débit) et retient la médiane de plusieurs mesures à froid.
- **TLS terminé par Nginx** en recette (TLS 1.2 et 1.3) : le backend reçoit `X-Forwarded-Proto: https` et pose un cookie de session `Secure`. Le même conteneur sait fonctionner en HTTP simple (`TLS_ENABLED=false`) lorsqu'un proxy amont assure déjà HTTPS (et HSTS).
- **Certificat** : autosigné par défaut (aucune autorité publique ne délivre de certificat pour `localhost`) ; vrai certificat obtenu et renouvelé automatiquement par le service `acme` (certbot, Let's Encrypt, défi HTTP-01) dès qu'un domaine public est configuré, ou copié manuellement. Dans les deux cas le conteneur web le prend en compte sans redémarrage (surveillance + `nginx -t` + rechargement). Pas de transaction entre les deux conteneurs : le crochet remplace la clé puis le certificat (chacun par `mv` atomique) et la surveillance ne recharge qu'une paire acceptée par `nginx -t`.
- **HSTS conditionnel** (`TLS_HSTS=auto`) : l'en-tête n'est envoyé que si `openssl verify` reconnaît le certificat avec les autorités du conteneur. Avec l'autosigné, HSTS empêcherait d'accepter l'avertissement du navigateur. L'en-tête est inclus au niveau du serveur **et** dans chaque `location` qui définit ses propres `add_header` (sinon Nginx ne l'hérite pas). Pas de `includeSubDomains` ni de `preload` (portée limitée au nom de la recette).
- **Tests de la configuration de déploiement** (`deploy-tests/`, runner `node:test`, seule dépendance : le parseur `yaml`) : les fichiers compose sont parsés puis interpolés comme le fait `docker compose config` (`lib/compose.mjs` : `${VAR:-défaut}`, `${VAR-défaut}`…), ce qui permet de vérifier les valeurs effectives (ports, secret JWT sur volume quand `JWT_SECRET` est vide) ; la configuration Nginx est analysée en arbre (`lib/nginx.mjs` : blocs, chaînes, includes résolus, contexte et arité de chaque directive), ce qui permet par exemple de vérifier que chaque `location` porte HSTS ; scripts de démarrage, surveillance et `acme` exécutés réellement (`nginx` et `certbot` simulés, vrais certificats `openssl`) ; cohérence du test navigateur `e2e/`. La validation de référence reste dans la CI (`scripts/docker-smoke-test.sh`) : `docker compose config` (profil `acme` compris), `nginx -t` dans les conteneurs web, absence de HSTS avec le certificat autosigné, construction de l'image `acme`.
- **MongoDB** : cible `mongo:7` (testée en CI) ; `mongo:4.4`, plus maintenu, reste l'image par défaut uniquement pour les machines sans AVX (MongoDB 5 et plus l'exigent), choisie automatiquement par `scripts/deploy.sh` (`scripts/mongo-image.sh` : `mongo:7` si le processeur a AVX), `MONGO_IMAGE` restant prioritaire ; `scripts/mongo-upgrade.sh` fait passer un volume existant de 4.4 à 7.0 version par version (5.0, 6.0, 7.0), seule voie admise par MongoDB. `MongoVersionCheck` journalise un avertissement au démarrage si la version est antérieure à 7. Le driver Java utilisé supporte les deux versions.
