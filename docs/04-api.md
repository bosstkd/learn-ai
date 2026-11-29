# API REST

Base : `/api`. Format JSON. Les erreurs suivent toujours le format :

```json
{ "message": "Message global", "errors": { "champ": "Message du champ" } }
```

## POST /api/auth/register

Crée un compte apprenant et ouvre une session. Accès public.

Corps de la requête :

```json
{ "email": "ada@example.com", "password": "secret123" }
```

| Champ | Contraintes |
|---|---|
| `email` | Obligatoire, format email, 254 caractères maximum. Normalisé (espaces retirés, minuscules). |
| `password` | Obligatoire, 8 à 72 caractères (72 octets maximum), au moins une lettre et un chiffre. |

Réponses :

| Code | Cas | Corps |
|---|---|---|
| 201 | Compte créé | `{ "token": "<jwt>", "user": { "id": "...", "email": "ada@example.com" } }` |
| 400 | Données invalides ou corps illisible | `ApiError`, `errors.email` et/ou `errors.password` renseignés |
| 409 | Email déjà utilisé | `{ "message": "An account already exists with this email address.", "errors": { "email": "..." } }` |

## POST /api/auth/login

Vérifie les identifiants et ouvre une session. Accès public.

Corps de la requête :

```json
{ "email": "ada@example.com", "password": "secret123" }
```

L'email est normalisé (espaces retirés, minuscules) avant comparaison.

| Code | Cas | Corps |
|---|---|---|
| 200 | Identifiants valides | `{ "token": "<jwt>", "user": { "id": "...", "email": "ada@example.com" } }` |
| 400 | Champ absent ou vide, corps illisible | `ApiError`, `errors.email` et/ou `errors.password` |
| 401 | Email inconnu ou mot de passe faux | `{ "message": "Invalid email or password.", "errors": {} }` |

La réponse 401 est identique quel que soit le champ erroné (pas d'énumération des comptes). Le jeton est valide 24 h (`JWT_TTL`) : réclamations `sub` (id utilisateur), `email`, `iat`, `exp`.

## Authentification des routes protégées

Toute route `/api/**` autre que `register` et `login` exige l'en-tête `Authorization: Bearer <jwt>`. Sans jeton, ou avec un jeton invalide, expiré ou signé par une autre clé, la réponse est :

| Code | En-tête | Corps |
|---|---|---|
| 401 | `WWW-Authenticate: Bearer` | `{ "message": "Authentication required.", "errors": {} }` |

La déconnexion est gérée côté client (suppression du jeton) : il n'existe pas d'endpoint de déconnexion.

## GET /api/auth/me

Renvoie l'utilisateur correspondant au jeton.

En-tête requis : `Authorization: Bearer <jwt>`.

| Code | Cas | Corps |
|---|---|---|
| 200 | Jeton valide | `{ "id": "...", "email": "ada@example.com" }` |
| 401 | Jeton absent, invalide ou expiré | `{ "message": "Authentication required.", "errors": {} }` |

## GET /api/roadmap

Renvoie la roadmap AI engineer avec les statuts et la progression propres à l'apprenant du jeton.

En-tête requis : `Authorization: Bearer <jwt>`.

| Code | Cas | Corps |
|---|---|---|
| 200 | Jeton valide | Roadmap (ci-dessous) |
| 401 | Jeton absent, invalide ou expiré | `{ "message": "Authentication required.", "errors": {} }` |
| 404 | Roadmap non initialisée (`ROADMAP_SEED=false` sur une base vide) | `{ "message": "Roadmap not found.", "errors": {} }` |

Exemple de réponse (extrait) :

```json
{
  "id": "ai-engineer",
  "title": "AI Engineer Roadmap",
  "description": "A step-by-step path ...",
  "progress": { "validatedCourses": 4, "totalCourses": 25, "percent": 16 },
  "steps": [
    {
      "id": "python",
      "order": 1,
      "title": "Python",
      "description": "Master the language of AI ...",
      "status": "VALIDATED",
      "progress": { "validatedCourses": 4, "totalCourses": 4, "percent": 100 },
      "courses": [
        {
          "id": "python-basics",
          "order": 1,
          "title": "Python Basics",
          "summary": "Variables, types, control flow and functions.",
          "durationMinutes": 45,
          "status": "VALIDATED"
        }
      ],
      "missingPrerequisites": []
    },
    {
      "id": "machine-learning",
      "order": 3,
      "status": "LOCKED",
      "missingPrerequisites": [
        { "stepId": "mathematics", "stepTitle": "Mathematics", "courseId": "math-statistics", "courseTitle": "Statistics" }
      ]
    }
  ]
}
```

- `steps` est trié par `order` croissant, `courses` aussi à l'intérieur de chaque étape.
- `status` (étape et cours) : `LOCKED`, `AVAILABLE`, `IN_PROGRESS` ou `VALIDATED` (règles dans `03-architecture.md`).
- `percent` : entier de 0 à 100, arrondi à l'inférieur.
- `missingPrerequisites` : cours à valider pour débloquer l'étape, dans l'ordre du parcours ; toujours vide si l'étape n'est pas `LOCKED`.

## GET /api/courses/{courseId}

Renvoie un cours de la roadmap si l'apprenant du jeton y a accès. Le contenu pédagogique et l'examen ne sont pas encore exposés.

En-tête requis : `Authorization: Bearer <jwt>`.

| Code | Cas | Corps |
|---|---|---|
| 200 | Cours accessible (statut `AVAILABLE`, `IN_PROGRESS` ou `VALIDATED`) | Cours (ci-dessous) |
| 401 | Jeton absent, invalide ou expiré | `{ "message": "Authentication required.", "errors": {} }` |
| 403 | Cours verrouillé (étape précédente non validée) | `{ "message": "This course is locked. Validate the previous step first.", "errors": { "<courseId manquant>": "<titre>" } }` |
| 404 | Cours inconnu | `{ "message": "Course not found.", "errors": {} }` |

Exemple de réponse 200 :

```json
{
  "id": "python-basics",
  "stepId": "python",
  "stepTitle": "Python",
  "order": 1,
  "title": "Python Basics",
  "summary": "Variables, types, control flow and functions.",
  "durationMinutes": 45,
  "status": "AVAILABLE"
}
```

En cas de 403, `errors` liste les prérequis manquants (identifiant du cours vers son titre), dans l'ordre du parcours.

## GET /actuator/health

Sonde de santé publique : `{ "status": "UP" }`.
