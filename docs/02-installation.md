# Installation et exploitation

## Prérequis

| Usage | Outils |
|---|---|
| Développement | Java 17, Maven 3.8+, Node.js 22 (npm), MongoDB 4.2 ou plus récent |
| Déploiement | Docker et Docker Compose v2 (BuildKit) |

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
| `PLACEMENT_FILE` | `classpath:placement/ai-engineer.json` | Questionnaire de positionnement (questions, règles, niveaux). Vérifié au démarrage : de 10 à 15 questions et moins de 10 minutes estimées, sinon le démarrage échoue. |
| `COURSE_CONTENT_PATTERN` | `classpath*:courses/*.md` | Fichiers Markdown du contenu des cours (ex. `file:/chemin/courses/*.md`). Chargés si `ROADMAP_SEED` vaut `true`. |

Générer un secret : `openssl rand -base64 48`. Ne jamais l'enregistrer dans le dépôt.

### Interface (build)

| Argument / variable | Défaut | Description |
|---|---|---|
| `BASE_HREF` | `/` | Préfixe d'URL sous lequel l'interface est servie (ex. `/test/learn-ai/`) |

### Docker Compose

Variables lues par `docker-compose.yml` (recette) et `docker-compose.devpilot.yml` (test), depuis l'environnement ou un fichier `.env` à la racine (non versionné).

| Variable | Défaut | Description |
|---|---|---|
| `JWT_SECRET` | vide | Transmis au backend (à définir en recette) |
| `JWT_TTL` | `P7D` | Transmis au backend (expiration des sessions après inactivité) |
| `JWT_RENEW_AFTER` | `PT1H` | Transmis au backend (délai de renouvellement des jetons) |
| `COOKIE_SECURE` | `auto` | Transmis au backend (cookie de session `Secure`) |
| `LOGIN_MAX_ATTEMPTS`, `LOGIN_LOCK_DURATION` | `5`, `PT15M` | Transmis au backend (blocage après échecs de connexion) |
| `ROADMAP_SEED` | `true` | Transmis au backend (chargement de la roadmap de base) |
| `MONGO_IMAGE` | `mongo:4.4` | Image MongoDB (4.4 ne requiert pas l'instruction CPU AVX ; utiliser `mongo:7` sur un processeur compatible) |
| `BASE_HREF` | `/` (recette), `/test/learn-ai/` (test) | Transmis au build de l'interface |
| `MONGODB_DATABASE` | `learnai` | Recette uniquement : nom de la base |
| `HTTP_PORT` | `80` | Recette uniquement : port publié en HTTP (redirige vers HTTPS) |
| `HTTPS_PORT` | `443` | Recette uniquement : port publié en HTTPS (utilisé aussi dans la redirection) |
| `TLS_SERVER_NAME` | `localhost` | Recette uniquement : nom DNS du certificat autosigné généré si aucun certificat n'est fourni |
| `APP_VERSION` | `latest` | Recette uniquement : étiquette des images construites (`learn-ai-backend`, `learn-ai-web`) |

### Conteneur web (Nginx)

| Variable | Défaut | Description |
|---|---|---|
| `TLS_ENABLED` | `false` | `true` : HTTPS sur le port 8443 du conteneur, le port 8080 redirige vers HTTPS. `false` : HTTP sur 8080 (TLS assuré par un proxy amont). Toute autre valeur empêche le démarrage. |
| `TLS_CERT_FILE`, `TLS_KEY_FILE` | `/etc/nginx/certs/tls.crt`, `/etc/nginx/certs/tls.key` | Certificat (chaîne complète) et clé privée au format PEM |
| `TLS_SERVER_NAME` | `localhost` | Nom placé dans le certificat autosigné |
| `HTTPS_PUBLIC_PORT` | `443` | Port HTTPS vu par le navigateur, utilisé dans la redirection HTTP → HTTPS |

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
- `domains` : la banque de questions par thème, un thème par module de la roadmap (`stepId`, un seul thème par module), dans l'ordre de la roadmap ; `knowledge` contient les questions du thème (`correctOptionId` désigne la bonne réponse, jamais envoyée au navigateur ; prévoir une option `idk` « I don't know »). Un thème dont le score atteint 80 % valide tous les cours de son module.
- `levels` : niveaux de départ, un par nombre de thèmes maîtrisés à la suite (0 à nombre de thèmes).
- `estimatedSeconds` : durée estimée de chaque question ; le total doit rester sous 10 minutes et le nombre de questions (objectif compris) entre 10 et 15.

Le fichier est relu à chaque démarrage. Les résultats sont stockés dans la collection `placement_results`.

## Tests

- Tout : `./devpilot-verify.sh` à la racine (compilation, tests backend, tests de la configuration de déploiement, tests Vitest, build de l'interface). Aucun service externe ni Docker n'est requis : les tests d'intégration utilisent un serveur MongoDB en mémoire.
- Backend seul : `cd backend && mvn test`.
- Interface seule : `cd frontend && npm test`.
- Configuration de déploiement seule : `node --test deploy-tests/*.test.mjs` (fichiers compose, Dockerfiles, Nginx, script TLS ; `openssl` requis pour le test de génération de certificat, ignoré sinon).

## Intégration continue

Le pipeline `.github/workflows/ci.yml` (GitHub Actions) s'exécute à chaque push sur `main` et sur chaque pull request :

1. `backend` : `mvn -B verify` (tests JUnit) ;
2. `frontend` : `npm ci`, `npm test` (tests Vitest) puis build ;
3. `deployment` : tests de la configuration de déploiement ;
4. `images` (seulement si les trois précédents réussissent) : validation des fichiers compose, construction des images, démarrage de la pile de recette, puis contrôle de `https://localhost/api/health` (200), de la page d'accueil en HTTPS et de la redirection HTTP → HTTPS ; la pile est ensuite arrêtée et ses volumes supprimés.

## Déploiement en recette (HTTPS)

Prérequis : Docker et Docker Compose v2, ports 80 et 443 libres (ou `HTTP_PORT` / `HTTPS_PORT`).

1. Créer à la racine un fichier `.env` (jamais versionné) :

```bash
JWT_SECRET=<résultat de : openssl rand -base64 48>
TLS_SERVER_NAME=recette.example.org
```

2. Démarrer toute l'application en une commande :

```bash
docker compose up -d --build
```

3. Vérifier : `docker compose ps` doit afficher les trois services `healthy`, puis `curl -k https://localhost/api/health` doit répondre `{"status":"UP"}` (code 200).

Services démarrés :

| Service | Rôle |
|---|---|
| `mongo` | Base MongoDB, données dans le volume nommé `mongo-data` |
| `backend` | API Spring Boot (port 8080 interne, non publié) |
| `web` | Nginx : HTTPS (port 443 → 8443), HTTP (port 80 → 8080, redirection permanente vers HTTPS) ; sert l'interface et relaie `/api/` vers `backend` |

### Certificat TLS

Au premier démarrage, si le volume `web-certs` ne contient pas de certificat, un certificat **autosigné** est généré pour `TLS_SERVER_NAME` (le navigateur affiche un avertissement : acceptable en recette uniquement). Pour installer un vrai certificat (ex. Let's Encrypt ou autorité interne) :

```bash
docker compose cp fullchain.pem web:/etc/nginx/certs/tls.crt
docker compose cp privkey.pem web:/etc/nginx/certs/tls.key
docker compose restart web
```

Le certificat est conservé dans le volume `web-certs` entre les redémarrages. Pour revenir au certificat autosigné, supprimer ces deux fichiers puis redémarrer `web`.

### Mise à jour

```bash
git pull
docker compose up -d --build
```

Les données (volume `mongo-data`) et le certificat (volume `web-certs`) sont conservés ; la roadmap et le contenu des cours sont rechargés au démarrage du backend. `docker compose down -v` supprime les volumes, donc **toutes les données**.

## Environnement de test (DevPilot)

```bash
docker compose -f docker-compose.devpilot.yml up -d --build
```

Même pile, mais `web` écoute en HTTP sur le port 8080 (déclaré avec `expose`, aucun port publié) : un reverse proxy HTTPS amont doit être placé devant. L'interface est construite pour le préfixe `/test/learn-ai/` ; le proxy doit retirer ce préfixe avant de transmettre la requête.

## Sauvegarde et restauration

Sauvegarde de la base :

```bash
docker compose exec -T mongo mongodump --db learnai --archive > learnai-$(date +%F).archive
```

Restauration :

```bash
docker compose exec -T mongo mongorestore --drop --archive < learnai-AAAA-MM-JJ.archive
```

Ajouter `-f docker-compose.devpilot.yml` après `docker compose` pour l'environnement de test.

Les mots de passe sont stockés hachés (BCrypt) ; les sauvegardes restent néanmoins des données personnelles (emails) à protéger.
