#!/usr/bin/env bash
# Compile le projet et lance tous les tests automatisés (sans Docker ni service externe).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"

echo "== Backend : compilation + tests (Maven) =="
(cd "$ROOT/backend" && mvn -B -q verify)

echo "== Frontend : installation, tests (Vitest) et build (Vite) =="
cd "$ROOT/frontend"
npm ci --no-audit --no-fund
npm test
BASE_HREF=/test/learn-ai/ npm run build

echo "== OK : compilation et tests réussis =="
