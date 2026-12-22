# API REST

Base : `/api`. Format JSON. Les erreurs suivent toujours le format :

```json
{
  "code": "EXAM_INVALID_ANSWERS",
  "message": "Invalid exam answers.",
  "errors": { "q1": "Your answer is too long (200 characters at most)." },
  "fieldCodes": { "q1": "EXAM_SHORT_ANSWER_TOO_LONG" },
  "fieldParams": { "q1": { "max": 200 } }
}
```

- `code` : code STABLE de l'erreur, toujours présent (énumération `ErrorCode` du backend : `AUTH_INVALID_CREDENTIALS`, `EXAM_ATTEMPT_LOCKED`, `COURSE_NOT_FOUND`…). Un code n'est jamais renommé. L'interface affiche la traduction `errors.<code>` de la langue active ; un code qu'elle ne connaît pas donne le message générique traduit (« Une erreur est survenue. Réessayez. »).
- `message` : texte anglais de secours (inchangé par rapport aux versions précédentes de l'API).
- `params` : paramètres nommés du message (par exemple `{ "minutes": 15 }` pour un blocage), absent s'il n'y en a pas.
- `errors` : messages anglais par champ, toujours présent (vide si l'erreur ne concerne aucun champ) ; `fieldCodes` et `fieldParams` donnent le code et les paramètres de chacun (absents s'ils sont vides). Validation des requêtes : `FIELD_REQUIRED`, `FIELD_INVALID_EMAIL`, `FIELD_PASSWORD_POLICY`, `FIELD_INVALID`.
- Champs métier : `missingPrerequisites` (403 « cours verrouillé », voir `GET /api/courses/{courseId}`), `unreadSections` (403 « sections non lues »), `retryAvailableAt` (429 « examen repassé trop tôt ») ; absents des autres réponses.

La liste des codes (erreurs et succès) est exportée dans `frontend/src/locales/error-codes.json` (code, message anglais, paramètres) par le test backend `ErrorCodeExportTest` ; la CI (`npm run check:locales`) échoue si un code n'a pas sa traduction dans `fr.json` et `en.json`.

Les messages de SUCCÈS renvoyés par l'API suivent le même principe : corps `{ "code": "AUTH_PASSWORD_RESET_REQUESTED", "message": "…" }` (énumération `SuccessCode`, traduction `success.<code>`).

## Langue du contenu

Les routes qui servent du contenu pédagogique (roadmap, tableau de bord, cours et points clés, examen et correction, rappel de section, flashcards, questionnaire de positionnement) le servent dans la langue résolue ainsi : en-tête `X-Content-Language: fr|en` (langue affichée par l'interface, envoyé par le front à chaque requête ; valeur non prise en charge ignorée), sinon langue du compte (`PATCH /api/me/locale`), sinon premier `Accept-Language` pris en charge (`fr`, `en`, poids `q` respectés), sinon anglais. Chaque texte absent dans cette langue est servi en anglais (jamais vide, jamais d'erreur), et la réponse le signale :

```json
{
  "title": "Python : les bases",
  "sections": [ { "order": 1, "title": "Why Python for AI engineering", "markdown": "…" } ],
  "localization": {
    "language": "fr",
    "fallback": true,
    "fallbackFields": ["course:python-basics.section:1.title", "course:python-basics.section:1.markdown"],
    "fields": 14
  }
}
```

- `localization` (réponses objets seulement) : `language` = langue demandée, `fallback` = au moins un champ servi en anglais, `fallbackFields` = clé de chaque champ servi en anglais faute de variante (indicateur par champ : `course:<id>.title|summary|lessonSummary[i]`, `course:<id>.section:<n>.title|markdown|keyTakeaways[i]`, `step:<id>.title|description`, `roadmap:<id>.title|description`, `question:<id>.prompt|explanation|options.<optionId>|acceptedAnswers`, `card:<id>.front|back|explanation`, `placement:<id>.<clé>`), `fields` = nombre de champs de contenu servis. Une clé peut viser un élément voisin de la page (par exemple les autres cours de la roadmap utilisée pour le contrôle d'accès) : filtrer sur l'identifiant affiché.
- En-têtes `Content-Language` (langue demandée) et `X-Content-Fallback` (`true`/`false`), aussi sur les réponses tableaux.
- Identifiants, options (identifiants), `correctOptionId` et code ne changent pas avec la langue ; une réponse courte est acceptée dans l'une ou l'autre langue.

## Jeton CSRF (requêtes POST, PUT, PATCH, DELETE)

Toute requête qui modifie l'état, y compris les routes publiques (`register`, `login`, `logout`…), doit porter l'en-tête `X-XSRF-TOKEN` égal à la valeur du cookie `XSRF-TOKEN` (protection « double submit » : un autre site ne peut ni lire ce cookie ni poser cet en-tête). Le jeton est **signé et lié à la session** (`aléa.HMAC(clé serveur, identifiant de session|aléa)`, ou liaison « anonyme » sans session) : un cookie `XSRF-TOKEN` posé par un autre domaine (sous-domaine compromis) ou le jeton d'une autre session est refusé. Chaque ouverture de session (`login`, `verify-email`, `change-password`, `reset-password`) pose un nouveau cookie `XSRF-TOKEN` lié à la nouvelle session, et chaque déconnexion (`logout`, `logout-all`) un cookie anonyme : la requête suivante n'est pas refusée. Le jeton ne change QUE dans ces cas (pas à chaque requête) : des requêtes parallèles utilisent toutes le même. Un jeton qui ne correspond pas à la session (cookie effacé, session expirée, autre domaine) est refusé (403 avec `X-CSRF-Rejected: true` et un nouveau cookie) : la requête doit être rejouée avec le nouveau jeton. Le cookie est posé par la première réponse de l'API qui n'en reçoit pas (n'importe quelle requête, par exemple `GET /api/auth/csrf`) ; il est lisible par JavaScript, `SameSite=Strict`, même chemin (`SESSION_COOKIE_PATH`) et même attribut `Secure` que le cookie de session. Les requêtes GET n'en ont pas besoin.

Sans en-tête, ou avec une valeur différente du cookie :

| Code | Corps |
|---|---|
| 403 | `{ "code": "CSRF_TOKEN_INVALID", "message": "Invalid or missing CSRF token.", "errors": {} }`, en-tête `X-CSRF-Rejected: true` |

Ce contrôle passe avant l'authentification : un POST sans jeton reçoit 403 même sans session. L'interface redemande alors un jeton et rejoue la requête une fois.

## GET /api/auth/csrf

Accès public. Renvoie le jeton CSRF de la session courante (ou anonyme) et pose le cookie `XSRF-TOKEN` s'il est absent ou ne correspond pas à la session.

| Code | Corps |
|---|---|
| 200 | `{ "headerName": "X-XSRF-TOKEN", "token": "…" }` |

## Démarrage du serveur

Tant que le backend exécute ses tâches de démarrage (migrations de données, chargement de la roadmap, des cours et du questionnaire), toute route `/api/**`, santé comprise, répond `503` avec l'en-tête `Retry-After: 5` et le corps `{ "code": "SERVICE_STARTING", "message": "The service is starting, please retry in a few seconds.", "errors": {} }`. Les requêtes ne sont jamais exécutées sur des données pas encore migrées.

## GET /api/auth/register-challenge

Défi de « preuve de travail » à résoudre avant l'inscription (protection contre la création de comptes en masse, sans service tiers). Accès public, sans état côté serveur.

```json
{ "challenge": "q3V...Zw.1764672000.17.mJ0...8c", "difficulty": 17, "expiresAt": "2026-12-02T10:10:00Z" }
```

Le client cherche un `nonce` (entier décimal, 32 caractères au plus) tel que l'empreinte SHA-256 de la chaîne UTF-8 `challenge + ":" + nonce` commence par `difficulty` bits à zéro (environ 2^difficulty essais, moins d'une seconde dans un navigateur récent pour 17), puis l'envoie avec l'inscription. Le défi est signé (HMAC, clé dérivée du secret JWT), valable 10 minutes (`REGISTER_CHALLENGE_TTL`) et utilisable une seule fois. `difficulty = 0` (`REGISTER_POW_DIFFICULTY=0`) : contrôle désactivé, `proof` facultatif. Pendant une vague d'inscriptions (toutes adresses confondues), `difficulty` augmente : +1 dès 50 inscriptions sur la dernière heure, puis +1 à chaque doublement, au plus +3. Elle augmente aussi pour l'adresse qui inscrit en série : +1 par inscription récente depuis cette adresse à partir de la 2e, au plus +8. Le client doit toujours utiliser la valeur reçue ; la difficulté vérifiée est celle de l'adresse qui envoie l'inscription.

## POST /api/auth/register

Crée un compte apprenant **inactif** et envoie à l'adresse saisie un email contenant le lien de vérification `<APP_PUBLIC_URL>verify-email?token=…&lang=fr|en` (`lang` = langue du compte, absente si le compte n'en a pas ; l'interface s'ouvre dans cette langue). Aucune session n'est ouverte (pas de cookie). Accès public.

Corps de la requête :

```json
{ "email": "ada@example.com", "password": "secret1234", "proof": { "challenge": "q3V...8c", "nonce": "48213" }, "locale": "fr" }
```

En-tête facultatif `X-Time-Zone` (fuseau IANA du navigateur, ignoré s'il est invalide).

| Champ | Contraintes |
|---|---|
| `email` | Obligatoire, format email, 254 caractères maximum. Normalisé (espaces retirés, minuscules). |
| `password` | Obligatoire, 12 à 72 caractères (72 octets maximum), au moins une lettre et un chiffre. |
| `proof` | Obligatoire si la preuve de travail est active : défi reçu de `GET /api/auth/register-challenge` et `nonce` trouvé. |
| `locale` | Facultatif, `fr` ou `en` (sinon 400 `errors.locale`) : langue de l'interface au moment de l'inscription, enregistrée sur le NOUVEAU compte (langue des emails). Avec `X-Time-Zone`, elle fixe la langue et les dates de l'email de confirmation ; un compte existant n'est jamais modifié. |

Réponses :

| Code | Cas | Corps |
|---|---|---|
| 201 | Compte créé, en attente de confirmation de l'email — **ou email déjà utilisé** (réponse identique, voir ci-dessous) | `{ "email": "ada@example.com", "verificationRequired": true, "verificationEmailSent": true }` ; `verificationEmailSent` : email mis en file d'envoi (envoyé en arrière-plan, nouvelles tentatives si le serveur SMTP échoue ; la réponse n'attend jamais le serveur SMTP) ; `false` si la mise en file a échoué ou si le plafond global d'emails de l'application est atteint (renvoi possible plus tard) |
| 400 | Données invalides ou corps illisible | `ApiError`, `errors.email` et/ou `errors.password` renseignés |
| 400 | Preuve de travail absente, incorrecte, expirée, déjà utilisée ou émise avant une hausse de la difficulté (de plus d'un bit pendant une vague d'inscriptions) | `{ "message": "The sign-up check failed or expired. Please try again.", "errors": {} }` ; aucun compte créé |
| 503 | Trop de comptes en attente de confirmation dans toute l'application (`UNVERIFIED_ACCOUNTS_MAX`, 1000 par défaut) et tous plus récents que `UNVERIFIED_ACCOUNTS_EVICTION_MIN_AGE` (sinon le plus ancien est supprimé et l'inscription réussit), quel que soit l'email (aucune énumération) | `{ "message": "New sign-ups are temporarily paused. Please try again later.", "errors": {} }`, en-tête `Retry-After` (secondes jusqu'à ce que le plus ancien compte en attente devienne remplaçable, au plus `UNVERIFIED_ACCOUNT_PURGE_INTERVAL`) ; aucun compte créé, l'exploitant est alerté (motif `signups-paused`, métrique `learnai.registration.paused`) |
| 429 | Trop d'inscriptions ou de renvois de lien depuis la même adresse IP | `{ "message": "Too many sign-up or email requests from your network. Please try again in 60 minutes.", "errors": {} }`, en-tête `Retry-After` (secondes) ; aucun compte créé |

Email déjà utilisé : pour ne pas révéler l'existence d'un compte (énumération), la réponse est la même 201 qu'une création (même corps, même temps de traitement : un hachage BCrypt est calculé dans les deux cas). Le compte existant n'est pas modifié (le mot de passe envoyé est ignoré) ; seul le titulaire de l'adresse est prévenu par email : nouveau lien de vérification si le compte n'est pas encore confirmé, sinon un avis « You already have a learn AI account » avec le lien de connexion et le lien « mot de passe oublié » `<APP_PUBLIC_URL>forgot-password` (au plus un par `EMAIL_VERIFICATION_RESEND_COOLDOWN`). Il n'y a plus de réponse 409.

Limitation de débit : au plus 10 requêtes (`REGISTER_MAX_ATTEMPTS`) par adresse IP cliente et par heure (`REGISTER_RATE_WINDOW`, fenêtre fixe), compteur commun à l'inscription, au renvoi du lien (`resend-verification`) et à la demande de réinitialisation du mot de passe (`forgot-password`), réussies ou non (une inscription avec un email existant ou une preuve refusée comptent aussi). Les requêtes rejetées en 400 pour un champ invalide (validation) ne sont pas comptées. La limite est vérifiée avant la preuve de travail. Adresse partagée par tous les visiteurs (proxy de confiance sans `X-Forwarded-For`, signalé par Nginx) : chaque navigateur, reconnu par le cookie HttpOnly `LEARNAI_VISITOR` (posé par toute réponse `/api/auth/**` depuis cette adresse), a sa propre limite de 10 requêtes par heure dès que son cookie a au moins 10 minutes (`VISITOR_COOKIE_MATURITY`) ; les requêtes avec un cookie plus récent (nouveaux visiteurs) partagent une même limite de 30 (`REGISTER_NEW_VISITORS_MAX_ATTEMPTS` : un client qui jette ses cookies n'obtient pas de limite neuve) et les requêtes sans ce cookie une autre limite commune de 10, sous un plafond commun de 200 requêtes par heure pour l'adresse (`REGISTER_SHARED_MAX_ATTEMPTS`).

## POST /api/auth/verify-email

Confirme l'adresse email avec le jeton du lien reçu et ouvre une session. Accès public. L'email recopie aussi ce jeton sous forme de code à coller (page `verify-email` de l'interface) : même valeur, même route. Il en va de même pour `reset-password`.

```json
{ "token": "jeton reçu dans le lien" }
```

| Code | Cas | Corps |
|---|---|---|
| 200 | Email confirmé, session ouverte | `{ "user": { "id": "...", "email": "ada@example.com" }, "expiresAt": "2026-12-07T10:00:00Z" }` + cookie de session |
| 400 | Jeton absent, inconnu, déjà utilisé, remplacé par un plus récent ou expiré (`EMAIL_VERIFICATION_TTL`, 24 h par défaut) | `{ "message": "This verification link is invalid or has expired.", "errors": { "token": "..." } }` |

Le jeton est à usage unique.

## POST /api/auth/resend-verification

Envoie un nouveau lien de vérification (le précédent devient invalide). Accès public.

```json
{ "email": "ada@example.com" }
```

| Code | Cas | Corps |
|---|---|---|
| 202 | Toujours (compte inconnu, déjà confirmé, ou dernier envoi datant de moins d'une minute : aucun envoi, sans que la réponse le révèle) ; l'email est mis en file d'envoi | `{ "code": "AUTH_VERIFICATION_RESENT", "message": "…" }` |
| 400 | Email absent ou invalide | `ApiError`, `errors.email` |
| 429 | Limite de l'adresse IP atteinte (même compteur que l'inscription : 10 par heure), que le compte existe ou non | Comme l'inscription, en-tête `Retry-After` |

## POST /api/auth/login

Vérifie les identifiants et ouvre une session. Accès public.

Corps de la requête :

```json
{ "email": "ada@example.com", "password": "secret1234" }
```

L'email est normalisé (espaces retirés, minuscules) avant comparaison.

| Code | Cas | Corps |
|---|---|---|
| 200 | Identifiants valides | `{ "user": { "id": "...", "email": "ada@example.com", "admin": false, "locale": "fr", "timeZone": "Europe/Paris" }, "expiresAt": "2026-12-07T10:00:00Z" }` + cookie de session (`timeZone` : fuseau IANA enregistré sur le compte, `null` si inconnu ; l'interface y affiche les dates ; `locale` : langue de l'interface enregistrée sur le compte, `null` si jamais choisie) |
| 400 | Champ absent ou vide, corps illisible | `ApiError`, `errors.email` et/ou `errors.password` |
| 401 | Email inconnu ou mot de passe faux | `{ "message": "Invalid email or password.", "errors": {} }` |
| 403 | Identifiants valides mais email non confirmé | `{ "message": "Please confirm your email address before signing in. Check your inbox for the verification link.", "errors": { "email": "Email address not verified." } }`, aucun cookie |
| 403 | Identifiants valides mais mot de passe antérieur à la règle actuelle (moins de 12 caractères, ou sans lettre ou sans chiffre) | `{ "message": "Your password no longer meets our security rules. Please choose a new one to continue.", "errors": { "password": "Password change required." } }`, aucun cookie : utiliser `POST /api/auth/change-password` |
| 429 | Compte bloqué pour cette adresse IP (trop d'échecs) | `{ "message": "Too many failed login attempts. Your account is locked, try again in 15 minutes.", "errors": {} }`, en-tête `Retry-After` (secondes) |
| 429 | Adresse IP bloquée (trop d'échecs, tous comptes confondus) | `{ "message": "Too many failed login attempts from your network, try again in 15 minutes.", "errors": {} }`, en-tête `Retry-After` (secondes) |

La réponse 401 est identique quel que soit le champ erroné (pas d'énumération des comptes).

Blocage par compte **et par adresse IP** : après 5 échecs consécutifs (`LOGIN_MAX_ATTEMPTS`) pour un même email depuis une même adresse IP, cet email est bloqué 15 minutes (`LOGIN_LOCK_DURATION`) **pour cette adresse seulement** : connaître l'email d'un apprenant ne permet plus de l'empêcher de se connecter depuis chez lui. Le 5e échec renvoie déjà 429 ; pendant le blocage, toute tentative depuis cette adresse (même avec le bon mot de passe) renvoie 429 avec le temps restant, arrondi à la minute supérieure. Une connexion réussie remet le compteur de cette adresse à zéro ; la confirmation de l'email (`verify-email`) lève tous les blocages du compte. Les emails inconnus sont comptés et bloqués de la même façon (aucune différence observable).

Blocage par adresse IP : au-delà de 20 échecs (`LOGIN_IP_MAX_FAILURES`), tous emails confondus, dans une fenêtre de 15 minutes (`LOGIN_IP_WINDOW`), l'adresse est bloquée 15 minutes pour toute connexion (essai d'une liste de comptes). Une connexion réussie ne remet pas ce compteur à zéro. L'adresse est celle vue par Nginx (`X-Forwarded-For` écrasé par le proxy). Ce blocage ne s'applique pas à une adresse partagée par tous les visiteurs (proxy de confiance sans `X-Forwarded-For`) ; derrière une telle adresse, le blocage « compte et adresse » ci-dessus porte sur le couple email + navigateur (cookie `LEARNAI_VISITOR`), il ne bloque donc pas les autres visiteurs du proxy.

Blocage par compte, toutes adresses confondues (attaque répartie sur de nombreuses adresses IP) : au-delà de 20 échecs (`LOGIN_ACCOUNT_MAX_FAILURES`) sur un même email dans une fenêtre de 15 minutes (`LOGIN_ACCOUNT_WINDOW`), le compte est bloqué 15 minutes pour tout appareil inconnu : 429 `Too many failed login attempts on this account, try again in 15 minutes. You can still log in from a device you have already used.`

Appareil de confiance : toute ouverture de session réussie (`login`, `verify-email`, `change-password`) pose le cookie HttpOnly `LEARNAI_DEVICE` (`SameSite=Strict`, même chemin et `Secure` que la session, valable `LOGIN_TRUSTED_DEVICE_TTL` = 90 jours), signé pour l'email du compte. Une tentative de connexion (ou de changement de mot de passe) qui le présente pour le même email n'est soumise qu'au compteur de cet appareil (5 échecs consécutifs => appareil bloqué 15 minutes) : ni le blocage de l'adresse IP (proxy ou NAT partagé), ni le blocage du compte ci-dessus ne s'y appliquent, et ses échecs n'alimentent pas ces compteurs. Le mot de passe reste toujours exigé. Un navigateur n'est de confiance que pour le dernier compte connecté.

## POST /api/auth/change-password

Change le mot de passe à partir des identifiants actuels, ferme toutes les sessions existantes de l'utilisateur (tous appareils) et ouvre une nouvelle session. Accès public (les identifiants font foi). Seule façon de se connecter pour un compte dont le mot de passe ne respecte plus la règle actuelle (403 au login).

```json
{ "email": "ada@example.com", "currentPassword": "old-pass12", "newPassword": "a-longer-passw0rd" }
```

| Code | Cas | Corps |
|---|---|---|
| 200 | Mot de passe changé, session ouverte | `{ "user": {...}, "expiresAt": "..." }` + cookie de session |
| 400 | Nouveau mot de passe non conforme (12 à 72 caractères, une lettre et un chiffre) ou identique à l'actuel ; champ absent | `ApiError`, `errors.newPassword` (ou `errors.email`, `errors.currentPassword`) |
| 401 | Email inconnu ou mot de passe actuel faux (compté comme un échec de connexion) | `{ "message": "Invalid email or password.", "errors": {} }` |
| 403 | Email non confirmé | Comme le login |
| 429 | Compte ou adresse IP bloqués | Comme le login |

## POST /api/auth/forgot-password

Mot de passe oublié : envoie un lien de réinitialisation `<APP_PUBLIC_URL>reset-password?token=…&lang=fr|en` (langue du compte) (valable `PASSWORD_RESET_TTL`, 1 h par défaut, durée écrite dans l'email, usage unique ; un nouveau lien périme le précédent). Accès public.

```json
{ "email": "ada@example.com" }
```

| Code | Cas | Corps |
|---|---|---|
| 202 | Toujours : compte confirmé (lien mis en file d'envoi, au plus un par minute), compte non confirmé (nouveau lien de CONFIRMATION à la place, même délai) ou adresse inconnue (rien), sans que la réponse le révèle | `{ "code": "AUTH_PASSWORD_RESET_REQUESTED", "message": "…" }` |
| 400 | Email absent ou invalide | `ApiError`, `errors.email` |
| 429 | Limite par adresse IP atteinte (compteur commun avec l'inscription) | `ApiError` + `Retry-After` |

## POST /api/auth/reset-password

Choisit un nouveau mot de passe depuis le lien reçu, ferme toutes les sessions de l'utilisateur et ouvre une nouvelle session. Lève aussi les blocages de connexion du compte. Accès public.

```json
{ "token": "jeton reçu dans le lien", "newPassword": "brand-new-password-456" }
```

| Code | Cas | Corps |
|---|---|---|
| 200 | Mot de passe changé, session ouverte | `{ "user": { "id": "...", "email": "ada@example.com" }, "expiresAt": "..." }` + cookie de session |
| 400 | Nouveau mot de passe non conforme (vérifié avant de consommer le lien) | `ApiError`, `errors.newPassword` |
| 400 | Lien inconnu, déjà utilisé, remplacé ou expiré | `{ "message": "This password reset link is invalid or has expired.", "errors": { "token": "..." } }` |

## POST /api/auth/logout

Ferme la session courante. Accès public, sans corps. Si le cookie de session est valide, la session est révoquée côté serveur : le jeton (et tout jeton renouvelé de la même session) est refusé ensuite, même s'il a été copié. Le cookie est effacé (`Max-Age=0`) et un nouveau cookie `XSRF-TOKEN` anonyme est posé (valable pour la connexion suivante). Les autres sessions de l'apprenant (autres appareils) restent ouvertes.

| Code | Cas | Corps |
|---|---|---|
| 204 | Toujours (session révoquée, absente ou invalide) | vide |

## POST /api/auth/logout-all

Déconnexion de tous les appareils (par exemple après la perte d'un appareil ou le vol d'un jeton). Authentifié (cookie de session), sans corps. Toutes les sessions de l'apprenant ouvertes jusqu'à maintenant, y compris la session courante et tout jeton copié ou renouvelé, sont refusées ensuite (401) ; le cookie est effacé et un cookie `XSRF-TOKEN` anonyme posé. Une nouvelle connexion ouvre une session valide. Les sessions des autres utilisateurs ne sont pas touchées.

| Code | Cas | Corps |
|---|---|---|
| 204 | Sessions révoquées | vide |
| 401 | Pas de session valide | `{ "message": "Authentication required.", "errors": {} }` |

## Authentification des routes protégées

La confirmation de l'email (`verify-email`) et la connexion posent le cookie de session `LEARNAI_SESSION` : il contient un JWT signé HS256 (réclamations `sub` = id utilisateur, `email`, `sid` = identifiant de session, `sat` = début de la session en millisecondes epoch, `iat`, `exp`), valide 7 jours (`JWT_TTL`) sans dépasser la durée maximale de la session. Attributs : `HttpOnly` (illisible par JavaScript), `SameSite=Strict` (jamais envoyé depuis un autre site), `Path=/`, `Max-Age` = durée de validité, `Secure` si la requête arrive en HTTPS (`COOKIE_SECURE`). Le jeton ne figure jamais dans le corps des réponses ; `expiresAt` indique seulement la fin de la session.

Toute route `/api/**` autre que `register`, `register-challenge`, `verify-email`, `resend-verification`, `forgot-password`, `reset-password`, `login`, `logout`, `change-password`, `csrf`, la santé et les images des cours exige ce cookie. L'en-tête `Authorization` n'est pas accepté. Sans cookie, ou avec un jeton invalide, expiré, signé par une autre clé, révoqué par une déconnexion (`logout` ou `logout-all`) ou dont la session a dépassé sa durée maximale (30 jours), la réponse est :

| Code | Corps |
|---|---|
| 401 | `{ "message": "Authentication required.", "errors": {} }` |

Une révocation (`logout`, `logout-all`, `change-password`) faite par le backend qui la reçoit est effective immédiatement ; le backend garde en mémoire, `SESSION_REVOCATION_CACHE_TTL` (30 s), l'état des sessions déjà vues. Avec plusieurs instances du backend, chaque révocation incrémente un compteur partagé (collection `session_revocation_versions`) que chaque instance relit au plus toutes les `SESSION_REVOCATION_CHECK_INTERVAL` (1 s) : s'il a changé, son cache est vidé. Une révocation est donc prise en compte par les autres instances en 1 seconde au plus.

Les réponses de l'API portent `Cache-Control: no-cache, no-store, max-age=0, must-revalidate` : aucune donnée personnelle n'est réaffichée depuis le cache du navigateur.

### Renouvellement de la session (session glissante)

Quand le jeton présenté est valide et a plus de `JWT_RENEW_AFTER` (1 h par défaut) d'ancienneté, la réponse repose le cookie avec un nouveau jeton (même session), valide 7 jours à partir de maintenant, et indique la nouvelle échéance dans l'en-tête `X-Session-Expires` (date ISO-8601). Une session sans aucune requête pendant 7 jours expire donc (401).

Durée maximale absolue : le début de la session (`sat`) est conservé par les renouvellements, et aucun jeton n'est valide plus de `JWT_MAX_SESSION_AGE` (30 jours par défaut) après la connexion. À l'approche de cette limite, l'échéance renouvelée (cookie et `X-Session-Expires`) est plafonnée à `connexion + 30 jours` ; ensuite la réponse est 401 et l'apprenant doit se reconnecter, même s'il est resté actif.

## GET /api/auth/me

Renvoie l'utilisateur de la session.

Cookie de session requis.

| Code | Cas | Corps |
|---|---|---|
| 200 | Session valide | `{ "id": "...", "email": "ada@example.com", "admin": false, "locale": "fr" }` |
| 401 | Session absente, invalide, expirée ou révoquée | `{ "message": "Authentication required.", "errors": {} }` |

## GET /api/me

Même réponse que `GET /api/auth/me` : utilisateur de la session (l'interface l'appelle à chaque chargement de page pour appliquer une langue changée depuis un autre appareil), avec `locale` (langue de l'interface enregistrée sur le compte : `fr`, `en`, ou `null` si jamais choisie), `theme` (thème : `light`, `dark`, ou `null` = système) et `timeZone` (fuseau IANA du compte, `null` si inconnu : l'interface affiche alors les dates dans le fuseau du navigateur). Cookie de session requis (401 sinon).

## PATCH /api/me/locale

Enregistre la langue de l'interface sur le compte (champ `User.locale`) : elle est renvoyée à la connexion (`user.locale`) et appliquée sur tout autre navigateur. Cookie de session et jeton CSRF requis. Le contenu pédagogique reste en anglais.

```json
{ "locale": "fr" }
```

| Code | Cas | Corps |
|---|---|---|
| 200 | Langue enregistrée | `{ "locale": "fr" }` |
| 400 | Langue absente ou autre que `fr`/`en` (casse comprise) | `{ "message": "Invalid request data.", "errors": { "locale": "Choose fr or en." } }` |
| 401 | Session absente, invalide ou compte supprimé | `{ "message": "Authentication required.", "errors": {} }` |
| 403 | Jeton CSRF absent ou faux | `{ "message": "Invalid or missing CSRF token.", "errors": {} }` |

## PATCH /api/me/theme

Enregistre le thème de l'interface sur le compte (champ `User.theme`, mise à jour ciblée `$set`, ou `$unset` pour revenir au système) : il est renvoyé à la connexion (`user.theme`) et par `GET /api/me`, et prime sur le choix local du navigateur. Cookie de session et jeton CSRF requis.

```json
{ "theme": "dark" }
```

`theme` : `light`, `dark`, ou `null` (champ absent compris) = suivre le thème du système.

| Code | Cas | Corps |
|---|---|---|
| 200 | Thème enregistré | `{ "theme": "dark" }` (ou `{ "theme": null }`) |
| 400 | Valeur autre que `light`/`dark`/`null` (casse comprise, `""` et `system` refusés) | `{ "code": "VALIDATION_FAILED", "message": "Invalid request data.", "errors": { "theme": "Choose light, dark or null." }, "fieldCodes": { "theme": "FIELD_INVALID" } }` |
| 401 | Session absente, invalide ou compte supprimé | `{ "message": "Authentication required.", "errors": {} }` |
| 403 | Jeton CSRF absent ou faux | `{ "message": "Invalid or missing CSRF token.", "errors": {} }` |

## GET /api/me/review-reminders

Préférences du rappel quotidien (révisions et série de jours) du compte connecté. Cookie de session requis (401 sinon).

```json
{ "enabled": true, "hour": 18, "timeZone": "Europe/Paris", "lastSentDay": "2026-12-09" }
```

`enabled` : rappels activés (`false` par défaut) ; `hour` : heure locale (0 à 23, 18 par défaut) à partir de laquelle le rappel part ; `timeZone` : fuseau effectif de l'apprenant dans lequel l'heure s'entend ; `lastSentDay` : jour (`AAAA-MM-JJ`, dans ce fuseau) du dernier rappel envoyé, `null` si jamais.

## PUT /api/me/review-reminders

Enregistre les préférences de rappel. Cookie de session et jeton CSRF requis.

```json
{ "enabled": true, "hour": 7 }
```

| Code | Cas | Corps |
|---|---|---|
| 200 | Préférences enregistrées | même corps que `GET /api/me/review-reminders` |
| 400 | `enabled` absent, `hour` absente ou hors de 0..23 | `{ "code": "VALIDATION_FAILED", "errors": { "hour": "…" }, "fieldCodes": { "hour": "FIELD_INVALID" } }` |
| 401 | Session absente, invalide ou compte supprimé | `{ "message": "Authentication required.", "errors": {} }` |
| 403 | Jeton CSRF absent ou faux | `{ "message": "Invalid or missing CSRF token.", "errors": {} }` |

Le rappel lui-même n'est pas une route : une tâche planifiée du backend envoie l'email (voir `03-architecture.md`, « Rappel quotidien par email ») : au plus un par jour, à partir de `hour`, jamais un jour où l'apprenant a déjà révisé ou terminé une section ; sans carte due, il propose la prochaine leçon.

## POST /api/reminders/unsubscribe?token=

Désinscription des rappels de révision en un clic, SANS session : `token` = jeton signé du lien de l'email. Route publique et dispensée de jeton CSRF : c'est aussi la cible de l'en-tête `List-Unsubscribe-Post: List-Unsubscribe=One-Click` (RFC 8058), que la messagerie poste avec le corps `List-Unsubscribe=One-Click` (ignoré). Idempotent ; l'heure choisie est conservée.

| Code | Cas | Corps |
|---|---|---|
| 200 | Rappels désactivés (ou compte disparu) | `{ "code": "REVIEW_REMINDERS_UNSUBSCRIBED", "message": "You will no longer receive review reminders." }` |
| 400 | Jeton absent, malformé ou mal signé | `{ "code": "REVIEW_REMINDER_UNSUBSCRIBE_INVALID", "errors": { "token": "…" }, "fieldCodes": { "token": "REVIEW_REMINDER_UNSUBSCRIBE_INVALID" } }` |

## GET /api/reminders/unsubscribe?token=[&lang=]

Adresse de l'en-tête `List-Unsubscribe` ouverte dans un navigateur : 302 vers la page de confirmation `<adresse publique>unsubscribe?token=…[&lang=]`. Ne désinscrit JAMAIS (les analyseurs de liens ouvrent les URL).

## GET /api/roadmap

Renvoie une roadmap avec les statuts et la progression propres à l'apprenant connecté. Sans paramètre, c'est la roadmap AI engineer (`ai-engineer`).

Paramètre de requête facultatif : `roadmapId` (identifiant d'une roadmap, voir `GET /api/roadmaps`), par exemple `/api/roadmap?roadmapId=ai-engineer`. Vide ou absent : roadmap par défaut.

Cookie de session requis.

| Code | Cas | Corps |
|---|---|---|
| 200 | Session valide | Roadmap (ci-dessous) |
| 401 | Session absente, invalide, expirée ou révoquée | `{ "message": "Authentication required.", "errors": {} }` |
| 404 | Roadmap inconnue, ou non initialisée (`ROADMAP_SEED=false` sur une base vide) | `{ "message": "Roadmap not found.", "errors": {} }` |

Exemple de réponse (extrait) :

```json
{
  "id": "ai-engineer",
  "title": "AI Engineer Roadmap",
  "description": "A step-by-step path ...",
  "progress": { "validatedCourses": 4, "totalCourses": 25, "percent": 16 },
  "placement": { "levelId": "PROGRAMMER", "levelTitle": "Python programmer", "completedAt": "2026-11-29T10:00:00Z" },
  "placementSkippedAt": null,
  "reviews": [
    { "courseId": "python-basics", "courseTitle": "Python Basics", "dueAt": "2026-12-01T10:00:00Z", "lastScorePercent": 100 }
  ],
  "flashcardsDue": 12,
  "reviewQuizMinCourses": 2,
  "resume": { "courseId": "math-calculus", "courseTitle": "Calculus", "stepId": "mathematics", "section": 3, "sectionsRead": 3, "totalSections": 5 },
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
          "durationMinutes": 12,
          "status": "VALIDATED",
          "validatedByPlacement": true,
          "duration": { "readingMinutes": 6, "practiceMinutes": 2, "examMinutes": 5 },
          "lastSection": 4,
          "sectionsRead": 4,
          "totalSections": 4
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
        { "stepId": "mathematics", "stepTitle": "Mathematics", "courseId": "math-statistics", "courseTitle": "Statistics", "emptyStep": false }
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
- `missingPrerequisites` : cours à valider pour débloquer l'étape, dans l'ordre du parcours ; toujours vide si l'étape n'est pas `LOCKED`, jamais vide si elle l'est. Une étape requise qui n'a encore aucun cours (elle ne peut pas être validée) y figure sous la forme `{ "stepId", "stepTitle", "courseId": null, "courseTitle": null, "emptyStep": true }` ; `emptyStep` vaut `false` pour un cours manquant.
- `durationMinutes` (cours) : durée estimée totale = `duration.readingMinutes` (lecture des sections) + `duration.practiceMinutes` (exemples de code à reproduire, hors blocs de texte brut : 1 min + 1 min par tranche de 5 lignes, plafond 15 min, multiplié par la difficulté déclarée `difficulty=easy|normal|hard` ou, à défaut, déduite de la structure du code, ou remplacé par `practice=N`) + `duration.examMinutes` (1 minute par question de l'examen).
- `prerequisites` : étapes (modules) requises directement pour débloquer l'étape ; `validated` indique si chacune est déjà validée. Vide pour une étape sans prérequis.
- `validatedByPlacement` : `true` si le cours est `VALIDATED` grâce au questionnaire de positionnement (et non par examen).
- `placement` : niveau de départ attribué par le dernier positionnement, `null` s'il n'a jamais été passé.
- `placement`, `placementSkippedAt` et `placementAvailable` concernent la roadmap renvoyée (un positionnement par roadmap).
- `placementSkippedAt` : date à laquelle l'apprenant a choisi d'ignorer le questionnaire de cette roadmap (`POST /api/placement/skip`), `null` sinon.
- `placementAvailable` : `true` si la roadmap a un questionnaire de positionnement. L'interface n'affiche l'invitation au positionnement que si `placementAvailable` est vrai et que `placement` et `placementSkippedAt` sont tous deux `null`.
- `reviews` : révisions espacées dues maintenant (examens de cours validés de cette roadmap à repasser, voir `GET /api/exams/{courseId}/attempts`), de la plus ancienne échéance à la plus récente ; `[]` si aucune.
- `flashcardsDue` : nombre de flashcards des cours validés de cette roadmap à réviser aujourd'hui (voir `GET /api/reviews/due`) ; 0 si aucune.
- `reviewQuizMinCourses` : nombre de cours validés exigé pour ouvrir le quiz de révision mixte (`GET /api/reviews/quiz`) ; l'interface s'en sert pour activer ou griser le bouton du quiz (valeur unique du serveur, jamais recopiée côté écran).
- `lastSection` (cours) : dernière section ouverte par l'apprenant (`PUT /api/progress/{courseId}`), `null` si le cours n'a jamais été ouvert ; `sectionsRead` / `totalSections` : sections lues (comptées dans la liste unique des sections lues, parmi les sections actuelles du cours) / nombre de sections actuel du cours (0 / 0 si jamais ouvert).
- `resume` : cours à reprendre (bouton « Continue » du tableau de bord) = cours non validé et non verrouillé de cette roadmap dont une section a été ouverte le plus récemment, avec cette section (`section`) ; `null` si aucun.

## GET /api/roadmaps

Liste les roadmaps disponibles, triées par identifiant. Cookie de session requis (401 sinon).

```json
[
  { "id": "ai-engineer", "title": "AI Engineer Roadmap", "description": "...", "defaultRoadmap": true }
]
```

`defaultRoadmap` : roadmap servie par `GET /api/roadmap` sans paramètre.

## GET /api/dashboard

Tableau de bord de progression de l'apprenant connecté (cookie de session requis, sinon 401). Paramètre facultatif `roadmapId` (absent ou vide = roadmap par défaut ; inconnu => 404 `Roadmap not found.`). En-tête facultatif `X-Time-Zone` (fuseau IANA du navigateur, invalide => 400 `Invalid time zone.`) : retenu comme fuseau de l'apprenant s'il n'en a pas encore (mêmes règles que les flashcards), il définit « aujourd'hui ».

```json
{
  "roadmapId": "ai-engineer",
  "roadmapTitle": "AI Engineer Roadmap",
  "courses": { "validatedCourses": 2, "totalCourses": 25, "percent": 8 },
  "exams": { "attempts": 3, "passedAttempts": 1, "coursesAttempted": 2, "averageScorePercent": 67, "averageBestScorePercent": 70 },
  "streak": {
    "current": 3, "longest": 4, "activeToday": true, "totalActiveDays": 7, "lastActiveDay": "2026-12-06",
    "week": [ { "day": "2026-11-30", "active": false }, { "day": "2026-12-06", "active": true } ]
  },
  "timeZone": "Europe/Paris",
  "flashcardsDue": 12,
  "examReviewsDue": 1,
  "modules": { "validatedModules": 1, "totalModules": 6, "percent": 16 },
  "primaryAction": { "kind": "REVIEW_FLASHCARDS", "courseId": null, "courseTitle": null, "stepId": null, "section": null, "count": 12 },
  "nextLesson": { "kind": "CONTINUE_COURSE", "courseId": "python-data-structures", "courseTitle": "Python data structures", "stepId": "python", "section": 2, "count": 0 },
  "weeklyQuiz": { "state": "AVAILABLE", "weekStart": "2026-12-07", "nextWeekStart": "2026-12-14", "validatedModules": 2, "minModules": 2, "answered": 0, "total": 5, "scorePercent": null, "modulesToReview": 0 },
  "moduleScores": [
    { "stepId": "python", "title": "Python", "status": "IN_PROGRESS", "validatedCourses": 1, "totalCourses": 4, "attempts": 3, "passedAttempts": 1, "averageScorePercent": 67 },
    { "stepId": "mathematics", "title": "Mathematics", "status": "LOCKED", "validatedCourses": 0, "totalCourses": 4, "attempts": 0, "passedAttempts": 0, "averageScorePercent": null }
  ],
  "studyTime": {
    "weekStart": "2026-12-07", "weekEnd": "2026-12-13", "totalSeconds": 5400,
    "days": [ { "day": "2026-12-07", "seconds": 1200 }, { "day": "2026-12-13", "seconds": 0 } ],
    "bySource": { "READING": 3000, "EXAM": 600, "REVIEW": 1800 }
  }
}
```

- `courses` : mêmes valeurs que `progress` de `GET /api/roadmap` (positionnement compris).
- `exams` : agrégation MongoDB des tentatives (`exam_attempts`) de l'apprenant sur les cours de la roadmap ; `averageScorePercent` = moyenne arrondie des scores de toutes les tentatives, `averageBestScorePercent` = moyenne des meilleurs scores par cours ; `null` sans tentative.
- `streak` : jours d'apprentissage qui COMPTENT (`learning_days`, toutes roadmaps ; jour où l'apprenant a révisé : flashcard, quiz de révision, quiz de fin de section, examen, ou terminé une section = première lecture ; un simple réaffichage ou un quiz passé ne compte pas) ; `current` = jours consécutifs jusqu'à aujourd'hui, ou jusqu'à hier si rien n'a encore été fait aujourd'hui (`activeToday` faux) ; `week` = les 7 derniers jours, aujourd'hui en dernier ; `lastActiveDay` `null` si aucun ; `rebuiltUntil` = dernier jour reconstitué à partir de traces partielles (activité antérieure au journal des jours, ou action dont l'écriture a été perdue puis réparée au démarrage), `null` si aucun : jusqu'à ce jour, des jours actifs peuvent manquer.
- `flashcardsDue` : cartes à réviser aujourd'hui (comme `GET /api/reviews/due`) ; `examReviewsDue` : examens de cours validés à repasser (révision espacée).
- `modules` : modules (étapes) validés sur le total ; seules les étapes ayant au moins un cours comptent ; `percent` arrondi à l'entier inférieur.
- `nextLesson` : prochaine leçon, toujours renseignée. `kind` = `CONTINUE_COURSE` (point de reprise `resume` de la roadmap, ou premier cours commencé avec une section ouverte ; `section` = section à rouvrir), `START_COURSE` (premier cours disponible dans l'ordre du parcours), `ROADMAP_COMPLETED` (tous les cours validés) ou `OPEN_ROADMAP` (aucune leçon ouvrable) ; `courseId`, `courseTitle`, `stepId`, `section` à `null` quand ils ne s'appliquent pas.
- `primaryAction` : action principale proposée = révisions du jour d'abord : `REVIEW_FLASHCARDS` (`count` = cartes dues) si des flashcards sont dues, sinon `REVIEW_EXAM` (`count` = examens dus, `courseId`/`courseTitle` = examen dû le plus ancien) ; sinon égale à `nextLesson`.
- `moduleScores` : une entrée par module (étape ayant au moins un cours), dans l'ordre du parcours : `averageScorePercent` = moyenne arrondie de TOUTES les tentatives d'examen des cours du module (`null` sans tentative), `attempts`/`passedAttempts`, cours validés du module sur son total, `status` du module. Calculé à partir de la même agrégation par cours que `exams` (`$match` + `$group` par cours).
- `studyTime` : temps d'apprentissage de la semaine en cours (lundi -> dimanche du fuseau de l'apprenant) agrégé sur `study_time` (`$match` apprenant + jours de la semaine, `$group` par jour et origine) : `days` = 7 jours, `bySource` = `READING` (lecture des sections, `POST /api/progress/{courseId}/time`), `EXAM` (du tirage à la correction, 30 min au plus par tentative), `REVIEW` (flashcards : crédité à CHAQUE carte notée, depuis la note précédente ou l'ouverture de la séance, au plus 300 s par note ; une séance abandonnée compte donc aussi), `QUIZ` (quiz hebdomadaire et quiz mixte), `GLOSSARY` (écran du glossaire), `PRACTICE` (exercice de code) (`POST /api/study-time/activity`), en secondes.
- `weeklyQuiz` : quiz de rappel de la semaine (voir `GET /api/reviews/weekly-quiz`) : `state` = `LOCKED` (moins de `minModules` modules validés), `AVAILABLE` (pas encore ouvert cette semaine, `total` = 5), `IN_PROGRESS` (`answered`/`total`) ou `COMPLETED` (`scorePercent`, `modulesToReview` = modules sous 60 % remis en révision) ; `weekStart` = lundi de la semaine en cours (fuseau de l'apprenant), `nextWeekStart` = lundi suivant. Aucun tirage ni écriture.

## Positionnement : paramètre roadmapId

Chaque roadmap peut avoir son propre questionnaire de positionnement. Les quatre endpoints `/api/placement…` acceptent le paramètre de requête facultatif `roadmapId` (ex. `/api/placement/questionnaire?roadmapId=ai-engineer`) ; vide ou absent : roadmap par défaut. Le résultat et le choix d'ignorer sont propres à chaque roadmap : un positionnement ne valide que des cours de sa roadmap et ne remplace pas celui d'une autre roadmap. Roadmap sans questionnaire (ou inconnue) : 404 `{ "message": "No placement questionnaire for this roadmap.", "errors": {} }`.

## GET /api/placement/questionnaire

Questions du positionnement de la roadmap (`roadmapId`), dans l'ordre de présentation, sans les bonnes réponses. Jeton requis (401 sinon).

```json
{
  "id": "ai-engineer-placement",
  "title": "Placement questionnaire",
  "totalQuestions": 21,
  "estimatedMinutes": 7,
  "masteryThresholdPercent": 80,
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

`kind` : `GOAL` (objectif, non noté) ou `KNOWLEDGE` (question notée). `domain` : `goal`, `programming`, `math`, `ml` ou `dl`. `estimatedMinutes` : durée estimée totale, arrondie à la minute supérieure (le total exact reste sous 10 minutes). `masteryThresholdPercent` : score à atteindre sur un thème pour valider son module.

## POST /api/placement

Calcule le niveau de départ, marque les cours maîtrisés « validés par positionnement » et remplace le résultat précédent (les validations par positionnement précédentes disparaissent ; les validations par examen sont conservées). L'enregistrement est atomique : en cas d'erreur (500), rien n'est modifié et le résultat précédent reste en vigueur. Jeton requis.

Corps : `{ "answers": { "goal": "llm-apps", "programming-len": "three", "math-derivative": "idk", ... } }` (une réponse par question).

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
    { "id": "programming", "label": "Programming", "stepId": "python", "correctAnswers": 4, "knowledgeQuestions": 5, "scorePercent": 80, "mastery": "MASTERED" },
    { "id": "math", "label": "Mathematics", "stepId": "mathematics", "correctAnswers": 3, "knowledgeQuestions": 5, "scorePercent": 60, "mastery": "NONE" },
    { "id": "ml", "label": "Machine learning", "stepId": "machine-learning", "correctAnswers": 0, "knowledgeQuestions": 5, "scorePercent": 0, "mastery": "NONE" },
    { "id": "dl", "label": "Deep learning", "stepId": "deep-learning", "correctAnswers": 1, "knowledgeQuestions": 5, "scorePercent": 20, "mastery": "NONE" }
  ],
  "placementValidatedCourses": [ { "id": "python-basics", "title": "Python Basics" } ],
  "startingPoint": { "stepId": "mathematics", "stepTitle": "Mathematics", "courseId": "math-linear-algebra", "courseTitle": "Linear Algebra" },
  "completedAt": "2026-11-29T10:00:00Z",
  "masteryThresholdPercent": 80
}
```

- `level.id` : `BEGINNER`, `PROGRAMMER`, `QUANTITATIVE`, `PRACTITIONER` ou `DEEP_LEARNER` (règles dans `03-architecture.md`).
- `domains[].scorePercent` : score du thème arrondi à l'entier inférieur ; `mastery` : `MASTERED` (score ≥ 80 %, soit 4/5 avec 5 questions par thème ; tous les cours du module `stepId` validés) ou `NONE`.
- `placementValidatedCourses` : cours validés par ce passage, hors cours déjà validés par examen.
- `startingPoint` : premier cours non validé de la première étape non validée ; `null` si tout est validé.

Deux envois simultanés du même apprenant réussissent tous les deux ; le dernier enregistré l'emporte. Si un conflit d'écriture simultanée ne peut pas être résolu par le serveur, la réponse est 409 `{ "message": "Concurrent update, please retry.", "errors": {} }` (jamais 500) : renvoyer la requête.

## GET /api/placement

Dernier résultat de positionnement de l'apprenant sur la roadmap (`roadmapId`) (même format que la réponse de `POST /api/placement`). Les titres et libellés (`level`, `goal`) sont ceux de la version du questionnaire passée par l'apprenant, même si le questionnaire a été modifié depuis. Jeton requis. 404 `{ "message": "No placement result yet.", "errors": {} }` si le questionnaire n'a jamais été passé.

## GET /api/placement/all

Positionnements de l'apprenant sur toutes les roadmaps qui ont un questionnaire (page profil), roadmap par défaut d'abord puis par titre. Authentifié. 3 lectures en base quel que soit le nombre de roadmaps.

```json
[
  { "roadmapId": "ai-engineer", "roadmapTitle": "AI Engineer", "defaultRoadmap": true,
    "result": { "level": { "id": "PROGRAMMER", "title": "Python programmer", "description": "..." }, "...": "..." },
    "skippedAt": null },
  { "roadmapId": "data-roadmap", "roadmapTitle": "Data Roadmap", "defaultRoadmap": false,
    "result": null, "skippedAt": "2026-11-20T10:00:00Z" }
]
```

`result` : même corps que `GET /api/placement` (`null` si jamais passé) ; `skippedAt` : date du choix d'ignorer le questionnaire (`null` sinon).

## POST /api/placement/skip

Enregistre le choix de l'apprenant d'ignorer le questionnaire de positionnement. Jeton requis, sans corps. Idempotent : un nouvel appel remplace la date. Aucun cours n'est validé, aucun résultat n'est créé (`GET /api/placement` reste en 404) ; l'apprenant peut toujours passer le questionnaire ensuite.

| Code | Cas | Corps |
|---|---|---|
| 200 | Choix enregistré | `{ "skippedAt": "2026-12-01T10:00:00Z" }` |
| 401 | Session absente, invalide, expirée ou révoquée | `{ "message": "Authentication required.", "errors": {} }` |

## GET /api/courses/{courseId}

Renvoie un cours et son contenu (sections Markdown en anglais) si l'apprenant connecté y a accès. Le cours est cherché dans la roadmap qui le contient (quelle qu'elle soit). Chaque section affichée est signalée par `PUT /api/progress/{courseId}` (dernière section ouverte + section lue) ; l'examen (`GET /api/exams/{courseId}`) n'est servi qu'une fois toutes les sections lues.

Cookie de session requis.

| Code | Cas | Corps |
|---|---|---|
| 200 | Cours accessible (statut `AVAILABLE`, `IN_PROGRESS` ou `VALIDATED`) | Cours (ci-dessous) |
| 401 | Session absente, invalide, expirée ou révoquée | `{ "message": "Authentication required.", "errors": {} }` |
| 403 | Cours verrouillé (étapes prérequises non validées ; vaut aussi pour un cours déjà commencé dont l'étape est verrouillée ; seul un cours `VALIDATED` reste accessible) | `{ "message": "This course is locked. Validate its prerequisite modules first.", "errors": {}, "missingPrerequisites": [{ "stepId": "python", "stepTitle": "Python", "courseId": "python-numpy-pandas", "courseTitle": "NumPy and pandas", "emptyStep": false }] }` |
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
  "durationMinutes": 12,
  "duration": { "readingMinutes": 6, "practiceMinutes": 2, "examMinutes": 5 },
  "status": "AVAILABLE",
  "sections": [
    {
      "order": 1,
      "title": "Why Python for AI engineering",
      "markdown": "Python is the working language of AI engineering...\n\n```python\nprint(\"Hello, AI engineer!\")\n```\n",
      "wordCount": 196,
      "readingMinutes": 1,
      "keyTakeaways": [
        "Python is the interface; fast native code does the maths.",
        "Use scripts for repeatable work and notebooks for exploration.",
        "Indentation is part of the syntax: four spaces group code instead of braces."
      ]
    }
  ],
  "readSections": [1],
  "review": { "kind": "AI_ASSISTED", "reviewedAt": "2026-12-03" },
  "lastSection": 1,
  "lastSectionScroll": 35,
  "lastSectionAnchor": { "block": 4, "key": "3fa2c91b", "offset": 30 },
  "lessonSummary": [
    "Python is the glue of AI engineering: readable code on top of fast native libraries.",
    "..."
  ]
}
```

- `review` : relecture éditoriale de la version actuelle du cours : `kind` = `HUMAN` (relu par un expert humain), `AI_ASSISTED` (relecture assistée par IA seulement, relecture humaine en attente) ou `NOT_REVIEWED` (absent du registre ou modifié depuis sa relecture ; `reviewedAt` null). Un cours dont le contenu est géré dans l'administration est jugé sur sa relecture en ligne (`HUMAN` si la version actuelle a été relue, sinon `NOT_REVIEWED`), jamais sur le registre des fichiers.

- `durationMinutes` : durée estimée totale du cours, même valeur que dans `GET /api/roadmap`, détaillée dans `duration` : `readingMinutes` (somme des `readingMinutes` des sections), `practiceMinutes` (somme sur les exemples de code, blocs `text`/`plaintext` exclus, selon leur longueur et leur difficulté, déclarée ou déduite du code : voir `GET /api/roadmap`), `examMinutes` (1 minute par question posée à un passage de l'examen, soit 5, 0 sans examen).
- `readSections` : numéros (`order`) des sections déjà lues par l'apprenant ; l'examen s'ouvre quand toutes le sont.
- `lessonSummary` : résumé de la leçon, 3 à 5 points essentiels du cours entier en anglais (Markdown en ligne), lus dans le bloc `### Lesson summary` du fichier ; l'interface les affiche à la fin du cours, avant le lien vers l'examen. Liste vide si le cours n'a pas de contenu.
- `glossary` : termes du glossaire employés dans le texte servi du cours (sections, points clés, résumé ; code exclu, mot entier, pluriel régulier accepté), par ordre alphabétique : `[{ "id": "neural-network", "term": "neural network", "englishForms": ["neural network"], "frenchTerm": "réseau de neurones", "definition": "A model made of layers…", "frenchForms": [] }]`. La définition est TOUJOURS l'anglaise (vocabulaire anglais), quelle que soit la langue servie. Leçon servie en français : les formes françaises comptent aussi pour trouver les termes et `frenchForms` les liste (`["réseau de neurones", "réseaux de neurones"]`) pour que l'interface surligne le terme français ; vide pour une leçon anglaise. L'interface met en évidence la première occurrence de chaque terme par section et l'explique dans une infobulle. Liste vide sans contenu. Un terme que la leçon emploie dans un AUTRE sens (« classe » = catégorie d'un classifieur) en est retiré par le fichier livré `glossary/highlight-exclusions.txt` (`<courseId> | fr|en|all | <terme anglais> | <raison>`).
- `lastSection` : position de lecture de l'apprenant = dernière section ouverte (enregistrée par `PUT /api/progress/{courseId}`) ; `null` si le cours n'a jamais été ouvert ou si cette section n'existe plus. L'interface rouvre le cours à cette section lorsque l'adresse ne précise pas `?section=`.
- `lastSectionScroll` : défilement enregistré dans cette section (pourcentage 0 à 100) ; `null` = haut de la section, ou pas de position. Repli de `lastSectionAnchor`.
- `lastSectionAnchor` : ancre de lecture dans cette section, ou `null` : `block` = index (à partir de 0) du bloc du contenu (paragraphe, titre, liste, bloc de code…) en haut de la fenêtre, `key` = empreinte de son texte (8 hexadécimaux, `null` si inconnue), `offset` = partie de ce bloc déjà passée (0 à 100 % de SA hauteur). L'interface ramène la page au même endroit du même bloc, quelle que soit la largeur de l'écran ; si le contenu a changé, le bloc est retrouvé par son empreinte (le plus proche de l'index), sinon par son index, sinon le pourcentage `lastSectionScroll` sert.
- `sections` : ordonnées par `order` ; tous les cours de la roadmap `ai-engineer` ont un contenu rédigé (vérifié par les tests) ; la liste n'est vide (et `duration.readingMinutes` à 0) que pour un cours ajouté sans fichier Markdown. `markdown` est le corps de la section sans son titre ; il peut contenir du code délimité, des formules `$...$` / `$$...$$` (LaTeX) et des images à chemin relatif (`assets/x.svg`), à résoudre par rapport à `/api/courses/`.
- Chaque section compte au plus 800 mots (`wordCount`, points clés compris) et se lit en 5 minutes au plus (`readingMinutes`, sur une base de 200 mots par minute).
- `keyTakeaways` : les 3 à 5 points clés qui terminent la section, en anglais (Markdown en ligne : code entre accents graves, gras, formules `$...$`), dans l'ordre ; ils ne figurent pas dans `markdown`. L'interface les affiche dans un encadré « Key takeaways » à la fin de la section et les regroupe sur la page récapitulative du cours (`/courses/{id}/takeaways`, qui lit `GET /api/courses/{courseId}/takeaways`).

En cas de 403, `missingPrerequisites` liste les cours prérequis manquants (étape et cours, identifiants et titres), dans l'ordre du parcours, ainsi que les étapes requises sans aucun cours (`emptyStep: true`, `courseId` et `courseTitle` à `null`) ; `errors` reste vide (il est réservé aux erreurs par champ).

## GET /api/courses/{courseId}/takeaways

Récapitulatif d'un cours : titre et points clés de chaque section, sans le Markdown des sections (réponse bien plus légère que `GET /api/courses/{courseId}`). Même contrôle d'accès que le cours (401, 403 avec `missingPrerequisites`, 404 `Course not found.`). Consulter le récapitulatif ne marque aucune section lue. Cookie de session requis.

```json
{
  "id": "python-basics", "stepId": "python", "stepTitle": "Python", "order": 1, "title": "Python Basics",
  "status": "IN_PROGRESS",
  "sections": [
    { "order": 1, "title": "Why Python for AI engineering", "keyTakeaways": ["Python is the interface; fast native code does the maths.", "..."] }
  ],
  "readSections": [1, 2],
  "lessonSummary": ["Python is the glue of AI engineering: readable code on top of fast native libraries.", "..."]
}
```

- `lessonSummary` : résumé de la leçon (3 à 5 points), affiché en tête de la page récapitulative et dans la fiche du module de la roadmap (bouton **Summary**, chargé au clic).
- `sections` : toutes les sections du cours, dans l'ordre (`keyTakeaways` vide pour une section sans encadré) ; `readSections` : sections lues (l'examen s'ouvre quand toutes le sont, ou si le cours est validé).

## GET /api/courses/{courseId}/sections/{n}/recall

Mini-quiz de rappel actif de fin de section : 2 à 3 questions (toutes celles de la section si elle en a moins de 3 ; banques livrées : 2 par section, un choix et un vrai/faux). Les questions viennent de la banque de RAPPEL du cours (`backend/src/main/resources/recall/<courseId>.json`), séparée de l'examen : aucune question de rappel n'est posée à l'examen et le quiz n'entre JAMAIS dans le score de l'examen (`countsTowardsExam` toujours `false`). Elles sont rattachées à la section `n` (champ `section`) ; leurs options sont mélangées à chaque appel, comme à l'examen ; le quiz change d'une visite à l'autre quand la section a plus de 3 questions : d'abord les questions jamais posées en rappel (ordre de la banque), puis celles ratées la dernière fois, puis les moins récemment posées. Même contrôle d'accès que le cours (401, 403 avec `missingPrerequisites`, 404 `Course not found.`), puis 404 `Section not found.` ou 404 `No recall question for this section.`. Aucune écriture. Cookie de session requis.

```json
{
  "courseId": "python-basics", "section": 1, "sectionTitle": "Why Python for AI engineering",
  "questions": [
    { "id": "s1-ecosystem", "prompt": "What makes Python the usual choice for AI work?", "type": "CHOICE",
      "options": [{ "id": "c", "label": "Its scientific and machine learning libraries" }, "..."] },
    { "id": "s1-speed", "prompt": "Python is chosen for AI because it is the fastest language.", "type": "TRUE_FALSE",
      "options": [{ "id": "false", "label": "False" }, { "id": "true", "label": "True" }] }
  ],
  "answeredBefore": false, "skippedBefore": false, "questionsInSection": 2, "countsTowardsExam": false
}
```

- `questions` : même format qu'une question d'examen, sans bonne réponse ni explication (`type` `CHOICE` ou `TRUE_FALSE` (options `true`/`false`) ; `SHORT_ANSWER` (`options` vide, `maxAnswerLength` 200) est accepté par le format mais la banque livrée n'en contient pas), options dans un ordre aléatoire. Chaque question se corrige séparément (`POST` ci-dessous).
- `answeredBefore` : l'apprenant a déjà répondu à une question de rappel de cette section ; `skippedBefore` : il a déjà passé le quiz de cette section. Dans les deux cas l'interface ne retient plus le passage à la section suivante.

## POST /api/courses/{courseId}/sections/{n}/recall

Corps : `{ "questionId": "s1-ecosystem", "answer": "b" }` (identifiant d'option, ou texte pour une réponse courte). En-tête facultatif `X-Time-Zone` (fuseau IANA du navigateur, comme pour les révisions). Corrige immédiatement, ENREGISTRE la réponse (collection `section_recall_answers`) et la reporte dans la répétition espacée de la flashcard de la question de rappel (identifiant `<courseId>:recall-<questionId>`) : bonne réponse = note `GOOD`, mauvaise = `AGAIN` (algorithme SM-2 des révisions). Une carte déjà suivie et pas encore due n'est pas reprogrammée par une bonne réponse (une mauvaise la fait échouer). Le cours n'a pas à être validé : la carte entrera dans le paquet de révision déjà programmée ; le rappel ne consomme pas le plafond quotidien de nouvelles cartes.

```json
{
  "courseId": "python-basics", "section": 1, "questionId": "s1-ecosystem", "givenAnswer": "a", "correct": false,
  "expectedAnswer": "c", "expectedLabel": "Its scientific and machine learning libraries",
  "explanation": "Python is chosen for its rich scientific and machine learning ecosystem, not for raw speed.",
  "review": { "cardId": "python-basics:recall-s1-ecosystem", "scheduled": true, "rating": "AGAIN", "intervalDays": 1, "dueAt": "2026-12-07T00:00:00Z" }
}
```

- `closedBook` : la réponse a été donnée « livre fermé » d'après le SERVEUR : le rappel a été démarré (`POST .../recall/start`) par un onglet identifié, aucun autre onglet n'affichait la section à ce moment, la section n'a pas été réaffichée depuis (`PUT /api/progress/{courseId}` sur cette section, y compris depuis un autre onglet) et le contenu du cours n'a pas été relu (`GET /api/courses/{courseId}` ou `/takeaways`, y compris par un appel direct), depuis moins d'une heure. Une bonne réponse « livre ouvert » (`closedBook: false`) est corrigée et enregistrée mais ne fait PAS avancer la flashcard (`review.scheduled` faux, `intervalDays`/`dueAt` null) ; une mauvaise réponse est toujours reportée (`AGAIN`). Chaque réponse enregistrée garde ce booléen.
- `review.scheduled` : faux si rien n'a été reprogrammé (carte pas encore due et réponse juste, carte absente, révision simultanée, réponse juste « livre ouvert ») ; `intervalDays`/`dueAt` donnent alors l'échéance existante (ou null).
- Erreurs : 400 `Invalid recall answer.` avec `errors.answer` (réponse vide, option inconnue, texte de plus de 200 caractères) ou `errors.questionId` (absent) ; 409 `This recall question is no longer current, please reload it.` (question qui n'est pas/plus rattachée à cette section) ; 400 `Invalid time zone.` ; mêmes 401/403/404 que `GET`. Rien n'est enregistré en cas d'erreur.

## POST /api/courses/{courseId}/sections/{n}/recall/start

L'apprenant démarre le rappel « livre fermé » de la section (l'interface masque alors la section). Corps vide. En-tête `X-View-Id` : identifiant de l'onglet (8 à 64 caractères `A-Z a-z 0-9 _ -`, propre à chaque page chargée : l'interface ne reprend celui gardé dans `sessionStorage` qu'au rechargement de la page, un onglet dupliqué reçoit donc le sien). Enregistre le démarrage (collection `section_recall_closed_book`, `_id` = `userId|courseId|section`, remplacé à chaque démarrage, supprimé automatiquement après 2 heures) ; toute section affichée ensuite (`PUT /api/progress/{courseId}` avec cette section, quel que soit l'onglet) ou tout envoi du contenu du cours (`GET /api/courses/{courseId}` ou `/takeaways`) le marque « exposé ». Mêmes 401/403/404 que `GET .../recall` ; cookie de session et jeton CSRF requis.

```json
{ "courseId": "python-basics", "section": 1, "startedAt": "2026-12-08T10:00:00Z", "closedBook": true, "openElsewhere": false }
```

- `openElsewhere` : un AUTRE onglet (autre `X-View-Id`) affiche cette section et a donné signe de vie (section affichée ou battement `PUT .../view`) depuis moins de 3 minutes : les réponses ne compteront pas « livre fermé » (`closedBook: false`).
- `closedBook` : faux si `openElsewhere`, ou si l'en-tête `X-View-Id` est absent ou invalide (onglet inconnu).

## PUT /api/courses/{courseId}/view

Battement de l'onglet identifié par l'en-tête `X-View-Id`, qui affiche toujours la section donnée : corps `{ "section": 2 }` (entier de 1 à 10000). L'interface l'envoie toutes les 60 secondes tant que la page du cours est ouverte (et aussitôt quand la page revient du cache de navigation). Sans battement depuis 3 minutes (`ClosedBookSessions.VIEW_LIVENESS`), un onglet fermé sans signal de départ ne compte plus comme « ouvert ailleurs ». N'expose aucun rappel en cours. 204 (en-tête absent ou invalide : rien n'est fait) ; 400 `errors.section` si la section manque ou est hors bornes. Cookie de session et jeton CSRF requis.

## DELETE /api/courses/{courseId}/view

L'onglet identifié par l'en-tête `X-View-Id` quitte le cours (page fermée ou autre page) : le serveur oublie la section qu'il affichait (collection `section_recall_views`). 204 dans tous les cas (en-tête absent ou invalide : rien n'est fait). Cookie de session et jeton CSRF requis ; envoyé avec `keepalive` par l'interface.

## GET /api/courses/{courseId}/sections/{n}/recall/corrections?ids=a,b

Relit, dans la langue de la requête (`X-Content-Language`, sinon langue du compte), la correction des questions de rappel `ids` (séparées par des virgules, 1 à 20) que l'apprenant a DÉJÀ répondues dans cette section : l'interface l'appelle quand la langue change, pour retraduire les corrections affichées. Une question jamais répondue (ou inconnue) est omise : aucune bonne réponse n'est divulguée. Rien n'est écrit. Mêmes 403/404 que le quiz ; 400 `errors.ids` si la liste est vide ou trop longue. Cookie de session requis.

```json
{ "courseId": "python-basics", "section": 1,
  "corrections": [ { "questionId": "s1-speed", "expectedAnswer": "b", "expectedLabel": "Ses bibliothèques", "explanation": "…" } ],
  "localization": { "language": "fr", "fallback": false, "fallbackFields": [] } }
```

## POST /api/courses/{courseId}/sections/{n}/recall/skip

L'apprenant PASSE le mini-quiz de la section. Corps : `{ "questionIds": ["s1-speed"] }` = questions du quiz laissées sans réponse (au moins une). Le choix est ENREGISTRÉ (collection `section_recall_skips`, un document par choix, jamais modifié) pour les statistiques ; aucun effet sur la répétition espacée ni sur l'examen ; les questions passées restent « jamais posées » et reviennent en priorité à la visite suivante. Cookie de session requis.

```json
{ "courseId": "python-basics", "section": 1, "skippedQuestionIds": ["s1-speed"], "skippedAt": "2026-12-06T10:00:00Z" }
```

- Erreurs : 400 `Invalid recall answer.` avec `errors.questionIds` (liste absente ou vide) ; 409 `This recall question is no longer current, please reload it.` (une question n'est pas/plus de cette section) ; mêmes 401/403/404 que `GET .../recall`. Rien n'est enregistré en cas d'erreur.

## GET /api/courses/{courseId}/recall/stats

Statistiques des mini-quiz du cours pour l'apprenant connecté (réponses enregistrées et quiz passés). Même contrôle d'accès que le cours (401, 403, 404). Aucune écriture.

```json
{
  "courseId": "python-basics",
  "sections": [
    { "section": 1, "sectionTitle": "Why Python for AI engineering", "answered": 1, "correct": 1,
      "skippedQuestions": 1, "skippedQuizzes": 1, "accuracyPercent": 100 },
    { "section": 2, "sectionTitle": "Variables and types", "answered": 0, "correct": 0,
      "skippedQuestions": 0, "skippedQuizzes": 0, "accuracyPercent": null }
  ],
  "totals": { "answered": 1, "correct": 1, "skippedQuestions": 1, "skippedQuizzes": 1, "accuracyPercent": 100 }
}
```

- Une ligne par section actuelle du cours (réponses d'une section disparue ignorées) ; `answered` compte chaque réponse (une question répondue à deux visites compte deux fois) ; `accuracyPercent` = `correct` x 100 / `answered` arrondi à l'entier inférieur, `null` sans réponse.

## POST /api/courses/{courseId}/start

Enregistre que l'apprenant a commencé le cours (progression `STARTED` dans `course_progress`) : le cours et son étape passent à `IN_PROGRESS` sur la roadmap. L'interface l'appelle à l'ouverture d'un cours `AVAILABLE` sans section (sinon `PUT /api/progress/{courseId}` commence le cours). Idempotent : un cours déjà commencé ou validé (par examen ou par positionnement) n'est pas modifié. Pas de corps de requête. Cookie de session requis.

| Code | Cas | Corps |
|---|---|---|
| 200 | Cours accessible | `{ "courseId": "python-basics", "status": "IN_PROGRESS", "started": true }` |
| 401 | Session absente, invalide, expirée ou révoquée | `{ "message": "Authentication required.", "errors": {} }` |
| 403 | Cours verrouillé (rien n'est écrit) | Comme `GET /api/courses/{courseId}` |
| 404 | Cours inconnu | `{ "message": "Course not found.", "errors": {} }` |

- `status` : statut du cours sur la roadmap après l'appel (`IN_PROGRESS` ou `VALIDATED`).
- `started` : `true` si cet appel a enregistré le début du cours (la roadmap a changé et doit être rechargée), `false` sinon.

## PUT /api/progress/{courseId}

Enregistre la section ouverte par l'apprenant : elle devient la dernière section du cours (`lastSection` dans `course_progress`, bouton « Continue » de la roadmap) et elle est marquée lue (collection `course_section_reads`, seule liste des sections lues ; c'est la seule route qui marque une section lue). Un cours `AVAILABLE` passe à `IN_PROGRESS` (comme `POST /api/courses/{courseId}/start`) ; un cours validé le reste. L'interface l'appelle à chaque changement de section, y compris à l'ouverture du cours. Idempotent. Cookie de session et jeton CSRF requis.

Corps : `{ "section": 3, "scroll": 40, "block": 4, "blockKey": "3fa2c91b", "blockOffset": 30 }` : numéro de section (à partir de 1) et, facultatifs, défilement dans la section (`scroll`, pourcentage entier 0 à 100 de la partie de la section qui défile sous la fenêtre ; absent = haut de la section, le défilement enregistré est alors effacé) et ancre de lecture (`block` 0 à 10000 = index du bloc du contenu en haut de la fenêtre, `blockKey` = empreinte FNV-1a 32 bits de son texte aux espaces réduits, 8 hexadécimaux, `blockOffset` 0 à 100 = partie du bloc déjà passée, absent = 0 ; sans `block`, l'ancre enregistrée est effacée). L'interface envoie la position environ une seconde après chaque arrêt du défilement et à la sortie de la page ; à la réouverture, l'ancre est restaurée en priorité (indépendante de la largeur d'écran), le pourcentage sert de repli. `reachedEnd` (booléen facultatif) : la FIN du contenu de la section (dernier point clé) a été vue à l'écran ; la première fois, si le temps de lecture ACTIF déjà crédité sur la section (`POST /api/progress/{courseId}/time`) atteint son minimum (mots lus à `READING_COMPLETION_SKIM_WPM` 600 mots/min, de 5 à 120 s), la section est TERMINÉE (`completedSections` et date ajoutée à `completionDates` dans `course_section_reads`) et le jour compte pour la série ; un affichage sans fin vue, ou une fin vue trop tôt, la marque seulement lue. Réponse : en plus des champs ci-dessous, `sectionCompleted` (booléen : section terminée, maintenant ou avant) et `completionAvailableInSeconds` (fin vue trop tôt : secondes de lecture active qui manquent ; `null` sinon). L'interface déclare son temps de lecture avant d'envoyer la fin vue, une fois par section dès que le bas du contenu entre dans la fenêtre (immédiatement pour une section courte), puis la renvoie après le temps manquant si l'apprenant a lu entre-temps.

| Code | Cas | Corps |
|---|---|---|
| 200 | Section enregistrée | `{ "courseId": "python-basics", "status": "IN_PROGRESS", "started": false, "lastSection": 3, "readSections": [1, 2, 3], "totalSections": 4, "allSectionsRead": false, "lastSectionScroll": 40, "lastSectionAnchor": { "block": 4, "key": "3fa2c91b", "offset": 30 } }` |
| 400 | `section` absent ou inférieur à 1, `scroll` ou `blockOffset` hors de 0 à 100, `block` hors de 0 à 10000, `blockKey` autre que 8 hexadécimaux | `{ "message": "Invalid request data.", "errors": { "section": "Section is required." } }` (ou `Section must be at least 1.`, ou `errors.scroll` `Scroll must be between 0 and 100.`, `errors.block`, `errors.blockOffset` `Block offset must be between 0 and 100.`, `errors.blockKey` `Block key must be 8 hexadecimal digits.`) |
| 401 | Session absente, invalide, expirée ou révoquée | `{ "message": "Authentication required.", "errors": {} }` |
| 403 | Cours verrouillé (rien n'est écrit) | Comme `GET /api/courses/{courseId}` |
| 404 | Cours inconnu, ou section inexistante (rien n'est écrit) | `{ "message": "Course not found.", "errors": {} }` ou `{ "message": "Section not found.", "errors": {} }` |

- `status` : statut du cours sur la roadmap après l'appel ; `started` : `true` si cet appel a commencé le cours (la roadmap doit être rechargée).
- `readSections` : numéros des sections lues (croissants) ; `allSectionsRead` : l'examen est accessible.

`GET /api/courses/{courseId}` renvoie aussi `readSections` (numéros des sections déjà lues).

## POST /api/progress/{courseId}/time

Temps passé PAR SECTION. Déclare `seconds` secondes de lecture ACTIVE de la section `section` depuis la déclaration précédente. L'interface mesure le temps où la section est affichée, l'onglet visible et l'apprenant actif (défilement, clavier ou pointeur depuis moins de 2 minutes) et l'envoie toutes les 60 secondes, au changement de section et à la sortie de la page (`keepalive`). Le serveur crédite au plus le temps encore disponible de l'apprenant (horloge commune à tous les cours, activités et onglets, collection `study_time_clocks` : l'horloge n'avance que du temps crédité, et le temps disponible ne remonte pas à plus de 15 min) : plusieurs onglets ou un client qui exagère ne dépassent pas le temps réel (à 15 min près), et une tranche renvoyée par l'interface après un échec d'envoi (réseau, serveur indisponible) est encore créditée. Cookie de session et jeton CSRF requis.

Corps : `{ "section": 2, "seconds": 60 }` (`section` >= 1, `seconds` de 1 à 300).

| Code | Cas | Corps |
|---|---|---|
| 200 | Temps enregistré | `{ "courseId": "python-basics", "section": 2, "creditedSeconds": 60 }` (`creditedSeconds` peut valoir 0) |
| 400 | `section` absent ou < 1, `seconds` absent ou hors de 1 à 300 | `errors.section` / `errors.seconds` |
| 401 | Session absente ou invalide | |
| 403 | Cours verrouillé (rien n'est écrit) | Comme `GET /api/courses/{courseId}` |
| 404 | Cours inconnu ou section inexistante | `Course not found.` / `Section not found.` |


## POST /api/study-time/activity

Temps ACTIF passé sur un écran sans mesure serveur, mesuré par l'interface comme la lecture (onglet visible, interaction depuis moins de 2 minutes) et envoyé toutes les 60 secondes et à la sortie de l'écran ; même horloge et même renvoi après échec que `POST /api/progress/{courseId}/time`. Cookie de session et jeton CSRF requis.

Corps : `{ "activity": "WEEKLY_QUIZ", "seconds": 60 }` ; `activity` : `WEEKLY_QUIZ` ou `REVIEW_QUIZ` (origine `QUIZ`), `GLOSSARY` (origine `GLOSSARY`), `CODE_EXERCISE` (origine `PRACTICE`) ; `seconds` de 1 à 300.

| Code | Cas | Corps |
|---|---|---|
| 200 | Temps enregistré | `{ "activity": "WEEKLY_QUIZ", "source": "QUIZ", "creditedSeconds": 60 }` (`creditedSeconds` peut valoir 0) |
| 400 | `activity` absente ou inconnue, `seconds` hors de 1 à 300 | `errors.activity` / `errors.seconds` |
| 401 | Session absente ou invalide | |

## GET /api/exams/{courseId}

Examen de fin de cours (en anglais), sans les bonnes réponses ni les explications. Même contrôle d'accès que le cours (401, 403 avec `missingPrerequisites`, 404 `Course not found.`) ; 404 `Exam not found.` si le cours n'a pas d'examen. Cookie de session requis.

L'examen n'est accessible qu'une fois **toutes les sections du cours lues** (voir ci-dessus) ; sinon 403 :

```json
{ "message": "Read every section of the course before taking the exam.", "errors": {},
  "unreadSections": [{ "order": 4, "title": "Functions" }] }
```

Un cours déjà validé (par examen ou positionnement) reste accessible sans cette condition (révisions espacées). Un cours sans contenu rédigé n'a aucune section à lire.

Seuil et délai : l'examen est réussi à partir de **80 %** de bonnes réponses (`passThresholdPercent`, soit 4 sur 5). Après un **échec**, l'examen ne peut être repassé qu'au bout du délai configuré (`EXAM_RETRY_DELAY`, **30 minutes** par défaut ; valeur renvoyée dans `history.retryDelaySeconds`) : pendant ce délai, ce `GET` (comme l'envoi) répond 429 avec l'en-tête `Retry-After` (secondes restantes, arrondi supérieur) et la fin du délai ; aucun tirage n'est fait. Après une réussite, aucun délai.

```json
{ "message": "Please wait before retaking this exam: review the course in the meantime.", "errors": {},
  "retryAvailableAt": "2026-12-03T14:30:00Z" }
```

Trois types de question (`type`) : `CHOICE` (choix unique parmi `options`, répondre par l'identifiant de l'option), `TRUE_FALSE` (affirmation à juger, `options` = `[{id: "true", label: "True"}, {id: "false", label: "False"}]` dans un ordre tiré au hasard, répondre `true` ou `false`) et `SHORT_ANSWER` (réponse tapée de quelques mots, `options` vide, `maxAnswerLength` = 200 caractères). Chaque appel TIRE 5 questions dans la banque de l'examen (15 questions par cours : 9 choix uniques, 3 vrai/faux, 3 réponses courtes), avec chaque type à proportion de sa part dans la banque et au moins une fois (1 réponse courte, 1 vrai/faux et 3 choix uniques)  : une nouvelle tentative pose des questions **différentes** de la tentative précédente quand la banque le permet (les questions de la dernière tentative, même ratées, passent en dernier) ; parmi les autres, d'abord celles ratées la dernière fois qu'elles ont été posées (présentées en premier), puis celles jamais posées à l'apprenant, puis les moins récemment posées (au hasard à priorité égale). Avec 15 questions et 5 par tentative, trois tentatives successives réussies n'ont aucune question commune. Le tirage est conservé côté serveur (collection `exam_draws`, un par apprenant et par cours, remplacé à chaque appel) : l'envoi suivant doit répondre exactement à ces questions. L'ordre des questions et celui des options changent à chaque appel ; les réponses étant envoyées par identifiant, l'ordre n'a aucune incidence sur la correction. Le texte (énoncé, options, explications) peut contenir du code en ligne entre accents graves, affiché comme du code par l'interface.

```json
{
  "courseId": "python-basics",
  "courseTitle": "Python Basics",
  "passThresholdPercent": 80,
  "questions": [
    { "id": "types", "type": "CHOICE", "prompt": "What is the type of the value 3.0 in Python?",
      "options": [{ "id": "b", "label": "float" }, { "id": "a", "label": "int" }] },
    { "id": "continue", "type": "SHORT_ANSWER", "prompt": "Which Python keyword skips the rest of the current loop iteration and jumps to the next one?",
      "options": [], "maxAnswerLength": 200 },
    { "id": "tf-curly-braces", "type": "TRUE_FALSE", "prompt": "Python decides which lines belong to an `if` block by looking for curly braces.",
      "options": [{ "id": "false", "label": "False" }, { "id": "true", "label": "True" }] }
  ],
  "history": { "attempts": 0, "passedAttempts": 0, "bestScorePercent": null, "lastScorePercent": null,
    "averageScorePercent": null, "lastAttemptAt": null, "reviewLevel": 0, "nextReviewAt": null,
    "reviewDue": false, "recent": [], "retryAvailableAt": null, "retryDelaySeconds": 1800 },
  "questionBankSize": 12,
  "repeatedQuestions": 0,
  "recalledQuestions": 2
}
```

- `history` : historique des tentatives de l'apprenant (voir `GET /api/exams/{courseId}/attempts`).
- `questionBankSize` : nombre de questions de la banque dans laquelle `questions` a été tiré.
- `recalledQuestions` : questions RATÉES à la dernière tentative et reposées tout de suite (rappel actif), présentées en premier ; au plus la moitié du passage (2 sur 5), le reste étant des questions différentes. Une ratée non reposée faute de place l'est à la tentative suivante.
- `codeExercise` : `true` si l'examen comporte un exercice de code (`GET /api/exams/{courseId}/exercise`) ; aussi présent dans `/draw` et `/attempts/latest`.
- `repeatedQuestions` : nombre de questions RÉUSSIES à la dernière tentative et tirées de nouveau (0 = toutes différentes, ou première tentative ; plus de 0 seulement si la banque est trop petite pour les éviter).

## POST /api/exams/{courseId}/attempts

Corrige l'examen côté serveur (les bonnes réponses ne sont jamais envoyées avant cette correction). Une réponse courte est juste si, une fois normalisée (casse, accents (« réseau » = « reseau »), espaces, guillemets ou accents graves englobants, point final et `()` final ignorés, trait d'union entre lettres = espace), elle est égale à l'une des réponses acceptées de la question, dans l'une ou l'autre langue (`acceptedAnswers` est défini par langue ; une réponse acceptée d'une question ne valide jamais une autre question). La correction ne dépend que des identifiants : la langue de la requête (`X-Content-Language`) change seulement les textes renvoyés (explications, réponse attendue, titres de section), jamais `correct`, `scorePercent`, `passed` ni la validation. S'il est réussi (`correct * 100 >= passThresholdPercent * total`, soit 4 bonnes réponses sur 5), le cours est validé par examen (`course_progress` `VALIDATED`, y compris s'il était validé par positionnement) et les modules débloqués sont renvoyés. Seules les questions du dernier tirage (`GET /api/exams/{courseId}`) sont corrigées (`total` = 5). L'examen n'étant tiré qu'après la lecture de toutes les sections, l'envoi n'a pas à revérifier cette condition. Chaque envoi corrigé, réussi ou non, est enregistré comme tentative (`exam_attempts` : date, score, questions posées et ratées) ; le tirage est alors oublié (un même tirage ne se corrige qu'une fois) et l'examen peut être repassé sans limite de nombre après un nouveau `GET` (après un échec, pas avant la fin du délai `EXAM_RETRY_DELAY` : voir ci-dessous). Un envoi refusé (400, 403, 404, 409) n'enregistre rien. Cookie de session requis.

En-tête facultatif `X-Time-Zone` (fuseau IANA du navigateur ; invalide => 400 `Invalid time zone.` avant toute correction). Chaque question posée programme sa flashcard (`<courseId>:<questionId>`) comme une révision : bonne réponse = `GOOD`, mauvaise = `AGAIN` (même règle que les questions de rappel : sans contrôle de paquet ni plafond de nouvelles cartes ; une carte déjà suivie et pas encore due n'est reprogrammée que par une erreur). Ces cartes ne comptent donc plus comme nouvelles quand le cours est validé. Un échec de cette programmation est journalisé et n'empêche jamais la correction.

Si l'apprenant a refait son questionnaire de positionnement pendant la correction et que le cours est de ce fait redevenu verrouillé, la validation est annulée et la réponse est un 403 avec `missingPrerequisites` (comme pour un cours verrouillé).

```json
{ "answers": { "types": "b", "range": "c", "return": "c", "why": "b", "continue": "continue" } }
```

| Code | Cas | Corps |
|---|---|---|
| 200 | Examen corrigé | Résultat (ci-dessous) |
| 400 | Question sans réponse, réponse hors des options, réponse courte vide (`Please type a short answer.`) ou de plus de 200 caractères, ou question inconnue | `{ "message": "Invalid exam answers.", "errors": { "range": "Please choose one of the options." } }` |
| 401, 403, 404 | Comme `GET /api/exams/{courseId}` | |
| 429 | Délai après un échec non écoulé (envoi d'un même tirage depuis un autre onglet juste après un échec) | Comme pour `GET /api/exams/{courseId}` ; rien n'est enregistré |
| 409 | L'envoi ne correspond pas au dernier tirage : examen jamais chargé, rechargé depuis (autre onglet), déjà corrigé, ou réponse à une question de la banque non tirée | `{ "message": "This exam is no longer current, please reload it.", "errors": {} }` (l'interface recharge l'examen) |

```json
{
  "courseId": "python-basics", "correct": 4, "total": 5, "scorePercent": 80, "passThresholdPercent": 80, "passed": true,
  "corrections": [
    { "questionId": "types", "answer": "b", "correctOptionId": "b", "expectedAnswer": null, "correct": true,
      "explanation": "A number written with a decimal point is a float, even when its fractional part is zero.",
      "section": { "order": 2, "title": "Variables and types", "confirmed": false } },
    { "questionId": "continue", "answer": "break", "correctOptionId": null, "expectedAnswer": "continue", "correct": false,
      "explanation": "`continue` jumps to the next iteration, whereas `break` leaves the loop.",
      "section": { "order": 3, "title": "Control flow", "confirmed": false } }
  ],
  "validation": { "courseId": "python-basics", "stepId": "python", "stepValidated": false, "unlockedSteps": [] },
  "history": { "attempts": 2, "passedAttempts": 1, "bestScorePercent": 80, "lastScorePercent": 80,
    "averageScorePercent": 50, "lastAttemptAt": "2026-12-02T10:00:00Z", "reviewLevel": 1,
    "nextReviewAt": "2026-12-03T10:00:00Z", "reviewDue": false,
    "recent": [{ "attemptedAt": "2026-12-02T10:00:00Z", "correct": 4, "total": 5, "scorePercent": 80, "passed": true }],
    "retryAvailableAt": null, "retryDelaySeconds": 600 }
}
```

- `corrections` : pour chaque question, la réponse donnée (`answer` : identifiant d'option ou texte tapé), la bonne réponse (`correctOptionId` pour un choix ou un vrai/faux, `expectedAnswer` pour une réponse courte), une explication (rappel immédiat, ancrage) et `section` : `{order, title, confirmed}` de la section du cours qui enseigne la notion (lien de révision : page du cours `?section=<order>`), `null` si la question n'indique pas de section ou si le cours n'a pas cette section ; `confirmed` = `true` si un expert humain a confirmé ce lien pour le contenu actuel de la question (registre de relecture), `false` s'il reste une proposition automatique (l'interface l'indique).
- `validation` : `null` si l'examen n'est pas réussi ; sinon `stepValidated` (le module du cours est entièrement validé) et `unlockedSteps` (`[{id, title}]`, modules débloqués par cette validation, dans l'ordre du parcours).

## GET /api/exams/{courseId}/attempts

Historique des tentatives de l'apprenant connecté sur l'examen du cours, statistiques et prochaine révision espacée. Pas de contrôle d'accès au cours (ce sont les données de l'apprenant) ; 404 `Exam not found.` si le cours n'a pas d'examen. Cookie de session requis. Même objet que le champ `history` ci-dessus :

- `attempts`, `passedAttempts` : nombre de tentatives et de réussites ; `bestScorePercent`, `lastScorePercent`, `averageScorePercent` (moyenne entière), `lastAttemptAt` : `null` sans tentative.
- `recent` : les 10 dernières tentatives, de la plus récente à la plus ancienne.
- `reviewLevel` (0 à 7) et `nextReviewAt` : répétition espacée. Une réussite faite à l'échéance (ou la première) fait monter d'un niveau et programme la révision suivante 1, 3, 7, 14, 30, 60 puis 120 jours plus tard ; repasser l'examen avant l'échéance ne change rien ; un échec après une réussite ramène au niveau 0 et programme une révision le lendemain. `nextReviewAt` est `null` tant que l'examen n'a jamais été réussi.
- `reviewDue` : `true` si `nextReviewAt` est passée (le cours figure alors dans `reviews` de `GET /api/roadmap`).
- `retryDelaySeconds` : délai imposé après un échec, tel qu'il est configuré (`EXAM_RETRY_DELAY`, 1800 par défaut ; 0 = aucun) ; l'interface l'affiche (« If you do not pass, you can try again after 30 minutes. ») au lieu d'une valeur figée.
- `retryAvailableAt` : si la dernière tentative est un échec plus récent que ce délai, date à partir de laquelle l'examen peut être repassé ; `null` sinon (nouvelle tentative possible tout de suite).

## GET /api/exams/{courseId}/draw

Textes du tirage EN COURS dans la langue de la requête (`X-Content-Language`), SANS nouveau tirage : utilisé quand l'apprenant change de langue entre le chargement de l'examen et son envoi. Même corps que `GET /api/exams/{courseId}` (`questions` dans l'ordre du tirage, options dans l'ordre du fichier, mêmes identifiants de questions et d'options ; `repeatedQuestions`/`recalledQuestions` à 0) avec `localization`. L'interface ne remplace que les textes (énoncés, libellés) et garde son ordre et les réponses saisies. Rien n'est écrit. Réponses : 200 ; 403/404 comme l'examen ; 409 `EXAM_STALE` s'il n'y a plus de tirage en cours (déjà corrigé). Cookie de session requis.

## GET /api/exams/{courseId}/attempts/latest

Correction de la DERNIÈRE tentative de l'apprenant connecté, reconstituée par le serveur à partir des réponses enregistrées avec la tentative : l'interface l'affiche quand on revient à sa correction (`?correction=1`) depuis un autre onglet ou après avoir rouvert le navigateur. Aucun tirage, rien n'est écrit. Cookie de session requis ; mêmes 403/404 que `GET /api/exams/{courseId}` pour le cours (verrouillé, inconnu, sans examen), mais sans exiger la lecture des sections.

```json
{
  "exam": { "courseId": "python-basics", "courseTitle": "Python Basics", "passThresholdPercent": 80, "questions": [ { "id": "q1", "prompt": "…", "options": [ { "id": "a", "label": "…" } ], "type": "CHOICE" } ], "history": { "attempts": 2 }, "questionBankSize": 12 },
  "answers": { "q1": "a", "s1": "a list" },
  "result": { "courseId": "python-basics", "correct": 3, "total": 5, "scorePercent": 60, "passThresholdPercent": 80, "passed": false, "corrections": [ { "questionId": "q1", "answer": "a", "correctOptionId": "b", "correct": false, "explanation": "…", "section": { "order": 2, "title": "…", "confirmed": false } } ], "validation": null, "history": { "attempts": 2 } },
  "attemptedAt": "2026-12-06T10:00:00Z",
  "questionsSource": "FROZEN"
}
```

- Score, total et réussite : ceux enregistrés lors de la correction.
- Questions, bonnes réponses et explications : celles de la COPIE FIGÉE enregistrée avec la tentative (`askedQuestions`) : une modification ultérieure de l'examen par un administrateur, même sur un cours publié, ne change ni la correction ni le score d'une tentative passée ; titres des sections liées = cours actuel.
- Tentative plus ancienne (sans copie) : questions RECONSTITUÉES au plus près : pour chaque question posée, la dernière version du journal `exam_question_revisions` constatée au plus tard à la tentative ; à défaut, le contenu ACTUEL de la banque (une question renommée depuis est suivie par ses `formerIds`) ; absente des deux : omise ; une réponse devenue invalide est simplement marquée fausse. `questionsSource` : `FROZEN` (copie figée, exacte), `JOURNAL` (au moins une question tirée du journal : approchée, une modification faite directement en base n'étant datée qu'à sa constatation), `CURRENT_BANK` (banque actuelle seulement) ; l'interface signale une correction reconstituée (`exam-correction-approximate`). Questions dans l'ordre de présentation de la tentative, options dans l'ordre de la banque.
- `validation` toujours `null` (les étapes débloquées ne sont annoncées qu'à l'envoi).

| Code | Cas | Corps |
|---|---|---|
| 404 | Aucune tentative, ou dernière tentative antérieure à l'enregistrement des réponses | `{ "message": "No exam correction to show.", "errors": {} }` |

## GET /api/exams/{courseId}/exercise

Exercice de code de l'examen (si `codeExercise` vaut `true` dans `GET /api/exams/{courseId}`). Mêmes contrôles que l'examen (401 ; 403 cours verrouillé ou sections non lues ; 404 cours inconnu) ; 404 `CODE_EXERCISE_NOT_FOUND` si le cours n'a pas d'exercice. Titre et énoncé (Markdown) dans la langue du contenu (`localization`). Le code des tests et la solution ne sont jamais renvoyés.

```json
{ "courseId": "python-data-structures", "exerciseId": "word-frequencies", "title": "Count word frequencies",
  "prompt": "Write a function `word_frequencies(text)`…", "starterCode": "def word_frequencies(text):\n…",
  "tests": ["counts repeated words", "ignores case"], "timeoutSeconds": 10, "maxCodeLength": 20000,
  "sandboxAvailable": true, "best": { "passed": 3, "total": 5, "at": "2026-12-11T10:00:00Z" },
  "last": { "passed": 1, "total": 5, "at": "2026-12-11T10:05:00Z" }, "lastCode": "…", "runs": 2,
  "validation": { "available": true, "testCount": 3, "runnerAvailable": true, "passedAt": null } }
```

`validation` (story #251) : `available` = l'exercice a des tests cachés (sinon pas de bouton « Validate ») ; `testCount` = leur nombre ; `runnerAvailable` = santé du service d'exécution (relue au plus toutes les `PYTHON_RUNNER_HEALTH_CACHE`) ; `passedAt` = date de la réussite enregistrée, `null` sinon. Ni le code, ni le nom technique des tests cachés ne sont renvoyés.

## POST /api/exams/{courseId}/exercise/runs

Exécute `{ "code": "…" }` avec les tests visibles de l'exercice (10 s au plus) dans le service d'exécution isolé `runner-service` (conteneur jetable), ou à défaut dans le bac à sable `sandbox` (story #254), et renvoie le nombre de tests réussis sur le total. `engine` = `runner-service` ou `sandbox` ; `code` = `CODE_RUN_SYNTAX_ERROR`, `CODE_RUN_RUNTIME_ERROR`, `CODE_RUN_TIMEOUT` (`params.seconds`), `CODE_RUN_MEMORY_LIMIT` ou `CODE_RUN_OUTPUT_TRUNCATED` (`null` si rien à signaler), traduit par l'interface ; chaque test porte `status` (`PASSED`, `ASSERTION`, `EXCEPTION`, `TIMEOUT`, `MEMORY_LIMIT`…). `status` : `OK`, `TIMEOUT` (programme arrêté au délai : tests non terminés échoués) ou `ERROR` (programme arrêté anormalement) ; `error` = erreur du code (syntaxe, exception) ; `output` = sortie de `print()` (4 000 caractères au plus, `outputTruncated`) ; `best` = meilleur score après cette exécution.

```json
{ "status": "OK", "passed": 4, "total": 5, "allPassed": false,
  "tests": [{ "name": "counts repeated words", "passed": true, "message": "", "status": "PASSED" },
            { "name": "ignores case", "passed": false, "message": "words should be counted in lower case", "status": "ASSERTION" }],
  "code": null, "params": {}, "engine": "runner-service", "error": null, "output": "", "outputTruncated": false, "durationMs": 140, "timeoutSeconds": 10,
  "best": { "passed": 4, "total": 5, "at": "2026-12-11T10:06:00Z" } }
```

Erreurs : 400 `CODE_EXERCISE_INVALID` (`fieldCodes.code` = `CODE_EXERCISE_CODE_REQUIRED` ou `CODE_EXERCISE_CODE_TOO_LONG` `{max}` : 20 000 caractères) ; 429 `CODE_EXERCISE_RUN_IN_PROGRESS` (exécution précédente du même apprenant en cours, `Retry-After`) ; 503 `CODE_SANDBOX_UNAVAILABLE` (bac à sable arrêté ou sans réponse) ou `CODE_SANDBOX_BUSY` (trop d'exécutions simultanées), avec `Retry-After`. Une opération interdite (réseau, fichier système, processus) n'est pas une erreur HTTP : le test concerné échoue avec un message `SandboxViolation: Blocked by the sandbox: …`.

## POST /api/exercises/{exerciseId}/run

Bouton « Run » d'un exercice (`exerciseId` = `exerciseId` de `GET /api/exams/{courseId}/exercise`, par exemple `grade-label`) : exécute `{ "code": "…" }` TEL QUEL dans le service d'exécution Python isolé (`runner-service`, délai client 15 s) et renvoie ses sorties ; rien n'est noté ni enregistré. Cookie de session requis ; mêmes contrôles d'accès que l'exercice (403 cours verrouillé ou sections non lues, 404 `CODE_EXERCISE_NOT_FOUND`).

```json
{ "exerciseId": "grade-label", "status": "RUNTIME_ERROR", "code": "CODE_RUN_RUNTIME_ERROR", "params": {},
  "exitCode": 1, "stdout": "before\n",
  "stderr": "Traceback (most recent call last):\n  File \"<learner>\", line 3, in <module>\nZeroDivisionError: division by zero\n",
  "stdoutTruncated": false, "stderrTruncated": false, "durationMs": 180, "timeoutSeconds": 10,
  "error": { "type": "ZeroDivisionError", "line": 3, "message": "division by zero" } }
```

`status` (code stable du service) et `code` (message traduit par l'interface, `null` pour `OK`) :

| `status` | `code` | Signification |
|---|---|---|
| `OK` | `null` | Programme terminé normalement |
| `SYNTAX_ERROR` | `CODE_RUN_SYNTAX_ERROR` | Code non compilable (`error` : type, ligne, message) |
| `RUNTIME_ERROR` | `CODE_RUN_RUNTIME_ERROR` | Exception non rattrapée (`error`) |
| `TIMEOUT` | `CODE_RUN_TIMEOUT` (`params.seconds`) | Programme arrêté au délai |
| `MEMORY_LIMIT` | `CODE_RUN_MEMORY_LIMIT` | Mémoire dépassée |
| `OUTPUT_TRUNCATED` | `CODE_RUN_OUTPUT_TRUNCATED` | Sortie de plus de 64 Ko tronquée (`stdoutTruncated`/`stderrTruncated`) |

Erreurs : 400 `CODE_EXERCISE_INVALID` (`fieldCodes.code` = `CODE_EXERCISE_CODE_REQUIRED`, `CODE_RUN_CODE_TOO_LARGE` `{max: 20}` au-delà de 20 000 octets UTF-8, ou `FIELD_INVALID` pour un octet nul) : le service n'est pas appelé ; 429 `CODE_RUN_RATE_LIMITED` `{seconds}` + `Retry-After` au-delà de `CODE_RUN_MAX_PER_WINDOW` (10) exécutions par fenêtre `CODE_RUN_WINDOW` (1 min) et par apprenant (une exécution refusée en 503 n'est pas comptée) ; 429 `CODE_EXERCISE_RUN_IN_PROGRESS` (exécution précédente en cours) ; 503 `CODE_RUNNER_BUSY` (service saturé) ou `CODE_RUNNER_UNAVAILABLE` (service arrêté, injoignable, délai client dépassé, `PYTHON_RUNNER_URL` vide), avec `Retry-After`.

## POST /api/exercises/{exerciseId}/validate

Bouton « Validate » (story #251) : exécute `{ "code": "…" }` avec les tests CACHÉS de l'exercice dans le service d'exécution isolé (`POST /api/validations` du runner) et renvoie le résultat test par test. Cookie de session requis ; mêmes contrôles d'accès que l'exercice ; même quota et même garde « une exécution à la fois » que `…/run`. Seul le corps `code` est lu : un statut ou un succès envoyé par le client est ignoré. Le harnais lit un jeton aléatoire (32 octets, propre à chaque appel) sur son entrée standard AVANT de charger le code ; le backend n'accepte qu'UNE ligne de résultat portant ce jeton, toute autre sortie est ignorée (un faux « réussi » imprimé par le code ne valide rien).

```json
{ "exerciseId": "grade-label", "courseId": "python-basics", "status": "FAILED", "passedTests": 2, "total": 3,
  "tests": [ { "index": 1, "label": "Une note basse échoue", "passed": true, "error": null },
             { "index": 2, "label": "Cinquante suffit pour réussir", "passed": true, "error": null },
             { "index": 3, "label": "Quatre-vingts donne une mention", "passed": false, "error": "ASSERTION" } ],
  "recorded": false, "exercisePassedAt": null, "courseValidated": false, "unlockedSteps": [], "timeoutSeconds": 10,
  "localization": { "language": "fr", "fallback": false, "fallbackFields": [], "fields": {} } }
```

- `label` : libellé saisi par l'administrateur dans la langue du contenu, repli anglais signalé par `localization` (clé `exercise:<courseId>.hiddenTests[i]`).
- `status` : `PASSED`, `FAILED`, `SYNTAX_ERROR`, `LOAD_ERROR` (exception au chargement du code), `TIMEOUT`, `MEMORY_LIMIT`, `INTERRUPTED` (aucun résultat signé : programme arrêté, sortie forgée…). Hors `PASSED`/`FAILED`, tous les tests sont en échec.
- `error` d'un test : type GÉNÉRIQUE seulement (`ASSERTION`, `EXCEPTION`, `TIMEOUT` (2 s par test, `PYTHON_RUNNER_TEST_TIMEOUT`), `MEMORY_LIMIT`, `SYNTAX_ERROR`, `INTERRUPTED`) : ni message, ni valeur attendue, ni code du test.
- Tous les tests réussis : réussite enregistrée UNE fois dans `course_progress` (`exercisePassedAt`, `exercisePassedId`) et cours validé comme par l'examen (`recorded: true`, `courseValidated`, `unlockedSteps`) ; une validation suivante renvoie `recorded: false` et la date d'origine.

Erreurs : 409 `CODE_VALIDATION_NOT_AVAILABLE` (exercice sans test caché) ; 400 `CODE_EXERCISE_INVALID` (comme `…/run`, sans appel ni décompte) ; 429 `CODE_RUN_RATE_LIMITED` `{seconds}` ou `CODE_EXERCISE_RUN_IN_PROGRESS` ; 503 `CODE_RUNNER_BUSY` ou `CODE_RUNNER_UNAVAILABLE` (progression inchangée).

## GET /api/reviews/due

Session de révision du jour : flashcards à réviser (répétition espacée SM-2) des cours validés d'une roadmap. Seules les cartes dont la date de révision est atteinte, les cartes jamais révisées et les répétitions du jour sont renvoyées : d'abord les cartes déjà révisées (échéance la plus ancienne en premier), puis les nouvelles dans l'ordre du parcours, enfin les cartes notées `AGAIN` ou `HARD` aujourd'hui (`repeat: true`, voir `POST /api/reviews/{cardId}`).

Paramètre facultatif : `roadmapId` (vide ou absent : roadmap par défaut). En-tête facultatif `X-Time-Zone` : fuseau IANA du navigateur (par exemple `Europe/Paris`), qui définit le « jour » de l'apprenant ; absent, le fuseau retenu pour l'apprenant, sinon `FLASHCARDS_DAY_ZONE`. Un fuseau différent de celui retenu ne s'applique qu'à partir du minuit suivant du fuseau retenu (il ne peut pas avancer le jour ni rouvrir le plafond de nouvelles cartes) ; seule la toute première déclaration s'applique immédiatement. Cookie de session requis.

| Code | Cas | Corps |
|---|---|---|
| 200 | Session valide | Session du jour (ci-dessous) |
| 401 | Session absente ou invalide | `{ "message": "Authentication required.", "errors": {} }` |
| 400 | `X-Time-Zone` n'est pas un fuseau IANA | `{ "message": "Invalid time zone.", "errors": { "timeZone": "Use an IANA time zone such as Europe/London." } }` |
| 404 | Roadmap inconnue | `{ "message": "Roadmap not found.", "errors": {} }` |

```json
{
  "roadmapId": "ai-engineer",
  "dueCount": 2,
  "newCount": 1,
  "validatedCourses": 1,
  "newLaterCount": 0,
  "newPerDay": 20,
  "timeZone": { "zone": "Europe/Paris", "pendingZone": "America/New_York", "pendingFrom": "2026-12-04T23:00:00Z" },
  "cards": [
    {
      "id": "python-basics:types",
      "courseId": "python-basics",
      "courseTitle": "Python Basics",
      "front": "What is the type of the value 3.0 in Python?",
      "back": "float",
      "explanation": "A number written with a decimal point is a float, even when its fractional part is zero.",
      "isNew": false,
      "state": { "repetitions": 2, "intervalDays": 6, "easeFactor": 2.5, "dueAt": "2026-12-03T00:00:00Z", "lastReviewedAt": "2026-11-27T09:00:00Z", "lastRating": "GOOD" },
      "nextIntervals": { "AGAIN": 1, "HARD": 15, "GOOD": 15, "EASY": 15 },
      "repeat": false,
      "keyTakeaway": false
    }
  ]
}
```

- `state` : `null` pour une carte jamais révisée (`isNew` = `true`).
- `nextIntervals` : intervalle en jours que donnerait chaque auto-évaluation ; pour une répétition du jour (`repeat: true`), 0 (encore aujourd'hui) pour `AGAIN`/`HARD` et l'intervalle déjà programmé pour `GOOD`/`EASY`.
- `validatedCourses` : nombre de cours validés de la roadmap (0 = paquet vide).
- `timeZone` : `zone` = fuseau qui définit le « jour » de révision ; `pendingZone`/`pendingFrom` = fuseau déclaré par l'appareil (`X-Time-Zone`) qui ne s'appliquera qu'à `pendingFrom` (minuit suivant de `zone`), déjà enregistré ou qui le sera à la prochaine révision ; `null` sans changement en attente. Aucune écriture.
- Plafond journalier : au plus `newPerDay` nouvelles cartes par jour et par apprenant (`FLASHCARDS_NEW_PER_DAY`, 20 par défaut, toutes roadmaps confondues ; une carte compte le jour de sa première révision). Les cartes déjà révisées et dues sont toujours toutes renvoyées ; les nouvelles cartes au-delà du plafond ne sont pas renvoyées et sont comptées dans `newLaterCount` (présentées les jours suivants, dans l'ordre du parcours). Les cartes des questions déjà posées à l'examen ou au rappel de fin de section ne sont pas nouvelles (déjà programmées) : un cours validé n'apporte en nouvelles cartes que les questions de son examen jamais posées (7 sur 12 après une réussite du premier coup), ses cartes rédigées, les questions de rappel passées sans réponse et les cartes de ses points clés ; celles qui dépassent le plafond du jour sont présentées les jours suivants. `dueCount`, `newCount` et `flashcardsDue` (roadmap) tiennent compte du plafond.
- Cartes (générées automatiquement) : une par question de la banque d'examen du cours (`id` = `courseId:questionId`), puis les cartes rédigées du cours s'il en existe (`id` = `courseId:card-<id>`), puis une par question de rappel (`courseId:recall-<id>`), puis une par POINT CLÉ de chaque section du cours (`courseId:takeaway-s<section>-<n>`, `keyTakeaway: true` : recto = titre de la section + point à trous, `_____` à la place du premier code en ligne, sinon début de la phrase suivi de « … » ; verso = point clé complet ; explication = sa place dans le cours), puis les cartes saisies en ligne (`courseId:online-<id>`).

- `secondsPerCard` / `secondsPerCardMeasured` : budget de temps par carte utilisé pour estimer la durée de la séance. Tant que les séances enregistrées (`POST /api/reviews/sessions`) sont trop peu nombreuses (moins de 20 séances prouvées de 5 apprenants, sur `REVIEW_TIMING_WINDOW`), c'est l'hypothèse de 25 s (`secondsPerCardMeasured: false`) ; ensuite la médiane mesurée, arrondie à la seconde supérieure.

- `sessionId` : séance de révision OUVERTE par le serveur avec ce paquet (null si le paquet est vide) : à renvoyer à `POST /api/reviews/sessions` en fin de séance. Heure de début = heure du serveur ; chaque révision enregistrée ensuite (`POST /api/reviews/{cardId}`) y est comptée. Séance oubliée après `REVIEW_SESSION_MAX_DURATION` (4 h).

## GET /api/reviews/cards

Textes de cartes déjà affichées, relus dans la langue résolue (en-tête `X-Content-Language`, sinon langue du compte…) : utilisé par l'interface quand l'apprenant change de langue en pleine séance. Paramètres : `ids` (identifiants de cartes séparés par des virgules, 200 au plus) et `roadmapId` facultatif. N'ouvre AUCUNE séance et n'écrit rien (ni état de répétition espacée, ni plafond de nouvelles cartes, ni jour d'apprentissage). Seules les cartes en service des cours validés de la roadmap sont renvoyées, dans l'ordre demandé (identifiants inconnus ignorés). Cookie de session requis.

```json
{
  "roadmapId": "ai-engineer",
  "cards": [
    { "id": "python-basics:q1", "courseId": "python-basics", "courseTitle": "Les bases de Python",
      "front": "…", "back": "…", "explanation": "…" }
  ],
  "localization": { "language": "fr", "fallback": false, "fallbackFields": [], "fields": 4 }
}
```

Une carte a UN identifiant quelle que soit la langue : seuls ses textes changent. Un texte sans variante française est servi en anglais et listé dans `localization.fallbackFields` (`card:<id>.front|back|explanation`), comme pour `GET /api/reviews/due`.

## GET /api/reviews/quiz

Quiz de révision MIXTE : questions des banques d'examen des cours validés de la roadmap (`roadmapId` facultatif, défaut = roadmap par défaut) ; il faut AU MOINS 2 cours validés (avec examen). Tirage PONDÉRÉ : poids d'un cours = 10 + (100 - score), score = moyenne de ses tentatives d'examen (80 sans tentative, cours validé par le positionnement) combinée à ses 10 dernières réponses au quiz mixte (score d'examen compté comme 5 réponses : arrondi de (examen x 5 + 100 x bonnes réponses) / (5 + réponses) ; sans réponse au quiz = score d'examen) ; chaque cours reçoit au moins une question (si le nombre le permet), le reste est réparti proportionnellement aux poids (méthode de Sainte-Laguë, dans la limite de la banque) ; les questions de chaque cours sont réparties régulièrement sur le quiz (entrelacement), questions et options mélangées. Exemple : moyenne 60 contre 100 => 8 questions contre 2. Paramètre `count` facultatif (défaut 10, borné à 1..20). Le quiz ne compte ni pour les examens ni pour la répétition espacée et ne change jamais le statut d'un cours ; rien n'est écrit au tirage. `courses` = un thème par cours tiré (`examScorePercent` null = aucune tentative, `questions` = nombre de questions, `quizScorePercent` = taux de réussite des `quizAnswers` dernières réponses au quiz (null si aucune), `weightingScorePercent` = score retenu pour la pondération) ; `reviewThresholdPercent` (60) = seuil STRICT sous lequel l'écran signale un thème à retravailler (bilan calculé par l'écran d'après les corrections). Textes (énoncés, options, titres des cours) dans la langue résolue, repli anglais noté dans `localization.fallbackFields` (`question:<id>.*`, `course:<id>.title`) ; deux questions de même identifiant (dans deux cours) ne sont jamais tirées ensemble. Cookie de session requis.

```json
{
  "roadmapId": "ai-engineer",
  "validatedCourses": 2,
  "countsTowardsExam": false,
  "questions": [
    { "id": "python-basics:types", "courseId": "python-basics", "courseTitle": "Python Basics",
      "question": { "id": "types", "prompt": "…", "options": [{ "id": "a", "label": "…" }], "type": "CHOICE", "maxAnswerLength": null } }
  ],
  "courses": [
    { "courseId": "python-basics", "courseTitle": "Python Basics", "examScorePercent": 60, "questions": 8, "quizScorePercent": null, "quizAnswers": 0, "weightingScorePercent": 60 },
    { "courseId": "python-data-structures", "courseTitle": "Python Data Structures", "examScorePercent": 100, "questions": 2, "quizScorePercent": null, "quizAnswers": 0, "weightingScorePercent": 100 }
  ],
  "minValidatedCourses": 2,
  "reviewThresholdPercent": 60,
  "localization": { "language": "en", "fallback": false, "fallbackFields": [], "fields": 12 }
}
```

| Code | Cas | Corps |
|---|---|---|
| 200 | Quiz tiré | voir ci-dessus |
| 401 | Session absente ou invalide | `{ "message": "Authentication required.", "errors": {} }` |
| 404 | Moins de 2 cours validés (avec examen) dans la roadmap | `{ "code": "REVIEW_QUIZ_EMPTY", "params": { "min": 2 }, … }` |
| 404 | Roadmap inconnue | `{ "code": "ROADMAP_NOT_FOUND", … }` |

## GET /api/reviews/quiz/questions

Textes des questions `ids` (identifiants `courseId:questionId` séparés par des virgules, 20 au plus) dans la langue résolue : utilisé par l'interface quand l'apprenant change de langue pendant le quiz (seuls les textes changent ; options repérées par leur identifiant). Questions des cours non validés ignorées. Rien n'est écrit. Réponse `{ "roadmapId", "questions": [même format que ci-dessus], "localization" }`.

## POST /api/reviews/quiz/answers

Corrige UNE question du quiz mixte. Corps : `{ "questionId": "python-basics:types", "answer": "a" }` (identifiant d'option, `true`/`false`, ou texte de 200 caractères au plus pour une réponse courte, acceptée dans les deux langues, accents et casse ignorés). `"reread": true` = même réponse corrigée à nouveau pour relire la correction dans une autre langue (rien écrit). Sinon, deux écritures : le jour d'apprentissage (série du tableau de bord) et le résultat (juste/faux) parmi les 10 dernières réponses du cours au quiz mixte (collection `review_quiz_scores`, `_id` = `userId|courseId`, utilisée seulement pour pondérer les tirages suivants ; une écriture en échec n'empêche pas la correction). Cookie de session et jeton CSRF requis.

| Code | Cas | Corps |
|---|---|---|
| 200 | Correction | `{ "id": "python-basics:types", "courseId": "python-basics", "questionId": "types", "givenAnswer": "a", "correct": true, "expectedAnswer": "a", "expectedLabel": "…", "explanation": "…", "section": 2, "localization": {…} }` |
| 400 | `questionId` absent, réponse vide, trop longue ou option inconnue | `{ "code": "REVIEW_QUIZ_INVALID_ANSWER", "errors": { "answer": "…" }, "fieldCodes": { "answer": "RECALL_ANSWER_REQUIRED" } }` |
| 404 | Question inconnue ou d'un cours non validé | `{ "code": "REVIEW_QUIZ_QUESTION_NOT_FOUND", … }` |

## GET /api/reviews/weekly-quiz

Quiz de rappel HEBDOMADAIRE de l'apprenant connecté. Paramètre facultatif `roadmapId` (défaut = roadmap par défaut) ; en-tête facultatif `X-Time-Zone` (la semaine commence le lundi dans le fuseau de l'apprenant ; invalide => 400). Au premier appel de la semaine, 5 questions sont tirées dans les banques d'examen des cours des modules VALIDÉS (étapes dont tous les cours sont validés), d'au moins 2 modules différents (modules puis cours pris à tour de rôle, options mélangées) ; le tirage est ensuite figé jusqu'au lundi suivant (collection `weekly_quizzes`). Textes dans la langue du contenu ; les questions déjà répondues portent leur correction.

```json
{
  "roadmapId": "ai-engineer", "weekStart": "2026-12-07", "nextWeekStart": "2026-12-14", "reviewThresholdPercent": 60,
  "completed": false, "summary": null,
  "questions": [
    { "id": "python-basics:types", "stepId": "python", "stepTitle": "Python", "courseId": "python-basics", "courseTitle": "Python basics",
      "question": { "id": "types", "prompt": "…", "options": [ { "id": "a", "label": "…" } ], "type": "CHOICE", "maxAnswerLength": null },
      "correction": null }
  ],
  "localization": { … }
}
```

| Code | Cas | Corps |
|---|---|---|
| 200 | Quiz de la semaine | ci-dessus ; `summary` renseigné quand `completed` (voir ci-dessous) |
| 404 | Moins de 2 modules validés avec examen | `{ "code": "WEEKLY_QUIZ_LOCKED", "params": { "min": 2 }, … }` |

## POST /api/reviews/weekly-quiz/answers

Corrige UNE question du quiz de la semaine (paramètre `roadmapId` et en-tête `X-Time-Zone` comme ci-dessus). Corps : `{ "questionId": "python-basics:types", "answer": "a" }` (mêmes règles de réponse que le quiz mixte). Une question ne se répond qu'une fois : renvoyée de nouveau, la correction de la réponse ENREGISTRÉE est rendue sans rien écrire. Chaque première réponse compte pour le jour d'apprentissage. À la dernière réponse, le bilan est posé une seule fois : score par module ; un module STRICTEMENT sous 60 % voit ses flashcards remises en révision (états SM-2 de l'apprenant pour les cours du module dont l'échéance est future : dus aujourd'hui, répétitions et intervalle remis à 0, historique et facteur de facilité gardés ; cartes jamais révisées déjà dues). Cookie de session et jeton CSRF requis.

| Code | Cas | Corps |
|---|---|---|
| 200 | Correction | `{ "id", "courseId", "questionId", "givenAnswer", "correct", "expectedAnswer", "expectedLabel", "explanation", "section", "completed": true, "summary": { "correct": 2, "total": 5, "scorePercent": 40, "reviewThresholdPercent": 60, "modules": [ { "stepId": "python", "stepTitle": "Python", "correct": 0, "total": 3, "percent": 0, "needsReview": true, "requeuedCards": 4 } ] } }` |
| 400 | `questionId` absent, réponse vide, trop longue ou option inconnue | `{ "code": "REVIEW_QUIZ_INVALID_ANSWER", … }` |
| 404 | Question absente du quiz de la semaine | `{ "code": "REVIEW_QUIZ_QUESTION_NOT_FOUND", … }` |
| 409 | Pas de quiz cette semaine (nouvelle semaine) ou question retirée de la banque | `{ "code": "WEEKLY_QUIZ_STALE", … }` : recharger le quiz |

## GET /api/glossary

Glossaire des termes techniques (lecture seule, rien écrit). Paramètre `q` facultatif : recherche par terme ANGLAIS (casse, accents, tirets et pluriel régulier ignorés ; « regularization » trouve « regularisation ») : correspondance exacte d'abord, puis termes qui commencent par `q`, puis termes qui le contiennent ; `q` absent ou vide = TOUT le glossaire par ordre alphabétique (sans limite : liste de l'écran Glossaire) ; recherche : 50 résultats au plus. Le terme anglais reste la référence (`term`) ; `frenchTerm` = son équivalent français (fichier `i18n/glossary-fr.txt`) ; `definition` = définition dans la langue résolue (`X-Content-Language`, sinon langue du compte, sinon `Accept-Language`, sinon anglais ; repli anglais noté `glossary:<id>.definition`). Cookie de session requis.

```json
{
  "query": "neural networks",
  "total": 1,
  "terms": [
    { "id": "neural-network", "term": "neural network", "englishForms": ["neural network"],
      "frenchTerm": "réseau de neurones", "definition": "A model made of layers of simple connected units whose weights are learnt from data." }
  ],
  "localization": { "language": "en", "fallback": false, "fallbackFields": [], "fields": 1 }
}
```

## GET /api/glossary/{term}

Un terme du glossaire, désigné par une forme anglaise (pluriel accepté) ou son `id` : même objet qu'une entrée de `terms` ci-dessus, avec `localization`. 404 `{ "code": "GLOSSARY_TERM_NOT_FOUND", "message": "Glossary term not found." }` si aucun terme ne correspond ; 401 sans session.

## GET /api/glossary/flashcards

Identifiants des termes du glossaire que l'apprenant a ajoutés à ses flashcards, dans l'ordre d'ajout : `{ "termIds": ["neural-network", "token"] }`. Cookie de session requis (401 sinon).

## POST /api/glossary/flashcards

Ajoute un terme du glossaire aux flashcards de l'apprenant (un clic). Corps : `{ "term": "neural-network" }` (identifiant ou forme anglaise, pluriel accepté). Idempotent : un deuxième ajout ne crée rien. La carte (`glossary:<id>`, cours fictif `glossary`) entre aussitôt dans le paquet de l'apprenant, QUELLE QUE SOIT la roadmap et sans cours validé : recto = terme anglais, verso = définition anglaise (dans toutes les langues), explication = équivalent français (avec la définition française si le contenu est servi en français). Elle suit la répétition espacée (SM-2) et le plafond de nouvelles cartes par jour comme les autres ; elle est comptée par `flashcardsDue`. Collection `glossary_flashcards` (`_id` = `userId|termId`). Cookie de session et jeton CSRF requis.

| Code | Cas | Corps |
|---|---|---|
| 201 | Terme ajouté | `{ "termId": "neural-network", "cardId": "glossary:neural-network", "added": true, "addedAt": "2026-12-10T09:00:00Z" }` |
| 200 | Terme déjà dans les flashcards | même corps, `"added": false`, date du premier ajout |
| 404 | Terme absent ou inconnu | `{ "code": "GLOSSARY_TERM_NOT_FOUND", "message": "Glossary term not found." }` |
| 401 | Session absente ou invalide | `{ "message": "Authentication required.", "errors": {} }` |

`POST /api/reviews/glossary:<id>` révise la carte comme toute flashcard (404 si l'apprenant n'a pas ajouté ce terme).

## DELETE /api/glossary/flashcards/{term}

Retire un terme (identifiant, ou forme anglaise d'un terme du glossaire) des flashcards de l'apprenant. Idempotent ; la carte quitte aussitôt le paquet (`/api/reviews/due`, révision => 404). L'état de révision (SM-2) est gardé : un nouvel ajout reprend la révision où elle en était. Un identifiant de terme disparu du glossaire est accepté. Cookie de session et jeton CSRF requis.

| Code | Cas | Corps |
|---|---|---|
| 200 | Terme retiré | `{ "termId": "token", "cardId": "glossary:token", "removed": true }` |
| 200 | Terme absent des flashcards | même corps, `"removed": false` |
| 404 | Terme inconnu | `{ "code": "GLOSSARY_TERM_NOT_FOUND", "message": "Glossary term not found." }` |
| 401 | Session absente ou invalide | `{ "message": "Authentication required.", "errors": {} }` |

## GET /api/admin/glossary

Administrateurs seulement (403 sinon). Termes (fichiers livrés + TOUTES les saisies en ligne, relues ou non), ordre alphabétique : `{ "total": 62, "pendingReviews": 1, "reviewRequired": false, "checklist": ["french", "meaning", "technical-terms", "english"], "terms": [{ "id": "token", "term": "token", "englishForms": ["token", "tokens"], "frenchForms": ["jeton"], "definitionEn": "…", "definitionFr": "…", "origin": "FILE", "shipped": true, "updatedAt": null, "updatedBy": null, "languageIssues": [], "fingerprint": null, "reviewedBy": null, "reviewedAt": null, "reviewPending": false, "served": true }] }`. `origin` : `FILE` (livré, inchangé), `EDITED` (livré, modifié en ligne : la base fait foi), `ONLINE` (ajouté en ligne). Saisies en ligne : `languageIssues` = problèmes d'anglais et de simplicité (B1) de la définition (saisie antérieure au contrôle), `fingerprint` = empreinte SHA-256 de la saisie (à renvoyer pour la relire), `reviewedBy`/`reviewedAt` = relecture humaine À JOUR, `reviewPending` = relecture à faire ; `served` = faux si la saisie n'est pas servie (relecture exigée par `CONTENT_REQUIRE_HUMAN_REVIEW=true` et absente : le terme livré, ou rien, est servi à la place). `pendingReviews` = nombre de saisies à relire, `checklist` = points de relecture (mêmes que l'unité `glossary:definitions` de `scripts/translation-review.py`).

## POST /api/admin/glossary

Ajoute un terme (collection `glossary_terms`) : `{ "englishForms": ["perplexity"], "frenchForms": ["perplexité"], "definitionEn": "…", "definitionFr": "…" }` (première forme anglaise = terme et identifiant `id` ; première forme française = équivalent affiché ; `definitionFr` facultative). 201 + terme (`origin` `ONLINE`). Servi aussitôt par l'instance (les autres au plus après `GLOSSARY_CACHE_TTL`) : glossaire, cours, flashcards. 400 `GLOSSARY_INVALID_TERM` avec `fieldCodes` par champ (`englishForms`, `frenchForms`, `definitionEn`, `definitionFr`) : `FIELD_REQUIRED`, `GLOSSARY_FORMS_DUPLICATE`, `GLOSSARY_FORMS_TOO_LONG` (`count` 6, `max` 80), `GLOSSARY_DEFINITION_TOO_LONG` (`max` 600), `GLOSSARY_TERM_EXISTS`, `GLOSSARY_FORM_USED` (forme anglaise d'un autre terme), `GLOSSARY_DEFINITION_NOT_ENGLISH` sur `definitionEn` (paramètre `detail` : même contrôle d'anglais que les définitions livrées — anglais britannique cohérent, pas de mot étranger ni d'accent, fautes courantes, mot répété ; exceptions de la clé `glossary` de `english-exceptions.properties`), puis `GLOSSARY_DEFINITION_NOT_PLAIN` sur `definitionEn` (paramètre `detail` : définition qui n'est pas en anglais simple de niveau B1, voir `PlainEnglish` : au plus 2 phrases, 25 mots par phrase, 30 mots, 2 mots d'au moins 4 syllabes hors termes du glossaire et mots B1 courants ; aucun mot soutenu, abréviation latine, code ni formule).

## PUT /api/admin/glossary/{id}

Modifie un terme livré ou ajouté (même corps). La première forme anglaise doit garder l'identifiant (sinon 400 `GLOSSARY_TERM_RENAMED`). Terme livré => `origin` `EDITED` (le fichier n'est jamais modifié). 404 `GLOSSARY_TERM_NOT_FOUND` si l'identifiant est inconnu.

## DELETE /api/admin/glossary/{id}

Terme ajouté en ligne : retiré (204). Terme livré modifié : revient à sa version livrée (200 + terme, `origin` `FILE`). Terme livré inchangé : 409 `GLOSSARY_SHIPPED_TERM`. Inconnu : 404. La relecture de la saisie retirée est oubliée.

## PUT /api/admin/glossary/{id}/review

Relecture HUMAINE d'une saisie en ligne (pendant en base de l'unité `glossary:definitions` du registre des traductions, qui ne couvre que les fichiers ; collection `glossary_term_reviews` `{_id id, sha256, reviewer, reviewedAt, checked}`). Corps : `{ "fingerprint": "<empreinte lue>", "checked": ["french", "meaning", "technical-terms", "english"] }`. Relecteur = email de l'administrateur. 200 + terme (`reviewPending` faux). Une modification ultérieure de la saisie rend la relecture périmée. 400 `GLOSSARY_REVIEW_INCOMPLETE` (un point non coché, `errors.checked`), 409 `GLOSSARY_REVIEW_STALE` (empreinte périmée : recharger), 409 `GLOSSARY_REVIEW_SHIPPED_TERM` (terme livré inchangé : relu dans le registre des fichiers), 404 terme inconnu, 403 hors administrateur.

## GET /api/admin/exercises

Administrateurs seulement (403 `ACCESS_DENIED` pour un apprenant, 401 sans session). Exercices de code livrés : `[{ "courseId": "python-basics", "exerciseId": "grade-label", "title": "Label a score", "hiddenTests": 0 }]` (`hiddenTests` = nombre de tests cachés).

## GET /api/admin/exercises/{courseId}/hidden-tests

Administrateurs seulement. Tests CACHÉS de l'exercice du cours (jamais renvoyés par une route apprenant : ni nom technique, ni code ; champ `@JsonIgnore` du modèle) : `{ "courseId", "exerciseId", "title", "tests": ["a low score fails", …] (noms des tests visibles), "hiddenTests": [{ "name": "empty_text", "labelEn": "Empty text", "labelFr": "Texte vide" | null, "code": "def test_empty_text():\n    assert …\n" }], "fingerprint": "<sha256>", "maxHiddenTests": 30, "maxCodeLength": 20000, "updatedAt", "updatedBy" }`. Exercice sans tests cachés : `hiddenTests` vide. 404 `CODE_EXERCISE_NOT_FOUND` si le cours n'a pas d'exercice.

## PUT /api/admin/exercises/{courseId}/hidden-tests

Remplace la liste ENTIÈRE (ordre compris : ajout, modification, réordonnancement, suppression) : `{ "fingerprint": "<empreinte lue>", "hiddenTests": [{ "name", "labelEn", "labelFr", "code" }] }`. 200 + même corps que le GET. Nom et libellés sans espaces de bord, code sans espaces en fin de ligne ni lignes vides au début/à la fin. 409 `EXERCISE_HIDDEN_TESTS_STALE` si l'empreinte a changé. 400 `EXERCISE_HIDDEN_TESTS_INVALID` avec `fieldCodes` par champ `hiddenTests[i].name|labelEn|labelFr|code` (ou `hiddenTests`) : `EXERCISE_HIDDEN_TEST_NAME_REQUIRED`, `EXERCISE_HIDDEN_TEST_NAME_INVALID` (`max` 80 ; lettres minuscules, chiffres, `_`, commence par une lettre), `EXERCISE_HIDDEN_TEST_NAME_DUPLICATE` (sans tenir compte de la casse), `EXERCISE_HIDDEN_TEST_LABEL_REQUIRED` (anglais), `EXERCISE_HIDDEN_TEST_LABEL_TOO_LONG` (`max` 200), `EXERCISE_HIDDEN_TEST_CODE_REQUIRED`, `EXERCISE_HIDDEN_TEST_CODE_TOO_LONG` (`max` 20000), `EXERCISE_HIDDEN_TEST_CODE_NOT_A_TEST` (pas de `def test_…(` ou pas d'`assert`), `EXERCISE_HIDDEN_TEST_CODE_DUPLICATE`, `EXERCISE_HIDDEN_TESTS_TOO_MANY` (`max` 30), `FIELD_REQUIRED` (liste absente). Auteur enregistré = email de l'administrateur (`updatedBy`).

## POST /api/reviews/sessions

Enregistre une séance de révision TERMINÉE. Corps : `{ "sessionId": "…" }` (obtenu de `GET /api/reviews/due` ; tout autre champ est ignoré). Durée et nombre de notes sont MESURÉS PAR LE SERVEUR : du démarrage de la séance à la dernière révision enregistrée, notes enregistrées pendant la séance (répétitions du jour comprises) ; `verifiedCards` = cartes distinctes révisées pendant la séance. La séance est consommée (une seule fois). Séance sans note : rien d'enregistré (`reviewedCards` 0). Collection `flashcard_review_sessions`. Le temps d'apprentissage (`studyTime`, origine `REVIEW`) n'est PAS crédité ici : il l'est à chaque note enregistrée, séance terminée ou non. Cookie de session et jeton CSRF requis.

| Code | Cas | Corps |
|---|---|---|
| 201 | Séance enregistrée | `{ "reviewedCards": 20, "verifiedCards": 20, "durationMs": 480000, "secondsPerCard": 25 }` (`secondsPerCard` = budget actuel) |
| 400 | `sessionId` absent ou trop long (> 64) | `{ "code": "VALIDATION_FAILED", "errors": { "sessionId": "Session id is required." } }` |
| 401 | Session absente ou invalide | `{ "message": "Authentication required.", "errors": {} }` |
| 404 | Séance inconnue, d'un autre apprenant, déjà enregistrée ou expirée | `{ "code": "REVIEW_SESSION_NOT_FOUND", "message": "No review session to record.", "errors": {} }` |

## GET /api/admin/review-timing

Administrateurs seulement (403 sinon). Durées mesurées des séances de la fenêtre `REVIEW_TIMING_WINDOW` (30 jours par défaut, au plus les 5000 plus récentes) et budget par carte calibré (gardé `REVIEW_TIMING_CACHE_TTL` par instance) :

```json
{
  "secondsPerCard": 18, "measured": true, "sessions": 21, "learners": 5, "cards": 410,
  "medianSecondsPerCard": 17.5, "p90SecondsPerCard": 31.0,
  "targetSessions": 20, "targetSessionsWithinTarget": 15, "ignoredSessions": 2, "since": "2026-11-08T10:00:00Z",
  "thresholds": { "minSessions": 20, "minLearners": 5, "maxSecondsPerCard": 300 },
  "suggestedMaxSecondsPerCard": 86.5
}
```

- `thresholds` : seuils appliqués : ceux revus en ligne par un administrateur s'il y en a, sinon ceux de la configuration (`REVIEW_TIMING_MIN_SESSIONS`, `REVIEW_TIMING_MIN_LEARNERS`, `REVIEW_TIMING_MAX_SECONDS_PER_CARD`).
- `configuredThresholds` : seuils de la configuration (même s'ils sont remplacés).
- `thresholdsReview` : null tant que personne n'a revu les seuils ; sinon `{reviewedBy, reviewedAt, sessionsAtReview, learnersAtReview, suggestedMaxAtReview}` (qui, quand, et ce que montraient alors les mesures).
- `suggestedMaxSecondsPerCard` : plafond par carte suggéré par les mesures (barrière haute Q3 + 3 x IQR des séances prouvées, y compris celles écartées par le plafond actuel) ; null tant qu'il y a moins de `minSessions` séances prouvées.

- `targetSessions` : séances d'au moins 20 cartes ; `targetSessionsWithinTarget` : celles terminées en moins de 10 minutes (objectif « 20 cartes en moins de 10 minutes » vérifié sur de vrais apprenants).
- `ignoredSessions` : séances écartées (aucune révision enregistrée pendant la séance, ou plus de `maxSecondsPerCard` s par carte : onglet abandonné).

## PUT /api/admin/review-timing/thresholds

Administrateurs seulement (403 sinon). Un administrateur confronte les seuils aux mesures et les fixe : corps `{ "minSessions": 6, "minLearners": 3, "maxSecondsPerCard": 120 }` (entiers ; 1 à 100000, 1 à 100000, 1 à 3600). Enregistrés dans `app_settings` (`_id` `review-timing-thresholds`) avec l'auteur, la date et les mesures du moment, prioritaires sur la configuration, appliqués aussitôt sur l'instance qui reçoit la requête (les autres au plus tard après `REVIEW_TIMING_CACHE_TTL`). Réponse : le calibrage recalculé (même format que `GET`). 400 avec `errors`/`fieldCodes` par champ si une valeur manque ou sort des bornes.

## DELETE /api/admin/review-timing/thresholds

Administrateurs seulement. Retire la révision en ligne : retour aux seuils de la configuration. Réponse : le calibrage recalculé.

## POST /api/reviews/{cardId}

Enregistre l'auto-évaluation d'une carte due et calcule sa prochaine date de révision (SM-2). Corps : `{ "rating": "GOOD" }` (`AGAIN`, `HARD`, `GOOD` ou `EASY`, casse indifférente). En-tête facultatif `X-Time-Zone` (fuseau IANA du navigateur) : la première déclaration est retenue pour l'apprenant ; un autre fuseau est mis en attente et s'applique au minuit suivant du fuseau retenu. Cookie de session et jeton CSRF requis.

Répétition le jour même (SM-2 d'origine) : une carte notée `AGAIN` ou `HARD` reçoit son intervalle SM-2 normal ET revient dans la séance du jour (`repeatToday: true`, `card` = la carte à remettre en fin de file, `repeat: true`) jusqu'à minuit (fuseau de l'apprenant) ; ces répétitions ne changent ni l'intervalle, ni le facteur de facilité, ni `dueAt` ; `GOOD` ou `EASY` les termine.

| Code | Cas | Corps |
|---|---|---|
| 200 | Révision enregistrée | `{ "cardId", "rating", "repetitions", "intervalDays", "easeFactor", "dueAt", "reviewedAt", "repeatToday", "card" }` (`card` : `null` si `repeatToday` est `false`) |
| 400 | Note absente ou inconnue, ou fuseau invalide | `{ "message": "Invalid rating.", "errors": { "rating": "Choose AGAIN, HARD, GOOD or EASY." } }` ou `{ "message": "Invalid time zone.", "errors": { "timeZone": "..." } }` |
| 401 | Session absente ou invalide | `{ "message": "Authentication required.", "errors": {} }` |
| 403 | Le cours de la carte n'est pas validé | `{ "message": "Validate this course to add its flashcards to your deck.", "errors": {} }` |
| 404 | Carte inconnue, ou retirée du catalogue (question ou carte rédigée supprimée) | `{ "message": "Flashcard not found.", "errors": {} }` |
| 409 | Carte pas encore due (déjà révisée, éventuellement au même instant depuis un autre onglet), ou nouvelle carte alors que le plafond de nouvelles cartes du jour est atteint | `{ "message": "This flashcard is not due yet.", "errors": {} }` |

`dueAt` est minuit (fuseau effectif de l'apprenant, voir plus haut, sinon `FLASHCARDS_DAY_ZONE`, UTC par défaut) du jour de la révision + `intervalDays` jours.

## Administration de la banque d'examen

Routes réservées aux administrateurs (comptes `ADMIN_EMAILS` et rôles accordés en ligne) : 401 sans session, 403 `Access denied.` pour un autre compte. Les questions sont au format des fichiers d'examen (`{id, type?, prompt, options?, correctOptionId?, acceptedAnswers?, explanation, section?, formerIds?}`). `GET /api/auth/me` et le corps de connexion renvoient `user.admin` (booléen).

| Route | Effet |
|---|---|
| `GET /api/admin/exams/edits` | Questions qui diffèrent de leur fichier relu : `{count, edits[{courseId, questionId, kind (edited\|database-only), base, edited, changedFields, fingerprint, firstSeenAt}]}` (même document que `/actuator/examedits`, entrée de `course-review.py adopt`) |
| `GET /api/admin/exams/conflicts` | Conflits de fusion à arbitrer : `[{courseId, questionId, detectedAt, current, fields[{name, file, database}]}]` ; `current` faux = question modifiée depuis (seulement à écarter) |
| `POST /api/admin/exams/conflicts/{courseId}/{questionId}` | Corps `{keepDatabase: [champs]}` : ces champs reprennent la version faite en base, les autres gardent le fichier ; renvoie la question (comme ci-dessous). 404 `Merge conflict not found.`, 409 `This merge conflict is no longer current, please reload it.`, 400 `Invalid exam question.` (`errors.keepDatabase` champ hors conflit, `errors.question` version incohérente) |
| `DELETE /api/admin/exams/conflicts/{courseId}/{questionId}` | Écarte le conflit (le fichier reste) : 204, 404 si absent |
| `GET /api/admin/exams/questions/{courseId}/{questionId}` | `{courseId, questionId, question, fingerprint, sourceSha256, editedInDatabase, revisions[{fingerprint, origin (FILE\|DATABASE), recordedAt, question}]}` (versions journalisées, la plus récente d'abord) ; 404 `Exam question not found.` |
| `PUT /api/admin/exams/questions/{courseId}/{questionId}` | Corps `{fingerprint, question}` : enregistre la nouvelle version (journalisée avant écriture ; identifiant, position et empreinte de fichier inchangés ; la flashcard de la question est mise à jour aussitôt). 409 `This question changed meanwhile, please reload it.` si `fingerprint` n'est plus celle en base ; 400 `Invalid exam question.` (`errors.question` : règle enfreinte, `errors.type`, `errors.id`) |

### Gestion du contenu pédagogique

Mêmes restrictions (rôle administrateur). Erreurs : 400 `Invalid course.` / `Invalid step.` / `Invalid flashcard.` avec `errors` par champ (`id`, `stepId`, `title`, `summary`, `markdown`, `roadmapId`, `description`, `prerequisites`, `front`, `back`, `explanation`, `courseId`), 404 `Course not found.` / `Step not found.` / `Flashcard not found.` / `Roadmap not found.`, 409 pour une règle de gestion (message ci-dessous). Un cours ou une étape écrit par ces routes est « géré en ligne » (`editedOnline`) : le chargement des fichiers au démarrage ne le remplace ni ne le supprime plus.

| Route | Effet |
|---|---|
| `GET /api/admin/courses?roadmapId=` | Structure COMPLÈTE de la roadmap (défaut si absent) : `{roadmapId, roadmapTitle, roadmaps[{id,title}], steps[{id, order, title, description, prerequisites, createdOnline, editedOnline, hiddenFromLearners, titleFr, descriptionFr, published, publication, courses[{id, order, title, summary, published, createdOnline, editedOnline, hasExam, missingTranslations}]}]}` (`missingTranslations` : NOMBRE de textes français absents du cours, 0 = entièrement traduit ; `titleFr`/`descriptionFr` : variantes françaises de l'étape, `null` si absentes ; `published` : publication propre au module, `false` = retiré ; `publication` : `PUBLISHED` (visible), `NO_PUBLISHED_COURSE` (masqué faute de cours publié), `UNPUBLISHED` (retiré) ; `hiddenFromLearners` vrai dans les deux derniers cas) |
| `POST /api/admin/courses/preview` | Corps `{markdown, courseId?}` : découpage tel que vu par les apprenants, sans écriture : `{sections[{order, title, markdown, wordCount, readingMinutes, keyTakeaways}], readingMinutes, practiceMinutes, languageIssues[], lessonSummary[]}` (`languageIssues` : contrôle d'anglais `EnglishText`, exceptions du cours `courseId`) ; 400 `errors.markdown` (aucune section `## `, section vide ou de plus de 800 mots, points clés absents ou hors 3 à 5, résumé de leçon `### Lesson summary` absent, mal placé ou hors 3 à 5 points…) |
| `GET /api/admin/courses/{id}` | Cours à éditer : `{id, roadmapId, stepId, order, title, summary, published, createdOnline, editedOnline, markdown (source), hasContent, hasExam, publicationBlockers[], fileUpdatePending, revertible, contentSha256, review {source FILES\|ONLINE, kind HUMAN\|AI_ASSISTED\|NOT_REVIEWED, reviewer, reviewedAt}, reviewRequired, languageIssues[], blockers[{code, message, params}], missingTranslations[], titleFr, summaryFr, markdownFr}` (`missingTranslations` : clés des textes français absents, jamais bloquants (`course:<id>.title`, `exam:<id>/<q>.options.b`, `card:<id>.front`…) ; `titleFr`/`summaryFr`/`markdownFr` : variantes françaises, `null` si absentes ; `publicationBlockers` : motifs de blocage de la publication en anglais ; `blockers` : les mêmes avec leur code d'erreur et ses paramètres, traduits par l'interface) (`languageIssues` : problèmes du contrôle d'anglais des fichiers livrés, préfixés par la partie : `title and summary: `, `course: `, `exam: `, `flashcard <id>: `) |
| `POST /api/admin/courses` | Corps `{id, stepId, title, summary, markdown, titleFr?, summaryFr?, markdownFr?}` : crée le cours NON publié à la fin de l'étape (201, même corps que ci-dessus) ; `id` = slug (2 à 63 caractères `a-z0-9-`) inutilisé |
| `PUT /api/admin/courses/{id}` | Corps `{stepId, title, summary, markdown?, titleFr?, summaryFr?, markdownFr?}` : modifie le cours (publié ou non ; étape de la même roadmap ; `markdown` absent = contenu inchangé ; variante française absente = INCHANGÉE (modifier l'anglais seul garde le français), chaîne vide = retirée ; `markdownFr` cohérent avec l'anglais (mêmes sections, points et blocs de code) = servi section par section, divergent = gardé sans être servi et publication bloquée ; cours PUBLIÉ : `markdownFr` divergent => 400 `errors.markdownFr` code `CONTENT_TRANSLATION_INCONSISTENT` avec l'identifiant fautif) ; avec `CONTENT_REQUIRE_HUMAN_REVIEW=true`, changer le contenu d'un cours publié => 409 `Unpublish the course before changing it: …` (même règle pour `PUT /api/admin/exams/courses/{courseId}`, `PUT /api/admin/exams/questions/{c}/{q}` et `POST /api/admin/exams/conflicts/{c}/{q}` d'un cours publié géré en ligne) ; cours publié : 400 `errors.title`/`errors.markdown` `A published course only accepts correct English: …` si le texte ne passe pas le contrôle d'anglais (même règle, `errors.questions`/`errors.question`/`errors.front`, pour l'examen et les flashcards saisies en ligne d'un cours publié) |
| `POST /api/admin/courses/{id}/publish` | Publie : visible des apprenants. 409 `A course cannot be published without an exam.` (`errors.exam` : aucun examen valide en base), `A course cannot be published until its exam bank has at least 15 questions.` (code `CONTENT_EXAM_TOO_SMALL`, paramètre `params.min` = `ExamDefinition.MIN_BANK_SIZE` (15), aussi dans `fieldParams.exam`, `errors.exam` : banque servie de moins de `min` questions) ou `A course cannot be published without content.` ; `The French translation does not match the English content: <identifiant fautif : divergence>` (code `CONTENT_TRANSLATION_INCONSISTENT`, `params.detail`, `errors.translation` : contenu, examen ou rappel français divergent ; un texte français MANQUANT ne bloque jamais) ; `A course cannot be published until its texts pass the English check.` (`errors.language`, voir `languageIssues`) ; avec `CONTENT_REQUIRE_HUMAN_REVIEW=true`, `A human review of the current version is required before publishing (CONTENT_REQUIRE_HUMAN_REVIEW).` (`errors.review`) pour un contenu géré en ligne non relu |
| `POST /api/admin/courses/{id}/unpublish` | Dépublie : le cours disparaît de la roadmap, des routes de cours et d'examen (404), des paquets de flashcards et du positionnement ; la progression est conservée |
| `DELETE /api/admin/courses/{id}` | Supprime un cours créé en ligne et non publié, avec son contenu, son examen (journalisé) et ses flashcards saisies en ligne (204) ; 409 `Unpublish the course before deleting it.` ou `This course comes from the seed files: unpublish it instead.` |
| `POST /api/admin/steps` | Corps `{id, roadmapId?, title, description, prerequisites, titleFr?, descriptionFr?}` (`prerequisites` absent/null = étape précédente, `[]` = aucun, sinon étapes ANTÉRIEURES) : ajoute l'étape à la fin (201) ; masquée des apprenants tant qu'elle n'a aucun cours publié |
| `PUT /api/admin/steps/{id}` | Corps `{title, description, prerequisites, titleFr?, descriptionFr?}` (variante absente = inchangée, vide = retirée) ; 400 `errors.prerequisites` si le graphe devient invalide |
| `DELETE /api/admin/steps/{id}` | Étape créée en ligne seulement (204) ; 409 `This step comes from the seed files and cannot be deleted.`, `Move or delete the courses of this step first.`, `Other steps require this step: change their prerequisites first.` |
| `POST /api/admin/courses/{id}/revert` | Rend un cours des fichiers à sa version LIVRÉE : titre, résumé, étape et rang du fichier de roadmap, contenu du fichier Markdown, examen redevenu EXACTEMENT celui du fichier (questions retirées réinsérées, questions modifiées en base remises en version livrée, questions saisies en ligne supprimées ; versions remplacées journalisées), flashcards saisies en ligne du cours supprimées, banque de rappel rendue au fichier livré (journalisée) ; il redevient publié et n'est plus géré en ligne (même corps que `GET`). 409 `This was created online: there is no delivered file to go back to.` ou `This is no longer in the delivered files.` |
| `POST /api/admin/steps/{id}/publish` | Publie le module (étape) : visible des apprenants dès qu'il a un cours publié ; déjà publié = sans effet ; 409 `CONTENT_STEP_NOT_PUBLISHABLE` (`Publish at least one course of this module first.`) si aucun de ses cours n'est publié ; 404 inconnu. Réponse = l'étape (`published`, `publication`) |
| `POST /api/admin/steps/{id}/unpublish` | Retire le module : masqué des apprenants avec tous ses cours (404 côté apprenant, positionnement sans effet sur eux), prérequis qui le désignent ignorés ; progression conservée ; la publication de chaque cours est inchangée. État gardé au redémarrage (étape gérée en ligne) |
| `POST /api/admin/steps/{id}/revert` | Rend une étape des fichiers à sa version livrée (titre, description, prérequis, rang) ; mêmes 409 |
| `POST /api/admin/courses/{id}/review` | Corps `{contentSha256, checked[]}` : relecture humaine de la version affichée d'un cours dont le contenu est géré en ligne (relecteur = email de l'administrateur) ; les six points `english`, `technical-accuracy`, `fit-with-summary`, `anchoring`, `exam`, `originality` sont exigés (400 `Invalid review.` `errors.checked`) ; 409 `The course changed since it was displayed: reload it and review it again.` ou `This course uses its delivered file: its review is recorded with scripts/course-review.py.` |
| `GET /api/admin/courses/{id}/export` | `{courseId, markdown, exam {courseId, questions[]}}` : entrée de `scripts/online-content-check.py` (contrôle LanguageTool) |
| `GET /api/admin/exams/courses/{courseId}` | Examen entier du cours (publié ou non) : `{courseId, fingerprint, valid, published, questionsPerAttempt, questions[], minBankSize}` (format des fichiers) ; `valid` = servi aux apprenants (condition de publication) ; `minBankSize` = taille minimale d'une banque publiable (`ExamDefinition.MIN_BANK_SIZE`), utilisée par le modèle d'examen de l'interface |
| `PUT /api/admin/exams/courses/{courseId}` | Corps `{fingerprint, questions[]}` : remplace l'examen dans cet ordre (règles des fichiers : 3 à 30 questions, identifiants uniques… ; versions remplacées, retirées et nouvelles journalisées avant écriture ; une question conservée garde son empreinte de fichier, une nouvelle est « saisie en base » ; flashcards et durée mises à jour). 400 `Invalid exam question.` `errors.questions`, 409 `This exam changed meanwhile, please reload it.` |
| `DELETE /api/admin/exams/courses/{courseId}` | Supprime l'examen d'un cours non publié (204) ; 409 `A published course must keep its exam: unpublish it first.` |
| `GET /api/admin/recall/courses/{courseId}` | Banque de RAPPEL du cours, en base : `{courseId, fingerprint, editedOnline, fromFiles, fileUpdatePending, published, sections[{order, title}], questions[] (format des fichiers recall/), languageIssues[]}` ; 404 `Course not found.` |
| `PUT /api/admin/recall/courses/{courseId}` | Corps `{fingerprint, questions[]}` : remplace la banque de rappel dans cet ordre (liste vide = aucune question de rappel) ; règles des fichiers (identifiants slug uniques, `section` obligatoire et existante dans le cours, énoncés distincts et jamais repris de l'examen en base, question cohérente), anglais exigé pour un cours publié ; versions remplacée et nouvelle journalisées avant écriture ; la base fait foi ensuite (`editedOnline`) ; flashcards de rappel mises à jour aussitôt. 400 `Invalid recall questions.` `errors.questions`, 409 `These recall questions changed meanwhile, please reload them.` |
| `POST /api/admin/recall/courses/{courseId}/revert` | Rend la banque de rappel au fichier livré (journalisé) ; même corps que `GET` ; 409 `There is no delivered recall file for this course.` |
| `GET /api/admin/recall/edits` | Banques de rappel modifiées ou créées en ligne dont la version n'est pas dans le fichier livré : `{fileName: "recall-edits.json", format: "learnai-recall-edits/1", edits[{courseId, fingerprint, fileFingerprint, updatedAt, base[]\|null, edited[]}]}` (`base` = version du fichier dont la modification est partie, lue au journal ; `null` sans fichier) ; entrée de `course-review.py adopt-recall` |
| `GET /api/admin/recall/courses/{courseId}/revisions` | Journal des versions, plus récente d'abord : `[{fingerprint, origin (FILE\|DATABASE), recordedAt, recordedBy, current, questions[]}]` |
| `GET /api/admin/flashcards?courseId=` | `{courseId, served, cards[{id, flashcardId, source (ONLINE\|EXAM\|RECALL\|FILE\|TAKEAWAY), editable, front, back, explanation, frontFr, backFr, explanationFr}]}` (variantes françaises, `null` si absentes) : cartes saisies en ligne (modifiables) puis cartes servies du cours ; `served` faux = cours sans examen (aucune carte servie) |
| `POST /api/admin/flashcards` | Corps `{courseId, id?, front, back, explanation?, frontFr?, backFr?, explanationFr?}` (201) : carte servie sous l'identifiant `courseId:online-<id>` (id généré s'il est absent) ; recto et verso de 1 à 500 caractères, recto unique dans le cours |
| `PUT /api/admin/flashcards/{courseId}/{cardId}` | Corps `{front, back, explanation?, frontFr?, backFr?, explanationFr?}` (variantes françaises vides = absentes) |
| `DELETE /api/admin/flashcards/{courseId}/{cardId}` | 204 : la carte est retirée des révisions (états de révision gardés pendant `FLASHCARDS_RETIRED_RETENTION`) |

### Relecture experte en ligne

| Route | Effet |
|---|---|
| `GET /api/admin/reviews/items?courseId=` | Éléments que le registre de relecture ne confirme pas encore (`courseId` absent = tous les cours) : `{pending, confirmedOnline, items[{kind (tf\|link\|recall), courseId, questionId, sha256, prompt, answer, explanation, section, sectionTitle, confirmation {reviewer, confirmedAt}\|null, options, online}], onlineRecall}` ; par cours (ordre alphabétique) : liens, puis vrai/faux, puis questions de rappel SERVIES (banque en base ; `online` vrai si la version n'est pas celle du fichier livré, à reporter avec `adopt-recall` ; `onlineRecall` = leur nombre ; `answer` = libellé de la bonne réponse ou `true`/`false`, `options` = `id) label` des choix, `null` pour un vrai/faux) |
| `PUT /api/admin/reviews/items/{kind}/{courseId}/{questionId}` | Corps `{sha256, confirmed}` : confirme (au nom de l'administrateur connecté) ou retire la confirmation ; renvoie l'élément. 404 `Review item not found.`, 409 `This review item changed meanwhile, please reload it.` (empreinte périmée), 400 `Invalid exam question.` (`errors.sha256` absent) |
| `GET /api/admin/reviews/sheet` | `{fileName: "expert-confirmations.md", content}` : fiche Markdown cochée des confirmations de l'administrateur connecté, à passer à `course-review.py confirm --sheet` |

### Gestion des administrateurs

| Route | Effet |
|---|---|
| `GET /api/admin/admins` | `[{email, owner, grantedBy, grantedAt}]` : propriétaires (`ADMIN_EMAILS`, `owner` vrai) puis rôles accordés en ligne |
| `POST /api/admin/admins` | Corps `{email}` : accorde le rôle au compte (idempotent) ; 404 `No account with this email.` |
| `DELETE /api/admin/admins/{email}` | Retire le rôle accordé : 204 ; 409 `This administrator is set by ADMIN_EMAILS and cannot be removed here.` ou `You cannot remove your own administrator role.` ; 404 `This account is not an administrator.` |

Un rôle accordé ou retiré s'applique aussitôt sur l'instance qui l'a traité, sur les autres au plus après `ADMIN_ROLES_CACHE_TTL` (10 s).

### Adresse publique des liens des emails

| Route | Rôle |
|---|---|
| `GET /api/admin/public-url` | `{configured, configuredLocalOnly, stored, effective, effectiveLocalOnly}` : `configured` = `APP_PUBLIC_URL`, `stored` = `{url, setBy, setAt}` choisie en ligne ou `null`, `effective` = adresse des liens (`stored` sinon `configured`), `*LocalOnly` vrai si l'hôte est la machine locale |
| `PUT /api/admin/public-url` | Corps `{url}` : URL `http(s)://` absolue avec hôte, sans identifiants, requête ni fragment (un « / » final est ajouté) ; renvoie la même vue ; 400 `Invalid public address.` avec `errors.url` |
| `DELETE /api/admin/public-url` | Revient à `APP_PUBLIC_URL` ; renvoie la même vue |

## GET /api/courses/assets/{fichier}

Images utilisées dans le contenu des cours (ex. `/api/courses/assets/vector-addition.svg`). Publique (chargée par les balises `<img>`, pour lesquelles aucune authentification n'est demandée), mise en cache une heure. 404 si le fichier n'existe pas.

## GET /api/health

Endpoint de santé public, joignable à travers Nginx (ex. `https://recette.example/api/health`).

| Statut | Corps | Signification |
|---|---|---|
| 200 | `{ "status": "UP" }` | Backend démarré et MongoDB joignable |
| 503 | `{ "status": "DOWN" }` | Backend démarré mais une dépendance (MongoDB) ne répond pas |

Aucun détail interne n'est renvoyé. Utilisé par le contrôle de santé du conteneur `backend`.

## GET /actuator/health

Sonde de santé Spring Boot équivalente (même statut, même code HTTP), accessible uniquement à l'intérieur du réseau Docker (Nginx ne relaie que `/api/`).

## Service interne d'exécution Python (runner)

Service séparé (`runner-service`, port 8090), joignable SEULEMENT sur le réseau Docker interne `runner-api` : il
n'est ni relayé par Nginx ni publié. Toute route sauf `GET /api/health` exige l'en-tête `X-Runner-Token` (jeton
partagé avec le backend) : absent ou faux => 401 `{"status": "UNAUTHORIZED"}`.

### POST /api/runs

Corps : `{"code": "print('ok')"}` (au plus 20 000 caractères, sans octet nul). Exécute le programme dans un
conteneur neuf, supprimé à la fin.

- 200 : `{status, exitCode, stdout, stderr, stdoutTruncated, stderrTruncated, durationMs, message?}` ; `status` =
  `OK`, `SYNTAX_ERROR`, `RUNTIME_ERROR`, `TIMEOUT` (après 10 s, sans `exitCode`), `MEMORY_LIMIT`,
  `OUTPUT_TRUNCATED` (stdout ou stderr coupé à 64 Ko) ;
- 503 + `Retry-After: 1` : `status` `RUNNER_BUSY` (4 exécutions en cours depuis plus de 5 s) ;
- 503 : `status` `RUNNER_UNAVAILABLE` (proxy du socket ou moteur Docker injoignable, rien exécuté) ;
- 400 : `{status: "INVALID_CODE", message}`.

### GET /api/health

200 `{status: "UP", docker: "UP"|"UNAVAILABLE", authentication: "REQUIRED"|"MISSING_TOKEN"|"DISABLED", image,
running, maxConcurrent, preload}`.

`preload` = `{budgetMs, measured, lastMs, maxMs, p90Ms, overBudget, withinBudget}` : durée réelle du chargement des
bibliothèques tierces (pandas, scikit-learn...) relevée à chaque validation dans la ligne signée du harnais
(`libraryLoadMs`), comparée au budget `RUNNER_PRELOAD_ALLOWANCE` sur les 200 dernières mesures (`lastMs`, `maxMs`,
`p90Ms` null tant qu'aucune validation n'a chargé de bibliothèque ; `withinBudget` faux si le 90e centile dépasse le
budget, chaque dépassement est aussi journalisé en WARN).

