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
| `MONGODB_USERNAME` | vide | Utilisateur MongoDB. Vide = connexion sans authentification (MongoDB local, réseau interne). Renseigné sans `MONGODB_PASSWORD` (ou l'inverse) : démarrage refusé |
| `MONGODB_PASSWORD` | vide | Mot de passe MongoDB (fichier `.env` ou variable de l'hébergeur, jamais versionné) |
| `MONGODB_AUTH_DATABASE` | `admin` | Base d'authentification de l'utilisateur MongoDB |
| `SPRING_DATA_MONGODB_URI` | — | Alternative : URI MongoDB complète (remplace hôte/port/base) |
| `JWT_SECRET` | vide | Secret de signature des jetons de session, au moins 32 caractères. Prioritaire sur `JWT_SECRET_FILE`. |
| `JWT_SECRET_FILE` | vide | Fichier contenant le secret (au moins 32 caractères). S'il n'existe pas, un secret aléatoire y est généré au premier démarrage (droits 600) puis réutilisé : les sessions survivent aux redémarrages. À placer sur un stockage persistant. |
| `JWT_SECRET_REQUIRED` | `false` (`true` dans l'image Docker) | `true` : le backend refuse de démarrer si ni `JWT_SECRET` ni `JWT_SECRET_FILE` ne sont fournis. `false` (développement, tests) : clé aléatoire à chaque démarrage, sessions perdues au redémarrage. |
| `JWT_TTL` | `P7D` | Durée d'inactivité au-delà de laquelle une session expire (format ISO-8601) |
| `JWT_RENEW_AFTER` | `PT1H` | Ancienneté à partir de laquelle un jeton est renouvelé à la requête suivante ; doit être inférieure à `JWT_TTL` |
| `JWT_MAX_SESSION_AGE` | `P30D` | Durée maximale absolue d'une session depuis la connexion : au-delà, reconnexion obligatoire même si l'utilisateur est resté actif ; doit être au moins égale à `JWT_TTL` |
| `COOKIE_SECURE` | `auto` | Attribut `Secure` du cookie de session : `auto` (si la requête d'origine est en HTTPS, d'après `X-Forwarded-Proto`), `true` ou `false` |
| `SESSION_COOKIE_PATH` | `/` | Chemin du cookie de session (ex. `/test/learn-ai/` pour le restreindre au préfixe de l'application) |
| `LOGIN_MAX_ATTEMPTS` | `5` | Échecs de connexion consécutifs avant blocage de l'email, pour l'adresse IP d'où viennent les échecs |
| `LOGIN_LOCK_DURATION` | `PT15M` | Durée d'un blocage (compte ou adresse IP, format ISO-8601) |
| `LOGIN_IP_MAX_FAILURES` | `20` | Échecs de connexion d'une même adresse IP, tous emails confondus, avant blocage de l'adresse |
| `LOGIN_IP_WINDOW` | `PT15M` | Fenêtre de comptage des échecs par adresse IP |
| `LOGIN_ACCOUNT_MAX_FAILURES` | `20` | Échecs de connexion sur un même compte, toutes adresses IP confondues (attaque répartie), avant blocage du compte pour les appareils inconnus |
| `LOGIN_ACCOUNT_WINDOW` | `PT15M` | Fenêtre de comptage des échecs par compte, toutes adresses confondues |
| `LOGIN_TRUSTED_DEVICE_TTL` | `P90D` | Durée de validité du cookie « appareil de confiance » posé après une connexion réussie : depuis cet appareil, les blocages d'adresse IP et de compte (attaque répartie) ne s'appliquent pas, seul un compteur propre à l'appareil (5 échecs) compte. `PT0S` : fonction désactivée. |
| `SESSION_REVOCATION_CACHE_TTL` | `PT30S` | Durée pendant laquelle le backend garde en mémoire l'état (révoquée ou non) d'une session déjà vue. `PT0S` : lecture MongoDB à chaque requête. |
| `SESSION_REVOCATION_CHECK_INTERVAL` | `PT1S` | Avec plusieurs instances du backend : intervalle maximal de relecture du compteur partagé de révocations (collection `session_revocation_versions`) ; une déconnexion faite sur une autre instance est prise en compte dans ce délai. `PT0S` : relecture à chaque requête authentifiée. |
| `REGISTER_MAX_ATTEMPTS` | `10` | Requêtes qui déclenchent un email (inscriptions **et** renvois du lien de vérification, compteur commun) au plus par adresse IP cliente et par fenêtre (au-delà : 429) |
| `REGISTER_RATE_WINDOW` | `PT1H` | Durée de la fenêtre de limitation des inscriptions et renvois (format ISO-8601) |
| `REGISTER_SHARED_MAX_ATTEMPTS` | `200` | Plafond commun d'une adresse **partagée** par tous les visiteurs (requêtes d'un proxy de confiance sans `X-Forwarded-For`, signalées par Nginx). Derrière cette adresse, chaque navigateur (cookie `LEARNAI_VISITOR`) a en plus sa propre limite `REGISTER_MAX_ATTEMPTS` dès que son cookie a `VISITOR_COOKIE_MATURITY` |
| `REGISTER_NEW_VISITORS_MAX_ATTEMPTS` | `30` | Adresse partagée : limite **commune** à tous les nouveaux visiteurs (cookie `LEARNAI_VISITOR` de moins de `VISITOR_COOKIE_MATURITY`), distincte de celle des requêtes sans cookie (`REGISTER_MAX_ATTEMPTS`). Jamais plus basse que `REGISTER_MAX_ATTEMPTS` (relevée à cette valeur sinon) |
| `VISITOR_COOKIE_MATURITY` | `PT10M` | Âge du cookie visiteur à partir duquel un navigateur a sa propre limite derrière une adresse partagée (`PT0S` = dès l'émission) |
| `TRUST_SHARED_ADDRESS_HEADER` | `false` (`true` dans les fichiers compose) | Croire l'en-tête `X-LearnAI-Shared-Address` posé par Nginx, **seulement s'il porte le secret partagé** ci-dessous. `true` sans secret : démarrage refusé |
| `SHARED_ADDRESS_SECRET` | vide | Secret partagé entre Nginx et le backend (32 à 256 caractères `A-Z a-z 0-9 - _`, par exemple `openssl rand -hex 32`) : valeur de l'en-tête d'adresse partagée. À fournir aux deux conteneurs (`.env`) ; prioritaire sur le fichier |
| `SHARED_ADDRESS_SECRET_FILE` | vide (compose : `/var/lib/learnai-proxy/shared-address-secret`) | Fichier du secret, généré au premier démarrage du backend (droits 640) sur le volume `proxy-secret`, monté en lecture seule par le conteneur web |
| `VISITOR_COOKIE_MATURITY` | `PT10M` | Âge minimal du cookie visiteur pour qu'un navigateur derrière une adresse partagée ait sa propre limite ; avant, il partage la limite des requêtes sans cookie (un client qui jette ses cookies n'obtient pas de limite neuve). `PT0S` = limite propre dès l'émission ; doit rester inférieur à `VISITOR_COOKIE_TTL` |
| `VISITOR_COOKIE_TTL` | `P365D` | Durée du cookie visiteur `LEARNAI_VISITOR` (posé seulement derrière une adresse partagée, sans aucun droit : il distingue les navigateurs pour les limites par adresse) |
| `CONTENT_REQUIRE_HUMAN_REVIEW` | `false` | Diffusion publique : `true` refuse le démarrage tant qu'un cours n'a pas de relecture **humaine** de sa version actuelle (registre livré `course-reviews.json` ; pour un cours géré en ligne et publié : relecture enregistrée dans l'administration) ; un terme du glossaire ajouté ou modifié en ligne n'est servi qu'une fois relu dans l'administration ; dans l'administration, un cours géré en ligne ne se publie qu'après relecture, et un cours publié ne change de contenu ou d'examen qu'après dépublication |
| `REGISTER_POW_DIFFICULTY` | `17` | Preuve de travail exigée à chaque inscription : nombre de bits à zéro en tête de l'empreinte SHA-256 à trouver par le navigateur (environ 2^n calculs ; +1 double le temps, 17 ≈ 0,5 s en moyenne sur un ordinateur récent). `0` = désactivée. Entre 0 et 30. |
| `REGISTER_CHALLENGE_TTL` | `PT10M` | Durée de validité d'un défi d'inscription (usage unique) |
| `REGISTER_POW_ADAPTIVE_THRESHOLD` | `50` | Difficulté adaptative globale : à partir de ce nombre d'inscriptions récentes (toutes adresses confondues), la preuve de travail gagne 1 bit (temps de calcul doublé), puis 1 bit à chaque doublement du volume. `0` = pas de hausse globale |
| `REGISTER_POW_ADAPTIVE_WINDOW` | `PT1H` | Fenêtre (glissante) sur laquelle les inscriptions récentes sont comptées (collection `registration_volume`) |
| `REGISTER_POW_MAX_EXTRA_BITS` | `3` | Bits ajoutés au plus pendant une vague, pour TOUS les visiteurs (3 = calcul 8 fois plus long, quelques secondes dans un navigateur) |
| `REGISTER_POW_ADDRESS_THRESHOLD` | `2` | Hausse par adresse : à partir de la N-ième inscription récente depuis la même adresse (IP, ou navigateur derrière une adresse partagée), 1 bit de plus par inscription. `0` = désactivée |
| `REGISTER_POW_ADDRESS_MAX_EXTRA_BITS` | `8` | Bits ajoutés au plus pour une adresse qui inscrit en série (8 = calcul 256 fois plus long) |
| `ROADMAP_PRUNE_REMOVED` | `true` | Une roadmap présente en base dont le fichier a disparu est supprimée au démarrage avec ses étapes et ses cours (la progression des apprenants est conservée). `false` : conservée, avec un avertissement dans le journal |
| `ROADMAP_SEED` | `true` | Charge (ou met à jour) les roadmaps au démarrage. `false` pour désactiver. |
| `ROADMAP_SEED_PATTERN` | `classpath*:roadmap/*.json` | Fichiers JSON des roadmaps à charger, un par roadmap (ex. `file:/chemin/roadmaps/*.json`). La roadmap par défaut `ai-engineer` doit en faire partie. L'ancien nom `ROADMAP_SEED_FILE` (un seul fichier) reste accepté. |
| `ROADMAP_CACHE_TTL` | `PT5M` | Durée de vie du cache mémoire de la structure des roadmaps (format ISO-8601). Vidé à chaque chargement, sur toutes les instances (voir la ligne suivante) ; filet de sécurité : une modification faite directement en base sans incrémenter la version partagée est prise en compte au plus tard après ce délai. `PT0S` désactive le cache. |
| `ROADMAP_CACHE_CHECK_INTERVAL` | `PT10S` | Intervalle de relecture de la version partagée de la structure (collection `structure_versions`) : un rechargement fait par une autre instance du backend vide le cache de celle-ci dans ce délai. `PT0S` : relecture à chaque accès. |
| `PLACEMENT_PATTERN` | `classpath*:placement/*.json` | Questionnaires de positionnement, un par roadmap (`<roadmapId>.json` ; celui de `ai-engineer` est obligatoire). Vérifiés au démarrage : de 10 à 21 questions, au moins 5 questions par thème et moins de 10 minutes estimées, sinon le démarrage échoue. L'ancien nom `PLACEMENT_FILE` (un seul fichier) reste accepté. |
| `PLACEMENT_HISTORY_PATTERN` | `classpath*:placement-history/*/*.json` | Versions passées des questionnaires (`<roadmapId>/<AAAA-MM-JJ>.json`), utilisées une fois pour versionner les résultats de positionnement enregistrés avant le versionnement. |
| `PLACEMENT_VERSION_RETENTION` | `P30D` | Durée ISO-8601 de conservation d'une version du questionnaire qui n'est plus courante (collection `placement_questionnaires`) : au-delà, elle est supprimée au démarrage si aucun résultat ne la référence (`P0D` = dès le démarrage suivant). |
| `MAIL_HOST` | vide | Serveur SMTP des emails de vérification (ex. `smtp.ionos.fr`). Vide : aucun email envoyé, le lien de vérification est écrit dans le journal du backend (développement uniquement). |
| `MAIL_PORT` | `587` | Port SMTP (587 avec STARTTLS, 465 avec `MAIL_SSL=true`) |
| `MAIL_PROTOCOL` | `smtp` | Protocole JavaMail |
| `MAIL_USERNAME` | vide | Identifiant SMTP (chez IONOS, généralement l'adresse email complète de la boîte) |
| `MAIL_PASSWORD` | vide | Mot de passe SMTP. Secret : uniquement dans `.env` ou les secrets de l'environnement, jamais dans le dépôt. |
| `MAIL_ADDRESS` | vide | Adresse d'expédition (obligatoire si `MAIL_HOST` est renseigné, sinon `MAIL_USERNAME` est utilisé) |
| `MAIL_FROM_NAME` | `learn AI` | Nom affiché de l'expéditeur |
| `MAIL_AUTH` | `true` | Authentification SMTP |
| `MAIL_STARTTLS` | `true` | STARTTLS obligatoire (port 587) |
| `MAIL_SSL` | `false` | TLS implicite (port 465) ; remplace STARTTLS |
| `MAIL_DEBUG` | `false` | Trace de la conversation SMTP dans la sortie du backend. **Diagnostic uniquement** : la trace contient l'authentification (encodée en Base64, donc lisible). |
| `MAIL_TIMEOUT` | `PT10S` | Délai maximal de connexion/lecture/écriture SMTP (l'envoi se fait en arrière-plan : une requête ne l'attend jamais) |
| `MAIL_ASYNC` | `true` | Envoi des emails en arrière-plan depuis la file `email_outbox`. `false` : envoi dans la requête (tests uniquement) ; les échecs restent retentés par la file. |
| `MAIL_MAX_ATTEMPTS` | `6` | Tentatives d'envoi d'un email avant abandon (journal, métrique `learnai.mail.abandoned`, alerte à `MAIL_ALERT_TO`) |
| `MAIL_VOLUME_MAX` | `500` | Plafond global d'emails mis en file par fenêtre, toutes adresses IP et instances confondues ; au-delà, emails refusés et exploitant alerté. `0` = sans plafond |
| `MAIL_VOLUME_WINDOW` | `PT1H` | Durée de la fenêtre fixe du plafond global |
| `MAIL_ALERT_TO` | vide | Adresse de l'exploitant prévenue par email quand un email est abandonné ou que le plafond global est atteint. Vide : métriques et journal seulement |
| `MAIL_ALERT_INTERVAL` | `PT1H` | Au plus une alerte par motif (abandon, plafond) et par intervalle, tous canaux confondus |
| `MAIL_ALERT_WEBHOOK_URL` | vide | Canal d'alerte **indépendant du serveur SMTP** (recommandé) : URL `http(s)://` absolue d'un webhook entrant (Slack, Mattermost, Rocket.Chat, ntfy…) qui reçoit un `POST` JSON `{"text", "reason", "service", "at"}` pour chaque alerte (motifs `abandoned`, `volume-limit`, et `alert-abandoned` quand l'email d'alerte lui-même n'a pas pu partir, SMTP en panne). L'URL contient souvent un secret : `.env` uniquement. Valeur invalide : démarrage refusé |
| `MAIL_ALERT_WEBHOOK_TIMEOUT` | `PT10S` | Délai maximal d'un appel au webhook (asynchrone : aucune requête utilisateur n'attend) |
| `MAIL_ALERT_WEBHOOK_MAX_ATTEMPTS` | `8` | Webhook injoignable ou en erreur : l'alerte est gardée en base (`alert_webhook_outbox`, survit aux redémarrages) et renvoyée ; abandonnée (erreur au journal, métrique `learnai.alert.webhook.abandoned`) après ce nombre de tentatives |
| `MAIL_ALERT_WEBHOOK_RETRY_DELAY` | `PT1M` | Délai avant la 2e tentative, doublé ensuite (8 tentatives : environ 2 h) ; le champ `at` envoyé reste l'heure de l'alerte |
| `MAIL_ALERT_WEBHOOK_POLL_INTERVAL` | `PT30S` | Intervalle de relecture de la file des alertes à renvoyer |
| `MAIL_RETRY_DELAY` | `PT1M` | Délai avant la première nouvelle tentative, doublé à chaque échec (1, 2, 4, 8, 16 min par défaut) |
| `MAIL_OUTBOX_POLL_INTERVAL` | `PT30S` | Intervalle de reprise des emails dus (nouvelles tentatives, envois interrompus par un redémarrage) |
| `EMAIL_VERIFICATION_TTL` | `P1D` | Durée de validité d'un lien de vérification ; la durée écrite dans l'email en découle (« expires in 24 hours ») |
| `EMAIL_VERIFICATION_RESEND_COOLDOWN` | `PT1M` | Délai minimal entre deux envois de lien pour un même compte (confirmation, avis « compte existant », réinitialisation du mot de passe) |
| `PASSWORD_RESET_TTL` | `PT1H` | Durée de validité du lien « mot de passe oublié » (usage unique) ; la durée écrite dans l'email en découle (« expires in 1 hour ») |
| `UNVERIFIED_ACCOUNT_RETENTION` | `P7D` | Un compte jamais confirmé est supprimé après cette durée (comptée depuis l'inscription), une fois son dernier lien expiré ; l'adresse redevient libre. Au moins `EMAIL_VERIFICATION_TTL`. |
| `UNVERIFIED_ACCOUNT_PURGE_INTERVAL` | `PT1H` | Intervalle de la purge des comptes jamais confirmés |
| `UNVERIFIED_ACCOUNTS_MAX` | `1000` | Plafond global de comptes en attente de confirmation (0 = sans plafond) : au-delà, le plus ancien compte en attente (voir ligne suivante) est supprimé pour faire place à la nouvelle inscription (alerte `pending-accounts-evicted`, métrique `learnai.registration.evicted`) ; si tous sont trop récents, 503 (quel que soit l'email) jusqu'à ce que le plus ancien devienne remplaçable (`Retry-After`) ; l'exploitant est alerté (motif `signups-paused`). Borne ce qu'un attaquant disposant de nombreuses adresses IP et de beaucoup de calcul peut créer sans bloquer les vrais visiteurs pendant des jours |
| `UNVERIFIED_ACCOUNTS_EVICTION_MIN_AGE` | `PT1H` | Âge minimal (0 à `UNVERIFIED_ACCOUNT_RETENTION`) d'un compte en attente pour qu'il puisse céder sa place quand le plafond est atteint : un visiteur a ce délai pour confirmer son email pendant une attaque ; c'est aussi la durée maximale d'une suspension des inscriptions |
| `APP_PUBLIC_URL` | `http://localhost:5173/` | Adresse publique de l'interface, préfixe compris, utilisée dans les liens des emails. **URL absolue obligatoire** (`http://` ou `https://`, ex. `https://learnai.example.org/`) : le backend refuse de démarrer avec un simple chemin. Le lien ne dépend jamais de l'en-tête `Host` de la requête (falsifiable). Un administrateur peut la remplacer en ligne (écran **Admin**, « Public address of the email links », enregistrée dans `app_settings`) ; elle est alors prioritaire. |
| `EXAM_PATTERN` | `classpath*:exams/*.json` | Examens des cours (un fichier JSON par cours, nom = identifiant du cours), validés au démarrage. |
| `ADMIN_EMAILS` | (vide) | Comptes administrateurs PROPRIÉTAIRES : emails séparés par des virgules (casse et espaces ignorés). Ils accèdent à l'écran **Admin** et aux routes `/api/admin/**`, et peuvent y accorder le rôle à d'autres comptes (collection `admin_grants`) ; un propriétaire ne peut pas être retiré depuis l'écran. Vide = aucun propriétaire (seuls les rôles déjà accordés en ligne restent). Retirer un email retire le droit à la requête suivante. |
| `ACCEPTANCE_ACCOUNT_EMAIL` | (vide) | Compte de RECETTE créé ACTIF au démarrage (sans email de confirmation), utilisé par la recette de livraison (`E2E_STACK=remote scripts/e2e.sh`). Vide = aucun. Si un compte ordinaire porte déjà cet email, il n'est jamais modifié (erreur au journal). Un administrateur ne peut pas être compte de recette (démarrage refusé). Voir `06-recette-de-livraison.md`. |
| `ACCEPTANCE_ACCOUNT_PASSWORD` | (vide) | Mot de passe du compte de recette (même règle que les mots de passe : 12 caractères, une lettre, un chiffre ; sinon démarrage refusé), obligatoire si l'email est donné. À fournir dans `.env`, jamais dans le dépôt. Modifié : remplacé au démarrage suivant et les sessions du compte sont fermées. |
| `ACCEPTANCE_ACCOUNT_PASSWORD_FILE` | (vide) | Variante : fichier contenant ce mot de passe (espaces finaux ignorés), si `ACCEPTANCE_ACCOUNT_PASSWORD` est vide. |
| `ACCEPTANCE_ACCOUNT_EXPECTED` | `false` (`true` dans `docker-compose.devpilot.yml`) | Pile de TEST : tant qu'aucun compte de recette n'est déclaré, le backend l'écrit au démarrage (avertissement avec la marche à suivre), car la recette de livraison ne pourrait pas se connecter. |
| `ADMIN_ROLES_CACHE_TTL` | `PT10S` | Durée (ISO-8601) pendant laquelle chaque instance garde en mémoire les rôles administrateur accordés en ligne : un retrait fait sur une autre instance s'applique au plus après ce délai (`PT0S` = relus à chaque requête). |
| `GLOSSARY_CACHE_TTL` | `PT10S` | Durée (ISO-8601) pendant laquelle chaque instance garde en mémoire le glossaire servi (termes livrés + termes ajoutés ou modifiés en ligne, collection `glossary_terms`) : une saisie faite sur une autre instance s'applique au plus après ce délai (`PT0S` = relu à chaque appel). |
| `EXAM_JOURNAL_SWEEP_INTERVAL` | `PT10S` | Intervalle (ISO-8601) du passage qui inscrit au journal `exam_question_revisions` les questions modifiées directement en base : toutes les versions déposées par l'outil `scripts/mongosh/learnai-exam-edit.js`, et, pour une modification brute sans l'outil, la dernière version vue. L'écran Admin, lui, journalise chaque enregistrement immédiatement. |
| `EXAM_RETRY_DELAY` | `PT30M` | Délai (ISO-8601) après un examen échoué avant de pouvoir le repasser (`PT0S` = aucun). L'écran d'examen affiche cette valeur (renvoyée par l'API), jamais une durée figée. |
| `CODE_SANDBOX_DIR` | vide | Dossier de la file partagée avec le bac à sable des exercices de code (compose : `/var/lib/learnai-sandbox`, volume `sandbox-queue`). Vide = exercices affichés mais non exécutables (503) |
| `CODE_SANDBOX_TIMEOUT` | `PT10S` | Délai maximal d'une exécution de code (1 à 10 s) |
| `CODE_SANDBOX_MAX_CONCURRENT` | `4` | Exécutions simultanées acceptées par un backend (au-delà : 503 + `Retry-After`) |
| `CODE_SANDBOX_HEARTBEAT_MAX_AGE` | `PT15S` | Battement du bac à sable plus ancien => considéré arrêté |
| `PYTHON_RUNNER_URL` | vide (compose : `http://runner:8090`) | Adresse du service d'exécution Python (boutons « Run », « Validate » et exercice noté « Run the tests »). Vide ou service indisponible = repli sur le bac à sable `sandbox` si `CODE_ENGINE=auto` ; sans les deux : 503 `CODE_RUNNER_UNAVAILABLE` (page utilisable) |
| `PYTHON_RUNNER_TOKEN` | vide | Jeton partagé backend ↔ service d'exécution (en-tête `X-Runner-Token`, au moins 32 caractères). Vide = jeton lu ou généré dans `PYTHON_RUNNER_TOKEN_FILE` (jamais dans le dépôt) |
| `PYTHON_RUNNER_TOKEN_FILE` | vide (compose : `/var/lib/learnai-runner-secret/token`) | Fichier du jeton, généré par le backend (48 octets aléatoires, droits 644) sur le volume nommé `runner-secret`, lu en lecture seule par `runner` |
| `PYTHON_RUNNER_CLIENT_TIMEOUT` | `PT20S` | Délai du backend pour une réponse du service d'exécution (au-delà : indisponible) ; couvre `RUNNER_TIMEOUT` + `RUNNER_PRELOAD_ALLOWANCE` + `RUNNER_QUEUE_WAIT` |
| `PYTHON_RUNNER_TIMEOUT_SECONDS` | `10` | Délai d'exécution annoncé à l'apprenant (même valeur que `RUNNER_TIMEOUT`) |
| `PYTHON_RUNNER_TEST_TIMEOUT` | `PT2S` | Délai de chaque test caché du bouton « Validate » (borné par le délai global du service) |
| `PYTHON_RUNNER_HEALTH_CACHE` | `PT10S` | Durée pendant laquelle la santé du service d'exécution (bouton « Validate » actif ou non) est gardée en mémoire ; `PT0S` = relue à chaque affichage |
| `CODE_RUN_MAX_PER_WINDOW`, `CODE_RUN_WINDOW` | `10`, `PT1M` | Exécutions « Run »/« Validate » permises par apprenant et par fenêtre fixe (au-delà : 429 avec le délai d'attente) ; un code refusé (vide, trop long) ou une exécution refusée par un service occupé ou indisponible ne compte pas |
| `CODE_ENGINE` | `auto` (`docker-compose.yml` : `runner`) | Moteur d'exécution du code : `auto` = runner-service, sinon repli sur le bac à sable `sandbox` (pile DevPilot sans socket Docker) ; `runner` = runner-service SEUL pour « Run », « Validate » et l'exercice noté (aucun repli, 503 s'il est indisponible). Autre valeur : démarrage refusé |
| `CODE_EXERCISE_PATTERN` | `classpath*:exercises/*.json` | Fichiers des exercices de code (un par cours, validés au démarrage) |
| `FLASHCARDS_NEW_PER_DAY` | `20` | Nombre maximal de nouvelles flashcards présentées par jour et par apprenant (toutes roadmaps confondues, au moins 1) ; les révisions dues ne sont jamais plafonnées. |
| `REVIEW_REMINDERS_ENABLED` | `true` | Rappel quotidien par email (révisions et série de jours ; préférence de chaque apprenant dans son profil) : `false` n'envoie aucun rappel depuis cette instance (les préférences restent modifiables). Sans `MAIL_HOST`, les rappels sont seulement écrits dans le journal. |
| `REVIEW_REMINDERS_INTERVAL` | `PT10M` | Intervalle (ISO-8601) de la tâche planifiée qui cherche les apprenants à rappeler : un rappel part au plus cet intervalle après l'heure choisie. Plusieurs instances : chaque rappel est réservé par une écriture conditionnelle, jamais envoyé deux fois. |
| `REVIEW_REMINDERS_NOTHING_DUE_RECHECK` | `PT1H` | Délai (ISO-8601, > 0) au bout duquel un apprenant sans carte due est réexaminé par la tâche des rappels (cours validé dans la soirée) ; les autres comptes ne sont relus qu'à leur prochaine échéance enregistrée. Le lien de désinscription en un clic des emails est signé avec une clé dérivée du secret JWT : changer ce secret invalide les liens déjà envoyés (le profil reste disponible). |
| `FLASHCARDS_RETIRED_RETENTION` | `P30D` | Durée (ISO-8601) pendant laquelle une flashcard retirée du catalogue (question ou carte rédigée supprimée) est gardée avec les états de révision des apprenants avant d'être effacée : protège les historiques pendant un déploiement progressif ou un retour arrière |
| `FLASHCARD_PATTERN` | `classpath*:flashcards/*.json` | Flashcards rédigées en plus de celles tirées des examens (un fichier facultatif `<courseId>.json` par cours, voir `05-redaction-des-cours.md`) ; fichier invalide => démarrage refusé. |
| `RECALL_PATTERN` | `classpath*:recall/*.json` | Banque de rappel de fin de section, séparée de l'examen (un fichier `<courseId>.json` par cours, voir `05-redaction-des-cours.md`) ; chaque question devient aussi une flashcard ; fichier invalide ou question reprenant un énoncé de l'examen => démarrage refusé. |
| `FLASHCARDS_REPAIR_INTERVAL` | `PT5M` | Intervalle auquel chaque instance vérifie (un comptage) qu'aucune flashcard n'a disparu ; si oui (instance d'une version antérieure redémarrée pendant un déploiement progressif), elle recrée les cartes et rétablit les états de révision depuis leur copie de secours |
| `REVIEW_TIMING_WINDOW` | `P30D` | Fenêtre des séances de révision enregistrées prises en compte pour calibrer le temps prévu par carte |
| `REVIEW_TIMING_CACHE_TTL` | `PT10M` | Durée pendant laquelle chaque instance réutilise le calibrage calculé (`PT0S` = recalculé à chaque appel) |
| `REVIEW_TIMING_MIN_SESSIONS` | `20` | Séances prouvées nécessaires avant de remplacer l'hypothèse de 25 s par carte par la médiane mesurée (>= 1) |
| `REVIEW_TIMING_MIN_LEARNERS` | `5` | Apprenants distincts nécessaires parmi ces séances (>= 1) |
| `REVIEW_TIMING_MAX_SECONDS_PER_CARD` | `300` | Séances plus lentes (secondes par carte) écartées du calibrage (>= 1) ; l'écran d'administration affiche le plafond suggéré par les mesures pour revoir cette valeur. Ces trois seuils sont des valeurs par défaut : un administrateur peut les remplacer en ligne (écran « Flashcard session times »), ce qui prime sur ces variables jusqu'à ce qu'il revienne à la configuration |
| `REVIEW_SESSION_MAX_DURATION` | `PT4H` | Durée au-delà de laquelle une séance de révision ouverte par le serveur n'est plus enregistrable |
| `PLACEMENT_KEY_SWEEP_INTERVAL` | `PT1M` | Intervalle auquel chaque instance renomme les positionnements écrits sous l'ancienne clé (pendant un déploiement progressif, par une instance d'une version antérieure). |
| `TIME_ZONE_CACHE_TTL` | `PT5M` | Durée (ISO-8601) pendant laquelle chaque instance réutilise le fuseau d'un apprenant pour dater ses jours d'apprentissage (pas de lecture à chaque action) ; `PT0S` = lecture à chaque action |
| `CONTENT_LOCALE_CACHE_TTL` | `PT30S` | Langue du contenu servi : langue du compte, puis en-tête `Accept-Language` du navigateur, puis anglais ; durée (ISO-8601) pendant laquelle chaque instance réutilise la langue lue sur le compte (`PT0S` = lecture à chaque requête de contenu) |
| `CONTENT_TRANSLATIONS_DIR` | `classpath*:i18n/fr` | Dossier des variantes FRANÇAISES du contenu (mêmes formats que les fichiers anglais, voir `05-redaction-des-cours.md`) ; contrôlées au démarrage : une variante incohérente avec l'anglais (nombre de questions ou de choix, bonne réponse, réponses acceptées vides, sections, code) arrête le démarrage avec l'identifiant fautif, un texte absent est seulement signalé au journal |
| `LEARNING_DAYS_RETRY_INTERVAL` | `PT1M` | Intervalle de réécriture des jours d'apprentissage dont l'écriture a échoué (gardés en mémoire) |
| `STUDY_TIME_RETRY_INTERVAL` | `PT1M` | Intervalle de réécriture du temps d'apprentissage déjà crédité dont l'écriture a échoué (gardé en mémoire) |
| `LEARNING_DAYS_REPAIR_WINDOW` | `P2D` | Au démarrage, les jours d'apprentissage des actions de cette période sont reconstitués depuis leurs traces en base (répare une écriture perdue lors d'un arrêt brutal) ; `PT0S` = désactivé |
| `FLASHCARDS_DAY_ZONE` | `UTC` | Fuseau horaire PAR DÉFAUT (identifiant IANA, par exemple `Europe/Paris`) du « jour » des révisions de flashcards. Chaque apprenant a son propre fuseau, envoyé par son navigateur et retenu à sa première révision ; un changement de fuseau ne s'applique qu'à partir du minuit suivant de l'ancien. Celui-ci ne sert qu'aux apprenants dont le fuseau n'est pas encore connu. |
| `COURSE_CONTENT_PATTERN` | `classpath*:courses/*.md` | Fichiers Markdown du contenu des cours (ex. `file:/chemin/courses/*.md`). Chargés si `ROADMAP_SEED` vaut `true`. |

Générer un secret : `openssl rand -base64 48`. Ne jamais l'enregistrer dans le dépôt.

Secret JWT en production : l'image Docker du backend définit `JWT_SECRET_REQUIRED=true`, elle ne démarre donc jamais avec une clé éphémère. Les fichiers compose fournissent `JWT_SECRET_FILE` (secret généré et conservé dans le volume `backend-secrets`) ; un `JWT_SECRET` défini dans `.env` est prioritaire. Changer de secret (ou supprimer le volume) déconnecte toutes les sessions.

### Interface (build)

| Argument / variable | Défaut | Description |
|---|---|---|
| `BASE_HREF` | `/` | Préfixe d'URL sous lequel l'interface est servie (ex. `/test/learn-ai/`) |
| `STYLEGUIDE` | `false` | `true` : inclut la page de référence de la charte `/styleguide` (environnement de test uniquement) ; toujours présente avec `npm run dev` |

### Docker Compose

Variables lues par `docker-compose.yml` (recette) et `docker-compose.devpilot.yml` (test), depuis l'environnement ou un fichier `.env` à la racine (non versionné).

| Variable | Défaut | Description |
|---|---|---|
| `JWT_SECRET` | vide | Transmis au backend (recommandé en recette, dans `.env`) |
| `JWT_SECRET_FILE` | `/var/lib/learnai/jwt-secret` | Transmis au backend : secret généré au premier démarrage dans le volume nommé `backend-secrets` si `JWT_SECRET` est vide. Définir `JWT_SECRET_FILE=` (vide) dans `.env` pour exiger `JWT_SECRET`. |
| `REGISTER_MAX_ATTEMPTS`, `REGISTER_RATE_WINDOW`, `REGISTER_POW_DIFFICULTY` | `10`, `PT1H`, `17` | Transmis au backend (limitation des inscriptions et renvois de lien par IP) |
| `REGISTER_POW_ADAPTIVE_THRESHOLD`, `REGISTER_POW_MAX_EXTRA_BITS`, `REGISTER_POW_ADDRESS_THRESHOLD`, `REGISTER_POW_ADDRESS_MAX_EXTRA_BITS`, `REGISTER_SHARED_MAX_ATTEMPTS`, `REGISTER_NEW_VISITORS_MAX_ATTEMPTS` | `50`, `3`, `2`, `8`, `200`, `30` | Transmis au backend (preuve de travail adaptative globale et par adresse, plafond d'une adresse partagée) ; `TRUST_SHARED_ADDRESS_HEADER=true` est fixé, avec le secret généré sur le volume `proxy-secret` |
| `SHARED_ADDRESS_SECRET` | vide | Secret de l'en-tête d'adresse partagée, transmis au backend ET au conteneur web ; vide = secret généré par le backend dans `proxy-secret` et lu par web |
| `ADMIN_EMAILS` | (vide) | Transmis au backend : comptes administrateurs (écran Admin de la banque d'examen) |
| `CODE_SANDBOX_TIMEOUT`, `CODE_SANDBOX_MAX_CONCURRENT` | `PT10S`, `4` | Transmis au backend (exercices de code) ; `CODE_SANDBOX_DIR` est fixé à `/var/lib/learnai-sandbox` (volume `sandbox-queue`, partagé avec le service `sandbox`) |
| `PYTHON_RUNNER_VERSION` | `1.8.0` | Version de l'image d'exécution `learnai-python-runner` (construite par le service `python-runner-image`, autorisée par `docker-proxy`, utilisée par `runner`) ; doit être celle de `python-runner/VERSION` |
| `RUNNER_MAX_CONCURRENT`, `RUNNER_QUEUE_WAIT`, `RUNNER_TIMEOUT` | `4`, `PT5S`, `PT10S` | Transmis au service d'exécution Python `runner` : exécutions simultanées, attente avant `RUNNER_BUSY`, durée maximale d'une exécution (plafonds : valeurs supérieures refusées au démarrage) |
| `RUNNER_PRELOAD_ALLOWANCE` | `PT5S` | Budget propre au chargement des bibliothèques (numpy, pandas, scikit-learn) d'une validation par tests cachés, en plus de `RUNNER_TIMEOUT` (0 à 5 s, plafond refusé au-delà) : seul son excédent réduit le temps des tests ; la durée réelle de chaque chargement est relevée et comparée à ce budget dans la santé du service (`preload` de `GET /api/health`, WARN à chaque dépassement) |
| `CODE_SANDBOX_ISOLATION` | `required` (recette), `auto` (DevPilot, image) | Isolation du noyau Landlock de chaque exécution (service `sandbox`) : `required` = le bac à sable refuse de démarrer sans Landlock (noyau >= 5.13, Landlock actif au démarrage du noyau, profil seccomp qui l'autorise), `kernel` = Landlock OU noyau gVisor (avec `SANDBOX_RUNTIME=runsc`, qui n'offre pas Landlock), `auto` = exécute quand même en le signalant dans le journal et le battement, `off` = désactivée |
| `SANDBOX_RUNTIME` | `runc` | Runtime du conteneur `sandbox` en recette ; `runsc` = gVisor s'il est installé sur l'hôte (avec `CODE_SANDBOX_ISOLATION=kernel`) |
| `DEPLOY_SANDBOX_CHECK` | `1` | `scripts/deploy.sh` : `0` saute le contrôle d'isolation du bac à sable avant déploiement (ATTENTION affichée) |
| `READING_COMPLETION_SKIM_WPM` | `600` | Vitesse de survol (mots par minute) qui fixe le temps de lecture ACTIF minimal pour qu'une section dont la fin a été vue soit terminée (borné de 5 à 120 s) ; `0` = la fin vue suffit |
| `SANDBOX_RUNTIME` | `runc` | Runtime de conteneur du service `sandbox` (recette) : `runsc` pour gVisor si l'hôte l'a installé |
| `CODE_SANDBOX_WORKERS` | `2` | Exécutions simultanées du service `sandbox` (bac à sable Python sans réseau : réseau interne `sandbox-isolated` dont il est le seul membre, lecture seule, capacités réduites) |
| `ACCEPTANCE_ACCOUNT_EMAIL`, `ACCEPTANCE_ACCOUNT_PASSWORD` | (vides) | Transmis au backend : compte de recette créé actif au démarrage (`.env` uniquement ; voir `06-recette-de-livraison.md`) |
| `CONTENT_REQUIRE_HUMAN_REVIEW` | `false` | Transmis au backend : `true` pour une diffusion publique (démarrage refusé tant qu'un cours n'est pas relu par un expert humain) |
| `JWT_TTL` | `P7D` | Transmis au backend (expiration des sessions après inactivité) |
| `JWT_RENEW_AFTER` | `PT1H` | Transmis au backend (délai de renouvellement des jetons) |
| `JWT_MAX_SESSION_AGE` | `P30D` | Transmis au backend (durée maximale absolue d'une session) |
| `COOKIE_SECURE` | `auto` | Transmis au backend (cookie de session `Secure`) |
| `LOGIN_MAX_ATTEMPTS`, `LOGIN_LOCK_DURATION` | `5`, `PT15M` | Transmis au backend (blocage après échecs de connexion) |
| `ROADMAP_SEED` | `true` | Transmis au backend (chargement de la roadmap de base) |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_ADDRESS` | `smtp.ionos.fr`, `587`, boîte IONOS du projet | Transmis au backend (envoi des emails de vérification) |
| `MAIL_PASSWORD` | vide | Transmis au backend. **À définir dans `.env`** : sans lui, l'envoi échoue et aucun nouveau compte ne peut être activé. |
| `MAIL_PROTOCOL`, `MAIL_AUTH`, `MAIL_STARTTLS`, `MAIL_SSL`, `MAIL_DEBUG`, `MAIL_FROM_NAME`, `EMAIL_VERIFICATION_TTL` | voir backend (`MAIL_DEBUG` : `false`) | Transmis au backend |
| `APP_PUBLIC_URL` | `https://${TLS_SERVER_NAME}:${HTTPS_PORT}${BASE_HREF}` (recette, soit `https://localhost:443/`), `http://localhost:8080/test/learn-ai/` (test) | Transmis au backend (base des liens des emails, URL absolue obligatoire) |
| `MAIL_VOLUME_MAX`, `MAIL_VOLUME_WINDOW`, `MAIL_ALERT_TO`, `MAIL_ALERT_INTERVAL`, `MAIL_ALERT_WEBHOOK_URL` | voir backend | Transmis au backend (plafond global d'emails, alertes à l'exploitant) |
| `TRUSTED_PROXIES` | vide (recette), `10.0.0.0/8 172.16.0.0/12 192.168.0.0/16` (test) | Transmis au conteneur web (adresse cliente réelle derrière un proxy amont) |
| `MONGO_IMAGE` | `mongo:4.4` (choisie automatiquement par `scripts/deploy.sh`) | Image MongoDB. 4.4 n'est plus maintenue mais ne requiert pas l'instruction CPU AVX ; **cible : `mongo:7`** sur un processeur compatible (voir « Passer à MongoDB 7 »). |
| `BASE_HREF` | `/` (recette), `/test/learn-ai/` (test) | Transmis au build de l'interface |
| `STYLEGUIDE` | `false` (recette), `true` (test) | Transmis au build de l'interface : page de référence de la charte `/styleguide` (dans l'environnement de test : `/test/learn-ai/styleguide`) |
| `MONGODB_DATABASE` | `learnai` | Recette uniquement : nom de la base |
| `MONGODB_USERNAME`, `MONGODB_PASSWORD` | vides | Accès authentifié à MongoDB : transmis au backend ET au service `mongo` (`MONGO_INITDB_ROOT_USERNAME`/`_PASSWORD` de l'image officielle), qui crée ce compte administrateur au **premier démarrage d'un volume vide** et active alors l'authentification. Vides = MongoDB sans authentification, joignable seulement par le réseau interne de la pile (aucun port publié) |
| `MONGODB_AUTH_DATABASE` | `admin` | Base d'authentification transmise au backend |
| `HTTP_PORT` | `80` | Recette uniquement : port publié en HTTP (redirige vers HTTPS) |
| `HTTPS_PORT` | `443` | Recette uniquement : port publié en HTTPS (utilisé aussi dans la redirection) |
| `TLS_SERVER_NAME` | `localhost` | Recette uniquement : nom couvert par le certificat de l'autorité locale (si aucun certificat n'est fourni), et domaine du certificat Let's Encrypt (service `acme`) |
| `TLS_HSTS`, `TLS_HSTS_MAX_AGE`, `TLS_HSTS_INCLUDE_SUBDOMAINS`, `TLS_HSTS_PRELOAD`, `TLS_TRUSTED_CA_FILE`, `TLS_RENEW_BEFORE_DAYS`, `TLS_WATCH_INTERVAL` | `auto`, `31536000`, `false`, `false`, `/etc/nginx/certs/trusted-ca.pem`, `30`, `60` | Recette uniquement : transmis au conteneur web (voir ci-dessous) |
| `COMPOSE_PROFILES` | vide | `acme` : démarre aussi le service `acme` (certificat Let's Encrypt automatique) |
| `ACME_EMAIL` | vide | Service `acme` : adresse de contact de l'autorité (obligatoire avec le profil `acme`) |
| `ACME_STAGING` | `false` | Service `acme` : `true` = autorité de test de Let's Encrypt (certificat non reconnu, pour valider la procédure sans atteindre les limites de l'autorité) |
| `ACME_SERVER` | vide | Service `acme` : URL d'annuaire ACME d'une autre autorité (facultatif) |
| `ACME_RENEW_INTERVAL` | `43200` | Service `acme` : secondes entre deux tentatives de renouvellement (certbot ne renouvelle qu'à moins de 30 jours de l'expiration) |
| `APP_VERSION` | `latest` | Recette uniquement : étiquette des images construites (`learn-ai-backend`, `learn-ai-web`) |

### Conteneur web (Nginx)

L'interface est servie entièrement par ce conteneur, sans aucune ressource externe (polices et icônes comprises). Les fichiers versionnés de `assets/` sont mis en cache un an ; les polices (`assets/fonts/*.woff2`) portent explicitement `Cache-Control: public, max-age=31536000, immutable`. Le thème clair/sombre est appliqué par un petit script en ligne de `index.html` (aucune politique CSP ne l'interdit ; une CSP future devra l'autoriser par empreinte).

| Variable | Défaut | Description |
|---|---|---|
| `TLS_ENABLED` | `false` | `true` : HTTPS sur le port 8443 du conteneur, le port 8080 redirige vers HTTPS. `false` : HTTP sur 8080 (TLS assuré par un proxy amont). Toute autre valeur empêche le démarrage. |
| `TLS_CERT_FILE`, `TLS_KEY_FILE` | `/etc/nginx/certs/tls.crt`, `/etc/nginx/certs/tls.key` | Certificat (chaîne complète) et clé privée au format PEM |
| `TLS_SERVER_NAME` | `localhost` | Nom couvert par l'autorité locale et son certificat (`localhost` couvre aussi `127.0.0.1` ; une adresse IPv4 est acceptée) |
| `TLS_LOCAL_CA_DIR` | `/etc/nginx/certs/local-ca` | Autorité locale (clé privée, droits 700) dans le volume `web-certs` ; son certificat public est copié dans `/etc/nginx/certs/learnai-local-ca.crt` et servi sur `https://<nom>/learnai-local-ca.crt` |
| `TLS_LOCAL_CA_DAYS`, `TLS_LOCAL_CERT_DAYS` | `3650`, `365` | Durées de validité (jours) de l'autorité locale et du certificat qu'elle émet |
| `TLS_RENEW_BEFORE_DAYS` | `30` | Certificat de l'autorité locale renouvelé automatiquement à moins de N jours de l'expiration ; certificat fourni (copié ou `acme`) : avertissement dans le journal du conteneur `web` (au démarrage puis une fois par jour), jamais remplacé |
| `HTTPS_PUBLIC_PORT` | `443` | Port HTTPS vu par le navigateur, utilisé dans la redirection HTTP → HTTPS |
| `TLS_HSTS` | `auto` | En-tête `Strict-Transport-Security` en HTTPS. `auto` : envoyé seulement si le certificat est reconnu par une autorité de `TLS_CA_BUNDLE` ou de `TLS_TRUSTED_CA_FILE` (jamais avec l'autorité locale, sinon l'avertissement du navigateur ne pourrait plus être accepté sur les postes où elle n'est pas installée). `true` : toujours (déconseillé sans vrai certificat). `false` : jamais. Toute autre valeur empêche le démarrage. Sans effet en HTTP (`TLS_ENABLED=false` : le proxy amont s'en charge). |
| `TLS_HSTS_MAX_AGE` | `31536000` (1 an) | Durée `max-age` de HSTS, en secondes |
| `TLS_HSTS_INCLUDE_SUBDOMAINS` | `false` | `true` : ajoute `includeSubDomains` (TOUS les sous-domaines devront alors être en HTTPS valide) |
| `TLS_HSTS_PRELOAD` | `false` | `true` : ajoute `preload` (inscription possible sur hstspreload.org, quasi irréversible) ; exige `TLS_HSTS_INCLUDE_SUBDOMAINS=true` et `TLS_HSTS_MAX_AGE` ≥ 31536000, sinon le démarrage est refusé |
| `TLS_TRUSTED_CA_FILE` | `/etc/nginx/certs/trusted-ca.pem` | Autorité interne d'entreprise (PEM), déployée sur tous les postes : un certificat qu'elle signe active HSTS en mode `auto`. Ignoré si absent |
| `TRUSTED_PROXIES` | vide | Adresses ou plages CIDR (séparées par espaces ou virgules) des proxys amont de confiance. Pour une requête venant de l'un d'eux, Nginx prend comme adresse cliente la dernière adresse de `X-Forwarded-For` qui n'est pas un proxy de confiance (`real_ip_recursive`), puis la transmet seule au backend : les limites par IP (inscription, connexion) s'appliquent à chaque visiteur et non au proxy. Vide = conteneur exposé directement (l'en-tête du client est ignoré). Toute valeur qui n'est pas une adresse empêche le démarrage. Si un proxy de confiance n'envoie **pas** `X-Forwarded-For`, tous ses visiteurs ont la même adresse : Nginx le signale au backend (en-tête `X-LearnAI-Shared-Address` portant le secret partagé, fichier généré `learnai-client-address.conf`), qui distingue alors les navigateurs par le cookie `LEARNAI_VISITOR` (limites par navigateur sous le plafond `REGISTER_SHARED_MAX_ATTEMPTS`), ne bloque plus cette adresse entière à la connexion (les blocages par compte restent) et l'écrit dans son journal (au plus une fois par heure) : configurer le proxy pour qu'il envoie `X-Forwarded-For`. |
| `SHARED_ADDRESS_SECRET`, `SHARED_ADDRESS_SECRET_FILE` | vide ; compose : fichier `/run/learnai-proxy/shared-address-secret` (volume `proxy-secret`, lecture seule) | Secret recopié dans l'en-tête d'adresse partagée (le même que celui du backend). Absent : l'adresse partagée n'est pas signalée (avertissement au démarrage). Valeur invalide (caractères hors `A-Z a-z 0-9 - _`, moins de 32) : démarrage refusé |
| `TLS_CA_BUNDLE` | `/etc/ssl/certs/ca-certificates.crt` | Autorités publiques de confiance utilisées par `TLS_HSTS=auto` |
| `TLS_WATCH_INTERVAL` | `60` | En HTTPS : toutes les N secondes, entretien du certificat (renouvellement local, avertissement d'expiration) puis, si `tls.crt`/`tls.key` ont changé, la configuration est régénérée (HSTS compris), validée par `nginx -t` puis Nginx est rechargé sans coupure. `0` : pas de surveillance (redémarrer `web` après un changement). |

## Démarrage en développement

1. Démarrer un MongoDB local sur le port 27017.
2. Backend : `cd backend && mvn spring-boot:run` (API sur http://localhost:8080).
3. Interface : `cd frontend && npm install && npm run dev` (Vite relaie `/api` vers le port 8080).

## Initialisation de la roadmap

Au démarrage, le backend exécute le script d'initialisation `RoadmapSeeder`, qui lit tous les fichiers `backend/src/main/resources/roadmap/*.json` (motif `ROADMAP_SEED_PATTERN`, un fichier par roadmap ; aujourd'hui `ai-engineer.json`) et écrit chaque roadmap, ses étapes et ses cours dans MongoDB (collections `roadmaps`, `steps`, `courses`).

- Ajouter une roadmap : déposer son fichier JSON dans ce dossier (identifiants de roadmap, d'étapes et de cours uniques sur l'ensemble des fichiers, sinon le démarrage échoue avant toute écriture), avec pour chacun de ses cours son contenu (`courses/<courseId>.md`) et son examen (`exams/<courseId>.json`), et éventuellement son questionnaire de positionnement (`placement/<roadmapId>.json`). Elle apparaît alors dans le sélecteur de roadmap de l'interface.
- Une roadmap dont le fichier est retiré est supprimée de la base au démarrage suivant, avec ses étapes et ses cours (avertissement dans le journal). La roadmap par défaut ne l'est jamais. Les données des apprenants (progression, tentatives d'examen, positionnement) sont conservées : elles réapparaissent si la roadmap est remise. `ROADMAP_PRUNE_REMOVED=false` la conserve (avertissement seulement).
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
        { "id": "python-basics", "title": "Python Basics", "summary": "..." }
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
- Code : blocs délimités par trois accents graves suivis du langage pour la coloration. Tous les langages de highlight.js (environ 190 : `python`, `bash`, `sql`, `java`, `typescript`, `yaml`, `dockerfile`, `haskell`, `lua`, `elixir`, `matlab`…) sont pris en charge avec leurs alias (`py`, `sh`, `js`, `ts`, `yml`, `toml`, `html`, `hs`…), chargés seulement s'ils sont utilisés ; la liste est tirée automatiquement du highlight.js installé (rien à ajouter à la main). Seul un nom inconnu de highlight.js (par exemple `cobol`) s'affiche sans couleur.
- Formules : `$...$` dans le texte, `$$ ... $$` sur des lignes séparées pour une formule centrée (syntaxe LaTeX, rendue par KaTeX). KaTeX n'est téléchargé que si la section contient une vraie formule au sens de ces délimiteurs : un montant comme « $5 and $10 », un `\$` échappé ou un `$` dans du code ne le déclenchent pas. À l'inverse, `$5$` est une formule ; écrire `\$5` pour un prix collé à un `$`.
- Images : placées dans `backend/src/main/resources/courses/assets/` et référencées par un chemin relatif, ex. `![Description](assets/vector-addition.svg)`. Elles sont servies publiquement par l'API sous `/api/courses/assets/`.
- Le HTML brut n'est pas interprété (il est affiché tel quel, par sécurité).

La durée estimée d'un cours est calculée, jamais saisie : lecture (somme des temps de lecture des sections, 200 mots par minute, arrondi à la minute supérieure par section) + pratique (par exemple de code, hors blocs `text`/`plaintext` : 1 minute + 1 minute par tranche de 5 lignes non vides, plafonné à 15 minutes ; multiplié selon la difficulté : sans annotation, elle est déduite de la structure du code (code linéaire = facile x0,5 ; structures de contrôle, définitions, imbrication, constructions avancées = normal x1 ou difficile x2) ; l'auteur peut l'imposer dans la ligne d'ouverture du bloc, ```` ```python difficulty=hard ```` ou `difficulty=easy`/`normal`, ou fixer la durée, `practice=10` ; `practice=0` = exemple à lire seulement ; valeur invalide refusée au chargement) + examen (1 minute par question de l'examen du cours). La même valeur est affichée dans la roadmap et en en-tête du cours (avec son détail). Le fichier de roadmap ne doit donc pas contenir de `durationMinutes` : un fichier qui en déclare est refusé au chargement.

Avant d'intégrer un cours nouveau ou modifié, il doit être relu et sa relecture inscrite dans le registre `backend/src/main/resources/course-reviews.json` (procédure dans `05-redaction-des-cours.md`) : sinon les tests échouent. De même, toute modification d'une traduction française OU de sa source anglaise exige d'inscrire la relecture de la traduction dans `backend/src/main/resources/translation-reviews.json` (`python3 scripts/translation-review.py record <unité> …`, voir `05-redaction-des-cours.md`).

## Questionnaire de positionnement

Chaque roadmap peut avoir son questionnaire, décrit dans `backend/src/main/resources/placement/<roadmapId>.json` (en anglais ; aujourd'hui seulement `ai-engineer.json`, obligatoire). Une roadmap sans fichier n'a pas de positionnement (l'interface ne le propose pas). Format :

- `goalQuestion` : question d'objectif ; chaque option a un libellé et un conseil (`focus`) affiché avec le résultat.
- `domains` : la banque de questions par thème, un thème par module de la roadmap (`stepId`, un seul thème par module), dans l'ordre de la roadmap ; `knowledge` contient les questions du thème (`correctOptionId` désigne la bonne réponse, jamais envoyée au navigateur ; prévoir une option `idk` « I don't know »). Un thème dont le score atteint 80 % valide tous les cours de son module.
- `levels` : niveaux de départ, un par nombre de thèmes maîtrisés à la suite (0 à nombre de thèmes).
- `estimatedSeconds` : durée estimée de chaque question ; le total doit rester sous 10 minutes et le nombre de questions (objectif compris) entre 10 et 21 ; chaque thème compte au moins 5 questions (une erreur tolérée au seuil de 80 %).

Le fichier est relu à chaque démarrage. Chaque contenu différent est une nouvelle version (empreinte calculée automatiquement, rien à incrémenter à la main), copiée dans la collection `placement_questionnaires` : modifier le fichier ne change pas l'affichage des résultats déjà enregistrés, qui gardent les libellés de leur version. Les résultats sont stockés dans la collection `placement_results` ; le choix d'ignorer le questionnaire dans `placement_skips` (un document par apprenant et par roadmap).

## Tests

- Tout : `./devpilot-verify.sh` à la racine (compilation, tests backend, tests de la configuration de déploiement, tests Vitest, build de l'interface). Aucun service externe ni Docker n'est requis : les tests d'intégration utilisent un serveur MongoDB en mémoire.
- Bibliothèque partagée `prose-markdown` (découpage Markdown des contrôles de langue, dépendance d'exécution du backend) : construite automatiquement, dans le même réacteur Maven que ses consommateurs, par l'agrégateur `pom.xml` à la racine du dépôt ; aucune installation préalable (`mvn install`) n'est nécessaire, et c'est toujours la version actuelle de ses sources qui est utilisée. Les images Docker du backend et de l'interface se construisent avec la RACINE du dépôt comme contexte (`docker build -f backend/Dockerfile .`, `docker build -f frontend/Dockerfile .` ; `.dockerignore` racine en liste blanche : `prose-markdown/`, `backend/`, `frontend/` sans `node_modules`/`dist`, et deux scripts) ; les fichiers compose le font déjà.
- Hôte du bac à sable (story #161) : `python3 scripts/sandbox-host-check.py [--probe] [--json]` dit si l'hôte peut isoler le bac à sable dans le mode demandé (`CODE_SANDBOX_ISOLATION`, `SANDBOX_RUNTIME`) : version du noyau (>= 5.13), Landlock actif (`/sys/kernel/security/lsm`, sinon ajouter `landlock` au paramètre de démarrage `lsm=`), version de Docker et profil seccomp (Docker >= 23.0 pour que le profil par défaut autorise les appels Landlock), runtime gVisor `runsc` ; `--probe` construit l'image et lance un ESSAI RÉEL dans le conteneur `sandbox` (même runtime, profil seccomp, utilisateur 1001 : `sandbox_server.py --probe-isolation`), qui fait foi. `scripts/deploy.sh` l'exécute avant toute action : refus => code 6, rien n'est démarré (sans ce contrôle le bac à sable s'arrêterait et les exercices répondraient 503). Conseils affichés : activer Landlock, mettre Docker à jour, `SANDBOX_RUNTIME=runsc CODE_SANDBOX_ISOLATION=kernel` si gVisor est installé, ou `CODE_SANDBOX_ISOLATION=auto` assumé (crochet d'audit seul).
- Bac à sable des exercices de code (Python 3 seul, sans Docker) : `python3 -m unittest discover -s sandbox/tests` (notation, délai de 10 s, blocage du réseau, des fichiers système et des processus, isolation Landlock réelle si le noyau la permet, file partagée, exercices livrés exécutés avec leur solution) ; démarrage réel du bac à sable : `scripts/sandbox-smoke-checks.sh` (dans les conteneurs via `DOCKER_SMOKE=1 ./devpilot-verify.sh`, sans Docker par `deploy-tests/sandbox-smoke.test.mjs`) ; inclus dans `./devpilot-verify.sh`, la CI (job `deployment`) et l'image `sandbox` si `RUN_TESTS=true`. Essai local de bout en bout : `python3 sandbox/sandbox_server.py --dir /tmp/learnai-sandbox` puis le backend avec `CODE_SANDBOX_DIR=/tmp/learnai-sandbox` (hors conteneur, les exécutions gardent l'utilisateur courant : avertissement au démarrage).
- Backend seul, depuis la racine du dépôt : `mvn -pl backend -am test` (un test précis : ajouter `-Dtest=NomDuTest -Dsurefire.failIfNoSpecifiedTests=false`). `cd backend && mvn test` reste possible si l'artefact `prose-markdown` a été installé (`mvn -pl prose-markdown install`).
- Codes des messages de l'API et traductions : après l'ajout ou la modification d'un code (`backend/.../error/ErrorCode.java` ou `SuccessCode.java`), lancer les tests du backend (hors CI, `ErrorCodeExportTest` régénère `frontend/src/locales/error-codes.json` ; en CI ou avec `CI` non vide, il échoue si le fichier est périmé : `LEARNAI_UPDATE_TRIAGE=1 mvn -pl backend -am test -Dtest=ErrorCodeExportTest -Dsurefire.failIfNoSpecifiedTests=false` le réécrit), ajouter `errors.<CODE>` dans `frontend/src/locales/fr.json` et `en.json` (ou `locales/admin/` pour un code de l'administration), puis `cd frontend && npm run check:locales`. Textes des emails : `backend/src/main/resources/messages_en.properties` et `messages_fr.properties` (mêmes clés, apostrophe écrite `''`, vérifié par `EmailTemplatesTest`).
- Contrôle rédactionnel des cours (grammaire, style, orthographe en anglais britannique, LanguageTool ; environ 65 Mo de dépendances téléchargées une fois par Maven), depuis la racine : `mvn -pl content-check -am verify` (ne compile rien du dossier `backend`) (inclus dans `./devpilot-verify.sh` et la CI, job `content`). Voir `05-redaction-des-cours.md`.
- Diffusion publique : `LEARNAI_RELEASE=1 ./devpilot-verify.sh` exige aussi une relecture HUMAINE de chaque traduction française, termes techniques et réponses acceptées confirmés un par un (`scripts/translation-review.py check --require-human`, fiches `translation-review.py sheet --pending`). `python3 scripts/human-reviews.py` résume les relectures humaines restantes (traductions, glossaire, jeu de captures de la CI) avec la prochaine commande de chacune (`--prepare` écrit en plus les fiches à cocher et le dossier de relecture `review-sheets/human-reviews.md` à remettre à l'expert, sans jamais réécrire une fiche déjà en partie cochée ; `--record --reviewer "<nom>" --notes "…"` inscrit ensuite en une fois tout ce que l'expert a entièrement coché ; `--fetch-ci`, avec `GITHUB_TOKEN`, récupère en une fois le jeu de captures de la CI absent et les preuves CI non valides) ; avec `LEARNAI_RELEASE=1`, `devpilot-verify.sh` le lance en mode `--strict` (échec s'il en reste). Il exige en plus que chaque cours ait été relu par un expert humain dans sa version actuelle, avec confirmation une à une de ses affirmations vrai/faux, de ses liens question → section, de ses points clés et de ses flashcards rédigées (fiche de relecture cochée, `record --kind human --sheet`) (`scripts/course-review.py check --require-human` et `CourseReviewRegisterTest.publicReleaseRequiresAHumanReviewOfEveryCourse`) ; `python3 scripts/course-review.py status` affiche l'état de chaque cours, ; `python3 scripts/course-review.py sheet --items [--limit N]` prépare une seule fiche des affirmations vrai/faux et des liens question → section encore à confirmer (liens les plus douteux d'abord d'après le rapport `backend/target/section-link-triage.json` écrit par les tests du backend ; `--limit` = un lot des N éléments prioritaires), que l'expert peut cocher en partie puis inscrire avec `confirm --sheet review-sheets/items.md --reviewer "<nom>"` ; `python3 scripts/course-review.py sheet --pending` prépare dans `review-sheets/` (ignoré par git) une fiche de relecture par cours à confier à l'expert (voir `05-redaction-des-cours.md`).
- Tests sur un vrai MongoDB (index TTL, concurrence, plans d'exécution, délai réel connexion + roadmap de 100 modules), ignorés par défaut :
  - **sans Docker** : `scripts/real-mongo-tests.sh` (exécuté par défaut par `./devpilot-verify.sh` dès que la plate-forme le permet, `REAL_MONGO=auto` ; `REAL_MONGO=1` l'exige, `REAL_MONGO=0` le saute) télécharge une fois MongoDB dans `.cache/mongodb` (empreinte SHA-256 vérifiée) : **7.0** (version de production) si le processeur le permet (Linux x86_64 avec AVX, Linux aarch64 ARMv8.2, macOS Intel ou Apple Silicon), sinon 4.4 (bibliothèque OpenSSL 1.1 ajoutée si le système ne l'a pas) ; `REAL_MONGO_VERSION=4.4` ou `7.0` impose la version (7.0 sous Linux exige OpenSSL 3). Le script démarre un `mongod` sur une base jetable (port `REAL_MONGO_PORT`, 27099) et lance ces tests contre lui. Variables : `LEARNAI_TEST_MONGO=hôte:port` (serveur déjà démarré, toute version ; `LEARNAI_TEST_MONGO_MAJOR` pour vérifier sa version), `MONGOD` (binaire existant) ;
  - avec Docker : `mvn -pl backend -am test -Dtest='Real*IntegrationTest,*RealMongoIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dlearnai.test.mongo-image=mongo:7` (depuis la racine) (Testcontainers, image au choix, défaut `mongo:7`).
- Tests de mise en page du front dans un vrai navigateur (mode navigateur de Vitest, Chromium via Playwright, sans Docker ni sudo ; accès Internet requis au premier lancement) : `scripts/browser-tests.sh` (`--captures <dossier>` enregistre aussi les captures desktop/mobile de revue, par exemple `docs/captures`). `./devpilot-verify.sh` les exécute par défaut (`BROWSER_TESTS=auto`) dès que `scripts/browser-tests.sh --supported` le permet (Linux x86_64 Debian/Ubuntu ou macOS) ; `BROWSER_TESTS=1` les exige, `0` les saute ; autre distribution : `BROWSER_LIBS=off` une fois les dépendances de Chromium installées. En CI : job `frontend-browser` dans l'image Docker `mcr.microsoft.com/playwright` (captures en artefact).
- Test navigateur de bout en bout (Playwright, Chromium ; accès Internet requis au premier lancement) : `scripts/e2e.sh`. `./devpilot-verify.sh` l'exécute par défaut (`E2E=auto`) dès que la machine le permet (`scripts/e2e.sh --supported` : Linux x86_64 Debian ou Ubuntu, ou macOS, avec Java, Python 3, curl et Node.js ; sinon il est sauté avec la raison, et reste exécuté par la CI) ; `E2E=1` l'exige (échec s'il ne peut pas tourner), `E2E=0` le saute. Autre distribution Linux : installer les dépendances (`sudo npx playwright install-deps chromium`) puis `E2E_BROWSER_LIBS=off E2E=1 ./devpilot-verify.sh`. Deux projets Playwright : `desktop` (1280 px) et `mobile` (375 px). Scénarios : inscription, connexion puis affichage du tableau de bord d'une roadmap de 100 modules (vraie roadmap + cours supplémentaires) en moins de 2 secondes (desktop) ; copie d'un exemple de code (deux projets) ; écrans refondus sur la charte (`e2e/tests/charter.spec.mjs` : axe-core WCAG AA en français et en anglais, aucun défilement horizontal même en pseudo-langue, bouton « Copy » au clavier et au toucher, captures de référence, un jeu par environnement de rendu (`E2E_SCREENSHOT_SET` : `local` par défaut = `e2e/tests/__screenshots__/charter/`, `ci` en CI = `e2e/tests/__screenshots__/ci/charter/`) : comparées si la machine rend le texte comme celle qui a enregistré le jeu, sinon jointes au rapport, ou ÉCHEC avec `E2E_SCREENSHOTS_STRICT=1` (CI) ; capture absente : enregistrée (en mode strict, le test échoue en plus : la capture est à relire puis committer) ; `E2E_UPDATE_SCREENSHOTS=1` le réenregistre, `E2E_SCREENSHOTS=off` les désactive, `E2E_GREP=charter` ne rejoue que ces scénarios) ; aucun jeton CSRF refusé de la connexion à la reconnexion après déconnexion (`e2e/tests/csrf.spec.mjs`) ; sélecteur de langue « FR | EN » dans les deux projets (`e2e/tests/language.spec.mjs` : place dans l'en-tête, clavier, nom accessible, focus et état de la page conservés sans rechargement, mémoire locale, langue du compte retrouvée dans un second contexte de navigateur, échec d'enregistrement simulé puis relance).
  - `E2E_STACK=local` (défaut), **sans Docker** : vrai MongoDB 4.4 local (même téléchargement que `scripts/real-mongo-tests.sh`), backend lancé depuis son jar (`E2E_API_PORT`, 18091), interface construite puis servie par `vite preview` qui relaie `/api` (`E2E_PORT`, 18090). Chromium est installé par `npx playwright install chromium` ; sous Debian ou Ubuntu, s'il manque des bibliothèques système, `scripts/e2e-browser-libs.py` télécharge les paquets nécessaires (signature de l'index vérifiée par `gpgv`, SHA-256 de chaque paquet) et les extrait dans `.cache/e2e-browser-libs`, sans sudo (`E2E_BROWSER_LIBS=off` pour s'en passer ; ailleurs : `npx playwright install-deps`). Aucune liste de paquets n'est maintenue dans le dépôt : elle vient du Playwright installé (`e2e/browser-deps.mjs` lit sa table `nativeDeps`, celle de `playwright install-deps`, pour la distribution courante : paquets de Chromium puis correspondance bibliothèque -> paquet) ; une bibliothèque qu'elle ne connaît pas est cherchée dans l'index `Contents` de la distribution (téléchargé une fois, SHA-256 vérifié) ; si aucun paquet ne la fournit, le script échoue en la nommant.
  - `E2E_STACK=remote` : **recette de livraison** après fusion sur `main` et déploiement de test. Rien n'est construit ni démarré : seul le test de copie est rejoué dans Chromium contre l'application déjà déployée (connexion, ouverture du cours `python-basics`, clic sur **Copy**, relecture du presse-papiers, seconde copie réannoncée). Variables obligatoires, contrôlées avant toute installation : `E2E_BASE_URL` (adresse absolue terminée par `/`, par exemple `https://hote/test/learn-ai/`), `E2E_EMAIL` et `E2E_PASSWORD` d'un compte ACTIF existant (à fournir dans l'environnement, jamais dans le dépôt ; le mot de passe n'est ni affiché ni passé en argument). Par défaut, ce sont `ACCEPTANCE_ACCOUNT_EMAIL`/`ACCEPTANCE_ACCOUNT_PASSWORD` : le compte de recette que le backend déployé crée lui-même au démarrage (même `.env`). Le test vérifie aussi, dans l'arbre d'accessibilité de Chromium, que la seconde copie vide puis réécrit la région annoncée. Procédure complète : `06-recette-de-livraison.md` ; `scripts/delivery-acceptance.sh <url>` enchaîne contrôle du compte de recette, santé de l'application, ce test et un compte rendu daté. Exemple : `E2E_STACK=remote E2E_BASE_URL=https://hote/test/learn-ai/ E2E_EMAIL=... E2E_PASSWORD=... scripts/e2e.sh`. Seule la progression de lecture du compte utilisé est écrite (cours commencé, section 1 lue) : prévoir un compte dédié à la recette. À exécuter par DevPilot ou un opérateur à chaque livraison touchant le front.
  - Répétition de la recette : en modes `local` et `docker`, le backend démarre avec un compte de recette (mot de passe tiré au hasard à chaque exécution, jamais écrit) et, après le scénario complet, le mode `remote` est rejoué CONTRE CETTE PILE (mêmes commandes, vrai navigateur, vraie application) : le mode remote est ainsi validé à chaque exécution de `./devpilot-verify.sh` et de la CI. `E2E_REMOTE_REHEARSAL=0` saute cette répétition.
  - `E2E_STACK=docker` : pile Docker complète (Nginx HTTPS) avec la surcharge `e2e/docker-compose.e2e.yml` (roadmap de 100 modules, `MAIL_HOST` vide : le lien de vérification est lu dans le journal du backend), arrêtée et volumes supprimés à la fin. C'est le mode de la CI. Dans les deux piles de test (locale et Docker), la limite d'inscription par adresse est relevée et la preuve de travail n'est pas adaptative : les scénarios créent plusieurs dizaines de comptes depuis la même adresse. À ne pas utiliser sur une base de recette réelle (la roadmap est remplacée).
  - Mesure : chaque passage ouvre un contexte de navigateur neuf (cache vide) et simule un client distant (latence ajoutée à chaque requête et débit limité par Chromium) ; un passage d'échauffement est écarté puis c'est la **médiane** de plusieurs passages qui doit rester sous 2 s, ce qui évite qu'une mesure ralentie par une machine chargée fasse échouer le test. Variables : `E2E_LATENCY_MS` (80), `E2E_DOWNLOAD_KBPS` (10000), `E2E_UPLOAD_KBPS` (5000), `E2E_RUNS` (5), `E2E_WARMUP` (1), `E2E_BASE_URL` (mode docker, défaut `https://localhost`).
- Migration des contenus localisés sur une copie restaurée (story #128, Docker requis) : `scripts/localized-migration-test.sh [--archive <sauvegarde mongodump>]`. Sans archive, le script fabrique une copie au format d'avant la migration (base remplie par le backend, textes remis en chaînes, données d'apprenant ajoutées) ; il la restaure par `mongorestore --drop` dans un MongoDB neuf, relève les nombres de progressions, tentatives, cartes et jours d'apprentissage et les échéances de révision, démarre le backend (1er passage de la migration `014-localized-content`), retire l'entrée 014 du journal `schema_migrations`, redémarre le backend (2e passage : 0 document modifié, aucun avertissement `overwrittenEdits`, aucune révision ajoutée au journal des questions) puis compare les relevés. `./devpilot-verify.sh` l'exécute si Docker est accessible (`LOCALIZED_MIGRATION_TEST=auto` ; `1` l'exige, `0` le saute) ; la CI l'exécute toujours (job `localized-migration`). Variables : `MONGO_IMAGE`, `BACKEND_IMAGE` (image déjà construite), `LOCALIZED_MIGRATION_PROJECT`.
- Interface seule : `cd frontend && npm run check:locales && npm run lint:style && npm test` (`lint:style` : aucune couleur ni taille en dur dans les écrans refondus sur la charte, voir `03-architecture.md`) (`check:locales` : `fr.json` et `en.json` de `src/locales/` et de chaque sous-dossier ont exactement les mêmes clés, sans valeur vide).
- Configuration de déploiement seule :

```bash
npm ci --prefix deploy-tests
eval "$(python3 scripts/deploy-test-tools.py --acme)"
REQUIRE_REAL_TOOLS=1 node --test deploy-tests/*.test.mjs
```

  `scripts/deploy-test-tools.py` télécharge une fois, sans root ni Docker, dans `.cache/deploy-tools` : le **vrai nginx** (paquet nginx.org de la version de l'image `web`), **certbot** (version de l'image `acme`, installé par pip en versions exactes) et **Pebble** (autorité ACME de test de Let's Encrypt) avec son serveur DNS de test ; empreintes SHA-256 épinglées. Couverture : fichiers compose (vrai parseur YAML, interpolation), Dockerfiles, configuration Nginx en arbre de directives ; `nginx -t` du vrai nginx sur les configurations produites par le vrai `40-learnai-site.sh` ; chaque règle de l'analyseur confrontée au vrai nginx ; site HTTPS servi pour de vrai et contrôlé par `scripts/smoke-checks.sh` (même script que le démarrage Docker) ; renouvellement du certificat local avec vrai rechargement ; service `acme` réel (certbot obtient un certificat de Pebble par défi HTTP-01 servi par nginx, crochet, surveillance, certificat servi et reconnu) ; logique de `scripts/docker-smoke-test.sh` avec `docker` simulé. Sans les outils (et sans `REQUIRE_REAL_TOOLS=1`), les tests réels sont sautés ; `DEPLOY_REAL_TOOLS=0 ./devpilot-verify.sh` les saute volontairement.
- Démarrage réel des conteneurs (Docker et Docker Compose v2 requis, ports 18080 et 18443 libres) : `scripts/docker-smoke-test.sh`, ou `DOCKER_SMOKE=1 ./devpilot-verify.sh` pour l'ajouter à la vérification complète. Le script valide les deux fichiers compose, construit et démarre la pile de recette (projet `learn-ai-smoke`, ports de test, volumes séparés de la recette) jusqu'à ce que tous les services soient « healthy », puis contrôle avec `scripts/smoke-checks.sh` : autorité locale téléchargeable et certificat accepté sans `-k` une fois celle-ci installée, `/api/health` en HTTPS (`{"status":"UP"}`) sans HSTS, la page d'accueil, la redirection HTTP → HTTPS (301 avec la bonne adresse `Location`), le cookie CSRF (`Secure`, `SameSite=Strict`) et le refus d'un POST sans jeton (403) puis son acceptation avec jeton (401 pour un compte inconnu : en-têtes et cookies bien relayés par Nginx). Il vérifie aussi l'accès MongoDB authentifié (identifiants aléatoires propres à l'exécution, injectés par `MONGODB_USERNAME`/`MONGODB_PASSWORD` : accès anonyme refusé, backend sain donc authentifié) et la conservation des données : une donnée témoin est écrite, la pile arrêtée (`down` sans `-v`) puis redémarrée, et la donnée relue dans le volume `mongo-data`. Il démarre ensuite la pile DevPilot (projet `learn-ai-smoke-devpilot`) et vérifie depuis le conteneur `web` la santé et le préfixe `/test/learn-ai/`. Tout est arrêté et les volumes de test supprimés à la fin ; en cas d'échec, les journaux des conteneurs sont affichés et le code de sortie est non nul. Après chaque `docker compose up --wait` (recette, recette redémarrée, DevPilot), l'état réel des conteneurs est relu par `scripts/compose-wait-check.py` (chaque service en cours d'exécution, sain s'il a un contrôle de santé, image du moteur d'exécution Python saine) et consigné dans `compose-wait-report.jsonl`, avec la version du moteur Docker et de Compose et l'identifiant de chaque conteneur ; `python3 scripts/compose-wait-check.py check compose-wait-report.jsonl --expect recette,recette-restart,devpilot --require-real-engine` relit ce rapport et refuse un relevé simulé (sorties enregistrées) ou sans moteur identifié. Variables : `SMOKE_HTTP_PORT`, `SMOKE_HTTPS_PORT`, `SMOKE_PROJECT`, `SMOKE_DEVPILOT=0` (recette seule), `SMOKE_KEEP=1` (laisser les piles démarrées), `SMOKE_WAIT_TIMEOUT` (300 s), `MONGO_IMAGE`, `SMOKE_WAIT_CHECK=0` (sauter ce relevé), `SMOKE_WAIT_REPORT` (chemin du rapport). Preuve versionnée (story #302) : seul le job CI « images » produit un relevé accepté par `--require-real-engine` ; il en tire `compose-wait-evidence.json` (`compose-wait-check.py record compose-wait-report.jsonl --run-url <adresse du run>`, artefact `smoke-report-*`), à committer sous `acceptance/compose-wait-evidence.json`. `python3 scripts/compose-wait-check.py evidence [--strict] [--json]` indique `missing`, `stale` (un fichier compose a changé depuis) ou `valid` ; `devpilot-verify.sh` l'affiche (échec en `--strict` si `LEARNAI_RELEASE=1`).

### Moteur d'exécution Python

Trois services du compose : `python-runner-image` (construit l'image `learnai-python-runner:1.8.0` puis vérifie
`print('ok')` sous les limites d'exécution puis reste démarré, sain, sans rien faire : compatible avec
`docker compose up --wait`), `docker-proxy` (seul service avec le socket Docker, en
recette ; réseau interne `runner-docker`) et `runner` (service d'exécution, port 8090 exposé seulement sur les réseaux
internes `runner-api` et `runner-docker`, journal des conteneurs sur le volume `runner-state`). Le service `runner`
exige le jeton `X-Runner-Token` (`RUNNER_API_TOKEN_REQUIRED=true`, jeton lu dans `RUNNER_API_TOKEN_FILE` =
`/run/learnai-runner-secret/token`, volume `runner-secret` en lecture seule ; ou `RUNNER_API_TOKEN`) ; sans jeton
configuré il refuse tout (santé `authentication: MISSING_TOKEN`). Aucun port publié ;
ni le backend ni `web` n'ont le socket Docker.

- Construire l'image seule, avec son tag versionné : `scripts/build-python-runner.sh [--run-tests]` (refuse de
  réécrire un tag existant construit depuis un autre contenu : incrémenter `python-runner/VERSION`).
- Contrôle après déploiement (santé verte et exécution réelle de `print('ok')`) :
  `RUNNER_EXEC="docker compose exec -T runner" scripts/python-runner-smoke.sh` (fait aussi par
  `scripts/docker-smoke-test.sh`).
- Tests d'isolation sur le vrai Docker (image construite, vrai proxy, 50 exécutions, réseau, fork bomb, boucle infinie,
  1 Go, `/etc/passwd`, variables d'environnement, exec/volume/privileged refusés, aucun conteneur restant dans
  `docker ps -a`) : `scripts/python-runner-isolation-tests.sh` (exécuté par `devpilot-verify.sh` si Docker est
  accessible, `RUNNER_DOCKER_TESTS=auto|1|0`, et par la CI).
- Variables propres au service `runner` (préfixe `RUNNER_`) : `RUNNER_DOCKER_URL` (`http://docker-proxy:2375`),
  `RUNNER_IMAGE`, `RUNNER_TIMEOUT`, `RUNNER_MEMORY_BYTES` (268435456), `RUNNER_NANO_CPUS` (500000000),
  `RUNNER_PIDS_LIMIT` (64), `RUNNER_TMPFS_SIZE` (64m), `RUNNER_MAX_OUTPUT_BYTES` (65536), `RUNNER_MAX_CONCURRENT`,
  `RUNNER_QUEUE_WAIT`, `RUNNER_MAX_CODE_LENGTH` (20000), `RUNNER_JOURNAL_DIR`, `RUNNER_CLEANUP_INTERVAL` (PT1M),
  `RUNNER_PRELOAD_ALLOWANCE` (PT5S, budget de chargement des bibliothèques d'une validation, 5 s au plus).
  Proxy : `DOCKER_PROXY_IMAGE` (seule image autorisée), `DOCKER_PROXY_UPSTREAM` (`/var/run/docker.sock`).

## Intégration continue

Le pipeline `.github/workflows/ci.yml` (GitHub Actions) s'exécute à chaque push sur `main` et sur chaque pull request :

1. `backend` : `mvn -B -pl prose-markdown,backend verify` depuis la racine (réacteur Maven) (tests JUnit ; les tests `Real*IntegrationTest` et `*RealMongoIntegrationTest` s'exécutent sur un vrai MongoDB 7 via Testcontainers), puis les mêmes tests sans Docker avec `scripts/real-mongo-tests.sh` (la commande utilisable en local), une fois en MongoDB 4.4 et une fois en 7.0 ;
2. `content` : contrôle rédactionnel des cours (`mvn -B -pl content-check -am verify` depuis la racine, LanguageTool) puis `scripts/course-review.py check` (registre de relecture à jour) et `scripts/translation-review.py check` (relecture des traductions françaises à jour) ;
3. `frontend` : `npm ci`, `npm run check:locales` (catalogues de traduction fr/en), `npm test` (tests Vitest) puis build ; `frontend-browser` : tests de mise en page dans un vrai Chromium (`scripts/browser-tests.sh --captures`, image Docker `mcr.microsoft.com/playwright` de la même version que Playwright ; captures desktop et mobile en artefact `browser-captures`) ; `e2e` : Playwright sur la pile Docker, sur `ubuntu-24.04` (polices figées), captures comparées au jeu de références `ci` en mode strict ; le jeu enregistré par la CI est publié en artefact `e2e-screenshot-references-ci` (tant qu'il n'est pas committé, le job échoue en le signalant au lieu de le réenregistrer sans rien comparer) ; lancement manuel du workflow avec `update_screenshots` pour le réenregistrer (puis relire et committer dans `e2e/tests/__screenshots__/ci/`) ; import contrôlé : `GITHUB_TOKEN=<jeton actions:read> python3 scripts/ci-screenshots.py fetch [--run-id N]` (ou `import --zip <artefact.zip>` téléchargé depuis la page du passage), relecture des images listées, puis `git add e2e/tests/__screenshots__/ci && git commit` ; `python3 scripts/ci-screenshots.py check` dit si le jeu est complet en NOMMANT les écrans manquants (par exemple `review-quiz (4), glossary (4)`), vérifie que le jeu local suit exactement les écrans de `e2e/tests/charter.spec.mjs` et si le jeu CI a été relu par un humain (avertissement de `devpilot-verify.sh`, échec si `LEARNAI_RELEASE=1` ; le même état figure dans le résumé du passage CI) ; relecture humaine : `python3 scripts/ci-screenshots.py sheet` (fiche `review-sheets/ci-screenshots.md`, une case par capture avec son empreinte), comparer chaque capture à celle du jeu local, cocher, puis `python3 scripts/ci-screenshots.py review --sheet review-sheets/ci-screenshots.md --reviewer "Nom" --notes "..."` (registre `e2e/tests/__screenshots__/ci/review.json` à committer avec le jeu ; une capture réimportée et modifiée redevient « à relire ») ;
4. `deployment` : tests de la configuration de déploiement, avec le vrai nginx, le vrai certbot et Pebble (`scripts/deploy-test-tools.py --acme`, outils exigés) ;
5. `images` (seulement si les précédents réussissent : les tests JUnit et Vitest doivent passer avant toute construction d'image), une fois avec `mongo:4.4` et une fois avec `mongo:7` : exécution de `scripts/docker-smoke-test.sh` (le même script qu'en local, voir « Tests ») : validation des fichiers compose, construction et démarrage des piles de recette et DevPilot, contrôles HTTPS, redirection, CSRF et préfixe, MongoDB authentifié et données conservées après redémarrage, puis arrêt et suppression des volumes ; la sortie complète est conservée comme artefact `smoke-report-<n>` (trace de chaque exécution réelle, même en échec) ;
5 bis. `python-runner` : tests du service d'exécution (`mvn -B -pl runner-service verify`), du point d'entrée de l'image et du proxy, puis `scripts/python-runner-isolation-tests.sh` sur le vrai Docker du runner (prérequis du job `images`) ;
6. `mongo-upgrade` : montée de version **réelle** des données 4.4 → 7.0 (`scripts/mongo-upgrade-test.sh`, voir « MongoDB 4.4 ou 7 ») ;
7. `e2e` (après `backend`, `frontend` et `deployment`) : `E2E_STACK=docker scripts/e2e.sh` (le même script qu'en local) : pile complète avec MongoDB 7 et une roadmap de 100 modules, puis test Playwright dans Chromium : connexion et affichage du tableau de bord en moins de 2 secondes (médiane, client distant simulé).

## Déploiement en recette (HTTPS)

Prérequis : Docker et Docker Compose v2, ports 80 et 443 libres (ou `HTTP_PORT` / `HTTPS_PORT`).

1. Créer à la racine un fichier `.env` (jamais versionné) :

```bash
# Facultatif : sinon un secret est généré et conservé dans le volume backend-secrets
JWT_SECRET=<résultat de : openssl rand -base64 48>
TLS_SERVER_NAME=recette.example.org
APP_PUBLIC_URL=https://recette.example.org/
# Accès authentifié à MongoDB (recommandé) : compte créé au premier démarrage d'un volume vide
MONGODB_USERNAME=learnai
MONGODB_PASSWORD=<résultat de : openssl rand -hex 24>
# Boîte d'envoi des emails de vérification (hôte, port et adresse IONOS déjà par défaut)
MAIL_PASSWORD=<mot de passe de la boîte d'envoi>
```

Tous les secrets (JWT, accès MongoDB, SMTP, webhook) sont injectés par variables d'environnement : `.env` (lu par Docker Compose) ou variables de l'hébergeur ; aucun n'a de valeur par défaut dans les fichiers versionnés.

Activer l'authentification MongoDB sur un volume `mongo-data` **déjà initialisé** : l'image ne crée le compte qu'au premier démarrage d'un volume vide, et active l'authentification dès que les deux variables sont présentes. Créer donc le compte AVANT d'ajouter les variables au `.env` :

```bash
docker compose exec mongo mongosh admin --eval 'db.createUser({user: "learnai", pwd: passwordPrompt(), roles: ["root"]})'
# (mongo:4.4 : remplacer mongosh par mongo)
```

puis ajouter `MONGODB_USERNAME`/`MONGODB_PASSWORD` au `.env` et relancer `docker compose up -d`. Changer de mot de passe : `db.changeUserPassword("learnai", passwordPrompt())` puis mettre à jour `.env` et relancer.

Sans `MAIL_PASSWORD`, les inscriptions aboutissent mais l'email de vérification n'est pas envoyé (nouvelles tentatives puis abandon, erreurs dans le journal du backend) et les nouveaux comptes ne peuvent pas être activés.

Surveillance des emails : renseigner `MAIL_ALERT_WEBHOOK_URL` (webhook entrant d'une messagerie d'équipe ou d'un service de notification) pour être prévenu d'un email abandonné ou du plafond global atteint **même si le serveur SMTP est en panne** (ce canal prévient aussi quand l'email d'alerte lui-même échoue), et/ou `MAIL_ALERT_TO` (adresse de l'exploitant, alerte par email : elle passe par le même serveur SMTP et échoue avec lui). Sans webhook, le backend l'écrit en avertissement au démarrage. Les compteurs se lisent depuis le conteneur backend :

```bash
docker compose exec backend bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080; printf "GET /actuator/metrics/learnai.mail.abandoned HTTP/1.0\r\n\r\n" >&3; cat <&3'
```

Questions d'examen corrigées en base (collection `exam_questions`) : un compte administrateur (`ADMIN_EMAILS`) les voit sur l'écran **Admin** de l'application, télécharge leur export (`exam-edits.json`), arbitre les conflits de fusion champ par champ et corrige des questions (chaque version enregistrée est journalisée) ; voir `01-guide-utilisateur.md`. Sans administrateur, elles restent listées, au format des fichiers d'examen, par `/actuator/examedits` (même restriction : depuis le conteneur backend seulement). Exportez-les puis reportez-les dans les fichiers relus avec le script de relecture (le corps JSON commence après la ligne vide des en-têtes HTTP) :

```bash
docker compose exec backend bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080; printf "GET /actuator/examedits HTTP/1.0\r\n\r\n" >&3; cat <&3' | sed '1,/^\r\{0,1\}$/d' > exam-edits.json
python3 scripts/course-review.py adopt --edits exam-edits.json
```

Corriger une question directement en base (sans l'écran Admin) : utilisez l'outil mongosh livré, qui dépose la version d'avant et celle d'après dans la file `exam_question_direct_edits` ; le backend les inscrit toutes au journal au passage suivant (`EXAM_JOURNAL_SWEEP_INTERVAL`) et met à jour la flashcard de la question, même si plusieurs modifications se suivent de près (MongoDB sans replica set n'a pas de flux de changements : un `updateOne` brut ne laisse au journal que la dernière version vue) :

```bash
docker compose cp scripts/mongosh/learnai-exam-edit.js mongo:/tmp/learnai-exam-edit.js
docker compose exec mongo mongosh learnai --eval 'load("/tmp/learnai-exam-edit.js"); learnaiEditExamQuestion("python-basics", "variables", { $set: { explanation: "Corrected explanation." } })'
```

L'outil refuse de changer l'identité d'une question (`_id`, `courseId`, `questionId`) et l'empreinte du fichier importé (`sourceSha256`). Avec l'image `mongo:4.4`, remplacez `mongosh` par `mongo`.


(`learnai.mail.rejected` pour les emails refusés par le plafond.)

`APP_PUBLIC_URL` doit être l'adresse publique réelle (sans elle, le défaut `https://<TLS_SERVER_NAME>:<HTTPS_PORT>/` est utilisé) : le backend refuse de démarrer avec un simple chemin.

2. Démarrer toute l'application en une commande :

```bash
scripts/deploy.sh
```

**Tests avant construction des images** : `scripts/deploy.sh` lance d'abord les tests Java (`mvn -B -q -pl prose-markdown,backend test` depuis la racine, MongoDB en mémoire, sans Docker) puis les tests Vitest (`npm ci` et `npm test` dans `frontend/`). Au moindre échec, le déploiement s'arrête avec le code 5 : aucune image n'est construite, rien n'est démarré. Où tournent ces tests (`DEPLOY_TESTS`, défaut `auto`) :

| Mode | Option | Comportement |
| --- | --- | --- |
| `auto` (défaut) | | Sur l'hôte (`scripts/pre-build-tests.sh`) s'il dispose de Java 17 ou plus, Maven, Node.js 22 ou plus et npm ; sinon (outils absents ou trop anciens, listés dans le message) DANS la construction des images |
| `host` | `--tests-on-host` | Sur l'hôte ; outils absents => code 5, rien n'est démarré |
| `images` | `--tests-in-images` | Dans la construction des images : `RUN_TESTS=true docker compose build backend web` d'abord (aucun conteneur remplacé), puis démarrage |

La machine de déploiement n'a donc besoin que de Docker. Si ces mêmes tests ont déjà réussi en CI pour la version déployée, `scripts/deploy.sh --skip-tests` (ou `DEPLOY_SKIP_TESTS=1`) les saute (ATTENTION affichée).

**Tests dans les images** (argument de build `RUN_TESTS`, `true` ou `false`, défaut `false`, transmis par les deux fichiers compose) : avec `RUN_TESTS=true`, `backend/Dockerfile` exécute les tests Java (prose-markdown puis backend, rapports versionnés en mode strict `LEARNAI_TRIAGE_STRICT=1`) avant l'empaquetage, puis les tests sur vrai MongoDB (`Real*IntegrationTest`, `*RealMongoIntegrationTest`) dans une étape bâtie sur l'image MongoDB (argument `REAL_MONGO_IMAGE`, que les compose alimentent avec `MONGO_IMAGE`, défaut `mongo:4.4` qui fonctionne sans AVX) : `mongod` y est démarré et `scripts/real-mongo-tests.sh` (le même lanceur qu'en CI) refuse tout test ignoré ; `frontend/Dockerfile` exécute TOUS les tests Vitest avant le build (contexte de construction = racine du dépôt : les cours et les jetons partagés du backend lus par certains tests y sont copiés). Un échec arrête la construction (aucune image). `docker compose up -d --build` lancé directement les exécute ainsi : `RUN_TESTS=true docker compose up -d --build`. Sans `RUN_TESTS`, aucun test n'est lancé et l'étape MongoDB n'est ni construite ni téléchargée : réservé à une version déjà vérifiée.

**Construction réelle vérifiée** : `scripts/image-tests-build.sh` construit SANS cache les images backend, web et sandbox avec `RUN_TESTS=true` (fichier `docker-compose.devpilot.yml`, image MongoDB choisie par `scripts/mongo-image.sh`) et exige, dans le journal (`.cache/image-tests/build.log`, variable `IMAGE_TESTS_LOG`), la preuve de chaque étape de tests (tests Java, « real-mongo-tests: OK », Vitest sans test sauté, bac à sable). La CI l'exécute (job `image-tests`, MongoDB 4.4 et 7) ; en local : `IMAGE_TESTS=1 ./devpilot-verify.sh` (Docker requis, une quinzaine de minutes).

Déploiement de recette (sans `--public`) : `scripts/deploy.sh` vérifie que le compte de recette est déclaré (`ACCEPTANCE_ACCOUNT_EMAIL` et `ACCEPTANCE_ACCOUNT_PASSWORD` ou `_PASSWORD_FILE`, dans l'environnement ou dans `.env`, variable `ENV_FILE` pour un autre fichier) et affiche une ATTENTION sinon ; `--require-acceptance-account` en fait un refus (code 4, rien n'est démarré). Le mot de passe n'est jamais affiché.

`scripts/deploy.sh --public` (diffusion publique) contrôle d'abord que chaque cours a une relecture humaine complète de sa version actuelle (`scripts/course-review.py check --require-human`), puis que chaque traduction française livrée a une relecture humaine complète de sa version actuelle (`scripts/translation-review.py check --require-human`) : sinon il s'arrête (code 3) sans rien démarrer ; sinon il démarre la pile avec `CONTENT_REQUIRE_HUMAN_REVIEW=true`. `scripts/deploy.sh` lance `docker compose up -d --build` avec l'image MongoDB adaptée au processeur (`mongo:7` s'il dispose de l'instruction AVX, sinon `mongo:4.4` ; `MONGO_IMAGE` dans `.env` reste prioritaire) et, si les données sont encore en 4.4 sur une machine AVX, fait automatiquement la sauvegarde, la montée de version contrôlée puis le démarrage en `mongo:7` (voir « Passer à MongoDB 7 » ; `--no-upgrade-mongo` ou `MONGO_AUTO_UPGRADE=0` refusent à la place, code 2). `docker compose up -d --build` fonctionne aussi (image `MONGO_IMAGE`, défaut `mongo:4.4`).

3. Vérifier : `docker compose ps` doit afficher les trois services `healthy`, puis `curl -k https://localhost/api/health` doit répondre `{"status":"UP"}` (code 200).

Services démarrés :

| Service | Rôle |
|---|---|
| `mongo` | Base MongoDB, données dans le volume nommé `mongo-data` |
| `backend` | API Spring Boot (port 8080 interne, non publié) ; secret JWT généré dans le volume `backend-secrets`, secret de l'en-tête d'adresse partagée dans le volume `proxy-secret` (lu par `web`) |
| `web` | Nginx : HTTPS (port 443 → 8443), HTTP (port 80 → 8080, redirection permanente vers HTTPS, sauf défis ACME) ; sert l'interface et relaie `/api/` vers `backend` |
| `acme` | Profil `acme` seulement : certbot, obtient et renouvelle le certificat Let's Encrypt (volumes `web-certs`, `acme-webroot`, `acme-state`) |

### Certificat TLS

Au premier démarrage, si le volume `web-certs` ne contient pas de certificat, le conteneur `web` crée une **autorité locale** propre à cette installation (conservée dans `web-certs`, limitée par contrainte de noms à `TLS_SERVER_NAME` : elle ne peut certifier aucun autre site) et lui fait émettre le certificat du site (1 an, **renouvelé automatiquement** 30 jours avant expiration, sans action ni redémarrage). Tant que cette autorité n'est pas installée sur un poste, le navigateur y affiche un avertissement et **aucun en-tête HSTS** n'est envoyé.

Supprimer l'avertissement sans nom de domaine public (recette sur `localhost` ou réseau interne), une fois par poste :

1. Télécharger l'autorité : `https://<TLS_SERVER_NAME>/learnai-local-ca.crt` (accepter une dernière fois l'avertissement), ou `docker compose cp web:/etc/nginx/certs/learnai-local-ca.crt .`.
2. Comparer son empreinte avec celle du journal (`docker compose logs web | grep empreinte`, ou `openssl x509 -noout -fingerprint -sha256 -in learnai-local-ca.crt`).
3. L'installer comme autorité racine de confiance : Windows (`certmgr.msc`, « Autorités de certification racines de confiance »), macOS (Trousseau « Système », « Toujours approuver »), Linux (`/usr/local/share/ca-certificates/` puis `sudo update-ca-certificates`), Firefox (Paramètres → Certificats → Autorités → Importer).

Changer `TLS_SERVER_NAME` crée une nouvelle autorité (à réinstaller). Pour repartir de zéro : supprimer `tls.crt`, `tls.key` et le dossier `local-ca` du volume puis redémarrer `web`. Un ancien certificat autosigné généré par une version précédente (émetteur = sujet = `CN=<TLS_SERVER_NAME>`) est remplacé automatiquement au démarrage.

Deux façons d'avoir un vrai certificat, sans redémarrage ni coupure (le conteneur `web` détecte le changement sous `TLS_WATCH_INTERVAL` secondes, vérifie la configuration avec `nginx -t`, active HSTS si le certificat est reconnu, puis se recharge) :

1. **Automatique avec Let's Encrypt** (serveur joignable depuis Internet sur le port 80 sous un nom de domaine public). Dans `.env` :

   ```bash
   COMPOSE_PROFILES=acme
   TLS_SERVER_NAME=learn.example.org
   ACME_EMAIL=admin@example.org
   # ACME_STAGING=true   # pour un premier essai (certificat de test, non reconnu)
   ```

   puis `docker compose up -d --build`. Le service `acme` (certbot) obtient le certificat par défi HTTP-01 (fichiers déposés dans le volume `acme-webroot`, servis par Nginx sous `/.well-known/acme-challenge/` sur le port 80), le copie dans `web-certs`, puis tente un renouvellement toutes les 12 heures (effectif à moins de 30 jours de l'expiration). Son état (compte ACME, certificats) est conservé dans le volume `acme-state`. Journal : `docker compose logs acme`. `localhost`, une adresse IP ou un nom sans domaine sont refusés au démarrage du service.
2. **Manuellement** (autorité interne, certificat acheté) :

   ```bash
   docker compose cp fullchain.pem web:/etc/nginx/certs/tls.crt
   docker compose cp privkey.pem web:/etc/nginx/certs/tls.key
   ```

   Autorité interne d'entreprise (déjà installée sur les postes) : copier aussi son certificat racine pour que HSTS s'active en mode `auto` :

   ```bash
   docker compose cp autorite-interne.pem web:/etc/nginx/certs/trusted-ca.pem
   ```

   Un certificat copié manuellement n'est pas renouvelé automatiquement : le journal du conteneur `web` l'annonce (« ATTENTION : le certificat fourni expire le … ») au démarrage puis une fois par jour, à moins de `TLS_RENEW_BEFORE_DAYS` jours de l'expiration.

Le certificat est conservé dans le volume `web-certs` entre les redémarrages. Pour revenir au certificat de l'autorité locale (et sans HSTS), supprimer ces deux fichiers puis redémarrer `web`. Attention : un navigateur qui a reçu HSTS refuse ensuite tout certificat non reconnu pour ce nom pendant `TLS_HSTS_MAX_AGE`.

### Mise à jour

```bash
git pull
docker compose up -d --build
```

Les données (volume `mongo-data`), le secret JWT (volume `backend-secrets`), le secret partagé Nginx/backend (volume `proxy-secret`) et le certificat (volume `web-certs`) sont conservés ; la roadmap et le contenu des cours sont rechargés au démarrage du backend. `docker compose down -v` supprime les volumes, donc **toutes les données**.

### Passer à MongoDB 7

`mongo:4.4` n'est plus maintenu ; il reste l'image par défaut uniquement parce que MongoDB 5 et plus exigent l'instruction CPU AVX. Vérifier la machine : `grep -c avx /proc/cpuinfo` (résultat non nul = compatible). Au démarrage, le backend écrit un avertissement dans son journal si la version de MongoDB est antérieure à 7.

Le choix est automatique : `scripts/mongo-image.sh` affiche l'image adaptée à la machine (`MONGO_IMAGE` si défini, sinon `mongo:7` avec AVX, sinon `mongo:4.4`) et `scripts/deploy.sh` l'utilise.

- Nouvelle installation sur une machine AVX : `scripts/deploy.sh` démarre directement `mongo:7`.
- Installation existante (données en 4.4) : MongoDB 7 ne peut pas ouvrir directement des données 4.4 ; `scripts/deploy.sh` le détecte (image du conteneur `mongo` existant) et fait la bascule **automatiquement** : sauvegarde de la base (`mongodump --archive` dans `backups/`, ou `BACKUP_DIR` ; fichier vérifié non vide, droits 600 ; dossier ignoré par git), `scripts/mongo-upgrade.sh --yes` puis démarrage de la pile en `mongo:7` ; sauvegarde impossible => rien n'est modifié ; montée échouée => pile non redémarrée et chemin de la sauvegarde affiché. `--upgrade-mongo` est accepté (même comportement) ; `--no-upgrade-mongo` ou `MONGO_AUTO_UPGRADE=0` arrêtent le déploiement (code 2) au lieu de monter la version. Sur une machine sans AVX, la recette reste en 4.4 (rappel affiché à chaque déploiement) : elle passe en MongoDB 7 au premier déploiement sur une machine AVX, sans option à ajouter.
- Montée manuelle : sauvegarde (voir « Sauvegarde et restauration »), puis `scripts/mongo-upgrade.sh --yes` : la pile est arrêtée et le volume `mongo-data` passe successivement par `mongo:5.0`, `mongo:6.0` et `mongo:7.0` (`setFeatureCompatibilityVersion` relevée à chaque étape, arrêt à la première erreur). **Contrôle d'intégrité** : l'inventaire des données (pour chaque collection : nombre de documents et index, uniques compris) est relevé à l'ouverture en 5.0, avant toute modification, puis après la dernière étape en 7.0 ; toute différence fait échouer le script (restaurer la sauvegarde). Lancer ensuite `scripts/deploy.sh`. Variables : `MONGO_VOLUME` (défaut `<projet>_mongo-data`), `COMPOSE_PROJECT_NAME`. Autre possibilité : `mongodump` en 4.4, suppression du volume, démarrage en 7 puis `mongorestore`.
- Rester volontairement en 4.4 : `MONGO_IMAGE=mongo:4.4` dans `.env`.

La montée de version est testée **réellement** par `scripts/mongo-upgrade-test.sh` (CI, job `mongo-upgrade` ; en local, `./devpilot-verify.sh` l'exécute automatiquement dès que Docker est accessible et que le processeur a l'AVX (`MONGO_UPGRADE_TEST=auto`, sinon sauté avec la raison ; `1` l'exige, `0` le saute)) : un vrai `mongo:4.4` initialise un volume jetable avec des données au format de l'application (comptes et leur index unique, progression, journal des migrations), `scripts/mongo-upgrade.sh --yes` le fait passer en 7.0, puis un vrai `mongo:7` vérifie la `featureCompatibilityVersion` 7.0, les documents, l'index unique (doublon refusé) ; le volume est supprimé ensuite. Sur une machine sans AVX ni Docker, ce test ne tourne qu'en CI ; la montée réelle du premier déploiement sur une machine AVX est de toute façon vérifiée par le contrôle d'intégrité de `scripts/mongo-upgrade.sh`.

Le contrôle de santé du conteneur `mongo` fonctionne avec les deux versions (`mongosh` si présent, sinon `mongo`). La CI construit et démarre la pile avec les deux images.

## Environnement de test (DevPilot)

```bash
docker compose -f docker-compose.devpilot.yml up -d --build
```

Même pile, mais `web` écoute en HTTP sur le port 8080 (déclaré avec `expose`, aucun port publié) : un reverse proxy HTTPS amont doit être placé devant. L'interface est construite pour le préfixe `/test/learn-ai/` ; le proxy doit retirer ce préfixe avant de transmettre la requête.

Moteur d'exécution Python : l'environnement de test n'autorise aucun montage de la machine hôte, le proxy `docker-proxy` n'y a donc pas le socket Docker. Les services `runner` et `docker-proxy` démarrent et sont sains (santé : `docker` `UNAVAILABLE`) ; le backend se replie alors sur le bac à sable `sandbox` (processus jetable, Landlock + crochet d'audit, réseau interne) pour « Run », « Validate » et l'exercice noté. Les conteneurs jetables se vérifient sur la pile de recette (`docker-compose.yml`) ou avec `scripts/python-runner-isolation-tests.sh`, qui écrit un rapport de passage (`RUNNER_ISOLATION_REPORT`, défaut `.cache/python-runner/isolation-report.json`, vérifié par `scripts/runner-isolation-report.py check`). Preuve versionnée : seul le job CI `python-runner` exécute ces vrais conteneurs ; il en tire `runner-isolation-evidence.json` (`runner-isolation-report.py record runner-isolation-report.json --run-url <adresse du run>`, artefact `runner-isolation-report`), à committer sous `acceptance/runner-isolation-evidence.json` : exécution CI, contrôles prouvés et empreinte de chaque source surveillée (image `python-runner/`, `docker-proxy/`, sources principales de `runner-service`, `RealDockerIsolationTest`, script d'isolation ; tests et caches exclus). `python3 scripts/runner-isolation-report.py evidence [--strict] [--json]` répond `missing`, `stale` (source modifiée depuis, contrôle exigé non prouvé) ou `valid` ; `devpilot-verify.sh` l'affiche (échec en `--strict` si `LEARNAI_RELEASE=1`). `python3 scripts/human-reviews.py` rappelle ces deux preuves CI (`compose-wait`, `runner-isolation`), plus `runner-containers` déduite de la seconde (contrôles de conteneur jetable prouvés), avec leur commande suivante, à côté des relectures humaines. Les deux registres s'inscrivent en une commande depuis les artefacts : `GITHUB_TOKEN=<jeton actions: read> python3 scripts/ci-evidence.py fetch [--run-id N] [--proof runner-isolation|compose-wait|all]` (ou `import --proof P --zip ARCHIVE --run-url URL`) : rapport rejoué, registre de la CI vérifié (même passage, même rapport, mêmes sources que le dépôt local) puis recopié dans `acceptance/` ; reste à le committer.

Le mot de passe SMTP (`MAIL_PASSWORD`) doit être fourni à cet environnement (fichier `.env` ou variables de DevPilot) pour que les emails de vérification partent. Le lien envoyé est fixé par `APP_PUBLIC_URL` (URL absolue, jamais l'en-tête `Host`) : par défaut `http://localhost:8080/test/learn-ai/verify-email?token=…` ; fournir l'adresse publique de l'environnement de test (ex. `APP_PUBLIC_URL=https://hôte-de-test/test/learn-ai/`) pour que les liens reçus soient directement cliquables. Sans elle, un administrateur (`ADMIN_EMAILS`, son premier compte se confirme avec le code de l'email) ouvre l'écran **Admin** depuis l'adresse publique et clique sur **Use the address of this page** : les emails suivants portent des liens cliquables, sans redéploiement. Sans elle, les emails restent utilisables : ils contiennent aussi un **code** (le jeton du lien) à coller sur la page de l'interface ouverte par **The link does not open? Enter the code from the email** (écran « Check your inbox » après l'inscription, ou après une demande de nouveau mot de passe) ; le backend signale au démarrage (avertissement) une `APP_PUBLIC_URL` qui désigne la machine locale.

## Sauvegarde et restauration

Sauvegarde de la base (sans authentification MongoDB) :

```bash
docker compose exec -T mongo mongodump --db learnai --archive > learnai-$(date +%F).archive
```

Restauration :

```bash
docker compose exec -T mongo mongorestore --drop --archive < learnai-AAAA-MM-JJ.archive
```

Le volume `sandbox-queue` (file d'échange avec le bac à sable des exercices de code) ne contient que des travaux de quelques secondes : il n'est pas à sauvegarder. Les résultats des exercices sont dans MongoDB (`code_exercise_results`).

Avec `MONGODB_USERNAME`/`MONGODB_PASSWORD`, ajouter les identifiants, lus dans le conteneur (jamais sur la ligne de commande de l'hôte) :

```bash
docker compose exec -T mongo sh -c 'mongodump -u "$MONGO_INITDB_ROOT_USERNAME" -p "$MONGO_INITDB_ROOT_PASSWORD" --authenticationDatabase admin --db learnai --archive' > learnai-$(date +%F).archive
docker compose exec -T mongo sh -c 'mongorestore -u "$MONGO_INITDB_ROOT_USERNAME" -p "$MONGO_INITDB_ROOT_PASSWORD" --authenticationDatabase admin --drop --archive' < learnai-AAAA-MM-JJ.archive
```

`scripts/deploy.sh` fait de même pour sa sauvegarde automatique avant une montée de version de MongoDB.

Ajouter `-f docker-compose.devpilot.yml` après `docker compose` pour l'environnement de test.

Le contenu pédagogique en base (roadmaps, cours, flashcards) est réécrit à chaque démarrage depuis les fichiers livrés avec le backend : après une restauration d'une sauvegarde ancienne, il est remis à la version déployée ; seules les données des apprenants viennent de la sauvegarde. Exception : ce qu'un administrateur a créé ou modifié depuis l'écran **Admin > Learning content** (étapes et cours marqués `editedOnline` dans `steps`, `courses` et `course_contents`, flashcards saisies en ligne `online_flashcards`, questions d'examen saisies en base) n'est jamais remplacé ni supprimé par les fichiers : la base fait foi, ces données doivent donc être sauvegardées comme celles des apprenants. Exception : la banque de questions d'examen `exam_questions` fait foi ; une question modifiée directement en base est conservée tant que son fichier d'examen ne change pas ; une nouvelle version du fichier est FUSIONNÉE champ par champ avec la modification (en cas de conflit sur un même champ, le fichier relu l'emporte, avec un avertissement au journal, et le conflit attend l'arbitrage d'un administrateur dans `exam_merge_conflicts`), et les flashcards en sont tirées au démarrage. Chaque version modifiée en base est tracée dans `exam_question_revisions` (jamais effacée ; une modification directe en base y est inscrite en moins de `EXAM_JOURNAL_SWEEP_INTERVAL`). Sauvegardez donc aussi ces trois collections si vous corrigez des questions en base, et reportez les corrections dans les fichiers relus (`/actuator/examedits` puis `course-review.py adopt`, voir plus haut).

Migration des contenus (version de schéma `014-localized-content`) : au premier démarrage d'une version qui sert le contenu en plusieurs langues, chaque texte de contenu encore stocké en chaîne (roadmaps, étapes, cours, contenus, questions d'examen et journal de leurs révisions, flashcards) devient `{en: "…"}` ; les empreintes des questions (`sourceSha256`) et le journal des révisions sont recalculés dans le même traitement (identiques pour un texte sans variante française : aucune fausse fusion ni nouvelle révision au redémarrage). La migration est rejouable sans effet (retirer son entrée de `schema_migrations` la fait rejouer au démarrage suivant). Elle s'applique aussi à une sauvegarde ancienne restaurée : son journal ne contient pas l'entrée 014. Les anciens documents restent lisibles avant la migration. Pour vérifier une sauvegarde réelle avant une mise en production : `scripts/localized-migration-test.sh --archive learnai-AAAA-MM-JJ.archive`.

Autres volumes à conserver : `backend-secrets` (secret JWT : le perdre déconnecte toutes les sessions), `web-certs` (certificat TLS) et, avec le profil `acme`, `acme-state` (compte et certificats Let's Encrypt ; perdu, il est simplement redemandé).

Les mots de passe sont stockés hachés (BCrypt) ; les sauvegardes restent néanmoins des données personnelles (emails) à protéger.
