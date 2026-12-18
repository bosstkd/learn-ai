#!/usr/bin/env bash
# Contrôle de démarrage de la pile Docker, sur un poste de développement comme en CI (job « images ») :
#   1. validation des deux fichiers compose ;
#   2. construction et démarrage de docker-compose.yml (HTTPS, ports de test) jusqu'à l'état « healthy » ;
#   3. `nginx -t` dans le conteneur web (vraie validation de la configuration générée), puis contrôles HTTP
#      réels de scripts/smoke-checks.sh (même script que les tests locaux avec un vrai nginx) : autorité locale
#      téléchargeable et certificat accepté sans -k une fois installée, /api/health en HTTPS, aucun HSTS, page
#      d'accueil, redirection HTTP -> HTTPS (301 + Location), cookie CSRF Secure et refus d'un POST sans jeton ;
#   3a. (story #31) MongoDB démarré AVEC authentification (identifiants aléatoires injectés par MONGODB_USERNAME/
#       MONGODB_PASSWORD, jamais écrits) : accès anonyme refusé, backend sain (donc authentifié) ; donnée témoin
#       écrite, pile arrêtée (down SANS -v) puis redémarrée : la donnée est toujours là (volume mongo-data) ;
#   3a'. (story #156) bac à sable des exercices de code RÉELLEMENT lancé : scripts/sandbox-smoke-checks.sh (serveur
#       sous l'uid 1001, Landlock exigé en recette, travail déposé par le backend exécuté, file inaccessible au code
#       de l'apprenant), aussi pour la pile DevPilot (isolation signalée) ; SMOKE_SANDBOX=0 pour sauter ;
#   3a''. (story #248) moteur d'exécution Python : santé verte et print('ok') exécuté dans un conteneur jetable
#       (scripts/python-runner-smoke.sh, depuis le conteneur runner) ; santé seule sur la pile DevPilot (pas de
#       socket Docker) ; SMOKE_RUNNER=0 pour sauter ;
#   3c. (story #265) après CHAQUE « up --wait » (recette, recette redémarrée, DevPilot) : état réel des conteneurs
#       relu (scripts/compose-wait-check.py : tout service running, sain s'il a un contrôle de santé, image du moteur
#       d'exécution Python saine) et consigné dans SMOKE_WAIT_REPORT, vérifié en fin de script ; SMOKE_WAIT_CHECK=0
#       pour sauter ;
#   3b. image du service acme (profil compose « acme ») construite et certbot exécutable ;
#   4. (SMOKE_DEVPILOT=1, défaut) même chose pour docker-compose.devpilot.yml (HTTP, préfixe /test/learn-ai/,
#      aucun port publié : contrôles depuis le conteneur web) ;
#   5. arrêt et suppression des volumes de test (sauf SMOKE_KEEP=1), journaux affichés en cas d'échec.
#
# Usage : scripts/docker-smoke-test.sh
# Variables : SMOKE_HTTP_PORT (18080), SMOKE_HTTPS_PORT (18443), SMOKE_PROJECT (learn-ai-smoke),
#             SMOKE_DEVPILOT (1), SMOKE_KEEP (0), SMOKE_WAIT_TIMEOUT (300), MONGO_IMAGE (défaut du compose),
#             SMOKE_SANDBOX (1), SMOKE_SANDBOX_QUEUE (/var/lib/learnai-sandbox), SMOKE_SANDBOX_UID (1001),
#             SMOKE_SANDBOX_ISOLATION (landlock en recette, kernel si SANDBOX_RUNTIME=runsc ; la pile DevPilot
#             accepte « any »), SMOKE_SANDBOX_REPORT (story #161 : rapport JSON des passages réels du bac à sable,
#             défaut sandbox-smoke-report.jsonl, gardé par la CI avec le diagnostic de l'hôte),
#             SMOKE_WAIT_CHECK (1), SMOKE_WAIT_REPORT (story #265 : défaut compose-wait-report.jsonl, artefact CI).
# Prérequis : Docker avec le plugin compose v2, curl, python3. Code de sortie non nul au premier contrôle en échec.
# La CI conserve la sortie complète (artefact smoke-report-*) : trace de chaque exécution réelle.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
HTTP_PORT="${SMOKE_HTTP_PORT:-18080}"
HTTPS_PORT="${SMOKE_HTTPS_PORT:-18443}"
PROJECT="${SMOKE_PROJECT:-learn-ai-smoke}"
DEVPILOT="${SMOKE_DEVPILOT:-1}"
KEEP="${SMOKE_KEEP:-0}"
WAIT_TIMEOUT="${SMOKE_WAIT_TIMEOUT:-300}"
SANDBOX="${SMOKE_SANDBOX:-1}"
# Story #248 : service d'exécution Python (santé + print('ok') en recette, santé seule sur la pile DevPilot sans socket).
RUNNER="${SMOKE_RUNNER:-1}"
SANDBOX_REPORT="${SMOKE_SANDBOX_REPORT:-$ROOT/sandbox-smoke-report.jsonl}"
# Story #265 : état réel des services après chaque « docker compose up --wait ».
WAIT_CHECK="${SMOKE_WAIT_CHECK:-1}"
WAIT_REPORT="${SMOKE_WAIT_REPORT:-$ROOT/compose-wait-report.jsonl}"
WAIT_LABELS=()
# Story #161 : recette sous gVisor (SANDBOX_RUNTIME=runsc, CODE_SANDBOX_ISOLATION=kernel) => Landlock OU gVisor.
RECETTE_ISOLATION=landlock
[ "${SANDBOX_RUNTIME:-runc}" = "runsc" ] && RECETTE_ISOLATION=kernel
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

log "préflight : $(docker --version 2>&1 || echo 'docker absent') ; $(docker compose version 2>&1 || echo 'compose v2 absent')"
docker compose version >/dev/null 2>&1 || fail "Docker avec le plugin compose v2 est requis"
command -v curl >/dev/null 2>&1 || fail "curl est requis"
if [ "$WAIT_CHECK" = "1" ]; then : > "$WAIT_REPORT"; fi
if [ "$SANDBOX" = "1" ]; then
  # Story #161 : diagnostic de l'hôte (noyau, Landlock, seccomp, runtimes) consigné avec les passages réels.
  : > "$SANDBOX_REPORT"
  log "bac à sable : $(python3 "$ROOT/scripts/sandbox-host-check.py" --json 2>/dev/null | tee "${SANDBOX_REPORT%.jsonl}-host.json" || echo 'diagnostic impossible')"
fi

# Story #156 : bac à sable lancé pour de vrai (contrôles communs avec deploy-tests/sandbox-smoke.test.mjs).
sandbox_checks() { # sandbox_checks <projet> <fichier> <libellé> <isolation attendue>
  [ "$SANDBOX" = "1" ] || { log "bac à sable : contrôles sautés (SMOKE_SANDBOX=0)"; return 0; }
  SANDBOX_EXEC="docker compose -p $1 -f $ROOT/$2 exec -T sandbox" \
  BACKEND_EXEC="docker compose -p $1 -f $ROOT/$2 exec -T backend" \
  SANDBOX_QUEUE="${SMOKE_SANDBOX_QUEUE:-/var/lib/learnai-sandbox}" \
  SANDBOX_EXPECTED_UID="${SMOKE_SANDBOX_UID:-1001}" \
  SANDBOX_EXPECTED_ISOLATION="$4" SANDBOX_SMOKE_LABEL="$3" SANDBOX_SMOKE_REPORT="$SANDBOX_REPORT" \
    bash "$ROOT/scripts/sandbox-smoke-checks.sh" || fail "$3 : bac à sable (scripts/sandbox-smoke-checks.sh)"
}

# Story #248 : moteur d'exécution Python (contrôles communs avec deploy-tests/python-runner.test.mjs).
runner_checks() { # runner_checks <projet> <fichier> <libellé> <docker attendu 1|0>
  [ "$RUNNER" = "1" ] || { log "moteur d'exécution Python : contrôles sautés (SMOKE_RUNNER=0)"; return 0; }
  RUNNER_EXEC="docker compose -p $1 -f $ROOT/$2 exec -T runner" RUNNER_SMOKE_LABEL="$3" RUNNER_EXPECT_DOCKER="$4" \
    bash "$ROOT/scripts/python-runner-smoke.sh" || fail "$3 : moteur d'exécution Python (scripts/python-runner-smoke.sh)"
}

# Story #265 : ce que « up --wait » a réellement laissé (aucun service arrêté, image du moteur saine).
wait_check() { # wait_check <projet> <fichier> <libellé>
  [ "$WAIT_CHECK" = "1" ] || return 0
  WAIT_LABELS+=("$3")
  python3 "$ROOT/scripts/compose-wait-check.py" assess --project "$1" --file "$ROOT/$2" --label "$3" \
    --report "$WAIT_REPORT" || fail "$3 : services pas tous démarrés et sains après docker compose up --wait"
  log "OK  $3 : état réel après up --wait consigné ($WAIT_REPORT)"
}

up() { # up <projet> <fichier> <libellé>
  STARTED+=("$1|$2")
  log "construction et démarrage de $2 (projet $1)"
  compose "$1" "$2" up -d --build --wait --wait-timeout "$WAIT_TIMEOUT" || fail "$2 : démarrage (healthcheck) en échec"
  log "OK  $2 : tous les services sont healthy"
  wait_check "$1" "$2" "$3"
}

log "validation des fichiers compose"
compose "$PROJECT" docker-compose.yml config --quiet || fail "docker-compose.yml invalide"
compose "$PROJECT-devpilot" docker-compose.devpilot.yml config --quiet || fail "docker-compose.devpilot.yml invalide"
compose "$PROJECT" docker-compose.yml --profile acme config --quiet || fail "docker-compose.yml (profil acme) invalide"

# --- Recette : HTTPS ---------------------------------------------------------------------------------------
export HTTP_PORT HTTPS_PORT
# Story #31 : accès MongoDB authentifié, identifiants aléatoires propres à cette exécution (secrets injectés par
# l'environnement, comme en production via .env).
MONGODB_USERNAME="${SMOKE_MONGODB_USERNAME:-learnai-smoke}"
MONGODB_PASSWORD="$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
export MONGODB_USERNAME MONGODB_PASSWORD
up "$PROJECT" docker-compose.yml recette

# Shell MongoDB DANS le conteneur mongo (mongosh, ou mongo en 4.4) ; avec auth=1, identifiants lus dans les
# variables du conteneur (jamais sur la ligne de commande de l'hôte).
# shellcheck disable=SC2016
mongo_eval() { # mongo_eval <auth 0|1> <javascript>
  compose "$PROJECT" docker-compose.yml exec -T mongo sh -c 'c=$(command -v mongosh || command -v mongo)
    if [ "$1" = 1 ]; then
      exec "$c" --quiet -u "$MONGO_INITDB_ROOT_USERNAME" -p "$MONGO_INITDB_ROOT_PASSWORD" --authenticationDatabase admin learnai --eval "$2"
    else exec "$c" --quiet learnai --eval "$2"; fi' mongo-eval "$1" "$2"
}
mongo_eval 0 "try { db.users.countDocuments({}); print('smoke-auth: open') } catch (e) { print('smoke-auth: refused') }" \
  | grep -q 'smoke-auth: refused' || fail "recette : MongoDB accessible sans identifiants (authentification inactive)"
log "OK  recette : MongoDB exige les identifiants injectés (backend sain = authentifié)"
MARKER="smoke-$(date +%s)-$RANDOM"
mongo_eval 1 "db.smoke_persistence.replaceOne({_id: 'marker'}, {_id: 'marker', token: '$MARKER'}, {upsert: true}); print('smoke-persistence: written')" \
  | grep -q 'smoke-persistence: written' || fail "recette : écriture de la donnée témoin dans MongoDB"
log "redémarrage de la recette (down sans -v puis up) : les données doivent être conservées"
compose "$PROJECT" docker-compose.yml down || fail "recette : arrêt"
compose "$PROJECT" docker-compose.yml up -d --wait --wait-timeout "$WAIT_TIMEOUT" || fail "recette : redémarrage (healthcheck) en échec"
wait_check "$PROJECT" docker-compose.yml recette-restart
mongo_eval 1 "print('smoke-persistence: ' + (db.smoke_persistence.countDocuments({_id: 'marker', token: '$MARKER'}) === 1 ? 'found' : 'missing'))" \
  | grep -q 'smoke-persistence: found' || fail "recette : donnée MongoDB perdue après redémarrage (volume mongo-data)"
log "OK  recette : données MongoDB conservées après redémarrage (volume mongo-data)"
BASE="https://localhost:$HTTPS_PORT"

compose "$PROJECT" docker-compose.yml exec -T web nginx -t || fail "recette : nginx -t refuse la configuration générée"
log "OK  recette : nginx -t"

SMOKE_HTTPS_BASE="$BASE" SMOKE_HTTP_BASE="http://localhost:$HTTP_PORT" SMOKE_LABEL=recette \
  bash "$ROOT/scripts/smoke-checks.sh" || fail "recette : contrôles HTTP (scripts/smoke-checks.sh)"

sandbox_checks "$PROJECT" docker-compose.yml "recette sandbox" "${SMOKE_SANDBOX_ISOLATION:-$RECETTE_ISOLATION}"
runner_checks "$PROJECT" docker-compose.yml "recette runner" 1

# --- Service acme (profil) : image construite, certbot présent (aucune demande réelle de certificat) ---------
compose "$PROJECT" docker-compose.yml --profile acme build acme || fail "image acme : construction en échec"
compose "$PROJECT" docker-compose.yml --profile acme run --rm --no-deps --entrypoint certbot acme --version \
  || fail "image acme : certbot non exécutable"
log "OK  image acme (certbot)"

# --- Environnement de test DevPilot : HTTP, préfixe, aucun port publié -------------------------------------
if [ "$DEVPILOT" = "1" ]; then
  up "$PROJECT-devpilot" docker-compose.devpilot.yml devpilot
  web() { compose "$PROJECT-devpilot" docker-compose.devpilot.yml exec -T web "$@"; }
  web nginx -t || fail "devpilot : nginx -t refuse la configuration générée"
  log "OK  devpilot : nginx -t"
  web wget -qO- http://localhost:8080/api/health | grep -q '"UP"' || fail "devpilot : /api/health"
  log "OK  devpilot : /api/health (depuis le conteneur web)"
  web wget -qO- http://localhost:8080/ | grep -q '/test/learn-ai/assets/' \
    || fail "devpilot : l'interface n'est pas construite pour le préfixe /test/learn-ai/"
  log "OK  devpilot : interface servie sous le préfixe /test/learn-ai/"
  sandbox_checks "$PROJECT-devpilot" docker-compose.devpilot.yml "devpilot sandbox" "${SMOKE_SANDBOX_ISOLATION:-any}"
  runner_checks "$PROJECT-devpilot" docker-compose.devpilot.yml "devpilot runner" 0
fi

if [ "$WAIT_CHECK" = "1" ]; then
  expected="$(IFS=,; echo "${WAIT_LABELS[*]}")"
  # story #281 : relevés sur un VRAI moteur Docker (version du serveur, Compose, identifiant de chaque conteneur)
  python3 "$ROOT/scripts/compose-wait-check.py" check "$WAIT_REPORT" --expect "$expected" --require-real-engine \
    || fail "rapport docker compose up --wait incomplet ($WAIT_REPORT)"
fi

log "tous les contrôles de démarrage sont passés"
