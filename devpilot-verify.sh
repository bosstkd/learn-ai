#!/usr/bin/env bash
# Compile le projet et lance tous les tests automatisés (sans Docker ni service externe).
# DOCKER_SMOKE=1 : ajoute le contrôle de démarrage réel de la pile Docker (scripts/docker-smoke-test.sh).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"

echo "== Backend : compilation + tests (Maven) =="
(cd "$ROOT/backend" && mvn -B -q verify)

echo "== Configuration de déploiement : compose (YAML), Dockerfiles, Nginx/TLS/HSTS, ACME (node:test) =="
npm ci --prefix "$ROOT/deploy-tests" --no-audit --no-fund
node --test "$ROOT"/deploy-tests/*.test.mjs

echo "== Frontend : installation, tests (Vitest) et build (Vite) =="
cd "$ROOT/frontend"
npm ci --no-audit --no-fund
npm test
BASE_HREF=/test/learn-ai/ npm run build
npm run check:bundle

if [ "${DOCKER_SMOKE:-0}" = "1" ]; then
  echo "== Démarrage Docker réel : HTTPS, redirection, CSRF, devpilot (DOCKER_SMOKE=1) =="
  bash "$ROOT/scripts/docker-smoke-test.sh"
fi

echo "== OK : compilation et tests réussis =="
