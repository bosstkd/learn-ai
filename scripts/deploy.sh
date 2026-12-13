#!/usr/bin/env bash
# Déploiement (recette) : docker compose up -d --build avec l'image MongoDB adaptée au processeur
# (scripts/mongo-image.sh : mongo:7 si AVX, sinon mongo:4.4). Données en 4.4 sur une machine AVX : bascule
# AUTOMATIQUE (story #104, aucune option à ne pas oublier) : sauvegarde (mongodump --archive dans BACKUP_DIR, défaut
# backups/, vérifiée non vide), montée 4.4 -> 5.0 -> 6.0 -> 7.0 (scripts/mongo-upgrade.sh --yes, contrôle d'intégrité
# compris), puis démarrage en mongo:7. Sans effet si les données sont déjà en 7 ou si le processeur n'a pas d'AVX
# (reste en 4.4, rappel affiché) : la recette passe en mongo:7 au premier déploiement sur une machine AVX.
#   --upgrade-mongo : accepté (comportement par défaut). --no-upgrade-mongo (ou MONGO_AUTO_UPGRADE=0) : refuse le
#   saut 4.4 -> 7 (code 2) au lieu de monter la version.
#   scripts/deploy.sh --public : diffusion PUBLIQUE. Refuse de déployer (code 3, rien n'est démarré) tant que
#   chaque cours n'a pas, dans sa version actuelle, une relecture HUMAINE complète inscrite au registre
#   (python3 scripts/course-review.py check --require-human ; COURSE_REVIEW_CHECK remplace la commande, tests),
#   puis (story #141) chaque UNITÉ de traduction française livrée a, dans sa version actuelle, une relecture HUMAINE
#   complète (python3 scripts/translation-review.py check --require-human ; TRANSLATION_REVIEW_CHECK remplace la
#   commande, tests) : sinon code 3, rien n'est démarré ;
#   puis démarre le backend avec CONTENT_REQUIRE_HUMAN_REVIEW=true (il refuserait lui aussi un cours non relu).
#   Les deux options se combinent, dans n'importe quel ordre.
#   Story #111 : déploiement de RECETTE (sans --public) : vérifie que le compte de recette est déclaré
#   (ACCEPTANCE_ACCOUNT_EMAIL + ACCEPTANCE_ACCOUNT_PASSWORD ou _PASSWORD_FILE, dans l'environnement ou dans ENV_FILE,
#   défaut .env) : sinon ATTENTION (la recette de livraison ne pourra pas se connecter) ; avec
#   --require-acceptance-account, refus (code 4, rien n'est démarré).
#   Story #46 : AVANT toute commande Docker, les tests Java et Vitest doivent passer (scripts/pre-build-tests.sh ;
#   PRE_BUILD_TESTS remplace la commande, tests) : sinon code 5, aucune image construite, rien n'est démarré.
#   --skip-tests (ou DEPLOY_SKIP_TESTS=1) : tests déjà passés ailleurs (CI) ; ATTENTION affichée.
#   Story #153 : machine de déploiement SANS Java 17, Maven ou Node.js 22 : les mêmes tests tournent DANS la
#   construction des images (argument de build RUN_TESTS=true des Dockerfiles, « docker compose build » d'abord :
#   échec => code 5, aucune image, rien n'est démarré). DEPLOY_TESTS=auto (défaut : hôte si les outils y sont, sinon
#   images) | host (--tests-on-host : outils exigés) | images (--tests-in-images). PRE_BUILD_TESTS (tests) => hôte.
#   Story #161 : avant toute action sur la pile, le bac à sable des exercices de code doit pouvoir démarrer isolé
#   comme demandé (CODE_SANDBOX_ISOLATION, défaut required = Landlock ; kernel = Landlock ou gVisor avec
#   SANDBOX_RUNTIME=runsc) : scripts/sandbox-host-check.py --probe (noyau, modules de sécurité, profil seccomp,
#   runtimes, puis ESSAI RÉEL dans le conteneur sandbox) ; refus => code 6, rien n'est démarré (sinon il s'arrêterait
#   et les exercices répondraient 503). SANDBOX_HOST_CHECK remplace la commande (tests) ; DEPLOY_SANDBOX_CHECK=0 saute
#   le contrôle (ATTENTION affichée).
#   COMPOSE_FILE (défaut docker-compose.yml), arguments supplémentaires transmis à « docker compose up ».
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
DOCKER="${DOCKER:-docker}"
UPGRADE="${MONGO_AUTO_UPGRADE:-1}"
PUBLIC=0
REQUIRE_ACCEPTANCE=0
SKIP_TESTS="${DEPLOY_SKIP_TESTS:-0}"
TESTS_MODE="${DEPLOY_TESTS:-auto}"
ENV_FILE="${ENV_FILE:-$ROOT/.env}"
while [ $# -gt 0 ]; do
  case "$1" in
    --upgrade-mongo) UPGRADE=1; shift ;;
    --no-upgrade-mongo) UPGRADE=0; shift ;;
    --public) PUBLIC=1; shift ;;
    --require-acceptance-account) REQUIRE_ACCEPTANCE=1; shift ;;
    --skip-tests) SKIP_TESTS=1; shift ;;
    --tests-on-host) TESTS_MODE=host; shift ;;
    --tests-in-images) TESTS_MODE=images; shift ;;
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
  echo "deploy: diffusion publique : contrôle de la relecture humaine de chaque traduction française"
  if ! ${TRANSLATION_REVIEW_CHECK:-python3 "$ROOT/scripts/translation-review.py" check --require-human}; then
    echo "deploy: diffusion publique refusée : au moins une traduction française n'a pas de relecture HUMAINE" >&2
    echo "deploy: complète de sa version actuelle. Un expert doit remplir la fiche" >&2
    echo "deploy: (python3 scripts/translation-review.py sheet --pending) puis l'inscrire" >&2
    echo "deploy: (record <unité> --kind human --sheet <fiche cochée>). Rien n'a été démarré." >&2
    exit 3
  fi
  export CONTENT_REQUIRE_HUMAN_REVIEW=true
fi
# Valeur d'une variable : environnement, sinon dernière affectation dans ENV_FILE (guillemets retirés).
env_value() {
  local name="$1" value="${!1:-}"
  if [ -z "$value" ] && [ -f "$ENV_FILE" ]; then
    value="$(sed -n "s/^[[:space:]]*\(export[[:space:]]\{1,\}\)\{0,1\}$name=//p" "$ENV_FILE" | tail -n 1 | tr -d '\r')"
    value="${value#[\"\']}"; value="${value%[\"\']}"
  fi
  printf '%s' "$value"
}
if [ "$PUBLIC" != "1" ]; then
  acceptance_email="$(env_value ACCEPTANCE_ACCOUNT_EMAIL)"
  if [ -n "$acceptance_email" ] && { [ -n "$(env_value ACCEPTANCE_ACCOUNT_PASSWORD)" ] \
      || [ -n "$(env_value ACCEPTANCE_ACCOUNT_PASSWORD_FILE)" ]; }; then
    echo "deploy: compte de recette déclaré : $acceptance_email"
  elif [ "$REQUIRE_ACCEPTANCE" = "1" ]; then
    echo "deploy: aucun compte de recette déclaré : ajouter ACCEPTANCE_ACCOUNT_EMAIL et ACCEPTANCE_ACCOUNT_PASSWORD" >&2
    echo "deploy: à $ENV_FILE (jamais versionné), puis relancer. Rien n'a été démarré." >&2
    echo "deploy: (docs/06-recette-de-livraison.md, « Préparer le compte de recette »)" >&2
    exit 4
  else
    echo "deploy: ATTENTION : aucun compte de recette déclaré (ACCEPTANCE_ACCOUNT_EMAIL et ACCEPTANCE_ACCOUNT_PASSWORD"
    echo "deploy: dans $ENV_FILE) : la recette de livraison (scripts/delivery-acceptance.sh) ne pourra pas se connecter."
  fi
fi
# Story #153 : outils manquants sur l'hôte pour lancer les tests (Java >= 17, Maven, Node.js >= 22, npm).
missing_host_tools() {
  local missing=() java_major node_major
  if command -v java > /dev/null 2>&1; then
    java_major="$(java -version 2>&1 | sed -nE '1s/.*version "([0-9]+).*/\1/p')"
    [ "${java_major:-0}" -ge 17 ] 2>/dev/null || missing+=("Java 17 (trouvé : ${java_major:-?})")
  else
    missing+=("Java 17")
  fi
  command -v mvn > /dev/null 2>&1 || missing+=("Maven")
  if command -v node > /dev/null 2>&1; then
    node_major="$(node -v 2>/dev/null | sed -nE 's/^v([0-9]+).*/\1/p')"
    [ "${node_major:-0}" -ge 22 ] 2>/dev/null || missing+=("Node.js 22 (trouvé : ${node_major:-?})")
  else
    missing+=("Node.js 22")
  fi
  command -v npm > /dev/null 2>&1 || missing+=("npm")
  local IFS=,
  printf '%s' "${missing[*]}"
}
# Story #46 : tests Java et Vitest avant la construction des images (même règle que la CI).
if [ "$SKIP_TESTS" = "1" ]; then
  echo "deploy: ATTENTION : tests avant construction des images SAUTÉS (--skip-tests / DEPLOY_SKIP_TESTS=1)."
else
  case "$TESTS_MODE" in
    auto|host|images) ;;
    *) echo "deploy: DEPLOY_TESTS=$TESTS_MODE inconnu (auto, host ou images)." >&2; exit 2 ;;
  esac
  if [ -n "${PRE_BUILD_TESTS:-}" ]; then
    TESTS_MODE=host
  elif [ "$TESTS_MODE" != "images" ]; then
    missing="$(missing_host_tools)"
    if [ -n "$missing" ]; then
      if [ "$TESTS_MODE" = "host" ]; then
        echo "deploy: tests sur l'hôte demandés mais outils absents : $missing. Les installer, ou lancer les tests" >&2
        echo "deploy: dans la construction des images (--tests-in-images), ou --skip-tests si la CI les a passés." >&2
        echo "deploy: Rien n'a été démarré." >&2
        exit 5
      fi
      echo "deploy: outils absents sur cet hôte ($missing) : tests Java et Vitest exécutés DANS la construction"
      echo "deploy: des images (RUN_TESTS=true)."
      TESTS_MODE=images
    else
      TESTS_MODE=host
    fi
  fi
  if [ "$TESTS_MODE" = "host" ]; then
    echo "deploy: tests Java et Vitest avant la construction des images"
    if ! ${PRE_BUILD_TESTS:-bash "$ROOT/scripts/pre-build-tests.sh"}; then
      echo "deploy: tests en échec : aucune image construite, rien n'a été démarré (corriger, ou --skip-tests si" >&2
      echo "deploy: les mêmes tests sont déjà passés en CI pour cette version)." >&2
      exit 5
    fi
  else
    # Construction seule d'abord (aucun conteneur remplacé) ; l'étape « up --build » qui suit réutilise ces couches.
    export RUN_TESTS=true
    echo "deploy: construction des images avec les tests (RUN_TESTS=true docker compose build backend web)"
    if ! "$DOCKER" compose build backend web; then
      echo "deploy: tests (ou construction) en échec dans les images : aucune image construite, rien n'a été" >&2
      echo "deploy: démarré (journal de « docker compose build » ci-dessus)." >&2
      exit 5
    fi
  fi
fi
if [ "${DEPLOY_SANDBOX_CHECK:-1}" = "0" ]; then
  echo "deploy: ATTENTION : isolation du bac à sable NON vérifiée (DEPLOY_SANDBOX_CHECK=0) ; s'il la refuse au"
  echo "deploy: démarrage, les exercices de code répondront 503."
else
  echo "deploy: contrôle de l'isolation du bac à sable des exercices de code (scripts/sandbox-host-check.py --probe)"
  if ! DOCKER="$DOCKER" ${SANDBOX_HOST_CHECK:-python3 "$ROOT/scripts/sandbox-host-check.py" --probe --compose "${COMPOSE_FILE:-docker-compose.yml}"}; then
    echo "deploy: le bac à sable des exercices de code refuserait de démarrer sur cet hôte (isolation" >&2
    echo "deploy: CODE_SANDBOX_ISOLATION=${CODE_SANDBOX_ISOLATION:-required} impossible) : voir les conseils ci-dessus" >&2
    echo "deploy: (docs/02-installation.md, « Bac à sable des exercices de code »). Rien n'a été démarré." >&2
    exit 6
  fi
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
    echo "deploy: relancer sans --no-upgrade-mongo / MONGO_AUTO_UPGRADE=0 (sauvegarde puis montée 4.4 -> 5.0 -> 6.0 -> 7.0" >&2
    echo "deploy: automatiques, comme --upgrade-mongo)," >&2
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
    # Accès authentifié (MONGODB_USERNAME/PASSWORD) : identifiants lus DANS le conteneur (variables
    # MONGO_INITDB_ROOT_*), jamais passés en ligne de commande sur l'hôte.
    # shellcheck disable=SC2016
    if "$DOCKER" compose exec -T mongo sh -c 'exec mongodump --db "$1" --archive ${MONGO_INITDB_ROOT_USERNAME:+--username "$MONGO_INITDB_ROOT_USERNAME" --password "$MONGO_INITDB_ROOT_PASSWORD" --authenticationDatabase admin}' \
        mongodump "${MONGODB_DATABASE:-learnai}" > "$archive" 2>/dev/null \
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
  if ! DOCKER="$DOCKER" bash "$ROOT/scripts/mongo-upgrade.sh" --yes; then
    echo "deploy: montée de version échouée : pile NON redémarrée. Sauvegarde des données 4.4 : $archive" >&2
    echo "deploy: (restauration : docs/02-installation.md, « Sauvegarde et restauration »)." >&2
    exit 1
  fi
fi
if [ "$(major "$IMAGE")" = "4" ] && ! grep -qw avx "${CPUINFO:-/proc/cpuinfo}" 2>/dev/null; then
  echo "deploy: recette en $IMAGE (processeur sans AVX : MongoDB >= 5 ne peut pas démarrer ici) ; la bascule vers"
  echo "deploy: mongo:7 (sauvegarde, montée de version, contrôle d'intégrité) sera automatique au premier"
  echo "deploy: déploiement sur une machine AVX."
fi
echo "deploy: image MongoDB $IMAGE"
MONGO_IMAGE="$IMAGE" exec "$DOCKER" compose up -d --build "$@"
