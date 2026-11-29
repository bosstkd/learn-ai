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
| `JWT_TTL` | `PT24H` | Durée de validité d'une session (format ISO-8601) |

Générer un secret : `openssl rand -base64 48`. Ne jamais l'enregistrer dans le dépôt.

### Interface (build)

| Argument / variable | Défaut | Description |
|---|---|---|
| `BASE_HREF` | `/` | Préfixe d'URL sous lequel l'interface est servie (ex. `/test/learn-ai/`) |

### Docker Compose

| Variable | Défaut | Description |
|---|---|---|
| `JWT_SECRET` | vide | Transmis au backend |
| `JWT_TTL` | `PT24H` | Transmis au backend (durée de validité des sessions) |
| `BASE_HREF` | `/test/learn-ai/` | Transmis au build de l'interface |
| `MONGO_IMAGE` | `mongo:4.4` | Image MongoDB (4.4 ne requiert pas l'instruction CPU AVX ; utiliser `mongo:7` sur un processeur compatible) |

## Démarrage en développement

1. Démarrer un MongoDB local sur le port 27017.
2. Backend : `cd backend && mvn spring-boot:run` (API sur http://localhost:8080).
3. Interface : `cd frontend && npm install && npm run dev` (Vite relaie `/api` vers le port 8080).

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
