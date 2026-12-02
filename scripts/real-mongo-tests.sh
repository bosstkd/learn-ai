#!/usr/bin/env bash
# Lance les tests « vrai MongoDB » (Real*IntegrationTest, *RealMongoIntegrationTest) SANS Docker :
# démarre un mongod local (MongoDB 4.4, sans AVX, téléchargé une fois et vérifié par SHA-256) sur une base
# jetable, puis exécute ces tests contre lui (LEARNAI_TEST_MONGO=127.0.0.1:port).
#   LEARNAI_TEST_MONGO=hôte:port  serveur déjà démarré (aucun téléchargement ; LEARNAI_TEST_MONGO_MAJOR facultatif)
#   MONGOD=/chemin/mongod         binaire mongod existant (toute version) au lieu du téléchargement
#   LEARNAI_MONGO_CACHE           dossier de cache (défaut .cache/mongodb, ignoré par git)
#   REAL_MONGO_PORT               port d'écoute (défaut 27099)
#   REAL_MONGO_CMD                commande lancée à la place des tests, avec LEARNAI_TEST_MONGO exporté (ex. le
#                                 test navigateur local scripts/e2e.sh) ; mongod est arrêté à sa fin
# Appelé par devpilot-verify.sh si REAL_MONGO=1. Linux x86_64 uniquement pour le téléchargement.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CACHE="${LEARNAI_MONGO_CACHE:-$ROOT/.cache/mongodb}"
PORT="${REAL_MONGO_PORT:-27099}"
MVN="${MVN:-mvn}"

MONGO_VERSION=4.4.29
MONGO_TGZ="mongodb-linux-x86_64-debian10-$MONGO_VERSION.tgz"
MONGO_URL="https://fastdl.mongodb.org/linux/$MONGO_TGZ"
MONGO_SHA256=dd254701bebe1050f96cbb6928f0c7f66b541747dcf4881e4517cb1f435c2b8e
# MongoDB 4.4 est lié à OpenSSL 1.1, absent des distributions récentes : bibliothèque Debian 11 officielle.
SSL_DEB=libssl1.1_1.1.1w-0+deb11u1_amd64.deb
SSL_URL="https://deb.debian.org/debian/pool/main/o/openssl/$SSL_DEB"
SSL_SHA256=aadf8b4b197335645b230c2839b4517aa444fd2e8f434e5438c48a18857988f7

log() { echo "real-mongo-tests: $*"; }
die() { log "$*" >&2; exit 1; }

fetch() { # fetch url fichier sha256
  if [ ! -s "$2" ] || ! echo "$3  $2" | sha256sum -c --quiet - >/dev/null 2>&1; then
    log "téléchargement de $1"
    curl -fsSL --retry 3 -o "$2.part" "$1"
    echo "$3  $2.part" | sha256sum -c --quiet - || die "empreinte SHA-256 invalide pour $1"
    mv "$2.part" "$2"
  fi
}

run_tests() {
  if [ -n "${REAL_MONGO_CMD:-}" ]; then
    log "commande contre $LEARNAI_TEST_MONGO : $REAL_MONGO_CMD"
    bash -c "$REAL_MONGO_CMD"
    return
  fi
  log "tests vrai MongoDB contre $LEARNAI_TEST_MONGO"
  local reports="$ROOT/backend/target/surefire-reports"
  rm -f "$reports"/TEST-*Real*.xml # rapports d'une exécution précédente (tests ignorés sans serveur)
  (cd "$ROOT/backend" && "$MVN" -B -q test -Dtest='Real*IntegrationTest,*RealMongoIntegrationTest' \
    -Dsurefire.failIfNoSpecifiedTests=false)
  if grep -l 'skipped="[1-9]' "$reports"/TEST-*Real*.xml >/dev/null 2>&1; then
    die "des tests vrai MongoDB ont été ignorés (serveur non détecté ?)"
  fi
  log "OK"
}

if [ -n "${LEARNAI_TEST_MONGO:-}" ]; then
  export LEARNAI_TEST_MONGO
  run_tests
  exit 0
fi

LIBS=""
if [ -z "${MONGOD:-}" ]; then
  [ "$(uname -s)-$(uname -m)" = "Linux-x86_64" ] || die "téléchargement possible seulement sous Linux x86_64 (sinon MONGOD=…)"
  mkdir -p "$CACHE"
  fetch "$MONGO_URL" "$CACHE/$MONGO_TGZ" "$MONGO_SHA256"
  MONGOD="$CACHE/${MONGO_TGZ%.tgz}/bin/mongod"
  [ -x "$MONGOD" ] || tar -xzf "$CACHE/$MONGO_TGZ" -C "$CACHE"
  if ! ldconfig -p 2>/dev/null | grep -q 'libssl.so.1.1 '; then
    fetch "$SSL_URL" "$CACHE/$SSL_DEB" "$SSL_SHA256"
    if [ ! -f "$CACHE/libssl1.1/usr/lib/x86_64-linux-gnu/libssl.so.1.1" ]; then
      rm -rf "$CACHE/libssl1.1" && mkdir -p "$CACHE/libssl1.1"
      if command -v dpkg-deb >/dev/null 2>&1; then
        dpkg-deb -x "$CACHE/$SSL_DEB" "$CACHE/libssl1.1"
      else # ar + python3 (data.tar.xz : xz souvent absent)
        (cd "$CACHE/libssl1.1" && ar x "../$SSL_DEB" && python3 -c 'import glob,tarfile; tarfile.open(glob.glob("data.tar.*")[0]).extractall(".")' \
          && rm -f data.tar.* control.tar.* debian-binary)
      fi
    fi
    LIBS="$CACHE/libssl1.1/usr/lib/x86_64-linux-gnu"
  fi
  export LEARNAI_TEST_MONGO_MAJOR="${LEARNAI_TEST_MONGO_MAJOR:-4}"
fi

DATA="$(mktemp -d)"
# Arrêt par SIGTERM puis attente de la fin du processus (zombie accepté : « mongod --shutdown » attendrait
# indéfiniment dans un conteneur sans processus init qui le récupère) ; SIGKILL après 30 s.
cleanup() {
  local pid state
  pid="$(cat "$DATA/mongod.pid" 2>/dev/null || true)"
  if [ -n "$pid" ] && kill "$pid" 2>/dev/null; then
    for _ in $(seq 1 60); do
      state="$(awk '/^State:/ {print $2}' "/proc/$pid/status" 2>/dev/null || true)"
      { [ -z "$state" ] || [ "$state" = "Z" ]; } && break
      sleep 0.5
    done
    kill -9 "$pid" 2>/dev/null || true
  fi
  rm -rf "$DATA"
}
trap cleanup EXIT
log "démarrage de $(LD_LIBRARY_PATH="$LIBS" "$MONGOD" --version 2>/dev/null | head -1 || echo mongod) sur 127.0.0.1:$PORT"
LD_LIBRARY_PATH="$LIBS${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}" "$MONGOD" --dbpath "$DATA" --bind_ip 127.0.0.1 \
  --port "$PORT" --fork --logpath "$DATA/mongod.log" --pidfilepath "$DATA/mongod.pid" >/dev/null 2>&1 \
  || { cat "$DATA/mongod.log" >&2 || true; die "mongod n'a pas démarré"; }
export LEARNAI_TEST_MONGO="127.0.0.1:$PORT"
run_tests
