#!/usr/bin/env bash
# Test RÉEL de la montée de version des données MongoDB 4.4 -> 7.0 (scripts/mongo-upgrade.sh) avec Docker :
#   1. volume jetable initialisé par un VRAI mongo:4.4 avec des données au format de l'application (comptes avec
#      index unique uk_users_email, progression, journal des migrations) ;
#   2. scripts/mongo-upgrade.sh --yes sur ce volume (5.0 -> 6.0 -> 7.0, featureCompatibilityVersion à chaque étape,
#      contrôle d'intégrité de l'inventaire avant/après compris) ;
#   3. un VRAI mongo:7 redémarre sur le volume : featureCompatibilityVersion 7.0, documents et index conservés,
#      l'index unique refuse toujours un doublon.
# Exige Docker et un processeur AVX (MongoDB >= 5) : exécuté par la CI (job « mongo-upgrade ») et PAR DÉFAUT par
# ./devpilot-verify.sh sur toute machine qui le permet (MONGO_UPGRADE_TEST=auto ; « --supported » : code 0 si
# possible, sinon la raison et un code non nul, sans rien lancer). Volume et conteneurs supprimés à la fin (succès comme échec).
#   DOCKER (défaut docker), MONGO_UPGRADE_TEST_PROJECT (défaut learnai-upgrade-test), CPUINFO (tests).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DOCKER="${DOCKER:-docker}"
PROJECT="${MONGO_UPGRADE_TEST_PROJECT:-learnai-upgrade-test}"
VOLUME="${PROJECT}_mongo-data"
SEED="${PROJECT}-seed"
CHECK="${PROJECT}-check"
WAIT_TRIES="${MONGO_UPGRADE_WAIT_TRIES:-60}"

log() { echo "mongo-upgrade-test: $*"; }
die() { log "ÉCHEC : $*" >&2; exit 1; }

grep -qw avx "${CPUINFO:-/proc/cpuinfo}" 2>/dev/null \
  || die "processeur sans AVX : MongoDB >= 5 ne peut pas démarrer ici (test exécuté par la CI)"
if [ "${1:-}" = "--supported" ]; then
  command -v "$DOCKER" >/dev/null 2>&1 || die "Docker absent ($DOCKER)"
  "$DOCKER" info >/dev/null 2>&1 || die "Docker inaccessible (démon arrêté ou permission refusée sur le socket)"
  log "possible ici (Docker + AVX)"
  exit 0
fi

cleanup() {
  "$DOCKER" rm -f "$SEED" "$CHECK" >/dev/null 2>&1 || true
  "$DOCKER" volume rm -f "$VOLUME" >/dev/null 2>&1 || true
}
trap cleanup EXIT
cleanup

# wait_ready conteneur shell : attend que le serveur réponde au ping.
wait_ready() {
  for _ in $(seq 1 "$WAIT_TRIES"); do
    if "$DOCKER" exec "$1" "$2" --quiet --eval 'db.adminCommand({ping: 1}).ok' 2>/dev/null | grep -q 1; then
      return 0
    fi
    sleep 1
  done
  "$DOCKER" logs "$1" >&2 || true
  die "$1 ne répond pas"
}

log "1/3 données initiales sur un vrai mongo:4.4 (volume $VOLUME)"
"$DOCKER" volume create "$VOLUME" >/dev/null
"$DOCKER" run -d --name "$SEED" -v "$VOLUME:/data/db" mongo:4.4 >/dev/null
wait_ready "$SEED" mongo
"$DOCKER" exec "$SEED" mongo --quiet learnai --eval '
  db.users.createIndex({email: 1}, {unique: true, name: "uk_users_email"});
  db.users.insertMany([{email: "ada@example.com", emailVerified: true}, {email: "bob@example.com"}]);
  db.course_progress.insertOne({userId: "u1", courseId: "python-basics", status: "VALIDATED"});
  db.schema_migrations.insertOne({_id: "002-placement-result-step-ids", appliedAt: new Date(), changed: 0});
  print("learnai-upgrade-seed: " + db.users.countDocuments({}));' | grep -q "learnai-upgrade-seed: 2" \
  || die "initialisation des données 4.4"
"$DOCKER" stop "$SEED" >/dev/null
"$DOCKER" rm -f "$SEED" >/dev/null

log "2/3 scripts/mongo-upgrade.sh --yes (4.4 -> 5.0 -> 6.0 -> 7.0)"
COMPOSE_PROJECT_NAME="$PROJECT" MONGO_VOLUME="$VOLUME" DOCKER="$DOCKER" \
  bash "$ROOT/scripts/mongo-upgrade.sh" --yes || die "scripts/mongo-upgrade.sh"

log "3/3 redémarrage sur un vrai mongo:7 et contrôle des données"
"$DOCKER" run -d --name "$CHECK" -v "$VOLUME:/data/db" mongo:7 >/dev/null
wait_ready "$CHECK" mongosh
result="$("$DOCKER" exec "$CHECK" mongosh --quiet learnai --eval '
  const fcv = db.adminCommand({getParameter: 1, featureCompatibilityVersion: 1}).featureCompatibilityVersion.version;
  const users = db.users.countDocuments({});
  const progress = db.course_progress.countDocuments({status: "VALIDATED"});
  const journal = db.schema_migrations.countDocuments({});
  const index = db.users.getIndexes().some(i => i.name === "uk_users_email" && i.unique === true);
  let duplicateRefused = false;
  try { db.users.insertOne({email: "ada@example.com"}); } catch (e) { duplicateRefused = e.code === 11000; }
  const ok = fcv === "7.0" && users === 2 && progress === 1 && journal === 1 && index && duplicateRefused;
  print("learnai-upgrade-check: " + (ok ? "OK" : "KO") + " fcv=" + fcv + " users=" + users + " progress=" + progress
    + " journal=" + journal + " index=" + index + " duplicateRefused=" + duplicateRefused);' 2>&1 || true)"
echo "$result"
printf '%s' "$result" | grep -q "learnai-upgrade-check: OK" || die "données après la montée de version : $result"
log "OK : données 4.4 montées en 7.0 (featureCompatibilityVersion 7.0, documents et index conservés)"
