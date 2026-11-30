# API REST

Base : `/api`. Format JSON. Les erreurs suivent toujours le format :

```json
{ "message": "Message global", "errors": { "champ": "Message du champ" } }
```

## POST /api/auth/register

Crée un compte apprenant et ouvre une session. Accès public.

Corps de la requête :

```json
{ "email": "ada@example.com", "password": "secret1234" }
```

| Champ | Contraintes |
|---|---|
| `email` | Obligatoire, format email, 254 caractères maximum. Normalisé (espaces retirés, minuscules). |
| `password` | Obligatoire, 12 à 72 caractères (72 octets maximum), au moins une lettre et un chiffre. |

Réponses :

| Code | Cas | Corps |
|---|---|---|
| 201 | Compte créé | `{ "token": "<jwt>", "user": { "id": "...", "email": "ada@example.com" } }` |
| 400 | Données invalides ou corps illisible | `ApiError`, `errors.email` et/ou `errors.password` renseignés |
| 409 | Email déjà utilisé | `{ "message": "An account already exists with this email address.", "errors": { "email": "..." } }` (l'interface affiche « Cet email est déjà associé à un compte ») |

## POST /api/auth/login

Vérifie les identifiants et ouvre une session. Accès public.

Corps de la requête :

```json
{ "email": "ada@example.com", "password": "secret1234" }
```

L'email est normalisé (espaces retirés, minuscules) avant comparaison.

| Code | Cas | Corps |
|---|---|---|
| 200 | Identifiants valides | `{ "token": "<jwt>", "user": { "id": "...", "email": "ada@example.com" } }` |
| 400 | Champ absent ou vide, corps illisible | `ApiError`, `errors.email` et/ou `errors.password` |
| 401 | Email inconnu ou mot de passe faux | `{ "message": "Invalid email or password.", "errors": {} }` |

La réponse 401 est identique quel que soit le champ erroné (pas d'énumération des comptes). Le jeton est valide 7 jours (`JWT_TTL`) : réclamations `sub` (id utilisateur), `email`, `iat`, `exp`.

## Authentification des routes protégées

Toute route `/api/**` autre que `register` et `login` exige l'en-tête `Authorization: Bearer <jwt>`. Sans jeton, ou avec un jeton invalide, expiré ou signé par une autre clé, la réponse est :

| Code | En-tête | Corps |
|---|---|---|
| 401 | `WWW-Authenticate: Bearer` | `{ "message": "Authentication required.", "errors": {} }` |

### Renouvellement du jeton (session glissante)

Quand le jeton présenté est valide et a plus de `JWT_RENEW_AFTER` (1 h par défaut) d'ancienneté, la réponse contient l'en-tête `X-Auth-Token: <nouveau jwt>`, valide 7 jours à partir de maintenant. Le client doit remplacer son jeton par celui-ci. Une session sans aucune requête pendant 7 jours expire donc (401).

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
  "placement": { "levelId": "PROGRAMMER", "levelTitle": "Python programmer", "completedAt": "2026-11-29T10:00:00Z" },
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
          "status": "VALIDATED",
          "validatedByPlacement": true
        }
      ],
      "missingPrerequisites": [],
      "prerequisites": []
    },
    {
      "id": "machine-learning",
      "order": 3,
      "status": "LOCKED",
      "missingPrerequisites": [
        { "stepId": "mathematics", "stepTitle": "Mathematics", "courseId": "math-statistics", "courseTitle": "Statistics" }
      ],
      "prerequisites": [
        { "stepId": "python", "title": "Python", "validated": true },
        { "stepId": "mathematics", "title": "Mathematics", "validated": false }
      ]
    }
  ]
}
```

- `steps` est trié par `order` croissant, `courses` aussi à l'intérieur de chaque étape.
- `status` (étape et cours) : `LOCKED`, `AVAILABLE`, `IN_PROGRESS` ou `VALIDATED` (règles dans `03-architecture.md`).
- `percent` : entier de 0 à 100, arrondi à l'inférieur.
- `missingPrerequisites` : cours à valider pour débloquer l'étape, dans l'ordre du parcours ; toujours vide si l'étape n'est pas `LOCKED`.
- `prerequisites` : étapes (modules) requises directement pour débloquer l'étape ; `validated` indique si chacune est déjà validée. Vide pour une étape sans prérequis.
- `validatedByPlacement` : `true` si le cours est `VALIDATED` grâce au questionnaire de positionnement (et non par examen).
- `placement` : niveau de départ attribué par le dernier positionnement, `null` s'il n'a jamais été passé.

## GET /api/placement/questionnaire

Questions du positionnement, dans l'ordre de présentation, sans les bonnes réponses. Jeton requis (401 sinon).

```json
{
  "id": "ai-engineer-placement",
  "title": "Placement questionnaire",
  "totalQuestions": 13,
  "estimatedMinutes": 4,
  "questions": [
    {
      "id": "goal", "domain": "goal", "domainLabel": "Your goal", "kind": "GOAL",
      "prompt": "What is your main goal?",
      "options": [ { "id": "llm-apps", "label": "Build applications powered by large language models" } ]
    },
    {
      "id": "programming-len", "domain": "programming", "domainLabel": "Programming", "kind": "KNOWLEDGE",
      "prompt": "What does len([1, [2, 3], 4]) return in Python?",
      "options": [ { "id": "two", "label": "2" }, { "id": "three", "label": "3" }, { "id": "idk", "label": "I don't know" } ]
    }
  ]
}
```

`kind` : `GOAL`, `SELF_ASSESSMENT` ou `KNOWLEDGE`. `estimatedMinutes` : durée estimée totale, arrondie à la minute supérieure (le total exact reste sous 5 minutes).

## POST /api/placement

Calcule le niveau de départ, marque les cours maîtrisés « validés par positionnement » et remplace le résultat précédent (les validations par positionnement précédentes sont d'abord annulées ; les validations par examen sont conservées). Jeton requis.

Corps : `{ "answers": { "goal": "llm-apps", "programming-self": "advanced", "programming-len": "three", ... } }` (une réponse par question).

| Code | Cas | Corps |
|---|---|---|
| 200 | Réponses complètes et valides | Résultat (ci-dessous) |
| 400 | `answers` absent | `{ "message": "Invalid request data.", "errors": { "answers": "Answers are required." } }` |
| 400 | Question sans réponse, option ou question inconnue | `{ "message": "Invalid placement answers.", "errors": { "math-derivative": "Please answer this question.", "goal": "Unknown answer option.", "x": "Unknown question." } }` |
| 401 | Jeton absent ou invalide | `{ "message": "Authentication required.", "errors": {} }` |

Réponse :

```json
{
  "level": { "id": "PROGRAMMER", "title": "Python programmer", "description": "Your Python skills are solid: ..." },
  "goal": { "id": "llm-apps", "label": "Build applications powered by large language models", "focus": "Move quickly ..." },
  "domains": [
    { "id": "programming", "label": "Programming", "selfLevel": 3, "correctAnswers": 3, "knowledgeQuestions": 3, "mastery": "MASTERED" },
    { "id": "math", "label": "Mathematics", "selfLevel": 1, "correctAnswers": 2, "knowledgeQuestions": 3, "mastery": "PARTIAL" },
    { "id": "ml", "label": "Machine learning", "selfLevel": 0, "correctAnswers": 0, "knowledgeQuestions": 3, "mastery": "NONE" }
  ],
  "placementValidatedCourses": [ { "id": "python-basics", "title": "Python Basics" } ],
  "startingPoint": { "stepId": "mathematics", "stepTitle": "Mathematics", "courseId": "math-calculus", "courseTitle": "Calculus for ML" },
  "completedAt": "2026-11-29T10:00:00Z"
}
```

- `level.id` : `BEGINNER`, `PROGRAMMER`, `QUANTITATIVE` ou `PRACTITIONER` (règles dans `03-architecture.md`).
- `placementValidatedCourses` : cours validés par ce passage, hors cours déjà validés par examen.
- `startingPoint` : premier cours non validé de la première étape non validée ; `null` si tout est validé.

## GET /api/placement

Dernier résultat de positionnement de l'apprenant (même format que la réponse de `POST /api/placement`). Jeton requis. 404 `{ "message": "No placement result yet.", "errors": {} }` si le questionnaire n'a jamais été passé.

## GET /api/courses/{courseId}

Renvoie un cours de la roadmap et son contenu (sections Markdown en anglais) si l'apprenant du jeton y a accès. L'examen n'est pas encore exposé.

En-tête requis : `Authorization: Bearer <jwt>`.

| Code | Cas | Corps |
|---|---|---|
| 200 | Cours accessible (statut `AVAILABLE`, `IN_PROGRESS` ou `VALIDATED`) | Cours (ci-dessous) |
| 401 | Jeton absent, invalide ou expiré | `{ "message": "Authentication required.", "errors": {} }` |
| 403 | Cours verrouillé (étapes prérequises non validées) | `{ "message": "This course is locked. Validate its prerequisite modules first.", "errors": { "<courseId manquant>": "<titre>" } }` |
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
  "status": "AVAILABLE",
  "readingMinutes": 6,
  "sections": [
    {
      "order": 1,
      "title": "Why Python for AI engineering",
      "markdown": "Python is the working language of AI engineering...\n\n```python\nprint(\"Hello, AI engineer!\")\n```\n",
      "wordCount": 196,
      "readingMinutes": 1
    }
  ]
}
```

- `durationMinutes` : durée estimée du cours (affichée en en-tête) ; `readingMinutes` : somme des temps de lecture des sections.
- `sections` : ordonnées par `order` ; vide (et `readingMinutes` à 0) si le contenu du cours n'est pas encore rédigé. `markdown` est le corps de la section sans son titre ; il peut contenir du code délimité, des formules `$...$` / `$$...$$` (LaTeX) et des images à chemin relatif (`assets/x.svg`), à résoudre par rapport à `/api/courses/`.
- Chaque section compte au plus 800 mots (`wordCount`) et se lit en 5 minutes au plus (`readingMinutes`, sur une base de 200 mots par minute).

En cas de 403, `errors` liste les prérequis manquants (identifiant du cours vers son titre), dans l'ordre du parcours.

## GET /api/courses/assets/{fichier}

Images utilisées dans le contenu des cours (ex. `/api/courses/assets/vector-addition.svg`). Publique (chargée par les balises `<img>`, qui n'envoient pas le jeton), mise en cache une heure. 404 si le fichier n'existe pas.

## GET /actuator/health

Sonde de santé publique : `{ "status": "UP" }`.
