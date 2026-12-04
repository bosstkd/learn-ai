#!/usr/bin/env bash
# Déploiement (recette) : docker compose up -d --build avec l'image MongoDB adaptée au processeur
# (scripts/mongo-image.sh : mongo:7 si AVX, sinon mongo:4.4). Refuse de passer directement un volume de
# données 4.4 en 7 (MongoDB l'interdit) : lancer d'abord scripts/mongo-upgrade.sh --yes, ou en une commande :
#   scripts/deploy.sh --upgrade-mongo : sauvegarde (mongodump --archive dans BACKUP_DIR, défaut backups/, vérifiée
#   non vide), montée 4.4 -> 5.0 -> 6.0 -> 7.0 (scripts/mongo-upgrade.sh --yes), puis démarrage en mongo:7.
#   Sans effet si les données sont déjà en 7 ou si le processeur n'a pas d'AVX (reste en 4.4) : on peut donc
#   toujours déployer avec cette option ; changer de machine (AVX) suffit alors à passer la recette en mongo:7.
#   scripts/deploy.sh --public : diffusion PUBLIQUE. Refuse de déployer (code 3, rien n'est démarré) tant que
#   chaque cours n'a pas, dans sa version actuelle, une relecture HUMAINE complète inscrite au registre
#   (python3 scripts/course-review.py check --require-human ; COURSE_REVIEW_CHECK remplace la commande, tests),
#   puis démarre le backend avec CONTENT_REQUIRE_HUMAN_REVIEW=true (il refuserait lui aussi un cours non relu).
#   Les deux options se combinent, dans n'importe quel ordre.
#   COMPOSE_FILE (défaut docker-compose.yml), arguments supplémentaires transmis à « docker compose up ».
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
DOCKER="${DOCKER:-docker}"
UPGRADE=0
PUBLIC=0
while [ $# -gt 0 ]; do
  case "$1" in
    --upgrade-mongo) UPGRADE=1; shift ;;
    --public) PUBLIC=1; shift ;;
    *) break ;;
  esac
done

if [ "$PUBLIC" = "1" ]; then
  echo "deploy: diffusion publique : contrôle de la relecture humaine de chaque cours"
  if ! ${COURSE_REVIEW_CHECK:-python3 "$ROOT/scripts/course-review.py" check --require-human}; then
    echo "deploy: diffusion publique refusée : au moins un cours n'a pas de relecture HUMAINE complète de sa" >&2
    echo "deploy: version actuelle. Un expert doit le relire (python3 scripts/course-review.py sheet --pending)" >&2
    echo "deploy: puis l'inscrire (record --kind human --sheet <fiche cochée>). Rien n'a été démarré." >&2
    exit 3
  fi
  export CONTENT_REQUIRE_HUMAN_REVIEW=true
fi
IMAGE="$(sh "$ROOT/scripts/mongo-image.sh")"

# Version des données actuelles : image du conteneur mongo existant (absent = première installation).
current=""
id="$("$DOCKER" compose ps -a -q mongo 2>/dev/null | head -n 1 || true)"
if [ -n "$id" ]; then
  current="$("$DOCKER" inspect --format '{{.Config.Image}}' "$id" 2>/dev/null || true)"
fi
major() { printf '%s' "$1" | sed -E 's/^.*:([0-9]+).*$/\1/;t;s/.*//'; }
if [ -n "$current" ] && [ "$(major "$current")" = "4" ] && [ "$(major "$IMAGE")" = "7" ]; then
  if [ "$UPGRADE" != "1" ]; then
    echo "deploy: les données sont en MongoDB 4.4 ($current) et ce processeur permet $IMAGE." >&2
    echo "deploy: relancer avec --upgrade-mongo (sauvegarde puis montée 4.4 -> 5.0 -> 6.0 -> 7.0 automatiques)," >&2
    echo "deploy: ou faire une sauvegarde puis scripts/mongo-upgrade.sh --yes," >&2
    echo "deploy: ou rester en 4.4 : MONGO_IMAGE=mongo:4.4 $0" >&2
    exit 2
  fi
  BACKUP_DIR="${BACKUP_DIR:-$ROOT/backups}"
  mkdir -p "$BACKUP_DIR"
  chmod 700 "$BACKUP_DIR" 2>/dev/null || true
  archive="$BACKUP_DIR/learnai-before-mongo7-$(date +%Y%m%d-%H%M%S).archive"
  echo "deploy: sauvegarde des données 4.4 dans $archive"
  MONGO_IMAGE="$current" "$DOCKER" compose up -d mongo
  saved=""
  for _ in $(seq 1 "${DEPLOY_BACKUP_TRIES:-30}"); do
    if "$DOCKER" compose exec -T mongo mongodump --db "${MONGODB_DATABASE:-learnai}" --archive > "$archive" 2>/dev/null \
        && [ -s "$archive" ]; then
      saved=1; break
    fi
    sleep 1
  done
  if [ -z "$saved" ]; then
    rm -f "$archive"
    echo "deploy: sauvegarde impossible (mongodump) : montée de version annulée, rien n'a été modifié." >&2
    exit 1
  fi
  chmod 600 "$archive" 2>/dev/null || true
  echo "deploy: montée de version des données (scripts/mongo-upgrade.sh --yes)"
  DOCKER="$DOCKER" bash "$ROOT/scripts/mongo-upgrade.sh" --yes
fi
echo "deploy: image MongoDB $IMAGE"
MONGO_IMAGE="$IMAGE" exec "$DOCKER" compose up -d --build "$@"
