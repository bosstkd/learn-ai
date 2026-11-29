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

## GET /api/auth/me

Renvoie l'utilisateur correspondant au jeton.

En-tête requis : `Authorization: Bearer <jwt>`.

| Code | Cas | Corps |
|---|---|---|
| 200 | Jeton valide | `{ "id": "...", "email": "ada@example.com" }` |
| 401 | Jeton absent, invalide ou expiré | vide |

## GET /actuator/health

Sonde de santé publique : `{ "status": "UP" }`.
