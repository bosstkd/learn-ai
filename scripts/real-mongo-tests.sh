#!/usr/bin/env bash
# Lance les tests « vrai MongoDB » (Real*IntegrationTest, *RealMongoIntegrationTest) SANS Docker :
# démarre un mongod local (téléchargé une fois et vérifié par SHA-256) sur une base jetable, puis exécute ces tests
# contre lui (LEARNAI_TEST_MONGO=127.0.0.1:port).
# Version : MongoDB 7.0 (cible de production) dès que le processeur le permet, sinon 4.4 :
#   Linux x86_64 : 7.0 si AVX, sinon 4.4 (MongoDB >= 5 exige AVX) ; Linux aarch64 : 7.0 si ARMv8.2 (« atomics »),
#   sinon 4.4 ; macOS (Intel ou Apple Silicon) : 7.0 (4.4 : binaire Intel, Rosetta sur Apple Silicon).
#   REAL_MONGO_VERSION=4.4|7.0    version imposée (la CI exécute les deux)
#   LEARNAI_TEST_MONGO=hôte:port  serveur déjà démarré (aucun téléchargement ; LEARNAI_TEST_MONGO_MAJOR facultatif)
#   MONGOD=/chemin/mongod         binaire mongod existant (toute version) au lieu du téléchargement
#   LEARNAI_MONGO_CACHE           dossier de cache (défaut .cache/mongodb, ignoré par git)
#   REAL_MONGO_PORT               port d'écoute (défaut 27099)
#   REAL_MONGO_CMD                commande lancée à la place des tests, avec LEARNAI_TEST_MONGO exporté (ex. le
#                                 test navigateur local scripts/e2e.sh) ; mongod est arrêté à sa fin
#   REAL_MONGO_MAVEN_PROJECT=reactor|backend  reactor (défaut) = réacteur racine (prose-markdown construite avec le
#                                 backend) ; backend = backend/pom.xml seul, bibliothèque déjà installée dans le dépôt
#                                 Maven local (étape real-mongo-tests-true de backend/Dockerfile, RUN_TESTS=true)
#   REAL_MONGO_DRY_RUN=1          affiche seulement le choix (version, archive, empreinte) puis s'arrête (tests)
#   REAL_MONGO_OS / REAL_MONGO_ARCH / CPUINFO  plate-forme simulée (tests ; défaut uname -s / uname -m / /proc/cpuinfo)
# Appelé par devpilot-verify.sh si REAL_MONGO=1.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CACHE="${LEARNAI_MONGO_CACHE:-$ROOT/.cache/mongodb}"
PORT="${REAL_MONGO_PORT:-27099}"
MVN="${MVN:-mvn}"
OS="${REAL_MONGO_OS:-$(uname -s)}"
ARCH="${REAL_MONGO_ARCH:-$(uname -m)}"
CPUINFO="${CPUINFO:-/proc/cpuinfo}"
case "$ARCH" in arm64) ARCH=aarch64 ;; amd64) ARCH=x86_64 ;; esac

# Archives officielles (https://fastdl.mongodb.org/) et empreintes SHA-256 publiées par MongoDB (fichiers .sha256).
MONGO_44=4.4.29
MONGO_70=7.0.14
# MongoDB 4.4 sous Linux est lié à OpenSSL 1.1, absent des distributions récentes : bibliothèque Debian 11 officielle.
SSL_DEB_VERSION=1.1.1w-0+deb11u1
SSL_SHA256_amd64=aadf8b4b197335645b230c2839b4517aa444fd2e8f434e5438c48a18857988f7
SSL_SHA256_arm64=fe7a7d313c87e46e62e614a07137e4a476a79fc9e5aab7b23e8235211280fee3

log() { echo "real-mongo-tests: $*"; }
die() { log "$*" >&2; exit 1; }

# SHA-256 d'un fichier (sha256sum sous Linux, shasum sous macOS).
sha256_of() {
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

fetch() { # fetch url fichier sha256
  if [ ! -s "$2" ] || [ "$(sha256_of "$2")" != "$3" ]; then
    log "téléchargement de $1"
    curl -fsSL --retry 3 -o "$2.part" "$1"
    [ "$(sha256_of "$2.part")" = "$3" ] || die "empreinte SHA-256 invalide pour $1"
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
  # Réacteur racine (pom.xml) : la bibliothèque partagée prose-markdown (dépendance du backend) est construite avec le
  # backend, sans installation préalable.
  local project
  case "${REAL_MONGO_MAVEN_PROJECT:-reactor}" in
    reactor) project=(-f "$ROOT/pom.xml" -pl backend -am) ;;
    backend) project=(-f "$ROOT/backend/pom.xml") ;;
    *) die "REAL_MONGO_MAVEN_PROJECT invalide : ${REAL_MONGO_MAVEN_PROJECT} (reactor ou backend)" ;;
  esac
  "$MVN" -B -q "${project[@]}" test -Dtest='Real*IntegrationTest,*RealMongoIntegrationTest' \
    -Dsurefire.failIfNoSpecifiedTests=false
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

# Version par défaut selon le processeur (voir en-tête).
default_version() {
  case "$OS-$ARCH" in
    Linux-x86_64) if grep -qw avx "$CPUINFO" 2>/dev/null; then echo 7.0; else echo 4.4; fi ;;
    Linux-aarch64) if grep -qw atomics "$CPUINFO" 2>/dev/null; then echo 7.0; else echo 4.4; fi ;;
    Darwin-*) echo 7.0 ;;
    *) echo "" ;;
  esac
}

# Archive pour (OS, architecture, version) : MONGO_TGZ, MONGO_URL, MONGO_SHA256, SSL_ARCH (libssl1.1 requise).
select_archive() {
  SSL_ARCH=""
  case "$OS-$ARCH-$VERSION" in
    Linux-x86_64-4.4)
      MONGO_TGZ="mongodb-linux-x86_64-debian10-$MONGO_44.tgz" SSL_ARCH=amd64
      MONGO_SHA256=dd254701bebe1050f96cbb6928f0c7f66b541747dcf4881e4517cb1f435c2b8e ;;
    Linux-x86_64-7.0)
      MONGO_TGZ="mongodb-linux-x86_64-ubuntu2204-$MONGO_70.tgz"
      MONGO_SHA256=b4cf8caae108785135ecc8b86ad8ed6df5d6efb84b9b95a50ecba2fc246ce084 ;;
    Linux-aarch64-4.4)
      MONGO_TGZ="mongodb-linux-aarch64-ubuntu2004-$MONGO_44.tgz" SSL_ARCH=arm64
      MONGO_SHA256=fa1c6f8758aba1624d3f3b2f7cc2e99b14e682fac9495c42c9a3c50c8a8697f5 ;;
    Linux-aarch64-7.0)
      MONGO_TGZ="mongodb-linux-aarch64-ubuntu2204-$MONGO_70.tgz"
      MONGO_SHA256=e17887bfa24aa2967fdf1ad7c13fa7bd0d8eb1b9212fbf6ec010a738e31a3657 ;;
    Darwin-x86_64-4.4|Darwin-aarch64-4.4)
      MONGO_TGZ="mongodb-macos-x86_64-$MONGO_44.tgz"
      MONGO_SHA256=bf4ab974dec29e70a8b4049260375fc6c671e676f139b55678e5a41c9851aa50 ;;
    Darwin-x86_64-7.0)
      MONGO_TGZ="mongodb-macos-x86_64-$MONGO_70.tgz"
      MONGO_SHA256=9b0f70feacf7c41542ee7d0905e2f8090b09d5b8413f0c9079406c09afd7a2c0 ;;
    Darwin-aarch64-7.0)
      MONGO_TGZ="mongodb-macos-arm64-$MONGO_70.tgz"
      MONGO_SHA256=8805f8b33801cd07b90118c25e507b0de21c6ad426b375fbe49e896ffc575d0e ;;
    *) die "plate-forme non prise en charge pour le téléchargement : $OS $ARCH (MongoDB $VERSION) ; utiliser MONGOD=… ou LEARNAI_TEST_MONGO=…" ;;
  esac
  case "$OS" in Darwin) MONGO_URL="https://fastdl.mongodb.org/osx/$MONGO_TGZ" ;; *) MONGO_URL="https://fastdl.mongodb.org/linux/$MONGO_TGZ" ;; esac
}

LIBS=""
if [ -z "${MONGOD:-}" ]; then
  VERSION="${REAL_MONGO_VERSION:-$(default_version)}"
  case "$VERSION" in
    4.4|7.0) ;;
    "") die "plate-forme non prise en charge pour le téléchargement : $OS $ARCH (utiliser MONGOD=… ou LEARNAI_TEST_MONGO=…)" ;;
    *) die "REAL_MONGO_VERSION invalide : $VERSION (4.4 ou 7.0)" ;;
  esac
  select_archive
  if [ "${REAL_MONGO_DRY_RUN:-0}" = "1" ]; then
    echo "version=$VERSION"
    echo "url=$MONGO_URL"
    echo "sha256=$MONGO_SHA256"
    echo "libssl1.1=${SSL_ARCH:-none}"
    exit 0
  fi
  mkdir -p "$CACHE"
  fetch "$MONGO_URL" "$CACHE/$MONGO_TGZ" "$MONGO_SHA256"
  EXTRACTED="$CACHE/${MONGO_TGZ%.tgz}.d"
  if [ ! -d "$EXTRACTED" ]; then
    rm -rf "$EXTRACTED.part" && mkdir -p "$EXTRACTED.part"
    tar -xzf "$CACHE/$MONGO_TGZ" -C "$EXTRACTED.part"
    mv "$EXTRACTED.part" "$EXTRACTED"
  fi
  # Dossier racine de l'archive variable selon la plate-forme : recherche de bin/mongod.
  MONGOD="$(find "$EXTRACTED" -path '*/bin/mongod' -type f | head -n 1)"
  [ -n "$MONGOD" ] || die "mongod introuvable dans $MONGO_TGZ"
  if [ -n "$SSL_ARCH" ] && ! ldconfig -p 2>/dev/null | grep -q 'libssl.so.1.1 '; then
    SSL_DEB="libssl1.1_${SSL_DEB_VERSION}_${SSL_ARCH}.deb"
    eval "SSL_SHA256=\$SSL_SHA256_$SSL_ARCH"
    fetch "https://deb.debian.org/debian/pool/main/o/openssl/$SSL_DEB" "$CACHE/$SSL_DEB" "$SSL_SHA256"
    SSL_DIR="$CACHE/libssl1.1-$SSL_ARCH"
    if ! find "$SSL_DIR" -name 'libssl.so.1.1' 2>/dev/null | grep -q .; then
      rm -rf "$SSL_DIR" && mkdir -p "$SSL_DIR"
      if command -v dpkg-deb >/dev/null 2>&1; then
        dpkg-deb -x "$CACHE/$SSL_DEB" "$SSL_DIR"
      else # ar + python3 (data.tar.xz : xz souvent absent)
        (cd "$SSL_DIR" && ar x "$CACHE/$SSL_DEB" && python3 -c 'import glob,tarfile; tarfile.open(glob.glob("data.tar.*")[0]).extractall(".")' \
          && rm -f data.tar.* control.tar.* debian-binary)
      fi
    fi
    LIBS="$(dirname "$(find "$SSL_DIR" -name 'libssl.so.1.1' | head -n 1)")"
  fi
  if [ "$OS" = "Linux" ] && [ "$VERSION" = "7.0" ] && ! ldconfig -p 2>/dev/null | grep -q 'libssl.so.3 '; then
    die "MongoDB 7.0 exige OpenSSL 3 (libssl.so.3) ; l'installer ou REAL_MONGO_VERSION=4.4"
  fi
  export LEARNAI_TEST_MONGO_MAJOR="${LEARNAI_TEST_MONGO_MAJOR:-${VERSION%%.*}}"
fi

DATA="$(mktemp -d)"
# Arrêt par SIGTERM puis attente de la fin du processus (zombie accepté : « mongod --shutdown » attendrait
# indéfiniment dans un conteneur sans processus init qui le récupère) ; SIGKILL après 30 s.
cleanup() {
  local pid state
  pid="$(cat "$DATA/mongod.pid" 2>/dev/null || true)"
  if [ -n "$pid" ] && kill "$pid" 2>/dev/null; then
    for _ in $(seq 1 60); do
      if [ -d /proc ] && [ -e "/proc/$pid" ]; then
        state="$(awk '/^State:/ {print $2}' "/proc/$pid/status" 2>/dev/null || true)"
        { [ -z "$state" ] || [ "$state" = "Z" ]; } && break
      else # macOS (pas de /proc) ou processus terminé
        kill -0 "$pid" 2>/dev/null || break
      fi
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
