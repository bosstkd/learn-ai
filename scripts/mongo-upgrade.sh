#!/usr/bin/env bash
# Montée de version des données MongoDB 4.4 -> 7.0 (une version majeure à la fois, comme l'exige MongoDB :
# 5.0 puis 6.0 puis 7.0, featureCompatibilityVersion relevée à chaque étape). Exige un processeur AVX.
# Usage : scripts/mongo-upgrade.sh --yes   (après une sauvegarde : voir docs/02-installation.md)
#   MONGO_VOLUME  volume de données (défaut <projet compose>_mongo-data)
#   COMPOSE_PROJECT_NAME  projet compose (défaut : nom du dossier)
# Ensuite : scripts/deploy.sh (choisit mongo:7).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
DOCKER="${DOCKER:-docker}"
PROJECT="${COMPOSE_PROJECT_NAME:-$(basename "$ROOT" | tr '[:upper:]' '[:lower:]' | tr -cd 'a-z0-9_-')}"
VOLUME="${MONGO_VOLUME:-${PROJECT}_mongo-data}"
NAME="learnai-mongo-upgrade"
WAIT_TRIES="${MONGO_UPGRADE_WAIT_TRIES:-60}"

die() { echo "mongo-upgrade: $*" >&2; exit 1; }
[ "${1:-}" = "--yes" ] || die "faire d'abord une sauvegarde, puis relancer avec --yes"
grep -qw avx "${CPUINFO:-/proc/cpuinfo}" 2>/dev/null || die "processeur sans AVX : MongoDB >= 5 ne peut pas démarrer ici (rester en mongo:4.4)"
"$DOCKER" volume inspect "$VOLUME" >/dev/null 2>&1 || die "volume $VOLUME introuvable (MONGO_VOLUME)"

cleanup() { "$DOCKER" rm -f "$NAME" >/dev/null 2>&1 || true; }
trap cleanup EXIT

echo "mongo-upgrade: arrêt de la pile ($PROJECT)"
"$DOCKER" compose stop web backend mongo

for version in 5.0 6.0 7.0; do
  echo "mongo-upgrade: démarrage de mongo:$version sur $VOLUME"
  cleanup
  "$DOCKER" run -d --name "$NAME" -v "$VOLUME:/data/db" "mongo:$version" >/dev/null
  ready=""
  for _ in $(seq 1 "$WAIT_TRIES"); do
    if "$DOCKER" exec "$NAME" mongosh --quiet --eval 'db.adminCommand({ping: 1}).ok' 2>/dev/null | grep -q 1; then
      ready=1; break
    fi
    sleep 1
  done
  [ -n "$ready" ] || { "$DOCKER" logs "$NAME" >&2 || true; die "mongo:$version ne démarre pas sur ces données"; }
  if [ "$version" = "7.0" ]; then
    command="db.adminCommand({setFeatureCompatibilityVersion: '$version', confirm: true}).ok"
  else
    command="db.adminCommand({setFeatureCompatibilityVersion: '$version'}).ok"
  fi
  "$DOCKER" exec "$NAME" mongosh --quiet --eval "$command" | grep -q 1 \
    || die "featureCompatibilityVersion $version refusée"
  echo "mongo-upgrade: featureCompatibilityVersion = $version"
  "$DOCKER" stop "$NAME" >/dev/null
done
echo "mongo-upgrade: données en MongoDB 7.0 ; lancer scripts/deploy.sh (ou MONGO_IMAGE=mongo:7 docker compose up -d)"
