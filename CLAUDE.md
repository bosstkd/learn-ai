# CLAUDE.md — mémoire du projet « learn AI »

Application web pour apprendre à devenir AI engineer : roadmap, cours **en anglais**, mini-examen après chaque cours, techniques d'ancrage rapide. Interface en anglais ; documentation (docs/) en français.

## Architecture
- `backend/` : Spring Boot 3.5 (Java 17, Maven), MongoDB (Spring Data), Spring Security stateless + JWT (jjwt 0.13).
  - Package racine `com.learnai`, découpé par domaine : `user/` (document `User`, `UserRepository`), `auth/` (contrôleur, service, DTO records, `JwtService`, `PasswordPolicy`), `roadmap/` (documents `Roadmap`/`Step`/`Course`, `RoadmapService`, `RoadmapController`, `RoadmapSeeder`, DTO `RoadmapResponse`, enum `Status`), `progress/` (`CourseProgress {userId, courseId, status STARTED|VALIDATED}`, index unique user+course), `config/` (sécurité, filtre JWT, beans `PasswordEncoder` BCrypt et `Clock`), `web/` (`ApiExceptionHandler`, format d'erreur `ApiError {message, errors{champ: msg}}`).
  - Roadmap : ids = slugs stables (`ai-engineer`, `python`, `python-basics`…) ; `Course.roadmapId` dénormalisé. `GET /api/roadmap` (auth) = roadmap `RoadmapService.DEFAULT_ROADMAP_ID` + statuts (`LOCKED|AVAILABLE|IN_PROGRESS|VALIDATED`) + `progress {validatedCourses,totalCourses,percent}` (floor). Calcul pur dans `RoadmapService.build` (étape verrouillée si la précédente n'est pas VALIDATED ; `StepView.missingPrerequisites` = cours non validés de l'étape précédente + ses propres prérequis si elle est verrouillée, vide si non LOCKED).
  - `course/` : `GET /api/courses/{id}` (`CourseService.find(roadmap, id, sectionsOf)`, pur, sur `roadmapFor`) : 404 `Course not found.`, 403 si cours LOCKED (`ApiError.errors` = {courseId manquant: titre}) ; le contenu n'est lu qu'après ce contrôle. Un cours déjà commencé reste accessible. `CourseResponse` = méta + `durationMinutes` (durée estimée, roadmap) + `readingMinutes` (somme) + `sections[{order,title,markdown,wordCount,readingMinutes}]` (vide si pas de contenu).
  - Contenu : un fichier `resources/courses/<courseId>.md` par cours, en anglais ; `CourseMarkdown.split` découpe sur `## ` (hors blocs de code ; préambule ignoré), rejette section vide ou > 800 mots (200 mots/min). `CourseContentSeeder` (@Order(2), après `RoadmapSeeder` @Order(1)) => collection `course_contents` (upsert + suppression des absents ; env `COURSE_CONTENT_PATTERN`). Rédigés : 4 cours Python + `math-linear-algebra`. Images : `resources/courses/assets/`, servies publiquement par `CourseAssetsConfig` sous `/api/courses/assets/**` ; en Markdown, chemin relatif `assets/x.svg`.
  - `RoadmapSeeder` (ApplicationRunner) charge `resources/roadmap/ai-engineer.json` au démarrage, idempotent (upsert par slug, supprime étapes/cours retirés). Env `ROADMAP_SEED` (défaut true), `ROADMAP_SEED_FILE`. Tourne aussi dans les tests (données présentes) ; les tests qui changent la roadmap la restaurent via `seeder.load(seeder.readDefault())`.
  - Aucun endpoint n'écrit encore `course_progress` (ouvrir un cours ne le marque pas STARTED) (stories cours/examen à venir) : les tests l'insèrent via le dépôt.
  - Endpoints publics : `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/courses/assets/**`, `/actuator/health`. Tout le reste exige `Authorization: Bearer <jwt>` (sujet = id utilisateur), sinon 401 JSON via `JsonAuthenticationEntryPoint`.
  - Login : 401 `Invalid email or password.` identique quel que soit le champ faux (`InvalidCredentialsException`), hash factice si email inconnu, mot de passe > 72 octets => 401. Déconnexion purement côté client (pas de révocation).
  - Emails normalisés (trim + minuscules), index unique `uk_users_email` (`auto-index-creation: true`).
  - Config par variables d'env : `MONGODB_HOST`, `MONGODB_PORT`, `MONGODB_DATABASE`, `JWT_SECRET` (≥ 32 octets ; vide => clé aléatoire), `JWT_TTL` (défaut PT24H).
- `frontend/` : Vue 3 + Vite 6 + vue-router 4 + Pinia 3, tests Vitest 3 + @vue/test-utils + jsdom.
  - `src/views/` (pages ; `RoadmapView` = progression globale + parcours ; `CourseView` = route `/courses/:courseId`, lazy, section courante dans `?section=n`, sommaire + précédent/suivant, 403/404/401 gérés),
  - `src/markdown.js` (`renderMarkdown` : markdown-it `html:false` + highlight.js core (python, bash, json, js, yaml) + `@vscode/markdown-it-katex` ; images relatives -> `apiUrl('courses/' + src)`), `components/MarkdownContent.vue` (v-html + CSS KaTeX/hljs), `src/components/` (`RoadmapStep.vue` : clic sur étape LOCKED => panneau `data-test="prerequisites"`, titres des cours non LOCKED = `RouterLink` (tests unitaires : stub `RouterLinkStub`) ; `statuses.js` libellés), `src/services/api.js` (client fetch, `ApiError`, `getRoadmap(token)`, `getCourse(token, id)`), `src/stores/roadmap.js` (`useRoadmapStore().load()` : à rappeler après validation d'un cours ; 401 => logout + /login ; `clear()` au logout), `src/stores/auth.js` (store Pinia `useAuthStore` : jeton + user dans localStorage clé `learnai.session`, `isAuthenticated` tient compte de `exp`), `src/validation.js` (règles miroir du backend), `src/router/` (gardes `requiresAuth` -> `/login?redirect=`, `guestOnly` -> roadmap ; `createAppRouter(history, pinia)`).
  - Tests : `tests/helpers.js` (`mountAt(path)` crée Pinia + routeur mémoire, `fakeJwt`, `jsonResponse`, `sampleRoadmap()`, `sampleCourse()`). Monter `/roadmap` déclenche un fetch : toujours stubber `fetch` (mockReturnValueOnce pour login/register puis roadmap).
  - Préfixe d'URL : argument/variable `BASE_HREF` (défaut `/`) -> `base` Vite ; l'API est appelée via `import.meta.env.BASE_URL + 'api/...'`.
  - `nginx.conf` : écoute 8080, sert `dist/`, relaie `/api/` vers `backend:8080`, fallback SPA.
- `docker-compose.devpilot.yml` : services `mongo` (mongo:4.4, surchargeable `MONGO_IMAGE`), `backend`, `web` (port 8080, `expose` seulement), volume nommé `mongo-data`.

## Commandes
- Tout vérifier : `./devpilot-verify.sh` (mvn verify + npm ci + vitest + build).
- Backend : `cd backend && mvn test` ; lancer : `mvn spring-boot:run` (MongoDB local requis).
- Frontend : `cd frontend && npm test` ; dev : `npm run dev` (proxy /api -> localhost:8080).

## Décisions / pièges
- Tests d'intégration backend : `@SpringBootTest` + MockMvc sur **mongo-java-server** en mémoire (`support/InMemoryMongo`, à enregistrer via `@DynamicPropertySource`). Flapdoodle abandonné : la machine n'a pas AVX (MongoDB ≥ 5 plante) ni OpenSSL 1.1, et le driver exige MongoDB ≥ 4.2.
- Même raison pour `mongo:4.4` dans le compose.
- Mot de passe : ≥ 8 caractères, une lettre (`\p{L}`) et un chiffre, ≤ 72 caractères/octets (limite BCrypt). Haché BCrypt, jamais renvoyé par l'API.
- Messages d'erreur API en anglais ; 400 validation, 409 email déjà utilisé.
- Docs : `docs/*.md` à tenir à jour (un seul titre H1 par fichier, pas de Mermaid/HTML).
