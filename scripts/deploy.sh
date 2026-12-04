#!/usr/bin/env bash
# Déploiement (recette) : docker compose up -d --build avec l'image MongoDB adaptée au processeur
# (scripts/mongo-image.sh : mongo:7 si AVX, sinon mongo:4.4). Refuse de passer directement un volume de
# données 4.4 en 7 (MongoDB l'interdit) : lancer d'abord scripts/mongo-upgrade.sh --yes.
#   COMPOSE_FILE (défaut docker-compose.yml), arguments supplémentaires transmis à « docker compose up ».
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
DOCKER="${DOCKER:-docker}"
IMAGE="$(sh "$ROOT/scripts/mongo-image.sh")"

# Version des données actuelles : image du conteneur mongo existant (absent = première installation).
current=""
id="$("$DOCKER" compose ps -a -q mongo 2>/dev/null | head -n 1 || true)"
if [ -n "$id" ]; then
  current="$("$DOCKER" inspect --format '{{.Config.Image}}' "$id" 2>/dev/null || true)"
fi
major() { printf '%s' "$1" | sed -E 's/^.*:([0-9]+).*$/\1/;t;s/.*//'; }
if [ -n "$current" ] && [ "$(major "$current")" = "4" ] && [ "$(major "$IMAGE")" = "7" ]; then
  echo "deploy: les données sont en MongoDB 4.4 ($current) et ce processeur permet $IMAGE." >&2
  echo "deploy: faire une sauvegarde, puis scripts/mongo-upgrade.sh --yes (4.4 -> 5.0 -> 6.0 -> 7.0)," >&2
  echo "deploy: ou rester en 4.4 : MONGO_IMAGE=mongo:4.4 $0" >&2
  exit 2
fi
echo "deploy: image MongoDB $IMAGE"
MONGO_IMAGE="$IMAGE" exec "$DOCKER" compose up -d --build "$@"
