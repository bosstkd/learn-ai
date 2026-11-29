# Architecture

## Composants

| Composant | Technologie | Rôle |
|---|---|---|
| Interface | Vue.js 3, Vite, vue-router | Application monopage (pages, validation côté client, session) |
| Serveur web | Nginx | Sert l'interface, relaie `/api/` vers le backend |
| Backend | Spring Boot 3.5, Java 17 | API REST, validation Bean Validation, sécurité |
| Base de données | MongoDB | Stockage des comptes et, à terme, de la progression |

Flux : navigateur → Nginx (`web`) → `/api/*` → Spring Boot (`backend`) → MongoDB (`mongo`).

## Organisation du code

- `backend/src/main/java/com/learnai/`
  - `user/` : document `User` et `UserRepository`.
  - `auth/` : `AuthController`, `AuthService`, DTO (`RegisterRequest`, `AuthResponse`), `JwtService`, `PasswordPolicy`.
  - `config/` : `SecurityConfig` (chaîne de sécurité stateless, encodeur BCrypt), `JwtAuthenticationFilter`.
  - `web/` : `ApiExceptionHandler` et format d'erreur commun `ApiError`.
- `frontend/src/`
  - `views/` : `RegisterView` (inscription), `RoadmapView` (accueil de l'apprenant).
  - `services/api.js` : appels HTTP ; `services/session.js` : session locale.
  - `validation.js` : règles de saisie identiques à celles du backend.
  - `router/` : routes et gardes de navigation.

## Données

Collection `users` :

| Champ | Type | Description |
|---|---|---|
| `_id` | ObjectId | Identifiant |
| `email` | string | Email normalisé (sans espaces, en minuscules), index unique `uk_users_email` |
| `passwordHash` | string | Hash BCrypt du mot de passe (le mot de passe en clair n'est jamais stocké) |
| `createdAt` | date | Date de création du compte |

## Sécurité et authentification

- Mots de passe hachés avec BCrypt (`BCryptPasswordEncoder`, coût 10).
- Règle de mot de passe : 8 à 72 caractères, au moins une lettre et un chiffre ; vérifiée côté client et côté serveur.
- Unicité de l'email garantie par l'index unique MongoDB (y compris en cas d'inscriptions simultanées) ; contrôle préalable pour un message explicite.
- Session stateless : après inscription, l'API renvoie un jeton JWT signé HS256 (sujet = id utilisateur, validité 24 h par défaut). L'interface le conserve dans le `localStorage` et l'envoie dans l'en-tête `Authorization: Bearer`.
- Toutes les routes API exigent un jeton, sauf l'inscription et `/actuator/health`.

## Choix techniques

- **Préfixe d'URL** : l'interface est construite avec `BASE_HREF` (base Vite et historique du routeur) et appelle l'API relativement à ce préfixe, ce qui permet de la servir sous un sous-chemin.
- **Tests** : Vitest + Vue Test Utils pour l'interface ; tests d'intégration `@SpringBootTest` + MockMvc pour l'API, sur un serveur MongoDB en mémoire (mongo-java-server) afin de ne dépendre ni de Docker ni d'un service externe.
- **MongoDB 4.4 en conteneur** : choisi par défaut car les versions 5 et plus exigent l'instruction CPU AVX ; remplaçable via `MONGO_IMAGE`.
