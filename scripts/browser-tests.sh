#!/usr/bin/env bash
# Tests de mise en page du front dans un VRAI navigateur (mode navigateur de Vitest, fournisseur Playwright,
# Chromium headless) : frontend/tests-browser/*.browser.test.js (story #106 : bouton « Copy » des blocs de code
# à 1280 et 375 px). Sans Docker ni sudo : Chromium dans ~/.cache/ms-playwright (« npx playwright install
# chromium », même version que e2e/), bibliothèques système manquantes extraites sous Debian/Ubuntu dans
# .cache/e2e-browser-libs (scripts/e2e-browser-libs.py ; BROWSER_LIBS=off si elles sont déjà installées).
#
# Usage : scripts/browser-tests.sh [--captures <dossier>]   (frontend/node_modules installé au préalable)
#         scripts/browser-tests.sh --supported              (code 0 si la plate-forme le permet, sinon la raison)
# --captures : enregistre aussi les captures de revue (leçon, points clés, correction d'examen, 1280 et 375 px).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
FRONTEND="$ROOT/frontend"
NPX="${NPX:-npx}"

supported() {
  local os arch distro=""
  os="${BROWSER_UNAME_S:-$(uname -s)}"
  arch="${BROWSER_UNAME_M:-$(uname -m)}"
  command -v node >/dev/null 2>&1 || { echo "browser-tests: node introuvable" >&2; return 1; }
  case "$os" in
    Darwin) return 0 ;;
    Linux) ;;
    *) echo "browser-tests: système $os non pris en charge" >&2; return 1 ;;
  esac
  [ "$arch" = "x86_64" ] || { echo "browser-tests: architecture $arch non prise en charge (Chromium headless shell linux64)" >&2; return 1; }
  [ "${BROWSER_LIBS:-auto}" = "off" ] && return 0
  command -v python3 >/dev/null 2>&1 || { echo "browser-tests: python3 introuvable" >&2; return 1; }
  distro="$(sed -n 's/^ID=//p' "${BROWSER_OS_RELEASE:-/etc/os-release}" 2>/dev/null | tr -d '"')"
  case "$distro" in
    debian|ubuntu)
      for tool in gpgv dpkg-deb dpkg-query ldd; do
        command -v "$tool" >/dev/null 2>&1 || { echo "browser-tests: $tool introuvable" >&2; return 1; }
      done
      return 0 ;;
    *) echo "browser-tests: distribution ${distro:-inconnue} : installer « npx playwright install-deps chromium » puis BROWSER_LIBS=off" >&2
       return 1 ;;
  esac
}

if [ "${1:-}" = "--supported" ]; then
  supported
  exit $?
fi

CAPTURES=""
if [ "${1:-}" = "--captures" ]; then
  [ -n "${2:-}" ] || { echo "usage : $0 --captures <dossier>" >&2; exit 2; }
  mkdir -p "$2"
  CAPTURES="$(cd "$2" && pwd)"
elif [ -n "${1:-}" ]; then
  echo "usage : $0 [--captures <dossier>] | --supported" >&2
  exit 2
fi

(cd "$FRONTEND" && "$NPX" playwright install chromium)

if [ "$(uname -s)" = "Linux" ] && [ "${BROWSER_LIBS:-auto}" != "off" ]; then
  # Table « bibliothèque -> paquet » lue dans le Playwright de e2e/ (même version que celui du front).
  [ -d "$ROOT/e2e/node_modules/playwright-core" ] || npm ci --prefix "$ROOT/e2e" --no-audit --no-fund
  shell="$(ls -d "${PLAYWRIGHT_BROWSERS_PATH:-$HOME/.cache/ms-playwright}"/chromium_headless_shell-*/chrome-headless-shell-linux64/chrome-headless-shell 2>/dev/null | sort -V | tail -1)"
  if [ -n "$shell" ]; then
    libs="$(python3 "$ROOT/scripts/e2e-browser-libs.py" "$shell" "$ROOT/.cache/e2e-browser-libs")"
    [ -z "$libs" ] || export LD_LIBRARY_PATH="$libs${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
  fi
fi

cd "$FRONTEND"
if [ -n "$CAPTURES" ]; then
  rm -rf tests-browser/__captures__
  VITE_CAPTURES=__captures__ npm run test:browser
  cp tests-browser/__captures__/*.png "$CAPTURES"/
  echo "captures : $CAPTURES"
else
  npm run test:browser
fi
