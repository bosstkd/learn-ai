#!/usr/bin/env bash
# Contrôle de démarrage de la pile Docker, sur un poste de développement comme en CI (job « images ») :
#   1. validation des deux fichiers compose ;
#   2. construction et démarrage de docker-compose.yml (HTTPS, ports de test) jusqu'à l'état « healthy » ;
#   3. `nginx -t` dans le conteneur web (vraie validation de la configuration générée), puis contrôles HTTP
#      réels : /api/health en HTTPS, aucun HSTS avec le certificat autosigné, page d'accueil, redirection
#      HTTP -> HTTPS (301 + Location), cookie CSRF Secure et refus d'un POST sans jeton ;
#   3b. image du service acme (profil compose « acme ») construite et certbot exécutable ;
#   4. (SMOKE_DEVPILOT=1, défaut) même chose pour docker-compose.devpilot.yml (HTTP, préfixe /test/learn-ai/,
#      aucun port publié : contrôles depuis le conteneur web) ;
#   5. arrêt et suppression des volumes de test (sauf SMOKE_KEEP=1), journaux affichés en cas d'échec.
#
# Usage : scripts/docker-smoke-test.sh
# Variables : SMOKE_HTTP_PORT (18080), SMOKE_HTTPS_PORT (18443), SMOKE_PROJECT (learn-ai-smoke),
#             SMOKE_DEVPILOT (1), SMOKE_KEEP (0), SMOKE_WAIT_TIMEOUT (300), MONGO_IMAGE (défaut du compose).
# Prérequis : Docker avec le plugin compose v2, curl. Code de sortie non nul au premier contrôle en échec.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
HTTP_PORT="${SMOKE_HTTP_PORT:-18080}"
HTTPS_PORT="${SMOKE_HTTPS_PORT:-18443}"
PROJECT="${SMOKE_PROJECT:-learn-ai-smoke}"
DEVPILOT="${SMOKE_DEVPILOT:-1}"
KEEP="${SMOKE_KEEP:-0}"
WAIT_TIMEOUT="${SMOKE_WAIT_TIMEOUT:-300}"
WORK="$(mktemp -d)"
STARTED=()
FAILED=0

log() { echo "[smoke] $*"; }
fail() { echo "[smoke] ÉCHEC : $*" >&2; FAILED=1; exit 1; }

compose() { # compose <projet> <fichier> <arguments...>
  local project="$1" file="$2"
  shift 2
  docker compose -p "$project" -f "$ROOT/$file" "$@"
}

cleanup() {
  local status=$?
  if [ "$status" -ne 0 ] || [ "$FAILED" -ne 0 ]; then
    for entry in "${STARTED[@]+"${STARTED[@]}"}"; do
      log "journaux de ${entry%%|*} :"
      compose "${entry%%|*}" "${entry#*|}" logs --no-color --tail 200 || true
    done
  fi
  if [ "$KEEP" != "1" ]; then
    for entry in "${STARTED[@]+"${STARTED[@]}"}"; do
      compose "${entry%%|*}" "${entry#*|}" down -v --remove-orphans >/dev/null 2>&1 || true
    done
  fi
  rm -rf "$WORK"
  exit "$status"
}
trap cleanup EXIT

# request <méthode> <url> [en-têtes curl...] : code HTTP sur la sortie, corps dans $WORK/body,
# en-têtes de réponse dans $WORK/headers.
request() {
  local method="$1" url="$2"
  shift 2
  curl -sk -X "$method" -o "$WORK/body" -D "$WORK/headers" -w '%{http_code}' "$@" "$url" || true
}

expect_status() { # expect_status <attendu> <obtenu> <description>
  [ "$2" = "$1" ] || fail "$3 : HTTP $2 au lieu de $1"
  log "OK  $3 (HTTP $2)"
}

header_value() { # header_value <nom> : valeur du premier en-tête de réponse de ce nom
  grep -i "^$1:" "$WORK/headers" | head -n 1 | cut -d' ' -f2- | tr -d '\r'
}

up() { # up <projet> <fichier>
  STARTED+=("$1|$2")
  log "construction et démarrage de $2 (projet $1)"
  compose "$1" "$2" up -d --build --wait --wait-timeout "$WAIT_TIMEOUT" || fail "$2 : démarrage (healthcheck) en échec"
  log "OK  $2 : tous les services sont healthy"
}

log "validation des fichiers compose"
compose "$PROJECT" docker-compose.yml config --quiet || fail "docker-compose.yml invalide"
compose "$PROJECT-devpilot" docker-compose.devpilot.yml config --quiet || fail "docker-compose.devpilot.yml invalide"
compose "$PROJECT" docker-compose.yml --profile acme config --quiet || fail "docker-compose.yml (profil acme) invalide"

# --- Recette : HTTPS ---------------------------------------------------------------------------------------
export HTTP_PORT HTTPS_PORT
up "$PROJECT" docker-compose.yml
BASE="https://localhost:$HTTPS_PORT"

compose "$PROJECT" docker-compose.yml exec -T web nginx -t || fail "recette : nginx -t refuse la configuration générée"
log "OK  recette : nginx -t"

status="$(request GET "$BASE/api/health")"
expect_status 200 "$status" "HTTPS /api/health"
grep -q '"UP"' "$WORK/body" || fail "/api/health ne renvoie pas {status: UP}"
[ -z "$(header_value Strict-Transport-Security)" ] || fail "HSTS envoyé avec le certificat autosigné"
log "OK  aucun en-tête HSTS avec le certificat autosigné"

status="$(request GET "$BASE/")"
expect_status 200 "$status" "HTTPS page d'accueil"
grep -q 'id="app"' "$WORK/body" || fail "la page d'accueil n'est pas l'interface (div#app absente)"

status="$(request GET "http://localhost:$HTTP_PORT/roadmap?x=1")"
expect_status 301 "$status" "HTTP -> HTTPS"
location="$(header_value Location)"
[ "$location" = "https://localhost:$HTTPS_PORT/roadmap?x=1" ] \
  || fail "redirection vers « $location » au lieu de https://localhost:$HTTPS_PORT/roadmap?x=1"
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

# --- Service acme (profil) : image construite, certbot présent (aucune demande réelle de certificat) ---------
compose "$PROJECT" docker-compose.yml --profile acme build acme || fail "image acme : construction en échec"
compose "$PROJECT" docker-compose.yml --profile acme run --rm --no-deps --entrypoint certbot acme --version \
  || fail "image acme : certbot non exécutable"
log "OK  image acme (certbot)"

# --- Environnement de test DevPilot : HTTP, préfixe, aucun port publié -------------------------------------
if [ "$DEVPILOT" = "1" ]; then
  up "$PROJECT-devpilot" docker-compose.devpilot.yml
  web() { compose "$PROJECT-devpilot" docker-compose.devpilot.yml exec -T web "$@"; }
  web nginx -t || fail "devpilot : nginx -t refuse la configuration générée"
  log "OK  devpilot : nginx -t"
  web wget -qO- http://localhost:8080/api/health | grep -q '"UP"' || fail "devpilot : /api/health"
  log "OK  devpilot : /api/health (depuis le conteneur web)"
  web wget -qO- http://localhost:8080/ | grep -q '/test/learn-ai/assets/' \
    || fail "devpilot : l'interface n'est pas construite pour le préfixe /test/learn-ai/"
  log "OK  devpilot : interface servie sous le préfixe /test/learn-ai/"
fi

log "tous les contrôles de démarrage sont passés"
