#!/usr/bin/env bash
# Compile le projet et lance tous les tests automatisés (sans Docker ni service externe).
# DOCKER_SMOKE=1 : ajoute le contrôle de démarrage réel de la pile Docker (scripts/docker-smoke-test.sh).
# REAL_MONGO=1   : ajoute les tests sur un vrai MongoDB 4.4 sans Docker (scripts/real-mongo-tests.sh ;
#                  télécharge mongod une fois dans .cache/mongodb). Sans Docker ni REAL_MONGO, ces tests sont ignorés.
# E2E=1          : ajoute le test navigateur Playwright (scripts/e2e.sh) : connexion + tableau de bord de 100 modules
#                  en moins de 2 s (médiane, client distant simulé), SANS Docker (vrai MongoDB 4.4 local, backend,
#                  vite preview) ; télécharge Chromium (et sous Debian ses bibliothèques, sans sudo) une fois.
#                  E2E_STACK=docker : même scénario sur la pile Docker complète (comme la CI).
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

if [ "${REAL_MONGO:-0}" = "1" ]; then
  echo "== Tests sur vrai MongoDB 4.4 (mongod local, sans Docker) (REAL_MONGO=1) =="
  bash "$ROOT/scripts/real-mongo-tests.sh"
fi

if [ "${E2E:-0}" = "1" ]; then
  echo "== Test navigateur de bout en bout : 100 modules < 2 s, client distant simulé (E2E=1) =="
  bash "$ROOT/scripts/e2e.sh"
fi

if [ "${DOCKER_SMOKE:-0}" = "1" ]; then
  echo "== Démarrage Docker réel : HTTPS, redirection, CSRF, devpilot (DOCKER_SMOKE=1) =="
  bash "$ROOT/scripts/docker-smoke-test.sh"
fi

echo "== OK : compilation et tests réussis =="
