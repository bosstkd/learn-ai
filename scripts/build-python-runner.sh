#!/usr/bin/env bash
# Story #248 : construction VERSIONNÉE de l'image d'exécution : learnai-python-runner:<python-runner/VERSION>.
# Toute modification de python-runner/ (requirements.txt, run.py, Dockerfile) => incrémenter VERSION (le tag existant
# n'est jamais réécrit sans --force). Options : --run-tests (RUN_TESTS=true), --force. DOCKER surchargeable (tests).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DOCKER="${DOCKER:-docker}"
RUN_TESTS=false
FORCE=0
for arg in "$@"; do
  case "$arg" in
    --run-tests) RUN_TESTS=true ;;
    --force) FORCE=1 ;;
    *) echo "option inconnue : $arg" >&2; exit 2 ;;
  esac
done
VERSION="$(tr -d '[:space:]' < "$ROOT/python-runner/VERSION")"
[[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "python-runner/VERSION invalide : $VERSION" >&2; exit 2; }
IMAGE="learnai-python-runner:$VERSION"
REVISION="$(git -C "$ROOT" rev-parse --short HEAD 2>/dev/null || echo unknown)"
if [ "$FORCE" != "1" ] && "$DOCKER" image inspect "$IMAGE" >/dev/null 2>&1; then
  existing="$("$DOCKER" image inspect --format '{{ index .Config.Labels "org.opencontainers.image.revision" }}' "$IMAGE" 2>/dev/null || true)"
  if [ -n "$existing" ] && [ "$existing" != "$REVISION" ] && ! git -C "$ROOT" diff --quiet "$existing" -- python-runner 2>/dev/null; then
    echo "$IMAGE existe déjà avec un autre contenu (révision $existing) : incrémenter python-runner/VERSION (ou --force)" >&2
    exit 3
  fi
fi
"$DOCKER" build --build-arg "RUN_TESTS=$RUN_TESTS" --build-arg "RUNNER_VERSION=$VERSION" \
  --label "org.opencontainers.image.revision=$REVISION" -t "$IMAGE" "$ROOT/python-runner"
echo "image construite : $IMAGE (révision $REVISION)"
