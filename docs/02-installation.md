# Installation et exploitation

## Prérequis

| Usage | Outils |
|---|---|
| Développement | Java 17, Maven 3.8+, Node.js 22 (npm), MongoDB 4.2 ou plus récent |
| Déploiement | Docker et Docker Compose |

## Variables d'environnement

### Backend

| Variable | Défaut | Description |
|---|---|---|
| `MONGODB_HOST` | `localhost` | Hôte MongoDB |
| `MONGODB_PORT` | `27017` | Port MongoDB |
| `MONGODB_DATABASE` | `learnai` | Nom de la base |
| `SPRING_DATA_MONGODB_URI` | — | Alternative : URI MongoDB complète (remplace hôte/port/base) |
| `JWT_SECRET` | vide | Secret de signature des jetons de session, au moins 32 caractères. Vide : clé aléatoire générée au démarrage (les sessions sont perdues à chaque redémarrage). |
| `JWT_TTL` | `P7D` | Durée d'inactivité au-delà de laquelle une session expire (format ISO-8601) |
| `JWT_RENEW_AFTER` | `PT1H` | Ancienneté à partir de laquelle un jeton est renouvelé à la requête suivante ; doit être inférieure à `JWT_TTL` |
| `COOKIE_SECURE` | `auto` | Attribut `Secure` du cookie de session : `auto` (si la requête d'origine est en HTTPS, d'après `X-Forwarded-Proto`), `true` ou `false` |
| `SESSION_COOKIE_PATH` | `/` | Chemin du cookie de session (ex. `/test/learn-ai/` pour le restreindre au préfixe de l'application) |
| `LOGIN_MAX_ATTEMPTS` | `5` | Échecs de connexion consécutifs avant blocage de l'email |
| `LOGIN_LOCK_DURATION` | `PT15M` | Durée du blocage (format ISO-8601) |
| `ROADMAP_SEED` | `true` | Charge (ou met à jour) la roadmap de base au démarrage. `false` pour désactiver. |
| `ROADMAP_SEED_FILE` | `classpath:roadmap/ai-engineer.json` | Fichier JSON de la roadmap à charger (ex. `file:/chemin/roadmap.json`) |
| `PLACEMENT_FILE` | `classpath:placement/ai-engineer.json` | Questionnaire de positionnement (questions, règles, niveaux). Vérifié au démarrage : au plus 15 questions et moins de 5 minutes estimées, sinon le démarrage échoue. |
| `COURSE_CONTENT_PATTERN` | `classpath*:courses/*.md` | Fichiers Markdown du contenu des cours (ex. `file:/chemin/courses/*.md`). Chargés si `ROADMAP_SEED` vaut `true`. |

Générer un secret : `openssl rand -base64 48`. Ne jamais l'enregistrer dans le dépôt.

### Interface (build)

| Argument / variable | Défaut | Description |
|---|---|---|
| `BASE_HREF` | `/` | Préfixe d'URL sous lequel l'interface est servie (ex. `/test/learn-ai/`) |

### Docker Compose

| Variable | Défaut | Description |
|---|---|---|
| `JWT_SECRET` | vide | Transmis au backend |
| `JWT_TTL` | `P7D` | Transmis au backend (expiration des sessions après inactivité) |
| `JWT_RENEW_AFTER` | `PT1H` | Transmis au backend (délai de renouvellement des jetons) |
| `COOKIE_SECURE` | `auto` | Transmis au backend (cookie de session `Secure`) |
| `LOGIN_MAX_ATTEMPTS`, `LOGIN_LOCK_DURATION` | `5`, `PT15M` | Transmis au backend (blocage après échecs de connexion) |
| `ROADMAP_SEED` | `true` | Transmis au backend (chargement de la roadmap de base) |
| `BASE_HREF` | `/test/learn-ai/` | Transmis au build de l'interface |
| `MONGO_IMAGE` | `mongo:4.4` | Image MongoDB (4.4 ne requiert pas l'instruction CPU AVX ; utiliser `mongo:7` sur un processeur compatible) |

## Démarrage en développement

1. Démarrer un MongoDB local sur le port 27017.
2. Backend : `cd backend && mvn spring-boot:run` (API sur http://localhost:8080).
3. Interface : `cd frontend && npm install && npm run dev` (Vite relaie `/api` vers le port 8080).

## Initialisation de la roadmap

Au démarrage, le backend exécute le script d'initialisation `RoadmapSeeder`, qui lit `backend/src/main/resources/roadmap/ai-engineer.json` et écrit la roadmap, ses étapes et ses cours dans MongoDB (collections `roadmaps`, `steps`, `courses`).

- Le chargement est idempotent : relancer l'application met à jour les titres, descriptions et l'ordre sans créer de doublons.
- Les étapes et cours retirés du fichier sont supprimés de la base ; la progression des apprenants est conservée (elle référence les cours par leur identifiant stable).
- Pour modifier la roadmap : éditer le fichier JSON (l'ordre des étapes et des cours est celui du fichier, chaque `id` doit être unique et ne doit plus changer une fois publié), puis redémarrer le backend.

Structure du fichier :

```json
{
  "id": "ai-engineer",
  "title": "AI Engineer Roadmap",
  "description": "...",
  "steps": [
    {
      "id": "python",
      "title": "Python",
      "description": "...",
      "courses": [
        { "id": "python-basics", "title": "Python Basics", "summary": "...", "durationMinutes": 45 }
      ]
    }
  ]
}
```

## Contenu des cours

Le contenu pédagogique est rédigé en Markdown, **en anglais**, à raison d'un fichier par cours : `backend/src/main/resources/courses/<identifiant-du-cours>.md` (ex. `python-basics.md`). Au démarrage, juste après la roadmap, le script `CourseContentSeeder` les découpe en sections et les écrit dans la collection `course_contents` (même principe idempotent : un fichier supprimé retire le contenu du cours).

Règles d'écriture :

- Chaque titre de niveau 2 (`## Titre`) ouvre une nouvelle section ; le texte placé avant le premier `##` (titre `#` du fichier) est ignoré. Les sous-titres `###` restent dans la section.
- Une section ne doit pas dépasser **800 mots** (5 minutes de lecture à 200 mots par minute) ni être vide : sinon le démarrage échoue avec un message indiquant le cours et la section en cause.
- Code : blocs délimités par trois accents graves suivis du langage (`python`, `bash`, `json`, `javascript`, `yaml`) pour la coloration.
- Formules : `$...$` dans le texte, `$$ ... $$` sur des lignes séparées pour une formule centrée (syntaxe LaTeX, rendue par KaTeX).
- Images : placées dans `backend/src/main/resources/courses/assets/` et référencées par un chemin relatif, ex. `![Description](assets/vector-addition.svg)`. Elles sont servies publiquement par l'API sous `/api/courses/assets/`.
- Le HTML brut n'est pas interprété (il est affiché tel quel, par sécurité).

La durée estimée affichée en en-tête du cours est le champ `durationMinutes` du fichier de roadmap ; le temps de lecture de chaque section est calculé automatiquement.

## Questionnaire de positionnement

Le questionnaire est décrit dans `backend/src/main/resources/placement/ai-engineer.json` (en anglais) :

- `goalQuestion` : question d'objectif ; chaque option a un libellé et un conseil (`focus`) affiché avec le résultat.
- `domains` : un thème par étape de la roadmap couverte (`stepId`), dans l'ordre de la roadmap ; `partialCourses` liste les cours validés en cas de maîtrise partielle ; `selfAssessment` est l'auto-évaluation (options de niveau 0 à 3) ; `knowledge` contient les questions de connaissance (`correctOptionId` désigne la bonne réponse, jamais envoyée au navigateur).
- `levels` : niveaux de départ, un par nombre de thèmes maîtrisés à la suite (0 à nombre de thèmes).
- `estimatedSeconds` : durée estimée de chaque question ; le total doit rester sous 5 minutes et le nombre de questions à 15 au plus.

Le fichier est relu à chaque démarrage. Les résultats sont stockés dans la collection `placement_results`.

## Tests

- Tout : `./devpilot-verify.sh` à la racine (compilation, tests backend, tests Vitest, build de l'interface). Aucun service externe n'est requis : les tests d'intégration utilisent un serveur MongoDB en mémoire.
- Backend seul : `cd backend && mvn test`.
- Interface seule : `cd frontend && npm test`.

## Déploiement avec Docker

```bash
export JWT_SECRET="$(openssl rand -base64 48)"
docker compose -f docker-compose.devpilot.yml up -d --build
```

Services démarrés :

| Service | Rôle |
|---|---|
| `mongo` | Base MongoDB, données dans le volume nommé `mongo-data` |
| `backend` | API Spring Boot (port 8080 interne) |
| `web` | Nginx (port 8080) : sert l'interface et relaie `/api/` vers `backend` |

Aucun port n'est publié par le fichier compose : placer un reverse proxy devant le service `web`. Si l'application est exposée sous un préfixe (ex. `/test/learn-ai/`), le proxy doit retirer ce préfixe avant de transmettre la requête et `BASE_HREF` doit lui correspondre.

## Sauvegarde et restauration

Sauvegarde de la base :

```bash
docker compose -f docker-compose.devpilot.yml exec -T mongo mongodump --db learnai --archive > learnai-$(date +%F).archive
```

Restauration :

```bash
docker compose -f docker-compose.devpilot.yml exec -T mongo mongorestore --drop --archive < learnai-AAAA-MM-JJ.archive
```

Les mots de passe sont stockés hachés (BCrypt) ; les sauvegardes restent néanmoins des données personnelles (emails) à protéger.
