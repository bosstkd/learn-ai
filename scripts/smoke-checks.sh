#!/usr/bin/env bash
# Contrôles HTTP d'une pile web HTTPS démarrée (recette) : utilisés par scripts/docker-smoke-test.sh (pile Docker
# réelle, CI) ET par deploy-tests/real-nginx.test.mjs (vrai nginx local sans Docker, configuration générée par
# 40-learnai-site.sh, backend simulé) : le même script tourne donc pour de vrai à chaque vérification locale.
#   - autorité locale servie sur /learnai-local-ca.crt ; une fois « installée » (curl --cacert), le site est
#     accepté SANS -k (plus d'avertissement du navigateur) ;
#   - /api/health en HTTPS (200, UP), aucun en-tête HSTS avec l'autorité locale ;
#   - page d'accueil = interface (div#app) ;
#   - HTTP -> HTTPS : 301 + Location exacte ;
#   - cookie CSRF Secure + SameSite=Strict, POST sans jeton 403, avec jeton 401 (identifiants inconnus).
# Usage : SMOKE_HTTPS_BASE=https://localhost:18443 SMOKE_HTTP_BASE=http://localhost:18080 scripts/smoke-checks.sh
# SMOKE_LABEL : préfixe des messages (défaut « recette »). Code de sortie non nul au premier contrôle en échec.
set -euo pipefail

BASE="${SMOKE_HTTPS_BASE:?SMOKE_HTTPS_BASE requis (ex. https://localhost:18443)}"
HTTP_BASE="${SMOKE_HTTP_BASE:?SMOKE_HTTP_BASE requis (ex. http://localhost:18080)}"
LABEL="${SMOKE_LABEL:-recette}"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

log() { echo "[smoke] $*"; }
fail() { echo "[smoke] ÉCHEC : $LABEL : $*" >&2; exit 1; }

# request <méthode> <url> [options curl...] : code HTTP sur la sortie, corps dans $WORK/body, en-têtes dans
# $WORK/headers. -k : certificat non vérifié (sauf si l'appelant passe --cacert, voir verified_request).
request() {
  local method="$1" url="$2"
  shift 2
  curl -sk -X "$method" -o "$WORK/body" -D "$WORK/headers" -w '%{http_code}' "$@" "$url" || true
}

# Requête dont le certificat EST vérifié (aucun -k) avec l'autorité donnée : équivalent d'un navigateur qui
# l'a installée.
verified_request() { # verified_request <autorité> <url>
  curl -s --cacert "$1" -o "$WORK/body" -D "$WORK/headers" -w '%{http_code}' "$2" || true
}

expect_status() { # expect_status <attendu> <obtenu> <description>
  [ "$2" = "$1" ] || fail "$3 : HTTP $2 au lieu de $1"
  log "OK  $3 (HTTP $2)"
}

header_value() { # header_value <nom> : valeur du premier en-tête de réponse de ce nom
  grep -i "^$1:" "$WORK/headers" | head -n 1 | cut -d' ' -f2- | tr -d '\r' || true
}

status="$(request GET "$BASE/learnai-local-ca.crt")"
expect_status 200 "$status" "autorité locale téléchargeable"
grep -q 'BEGIN CERTIFICATE' "$WORK/body" || fail "/learnai-local-ca.crt n'est pas un certificat PEM"
cp "$WORK/body" "$WORK/local-ca.crt"
status="$(verified_request "$WORK/local-ca.crt" "$BASE/api/health")"
expect_status 200 "$status" "certificat du site accepté sans -k une fois l'autorité locale installée"

status="$(request GET "$BASE/api/health")"
expect_status 200 "$status" "HTTPS /api/health"
grep -q '"UP"' "$WORK/body" || fail "/api/health ne renvoie pas {status: UP}"
[ -z "$(header_value Strict-Transport-Security)" ] || fail "HSTS envoyé avec le certificat de l'autorité locale"
log "OK  aucun en-tête HSTS avec le certificat de l'autorité locale"

status="$(request GET "$BASE/")"
expect_status 200 "$status" "HTTPS page d'accueil"
grep -q 'id="app"' "$WORK/body" || fail "la page d'accueil n'est pas l'interface (div#app absente)"

status="$(request GET "$HTTP_BASE/roadmap?x=1")"
expect_status 301 "$status" "HTTP -> HTTPS"
location="$(header_value Location)"
[ "$location" = "$BASE/roadmap?x=1" ] || fail "redirection vers « $location » au lieu de $BASE/roadmap?x=1"
log "OK  Location: $location"

status="$(request GET "$BASE/api/auth/csrf")"
expect_status 200 "$status" "jeton CSRF"
csrf_cookie="$(grep -i '^Set-Cookie: XSRF-TOKEN=' "$WORK/headers" | head -n 1 | cut -d' ' -f2- | tr -d '\r' || true)"
[ -n "$csrf_cookie" ] || fail "cookie XSRF-TOKEN absent"
echo "$csrf_cookie" | grep -qi 'Secure' || fail "cookie XSRF-TOKEN sans Secure derrière HTTPS : $csrf_cookie"
echo "$csrf_cookie" | grep -qi 'SameSite=Strict' || fail "cookie XSRF-TOKEN sans SameSite=Strict"
token="$(echo "$csrf_cookie" | sed -e 's/^XSRF-TOKEN=//' -e 's/;.*//')"
log "OK  cookie XSRF-TOKEN Secure, SameSite=Strict"

body='{"email":"smoke@example.com","password":"smoke-password-1"}'
status="$(request POST "$BASE/api/auth/login" -H 'Content-Type: application/json' -d "$body")"
expect_status 403 "$status" "POST sans jeton CSRF refusé"
status="$(request POST "$BASE/api/auth/login" -H 'Content-Type: application/json' -H "X-XSRF-TOKEN: $token" \
  -b "XSRF-TOKEN=$token" -d "$body")"
expect_status 401 "$status" "POST avec jeton CSRF relayé par Nginx (identifiants inconnus)"

log "OK  $LABEL : contrôles HTTP passés"
