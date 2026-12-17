#!/usr/bin/env bash
# Test navigateur de bout en bout (Playwright, Chromium) : connexion puis tableau de bord de 100 modules en
# moins de 2 s pour un client distant simulé (e2e/tests/dashboard.spec.mjs). Exécutable en local :
#   E2E_STACK=local (défaut)  SANS Docker : vrai MongoDB 4.4 local (scripts/real-mongo-tests.sh, REAL_MONGO_CMD),
#                             backend (jar Spring Boot) et interface (build Vite servi par « vite preview », /api relayé).
#   E2E_STACK=docker          pile docker compose complète (Nginx HTTPS) + e2e/docker-compose.e2e.yml, comme la CI.
#   E2E_STACK=remote          recette de LIVRAISON : rien n'est démarré ; seul le test de copie (bouton « Copy »
#                             d'un cours, presse-papiers relu, seconde copie réannoncée) est rejoué contre
#                             l'application déjà déployée E2E_BASE_URL (ex. https://hote/test/learn-ai/) avec un
#                             compte ACTIF existant E2E_EMAIL / E2E_PASSWORD (variables d'environnement, jamais
#                             écrites dans le dépôt ; compte dédié : sa progression de lecture de python-basics est écrite).
#                             Par défaut E2E_EMAIL/E2E_PASSWORD = ACCEPTANCE_ACCOUNT_EMAIL/ACCEPTANCE_ACCOUNT_PASSWORD :
#                             le compte de RECETTE que le backend déployé crée actif au démarrage (même .env).
# Répétition de la recette (story #109) : les piles local et docker démarrent le backend avec un compte de recette
# (mot de passe tiré au hasard à chaque exécution, jamais écrit) puis rejouent le mode remote CONTRE ELLES (même
# fonction run_remote, vrai Playwright, vraie application) : E2E_REMOTE_REHEARSAL=0 pour ne pas le faire.
# Chromium : « npx playwright install chromium » (dans ~/.cache/ms-playwright) ; sous Debian ou Ubuntu sans sudo,
# les bibliothèques système manquantes sont extraites dans .cache/e2e-browser-libs (scripts/e2e-browser-libs.py,
# paquets tirés de la table du Playwright installé ; E2E_BROWSER_LIBS=off pour ne pas le faire).
# « e2e.sh --supported » : code 0 si la pile locale peut tourner ici (sinon la raison sur la sortie d'erreur) ;
# utilisé par devpilot-verify.sh (E2E=auto, défaut).
# Autres variables : E2E_PORT / E2E_API_PORT (local, défaut 18090/18091), E2E_RUNS, E2E_WARMUP, E2E_LATENCY_MS,
# E2E_DOWNLOAD_KBPS, E2E_UPLOAD_KBPS (voir le scénario). Appelé par « E2E=1 ./devpilot-verify.sh » et par la CI.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
STACK="${E2E_STACK:-local}"
PORT="${E2E_PORT:-18090}"
API_PORT="${E2E_API_PORT:-18091}"
# Story #250 : faux service d'exécution Python de la pile locale (délai court : scénario « délai dépassé » rapide).
RUNNER_PORT="${E2E_RUNNER_PORT:-18092}"
RUNNER_CONTROL_PORT="${E2E_RUNNER_CONTROL_PORT:-18093}"
RUNNER_TIMEOUT="${E2E_RUNNER_TIMEOUT:-3}"
MVN="${MVN:-mvn}"
NPX="${NPX:-npx}"
COMPOSE_FILES=(-f docker-compose.yml -f e2e/docker-compose.e2e.yml)
# Titre (motif --grep) du test de copie rejoué par la recette de livraison (E2E_STACK=remote).
COPY_TEST="the Copy button of a course code example"

log() { echo "e2e: $*"; }
die() { log "$*" >&2; exit 1; }

wait_for() { # wait_for url secondes
  for _ in $(seq 1 "$(($2 * 2))"); do
    curl -fsS -o /dev/null "$1" 2>/dev/null && return 0
    sleep 0.5
  done
  return 1
}

prepare_browser() {
  npm ci --prefix "$ROOT/e2e" --no-audit --no-fund
  (cd "$ROOT/e2e" && "$NPX" playwright install chromium)
  if [ "$(uname -s)" = "Linux" ] && [ "${E2E_BROWSER_LIBS:-auto}" != "off" ]; then
    local shell libs
    shell="$(ls -d "${PLAYWRIGHT_BROWSERS_PATH:-$HOME/.cache/ms-playwright}"/chromium_headless_shell-*/chrome-headless-shell-linux64/chrome-headless-shell 2>/dev/null | sort -V | tail -1)"
    if [ -n "$shell" ]; then
      libs="$(python3 "$ROOT/scripts/e2e-browser-libs.py" "$shell" "$ROOT/.cache/e2e-browser-libs")"
      [ -z "$libs" ] || export LD_LIBRARY_PATH="$libs${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
    fi
    # Story #263 : police d'emoji EN COULEUR (sinon un emoji s'affiche en carré ; rendu vérifié par exercise-run).
    local fonts
    fonts="$(python3 "$ROOT/scripts/e2e-browser-libs.py" --emoji-font "$ROOT/.cache/e2e-browser-libs")"
    [ -z "$fonts" ] || export FONTCONFIG_FILE="$fonts"
  fi
}

run_spec() { # run_spec url commande-journaux
  log "scénario Playwright contre $1"
  # E2E_GREP (facultatif) : ne rejoue que les scénarios dont le titre correspond (mise au point locale)
  (cd "$ROOT/e2e" && E2E_BASE_URL="$1" E2E_LOGS_CMD="$2" "$NPX" playwright test ${E2E_GREP:+--grep "$E2E_GREP"})
}

# Recette de livraison : seul le test de copie, avec le compte E2E_EMAIL/E2E_PASSWORD (environnement, jamais en
# argument), contre l'application à l'adresse $1.
run_remote() {
  log "recette de livraison (mode remote) : test de copie contre $1 (compte $E2E_EMAIL)"
  (cd "$ROOT/e2e" && E2E_STACK=remote E2E_BASE_URL="$1" "$NPX" playwright test --grep "$COPY_TEST")
}

# Compte de recette de la pile de test (story #109) : créé actif par le backend au démarrage ; mot de passe aléatoire
# conforme (lettres + chiffres, 28 caractères) propre à cette exécution.
acceptance_account() {
  export ACCEPTANCE_ACCOUNT_EMAIL="acceptance-e2e@example.com"
  ACCEPTANCE_ACCOUNT_PASSWORD="e2e-$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')"
  export ACCEPTANCE_ACCOUNT_PASSWORD
}

# Story #251 : administrateur de la pile de test (saisit les tests cachés de python-basics avant les scénarios
# « Validate ») ; mot de passe aléatoire propre à cette exécution, jamais écrit dans le dépôt.
e2e_admin() {
  export E2E_ADMIN_EMAIL="e2e-admin@example.com"
  E2E_ADMIN_PASSWORD="e2e-admin-$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')"
  export E2E_ADMIN_PASSWORD
  export ADMIN_EMAILS="$E2E_ADMIN_EMAIL"
  # santé du service d'exécution relue à chaque affichage (scénario « service coupé » sans attendre le cache)
  export PYTHON_RUNNER_HEALTH_CACHE=PT0S
}

# Répète la recette de livraison contre la pile de test qui vient de passer le scénario complet.
rehearse_remote() {
  [ "${E2E_REMOTE_REHEARSAL:-1}" = "1" ] || { log "(E2E_REMOTE_REHEARSAL=0 : répétition du mode remote SAUTÉE)"; return 0; }
  E2E_EMAIL="$ACCEPTANCE_ACCOUNT_EMAIL" E2E_PASSWORD="$ACCEPTANCE_ACCOUNT_PASSWORD" run_remote "$1"
}

# Pile locale, appelée par real-mongo-tests.sh (REAL_MONGO_CMD) avec LEARNAI_TEST_MONGO=hôte:port.
WORK="" BACKEND_PID="" PREVIEW_PID="" RUNNER_PID=""
cleanup_local() {
  local pid
  for pid in "$PREVIEW_PID" "$BACKEND_PID" "$RUNNER_PID"; do
    [ -z "$pid" ] || kill "$pid" 2>/dev/null || true
  done
  wait 2>/dev/null || true
  [ -z "$WORK" ] || rm -rf "$WORK"
}

local_stack() {
  local work jar
  work="$(mktemp -d)"
  WORK="$work"
  trap cleanup_local EXIT
  jar="$(ls "$ROOT"/backend/target/learn-ai-backend-*.jar | grep -v '\.original$' | head -1)"
  acceptance_account
  e2e_admin
  # Story #250 : service d'exécution Python de la pile locale (e2e/fake-runner.py : même contrat HTTP et même
  # run.py que runner-service, sans Docker) + port de contrôle pour le scénario « service coupé ».
  log "service d'exécution Python de test sur 127.0.0.1:$RUNNER_PORT (contrôle $RUNNER_CONTROL_PORT)"
  python3 "$ROOT/e2e/fake-runner.py" --port "$RUNNER_PORT" --control-port "$RUNNER_CONTROL_PORT" \
    --timeout "$RUNNER_TIMEOUT" >"$work/runner.log" 2>&1 &
  RUNNER_PID=$!
  wait_for "http://127.0.0.1:$RUNNER_PORT/api/health" 20 || { cat "$work/runner.log" >&2; die "le service d'exécution de test n'a pas démarré"; }
  export E2E_RUNNER_CONTROL="http://127.0.0.1:$RUNNER_CONTROL_PORT/"
  # Story #263 : un seul moteur (CODE_ENGINE=runner) : l'exercice noté passe aussi par le service (ici le faux).
  export E2E_EXPECT_ENGINE="${E2E_EXPECT_ENGINE-runner-service}"
  log "backend $jar sur 127.0.0.1:$API_PORT (MongoDB $LEARNAI_TEST_MONGO, compte de recette $ACCEPTANCE_ACCOUNT_EMAIL)"
  MONGODB_HOST="${LEARNAI_TEST_MONGO%:*}" MONGODB_PORT="${LEARNAI_TEST_MONGO##*:}" MONGODB_DATABASE=learnai-e2e \
    SERVER_PORT="$API_PORT" SERVER_ADDRESS=127.0.0.1 MAIL_HOST="" \
    REGISTER_MAX_ATTEMPTS=1000 REGISTER_POW_ADDRESS_MAX_EXTRA_BITS=0 REGISTER_POW_MAX_EXTRA_BITS=0 \
    ROADMAP_SEED_FILE="file:$ROOT/e2e/.generated/perf-roadmap.json" \
    PYTHON_RUNNER_URL="http://127.0.0.1:$RUNNER_PORT" PYTHON_RUNNER_TIMEOUT_SECONDS="$RUNNER_TIMEOUT" CODE_ENGINE=runner \
    java -jar "$jar" >"$work/backend.log" 2>&1 &
  BACKEND_PID=$!
  wait_for "http://127.0.0.1:$API_PORT/api/health" 180 || { cat "$work/backend.log" >&2; die "le backend n'a pas démarré"; }
  log "interface (vite preview) sur 127.0.0.1:$PORT"
  (cd "$ROOT/frontend" && API_PROXY_TARGET="http://127.0.0.1:$API_PORT" \
    exec node node_modules/vite/bin/vite.js preview --host 127.0.0.1 --port "$PORT" --strictPort) >"$work/preview.log" 2>&1 &
  PREVIEW_PID=$!
  wait_for "http://127.0.0.1:$PORT/login" 60 || { cat "$work/preview.log" >&2; die "vite preview n'a pas démarré"; }
  if ! run_spec "http://127.0.0.1:$PORT/" "cat '$work/backend.log'" || ! rehearse_remote "http://127.0.0.1:$PORT/"; then
    tail -n 80 "$work/backend.log" >&2
    exit 1
  fi
}

# Plateformes de la pile locale : Linux x86_64 Debian/Ubuntu (bibliothèques de Chromium extraites sans sudo) ou
# déjà équipé (E2E_BROWSER_LIBS=off : dépendances installées par l'administrateur), macOS ; Java, Python 3, curl.
supported() {
  local os arch distro=""
  os="${E2E_UNAME_S:-$(uname -s)}"
  arch="${E2E_UNAME_M:-$(uname -m)}"
  for tool in java python3 curl node; do
    command -v "$tool" >/dev/null 2>&1 || { echo "e2e: $tool introuvable" >&2; return 1; }
  done
  case "$os" in
    Darwin) return 0 ;;
    Linux) ;;
    *) echo "e2e: système $os non pris en charge" >&2; return 1 ;;
  esac
  [ "$arch" = "x86_64" ] || { echo "e2e: architecture $arch non prise en charge (Chromium headless shell linux64)" >&2; return 1; }
  [ "${E2E_BROWSER_LIBS:-auto}" = "off" ] && return 0
  distro="$(sed -n 's/^ID=//p' "${E2E_OS_RELEASE:-/etc/os-release}" 2>/dev/null | tr -d '"')"
  case "$distro" in
    debian|ubuntu)
      for tool in gpgv dpkg-deb dpkg-query ldd; do
        command -v "$tool" >/dev/null 2>&1 || { echo "e2e: $tool introuvable" >&2; return 1; }
      done
      return 0 ;;
    *) echo "e2e: distribution ${distro:-inconnue} : bibliothèques de Chromium non extraites automatiquement (installer « npx playwright install-deps chromium » puis E2E_BROWSER_LIBS=off E2E=1)" >&2
       return 1 ;;
  esac
}

if [ "${1:-}" = "--supported" ]; then
  supported
  exit $?
fi

if [ "${1:-}" = "--local-stack" ]; then
  local_stack
  exit 0
fi

# Recette de livraison : contrôle des paramètres AVANT toute installation.
remote_check() {
  local missing=() var
  # Compte de recette déclaré au backend déployé (même .env) : utilisé si E2E_EMAIL/E2E_PASSWORD sont absents.
  export E2E_EMAIL="${E2E_EMAIL:-${ACCEPTANCE_ACCOUNT_EMAIL:-}}"
  export E2E_PASSWORD="${E2E_PASSWORD:-${ACCEPTANCE_ACCOUNT_PASSWORD:-}}"
  for var in E2E_BASE_URL E2E_EMAIL E2E_PASSWORD; do
    [ -n "${!var:-}" ] || missing+=("$var")
  done
  [ ${#missing[@]} -eq 0 ] || die "E2E_STACK=remote : variable(s) manquante(s) : ${missing[*]} (ou ACCEPTANCE_ACCOUNT_EMAIL/ACCEPTANCE_ACCOUNT_PASSWORD du compte de recette)"
  case "$E2E_BASE_URL" in
    http://*/|https://*/) ;;
    *) die "E2E_BASE_URL doit être une adresse http(s):// absolue terminée par « / » (ex. https://hote/test/learn-ai/)" ;;
  esac
}

case "$STACK" in local|docker|remote) ;; *) die "E2E_STACK inconnu : $STACK (local|docker|remote)" ;; esac
[ "$STACK" != "remote" ] || remote_check
command -v node >/dev/null || die "Node.js requis"
prepare_browser
if [ "$STACK" != "remote" ]; then
  log "roadmap de 100 modules"
  node "$ROOT/e2e/generate-roadmap.mjs" 100
fi

case "$STACK" in
  local)
    log "build du backend et de l'interface"
    # réacteur racine : bibliothèque prose-markdown (dépendance d'exécution) + backend ; tests non compilés (comme l'image)
    (cd "$ROOT" && "$MVN" -B -q -pl backend -am -Dmaven.test.skip=true package)
    (cd "$ROOT/frontend" && { [ -d node_modules ] || npm ci --no-audit --no-fund; } && BASE_HREF=/ STYLEGUIDE=true npm run build >/dev/null)
    if [ -n "${LEARNAI_TEST_MONGO:-}" ]; then
      bash "$ROOT/scripts/e2e.sh" --local-stack
    else
      REAL_MONGO_CMD="bash '$ROOT/scripts/e2e.sh' --local-stack" bash "$ROOT/scripts/real-mongo-tests.sh"
    fi
    ;;
  docker)
    cd "$ROOT"
    trap 'docker compose "${COMPOSE_FILES[@]}" down -v >/dev/null 2>&1 || true' EXIT
    # Story #250 : scénario « service coupé » = arrêt réel du service runner, puis redémarrage.
    export E2E_RUNNER_DOWN_CMD="docker compose ${COMPOSE_FILES[*]} stop runner"
    export E2E_RUNNER_UP_CMD="docker compose ${COMPOSE_FILES[*]} start runner"
    # Story #263 : la pile Docker utilise le VRAI runner-service (docker-compose.yml : CODE_ENGINE=runner, socket
    # Docker) : l'exercice noté doit y être exécuté (jamais le bac à sable), vérifié par exercise-run.spec.mjs.
    export E2E_EXPECT_ENGINE="${E2E_EXPECT_ENGINE-runner-service}"
    e2e_admin # ADMIN_EMAILS et PYTHON_RUNNER_HEALTH_CACHE transmis par docker-compose.yml
    acceptance_account # transmis au backend par docker-compose.yml (ACCEPTANCE_ACCOUNT_*)
    docker compose "${COMPOSE_FILES[@]}" up -d --build --wait --wait-timeout 300
    if ! run_spec "${E2E_BASE_URL:-https://localhost}" \
        "docker compose ${COMPOSE_FILES[*]} logs --no-color backend" \
        || ! rehearse_remote "$(base="${E2E_BASE_URL:-https://localhost}"; echo "${base%/}/")"; then
      docker compose "${COMPOSE_FILES[@]}" logs >&2 || true
      exit 1
    fi
    ;;
  remote)
    run_remote "$E2E_BASE_URL"
    ;;
esac
log "OK"
