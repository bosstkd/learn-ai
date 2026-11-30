# Architecture

## Composants

| Composant | Technologie | Rôle |
|---|---|---|
| Interface | Vue.js 3, Vite, vue-router, Pinia | Application monopage (pages, validation côté client, session) |
| Serveur web | Nginx | Sert l'interface, relaie `/api/` vers le backend |
| Backend | Spring Boot 3.5, Java 17 | API REST, validation Bean Validation, sécurité |
| Base de données | MongoDB | Stockage des comptes, de la roadmap et de la progression |

Flux : navigateur → Nginx (`web`) → `/api/*` → Spring Boot (`backend`) → MongoDB (`mongo`).

## Organisation du code

- `backend/src/main/java/com/learnai/`
  - `user/` : document `User` et `UserRepository`.
  - `auth/` : `AuthController`, `AuthService`, DTO (`RegisterRequest`, `LoginRequest`, `AuthResponse`), exceptions métier, `JwtService`, `PasswordPolicy`.
  - `config/` : `SecurityConfig` (chaîne de sécurité stateless, encodeur BCrypt), `JwtAuthenticationFilter` (lit le jeton Bearer), `JsonAuthenticationEntryPoint` (réponse 401 JSON).
  - `roadmap/` : documents `Roadmap`, `Step`, `Course` et leurs dépôts, `RoadmapService` (calcul des statuts et de la progression), `RoadmapController` (`GET /api/roadmap`), `RoadmapSeeder` (script d'initialisation lancé au démarrage) ; données de base dans `src/main/resources/roadmap/ai-engineer.json`.
  - `course/` : `CourseController` (`GET /api/courses/{id}`), `CourseService` (contrôle d'accès : 403 si le cours est verrouillé, 404 s'il est inconnu ; le contenu n'est lu qu'après ce contrôle), `CourseResponse`, exceptions `CourseLockedException` / `CourseNotFoundException`, document `CourseContent` (sections `CourseSection`) et son dépôt, `CourseMarkdown` (découpage en sections, comptage des mots, limite de 800 mots), `CourseContentSeeder` (chargement des fichiers `src/main/resources/courses/*.md` au démarrage).
  - `config/CourseAssetsConfig` : sert les images des cours (`src/main/resources/courses/assets/`) sous `/api/courses/assets/`.
  - `progress/` : document `CourseProgress` (progression d'un apprenant sur un cours, avec son origine `ProgressSource` : `LEARNING` ou `PLACEMENT`) et son dépôt.
  - `placement/` : questionnaire de positionnement. `PlacementDefinition` (modèle du fichier `src/main/resources/placement/ai-engineer.json`, validé au démarrage par `PlacementQuestionnaire`), `PlacementRules` (règles d'attribution, fonctions pures), `PlacementService` (application des validations par positionnement, résultat, point de départ), `PlacementController` (`/api/placement`), document `PlacementResult`.
  - `web/` : `ApiExceptionHandler` et format d'erreur commun `ApiError`.
- `frontend/src/`
  - `views/` : `LoginView` (connexion), `RegisterView` (inscription), `RoadmapView` (roadmap : progression globale et parcours d'étapes), `PlacementView` (questionnaire de positionnement : introduction, une question par écran avec barre de progression, résultat), `ProfileView` (profil : email, dernier positionnement, lien pour le refaire), `CourseView` (page de cours : en-tête avec durée estimée, sommaire, section courante, boutons précédent/suivant ; section dans l'URL `?section=n` ; chargée à la demande).
  - `markdown.js` : rendu Markdown (markdown-it, HTML brut échappé) avec coloration syntaxique (highlight.js, langages python, bash, json, javascript, yaml) et formules KaTeX ; les chemins d'images relatifs sont résolus vers `api/courses/` ; `components/MarkdownContent.vue` affiche ce rendu.
  - `components/` : `PlacementResult` (affichage d'un résultat de positionnement), `RoadmapStep` (une étape du parcours avec ses cours et statuts, titres des cours non verrouillés en lien vers leur page ; un clic sur une étape verrouillée affiche ses prérequis manquants), `statuses.js` (calcul d'affichage des statuts et des durées).
  - `stores/roadmap.js` : store Pinia de la roadmap (`load()` recharge depuis l'API ; à appeler après chaque cours validé).
  - `services/api.js` : appels HTTP ; `stores/auth.js` : store Pinia d'authentification (jeton, utilisateur, connexion, inscription, déconnexion), persisté dans le `localStorage` (clé `learnai.session`).
  - `validation.js` : règles de saisie identiques à celles du backend.
  - `router/` : routes et gardes de navigation (`requiresAuth` renvoie vers `/login?redirect=...`, `guestOnly` renvoie vers la roadmap).

## Données

Collection `users` :

| Champ | Type | Description |
|---|---|---|
| `_id` | ObjectId | Identifiant |
| `email` | string | Email normalisé (sans espaces, en minuscules), index unique `uk_users_email` |
| `passwordHash` | string | Hash BCrypt du mot de passe (le mot de passe en clair n'est jamais stocké) |
| `createdAt` | date | Date de création du compte |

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
| `durationMinutes` | int | Durée estimée |

Collection `course_contents` (contenu pédagogique, séparé de `courses` pour que le calcul de la roadmap ne charge pas le Markdown) :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Slug du cours |
| `sections` | tableau | Sections ordonnées : `order` (à partir de 1), `title`, `markdown` (corps sans le titre), `wordCount` (au plus 800), `readingMinutes` (mots / 200, arrondi au supérieur) |

Collection `course_progress` (index unique `uk_progress_user_course` sur `userId` + `courseId`) :

| Champ | Type | Description |
|---|---|---|
| `userId` | string | Apprenant |
| `courseId` | string | Cours (slug) |
| `status` | string | `STARTED` (commencé) ou `VALIDATED` (examen réussi ou validé par positionnement) |
| `source` | string | `LEARNING` (absent sur les anciens documents) ou `PLACEMENT` (validé par positionnement) |
| `statusBeforePlacement` | string | Statut antérieur d'un cours validé par positionnement (`STARTED`), rétabli si le questionnaire est refait |
| `updatedAt` | date | Dernière mise à jour |

Collection `placement_results` (un document par apprenant, remplacé à chaque passage) :

| Champ | Type | Description |
|---|---|---|
| `_id` | string | Identifiant de l'apprenant |
| `questionnaireId` | string | Questionnaire utilisé |
| `answers` | objet | Réponses : identifiant de question vers identifiant d'option |
| `goalId`, `levelId`, `levelTitle` | string | Objectif choisi, niveau attribué |
| `domains` | tableau | Par thème : `selfLevel`, `correctAnswers`, `knowledgeQuestions`, `mastery` (`NONE`, `PARTIAL`, `MASTERED`) |
| `placementCourses` | tableau | Cours validés par positionnement lors de ce passage (`id`, `title`) |
| `startingPoint` | objet | Premier cours à suivre après positionnement |
| `completedAt` | date | Date du passage |

## Statuts et progression

Calculés à chaque appel de `GET /api/roadmap`, pour l'utilisateur du jeton :

- Étape **VALIDATED** : tous ses cours sont validés.
- Étape **LOCKED** : au moins une de ses étapes prérequises (graphe ci-dessous) n'est pas validée.
- Étape **IN_PROGRESS** : au moins un de ses cours est commencé ou validé.
- Étape **AVAILABLE** : sinon.
- Cours : `VALIDATED` ou `IN_PROGRESS` selon sa progression, sinon `LOCKED` si son étape est verrouillée, `AVAILABLE` sinon.
- Prérequis manquants (`missingPrerequisites`, étapes LOCKED uniquement) : pour chaque étape prérequise non validée, ses cours non validés et, si elle est elle-même verrouillée, ses propres prérequis manquants ; sans doublon, dans l'ordre du parcours. Vide pour une étape non verrouillée.
- `prerequisites` : étapes requises directement, avec `validated`.
- Contrôle d'accès : `CourseService.requireAccessible` (commun aux cours et aux examens) réutilise ce calcul (`RoadmapService.roadmapFor`) ; un cours `LOCKED` est refusé (403). `GET /api/courses/{id}` et `ProgressService.validateByExam` l'appliquent. Un cours déjà commencé ou validé reste accessible même si son étape est redevenue verrouillée (par exemple après un ajout de cours dans la roadmap).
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

Déblocage à la réussite d'un examen : `ProgressService.validateByExam(userId, courseId)` vérifie l'accès au cours (403/404), marque le cours `VALIDATED` (source `LEARNING`, y compris s'il était validé par positionnement ; il n'est plus retiré au repassage du questionnaire), puis compare la roadmap avant/après et renvoie `CourseValidation {courseId, stepId, stepValidated, unlockedSteps}`. Les statuts étant recalculés à chaque lecture, le déblocage est immédiat, sans autre écriture. Ce point d'entrée n'est pas encore exposé par un endpoint : l'examen fera l'objet d'une story dédiée.

Collection `steps` : champ supplémentaire `prerequisites` (tableau de slugs d'étapes, absent = étape précédente).

## Positionnement

Règles (`PlacementRules`), pour chaque thème (programmation, maths, ML) : `self` = niveau déclaré de 0 à 3, `erreurs` = questions de connaissance ratées (sur 3).

- `MASTERED` : 0 erreur et `self >= 2`, ou 1 erreur et `self = 3` ; tous les cours de l'étape du thème sont validés par positionnement.
- `PARTIAL` : sinon, au plus 1 erreur et `self >= 1` ; seuls les `partialCourses` du thème sont validés.
- `NONE` : sinon.
- Niveau de départ = nombre de thèmes `MASTERED` consécutifs depuis le premier (Beginner, Python programmer, Quantitative programmer, Machine learning practitioner).
- Point de départ = premier cours non validé de la première étape non validée, après application.

Application (`PlacementService.submit`) : réponses validées avant toute écriture (400 sinon) ; annulation des validations par positionnement précédentes (document supprimé, ou statut antérieur rétabli) ; puis validation des cours retenus, sauf ceux déjà validés par examen. Un cours validé par positionnement compte comme validé pour le déblocage et la progression, et reste accessible ; la roadmap le signale par `validatedByPlacement`. MongoDB n'est pas utilisé en transaction : une erreur au milieu de l'application laisserait un état partiel, corrigé en refaisant le questionnaire.

Performance : la roadmap est chargée en cinq requêtes indexées (roadmap, étapes, cours, progression et résultat de positionnement de l'apprenant), indépendamment du nombre de cours ; un test d'intégration vérifie un temps de réponse inférieur à 2 secondes avec 100 cours (modules) ; un test Vitest vérifie de même l'affichage de 100 modules en moins de 2 secondes.

Affichage côté interface : `components/statuses.js` regroupe les fonctions pures du calcul d'affichage (libellé et classe CSS de chaque statut, statut inconnu affiché comme verrouillé, badge « Validated by placement », module cliquable sauf s'il est verrouillé, formatage des durées `45 min` / `1 h 30 min`, durée totale et restante d'une étape) ; elles sont testées par `tests/statuses.test.js`.

## Sécurité et authentification

- Mots de passe hachés avec BCrypt (`BCryptPasswordEncoder`, coût 10).
- Règle de mot de passe : 12 à 72 caractères, au moins une lettre et un chiffre ; vérifiée côté client et côté serveur.
- Unicité de l'email garantie par l'index unique MongoDB (y compris en cas d'inscriptions simultanées) ; contrôle préalable pour un message explicite.
- Connexion (`POST /api/auth/login`) : email normalisé, mot de passe comparé au hash BCrypt. Email inconnu et mot de passe faux donnent la même réponse 401 ; un hash factice est vérifié quand l'email est inconnu pour éviter de révéler l'existence d'un compte par le temps de réponse.
- Session stateless : après inscription ou connexion, l'API renvoie un jeton JWT signé HS256 (sujet = id utilisateur, validité 7 jours par défaut, `JWT_TTL`). L'interface le conserve dans le `localStorage` et l'envoie dans l'en-tête `Authorization: Bearer`.
- Expiration glissante (7 jours d'inactivité) : le filtre `JwtAuthenticationFilter` renvoie un nouveau jeton dans l'en-tête de réponse `X-Auth-Token` dès que le jeton présenté a plus de `JWT_RENEW_AFTER` (1 h) d'ancienneté. Le client API (`services/api.js`) le transmet au store d'authentification, qui remplace le jeton s'il correspond toujours à la session courante. Sans requête pendant 7 jours, le jeton expire. La précision de l'inactivité est donc de 1 h.
- Toutes les routes API exigent un jeton, sauf l'inscription, la connexion, les images des cours (`/api/courses/assets/**`) et `/actuator/health` ; sinon 401 JSON.
- Côté interface, un jeton expiré (date `exp` lue dans le jeton) est traité comme une déconnexion. La déconnexion supprime le jeton du navigateur et renvoie vers `/login` ; le jeton n'est pas révoqué côté serveur et reste techniquement valide jusqu'à son expiration.
- Après connexion, l'apprenant arrive sur son tableau de bord (`/roadmap`) : une seule requête de connexion (BCrypt, environ 0,1 s) puis le chargement de la roadmap ; des tests backend et Vitest vérifient un délai inférieur à 2 secondes. Le paramètre `redirect` n'est suivi que s'il désigne un chemin interne (pas de redirection ouverte).

## Choix techniques

- **Contenu des cours en Markdown versionné** : un fichier par cours dans le dépôt, relu et validé (taille des sections) à chaque démarrage, puis stocké dans MongoDB. Le serveur renvoie le Markdown brut ; le rendu (code coloré, KaTeX) est fait dans le navigateur, et la page de cours est chargée à la demande pour ne pas alourdir le premier affichage.
- **Ancrage de l'information** : sections courtes (5 minutes au plus), encadrés « Remember » / moyens mnémotechniques et « Key takeaways » en fin de section, rappel des points clés à la fin du cours.

- **Préfixe d'URL** : l'interface est construite avec `BASE_HREF` (base Vite et historique du routeur) et appelle l'API relativement à ce préfixe, ce qui permet de la servir sous un sous-chemin.
- **Tests** : Vitest + Vue Test Utils pour l'interface ; tests d'intégration `@SpringBootTest` + MockMvc pour l'API, sur un serveur MongoDB en mémoire (mongo-java-server) afin de ne dépendre ni de Docker ni d'un service externe.
- **MongoDB 4.4 en conteneur** : choisi par défaut car les versions 5 et plus exigent l'instruction CPU AVX ; remplaçable via `MONGO_IMAGE`.
