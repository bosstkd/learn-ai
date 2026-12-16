#!/usr/bin/env bash
# Story #248 : contrôle du service d'exécution Python DÉPLOYÉ : santé verte puis exécution réelle de « print('ok') ».
# Exécuté DANS le conteneur runner (seul moyen de le joindre : réseau interne, aucun port publié) :
#   RUNNER_EXEC="docker compose -p <projet> -f docker-compose.yml exec -T runner" scripts/python-runner-smoke.sh
# Variables : RUNNER_EXEC (préfixe ; vide = en local, tests), RUNNER_HOST (127.0.0.1), RUNNER_PORT (8090),
#   RUNNER_EXPECT_DOCKER (1 : la santé doit dire docker UP et print('ok') doit réussir ; 0 : santé seule, pile
#   sans socket Docker comme l'environnement DevPilot), RUNNER_SMOKE_LABEL (libellé des messages).
# Story #254 : RUNNER_EXPECT_AUTH (1 par défaut) : la santé doit dire authentication REQUIRED et une exécution SANS
#   jeton doit être refusée (401) ; l'exécution réelle porte le jeton lu DANS le conteneur, fichier RUNNER_TOKEN_FILE
#   (défaut /run/learnai-runner-secret/token, volume runner-secret écrit par le backend).
set -euo pipefail
EXEC="${RUNNER_EXEC:-}"
HOST="${RUNNER_HOST:-127.0.0.1}"
PORT="${RUNNER_PORT:-8090}"
EXPECT_DOCKER="${RUNNER_EXPECT_DOCKER:-1}"
LABEL="${RUNNER_SMOKE_LABEL:-runner}"
EXPECT_AUTH="${RUNNER_EXPECT_AUTH:-1}"
TOKEN_FILE="${RUNNER_TOKEN_FILE:-/run/learnai-runner-secret/token}"

log() { echo "[runner-smoke] $LABEL : $*"; }
fail() { echo "[runner-smoke] ÉCHEC $LABEL : $*" >&2; exit 1; }

# Requête HTTP/1.0 en bash pur (/dev/tcp) : l'image du service n'a ni curl ni wget.
SNIPPET='exec 3<>"/dev/tcp/$0/$1" || exit 9
auth=""
if [ -n "$5" ] && [ -r "$5" ]; then auth="X-Runner-Token: $(tr -d "[:space:]" < "$5")\r\n"; fi
if [ -n "$3" ]; then
  printf "%s %s HTTP/1.0\r\nHost: runner\r\n${auth}Content-Type: application/json\r\nContent-Length: %s\r\n\r\n%s" "$2" "$4" "${#3}" "$3" >&3
else
  printf "%s %s HTTP/1.0\r\nHost: runner\r\n\r\n" "$2" "$4" >&3
fi
cat <&3'

request() { # request <méthode> <chemin> [corps JSON] [fichier du jeton]
  local method="$1" path="$2" body="${3:-}" token="${4:-}"
  # shellcheck disable=SC2086
  $EXEC bash -c "$SNIPPET" "$HOST" "$PORT" "$method" "$body" "$path" "$token"
}

health="$(request GET /api/health)" || fail "service injoignable"
printf '%s' "$health" | head -n 1 | grep -q ' 200 ' || fail "santé : $(printf '%s' "$health" | head -n 1)"
printf '%s' "$health" | grep -q '"status":"UP"' || fail "santé : statut différent de UP"
log "OK  santé verte ($(printf '%s' "$health" | tail -n 1))"
if [ "$EXPECT_AUTH" = "1" ]; then
  printf '%s' "$health" | grep -q '"authentication":"REQUIRED"' \
    || fail "santé : le jeton partagé avec le backend est absent (volume runner-secret, RUNNER_API_TOKEN_FILE)"
  anonymous="$(request POST /api/runs '{"code":"print(1)"}')" || fail "exécution sans jeton : service injoignable"
  printf '%s' "$anonymous" | head -n 1 | grep -q ' 401 ' \
    || fail "une exécution SANS jeton n'est pas refusée : $(printf '%s' "$anonymous" | head -n 1)"
  log "OK  exécution sans jeton refusée (401)"
fi
if [ "$EXPECT_DOCKER" != "1" ]; then
  log "exécution réelle non exigée (RUNNER_EXPECT_DOCKER=0 : pile sans socket Docker)"
  exit 0
fi
printf '%s' "$health" | grep -q '"docker":"UP"' || fail "santé : proxy du socket Docker ou moteur injoignable"
log "OK  proxy du socket Docker et moteur joignables"
run="$(request POST /api/runs '{"code":"print('"'"'ok'"'"')"}' "$TOKEN_FILE")" || fail "exécution : service injoignable"
printf '%s' "$run" | head -n 1 | grep -q ' 200 ' || fail "exécution : $(printf '%s' "$run" | head -n 1)"
printf '%s' "$run" | grep -q '"status":"OK"' || fail "exécution de print('ok') : $(printf '%s' "$run" | tail -n 1)"
printf '%s' "$run" | grep -q '"stdout":"ok\\n"' || fail "exécution de print('ok') : sortie inattendue"
log "OK  print('ok') exécuté dans un conteneur jetable"
