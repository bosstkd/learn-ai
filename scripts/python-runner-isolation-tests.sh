#!/usr/bin/env bash
# Story #248 : tests d'ISOLATION du moteur d'exécution Python sur le VRAI Docker (sans le docker-compose) :
#   1. construit l'image learnai-python-runner:<python-runner/VERSION> (RUN_TESTS=true) ;
#   2. démarre le VRAI proxy restreint (docker-proxy/proxy.py) relié au vrai socket Docker, sur 127.0.0.1 ;
#   3. tests Java RealDockerIsolationTest à travers ce proxy : print('ok'), 50 exécutions dont des échecs,
#      limites du conteneur (docker inspect), réseau, fork bomb, while True => TIMEOUT, 1 Go => MEMORY_LIMIT,
#      /etc/passwd, variables d'environnement, numpy/pandas/scikit-learn ;
#   4. tests du proxy réel (exec, création de volume, privileged refusés) ;
#   5. « docker ps -a » : aucun conteneur learnai-run restant (sinon échec, et ils sont supprimés).
#   6. story #254 : RAPPORT de passage (RUNNER_ISOLATION_REPORT, défaut .cache/python-runner/isolation-report.json,
#      scripts/runner-isolation-report.py) écrit même en cas d'échec, puis vérifié : tests Docker ou du proxy réel
#      sautés, contrôle requis absent (dont les 50 exécutions) ou conteneur restant => échec.
# --supported : code 0 si Docker est utilisable ici (sinon raison sur stdout, code 1). Requiert docker, java, mvn,
# python3. DOCKER_SOCKET (défaut /var/run/docker.sock), RUNNER_PROXY_PORT (défaut 23750).
set -euo pipefail
SCRIPT_DIR="${BASH_SOURCE[0]%/*}"
[ "$SCRIPT_DIR" = "${BASH_SOURCE[0]}" ] && SCRIPT_DIR=.
ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
SOCKET="${DOCKER_SOCKET:-/var/run/docker.sock}"
PORT="${RUNNER_PROXY_PORT:-23750}"

supported() {
  command -v docker >/dev/null 2>&1 || { echo "docker absent"; return 1; }
  docker info >/dev/null 2>&1 || { echo "démon Docker inaccessible"; return 1; }
  [ -S "$SOCKET" ] || { echo "socket Docker $SOCKET absent"; return 1; }
  for tool in java mvn python3; do command -v "$tool" >/dev/null 2>&1 || { echo "$tool absent"; return 1; }; done
  return 0
}

if [ "${1:-}" = "--supported" ]; then
  supported
  exit $?
fi
REASON="$(supported)" || { echo "tests d'isolation impossibles : $REASON" >&2; exit 2; }
VERSION="$(tr -d '[:space:]' < "$ROOT/python-runner/VERSION")"
IMAGE="learnai-python-runner:$VERSION"

REPORT="${RUNNER_ISOLATION_REPORT:-$ROOT/.cache/python-runner/isolation-report.json}"
SUREFIRE="$ROOT/runner-service/target/surefire-reports/TEST-com.learnai.runner.RealDockerIsolationTest.xml"
PROXY_LOG="$(mktemp)"
rm -f "$SUREFIRE"
leftovers() { docker ps -a -q --filter "label=learnai.python-runner"; }
PROXY_PID=""
cleanup() {
  local status=$?
  [ -n "$PROXY_PID" ] && kill "$PROXY_PID" 2>/dev/null || true
  local left count
  left="$(leftovers)"
  count="$(printf '%s' "$left" | grep -c . || true)"
  if [ -n "$left" ]; then
    echo "[runner-isolation] ÉCHEC : conteneurs restants : $left" >&2
    docker rm -f $left >/dev/null 2>&1 || true
    status=1
  fi
  mkdir -p "$(dirname "$REPORT")"
  python3 -I "$ROOT/scripts/runner-isolation-report.py" build --surefire "$SUREFIRE" --proxy-log "$PROXY_LOG" \
    --status "$([ "$status" = 0 ] && echo ok || echo failed)" --image "$IMAGE" --leftovers "${count:-0}" \
    --docker-version "$(docker version --format '{{.Server.Version}}' 2>/dev/null || true)" --out "$REPORT" || true
  if [ "$status" = 0 ] && ! python3 -I "$ROOT/scripts/runner-isolation-report.py" check "$REPORT"; then
    echo "[runner-isolation] ÉCHEC : le rapport $REPORT ne prouve pas un passage complet" >&2
    status=1
  fi
  echo "[runner-isolation] rapport : $REPORT"
  rm -f "$PROXY_LOG"
  exit "$status"
}
trap cleanup EXIT

echo "[runner-isolation] construction de $IMAGE"
"$ROOT/scripts/build-python-runner.sh" --run-tests
echo "[runner-isolation] proxy restreint sur 127.0.0.1:$PORT -> $SOCKET"
python3 -I "$ROOT/docker-proxy/proxy.py" --listen "127.0.0.1:$PORT" --upstream "$SOCKET" --image "$IMAGE" &
PROXY_PID=$!
for _ in $(seq 1 50); do
  python3 -I "$ROOT/docker-proxy/proxy.py" --healthcheck --listen "127.0.0.1:$PORT" && break
  sleep 0.2
done
echo "[runner-isolation] tests Java sur le vrai Docker"
(cd "$ROOT" && mvn -B -q -pl runner-service test -Dtest=RealDockerIsolationTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Dlearnai.runner.docker-url="http://127.0.0.1:$PORT")
grep -q 'skipped="0"' "$ROOT/runner-service/target/surefire-reports/TEST-com.learnai.runner.RealDockerIsolationTest.xml" \
  || { echo "[runner-isolation] ÉCHEC : tests Docker sautés" >&2; exit 1; }
echo "[runner-isolation] tests du proxy réel"
DOCKER_PROXY_REAL_URL="http://127.0.0.1:$PORT" python3 -m unittest discover -s "$ROOT/docker-proxy/tests" -v >"$PROXY_LOG" 2>&1 \
  || { tail -n 30 "$PROXY_LOG" >&2; exit 1; }
tail -n 5 "$PROXY_LOG"
! grep -q "skipped=" "$PROXY_LOG" || { echo "[runner-isolation] ÉCHEC : tests du proxy réel sautés" >&2; exit 1; }
[ -z "$(leftovers)" ] || { echo "[runner-isolation] ÉCHEC : conteneur orphelin" >&2; exit 1; }
echo "[runner-isolation] OK : isolation vérifiée, aucun conteneur restant (docker ps -a)"
