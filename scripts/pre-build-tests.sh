#!/usr/bin/env bash
# Story #46 : tests à passer AVANT la construction des images Docker (appelé par scripts/deploy.sh, comme la CI
# où le job « images » dépend des jobs de tests). Lance :
#   1. les tests Java : réacteur racine, `mvn -B -pl prose-markdown,backend test` (MongoDB en mémoire, sans Docker) ;
#   2. les tests Vitest : `npm ci` puis `npm test` dans frontend/.
# S'arrête au premier échec (code non nul) : aucune image n'est alors construite.
# Surcharges (tests deploy-tests, ou commandes adaptées à la machine) : PRE_BUILD_JAVA_TESTS, PRE_BUILD_FRONT_INSTALL,
# PRE_BUILD_FRONT_TESTS (commandes complètes, exécutées par bash -c).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"

need() {
  if ! command -v "$1" > /dev/null 2>&1; then
    echo "pre-build-tests: $1 introuvable : $2 (installer $3, ou lancer les tests sur une autre machine puis" >&2
    echo "pre-build-tests: scripts/deploy.sh --skip-tests)." >&2
    exit 1
  fi
}

java_cmd="${PRE_BUILD_JAVA_TESTS:-}"
if [ -z "$java_cmd" ]; then
  need mvn "tests Java impossibles" "Java 17 et Maven"
  java_cmd="mvn -B -q -pl prose-markdown,backend test"
fi
echo "pre-build-tests: tests Java (backend) : $java_cmd"
(cd "$ROOT" && bash -c "$java_cmd") || { echo "pre-build-tests: ÉCHEC des tests Java : images non construites." >&2; exit 1; }

install_cmd="${PRE_BUILD_FRONT_INSTALL:-}"
front_cmd="${PRE_BUILD_FRONT_TESTS:-}"
if [ -z "$install_cmd" ] || [ -z "$front_cmd" ]; then
  need npm "tests Vitest impossibles" "Node.js 22"
fi
install_cmd="${install_cmd:-npm ci --no-audit --no-fund}"
front_cmd="${front_cmd:-npm test}"
echo "pre-build-tests: dépendances du frontend : $install_cmd"
(cd "$ROOT/frontend" && bash -c "$install_cmd") || { echo "pre-build-tests: ÉCHEC de l'installation du frontend : images non construites." >&2; exit 1; }
echo "pre-build-tests: tests Vitest (frontend) : $front_cmd"
(cd "$ROOT/frontend" && bash -c "$front_cmd") || { echo "pre-build-tests: ÉCHEC des tests Vitest : images non construites." >&2; exit 1; }
echo "pre-build-tests: tests Java et Vitest réussis."
