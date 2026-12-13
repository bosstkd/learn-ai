#!/usr/bin/env bash
# Story #155 : construction Docker RÉELLE des images avec leurs tests (argument de build RUN_TESTS=true), puis preuve,
# dans le journal de construction, que chaque étape de tests a vraiment tourné :
#   backend : tests Java (prose-markdown + backend, MongoDB en mémoire), puis tests vrai MongoDB contre le mongod de
#             l'image MongoDB (étape real-mongo-tests-true : « real-mongo-tests: OK » + nombre de classes) ;
#   web     : TOUS les tests Vitest (contexte racine : les cours du backend sont là, aucun test sauté) ;
#   sandbox : tests de sécurité du bac à sable.
# Sans cache (--no-cache) : une étape de tests en cache ne prouverait rien. Rien n'est démarré ni poussé.
# Usage : scripts/image-tests-build.sh [--supported]
#   --supported            code 0 si Docker et « docker compose » sont utilisables ici, sinon 1 (raison sur stderr)
# Variables :
#   DOCKER                 commande docker (défaut docker ; tests : faux docker)
#   IMAGE_TESTS_COMPOSE    fichier compose (défaut docker-compose.devpilot.yml : mêmes Dockerfiles que la recette)
#   IMAGE_TESTS_SERVICES   services construits (défaut « backend web sandbox »)
#   IMAGE_TESTS_LOG        journal de construction (défaut .cache/image-tests/build.log, ignoré par git)
#   MONGO_IMAGE            serveur des tests vrai MongoDB (défaut scripts/mongo-image.sh : mongo:7 si AVX, sinon 4.4)
# Exécuté par la CI (job image-tests) et par devpilot-verify.sh si IMAGE_TESTS=1.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DOCKER="${DOCKER:-docker}"
COMPOSE_FILE="${IMAGE_TESTS_COMPOSE:-docker-compose.devpilot.yml}"
SERVICES="${IMAGE_TESTS_SERVICES:-backend web sandbox}"
LOG="${IMAGE_TESTS_LOG:-$ROOT/.cache/image-tests/build.log}"

log() { echo "image-tests: $*"; }
die() { log "$*" >&2; exit 1; }

supported() {
  if ! command -v "$DOCKER" >/dev/null 2>&1; then echo "docker introuvable" >&2; return 1; fi
  if ! "$DOCKER" info >/dev/null 2>&1; then echo "démon Docker inaccessible" >&2; return 1; fi
  if ! "$DOCKER" compose version >/dev/null 2>&1; then echo "« docker compose » indisponible" >&2; return 1; fi
}

if [ "${1:-}" = "--supported" ]; then
  supported
  exit $?
fi
[ $# -eq 0 ] || die "argument inconnu : $1 (usage : scripts/image-tests-build.sh [--supported])"
supported || die "Docker requis pour la construction réelle des images"

MONGO_IMAGE="$(MONGO_IMAGE="${MONGO_IMAGE:-}" bash "$ROOT/scripts/mongo-image.sh")"
export MONGO_IMAGE RUN_TESTS=true
mkdir -p "$(dirname "$LOG")"
log "RUN_TESTS=true $DOCKER compose -f $COMPOSE_FILE build --no-cache --progress=plain $SERVICES (MONGO_IMAGE=$MONGO_IMAGE)"
# shellcheck disable=SC2086 # liste de services
if ! (cd "$ROOT" && "$DOCKER" compose -f "$COMPOSE_FILE" build --no-cache --progress=plain $SERVICES) >"$LOG" 2>&1; then
  tail -n 80 "$LOG" >&2 || true
  die "construction échouée (journal complet : $LOG)"
fi

# Preuves attendues par service (messages écrits par les Dockerfiles et par scripts/real-mongo-tests.sh).
missing=()
expect() { # service motif description
  case " $SERVICES " in *" $1 "*) grep -qF -- "$2" "$LOG" || missing+=("$1 : $3") ;; esac
}
expect backend "RUN_TESTS=true : tests Java avant l'empaquetage" "tests Java"
expect backend "real-mongo-tests: OK" "tests vrai MongoDB réussis"
expect backend "classes de tests vrai MongoDB exécutées" "rapports des tests vrai MongoDB"
expect web "RUN_TESTS=true : tests Vitest avant le build" "tests Vitest"
expect sandbox "RUN_TESTS=true : tests du bac à sable" "tests du bac à sable"
if grep -qF "tests vrai MongoDB non exécutés" "$LOG"; then missing+=("backend : étape vrai MongoDB sautée"); fi
# Vitest : aucun test sauté dans l'image (les cours du backend font partie du contexte depuis la story #155).
if grep -qE "Tests +.*[0-9]+ skipped" "$LOG"; then missing+=("web : des tests Vitest ont été sautés"); fi
if [ ${#missing[@]} -gt 0 ]; then
  for m in "${missing[@]}"; do log "PREUVE MANQUANTE : $m" >&2; done
  die "construction réussie mais tests non prouvés (journal : $LOG)"
fi
log "OK : images construites, tests exécutés dans chaque image ($SERVICES ; journal : $LOG)"
