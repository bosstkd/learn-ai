#!/usr/bin/env bash
# Recette de LIVRAISON en une commande (story #111), à lancer après chaque déploiement de test par DevPilot ou par
# l'opérateur, depuis une machine qui voit l'application déployée :
#   scripts/delivery-acceptance.sh https://hote/test/learn-ai/      (ou E2E_BASE_URL=...)
# 1. lit ENV_FILE (défaut .env, jamais versionné) : compte de recette ACCEPTANCE_ACCOUNT_EMAIL/_PASSWORD(_FILE), ou
#    E2E_EMAIL/E2E_PASSWORD (prioritaires) ; absent => code 4 avec la marche à suivre ;
# 2. vérifie que l'application répond (<url>api/health = UP ; sinon code 3) ;
# 3. rejoue le test de copie contre elle : E2E_STACK=remote scripts/e2e.sh (E2E_SCRIPT le remplace, tests) ;
# 4. rappelle l'état des vérifications MANUELLES par lecteurs d'écran (scripts/screen-reader-check.py) ;
# 5. écrit le compte rendu JSON daté dans DELIVERY_REPORT_DIR (défaut delivery-reports/, ignoré par git) : URL,
#    commit, santé, compte utilisé (email seulement), résultat du test, état des lecteurs d'écran.
# Code de sortie : 0 = recette automatique réussie ; 2 = URL invalide ; 3 = application injoignable ; 4 = compte de
# recette absent ; autre = code du test de copie. Le mot de passe n'est jamais affiché ni écrit.
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ENV_FILE="${ENV_FILE:-$ROOT/.env}"
REPORT_DIR="${DELIVERY_REPORT_DIR:-$ROOT/delivery-reports}"
CURL="${CURL:-curl}"
E2E_SCRIPT="${E2E_SCRIPT:-$ROOT/scripts/e2e.sh}"
log() { echo "delivery-acceptance: $*"; }
fail() { code="$1"; shift; echo "delivery-acceptance: $*" >&2; exit "$code"; }

if [ -f "$ENV_FILE" ]; then
  set -a
  # shellcheck disable=SC1090
  . "$ENV_FILE"
  set +a
fi
URL="${1:-${E2E_BASE_URL:-}}"
case "$URL" in
  http://*/|https://*/) ;;
  *) fail 2 "adresse de l'application déployée attendue en argument (ou E2E_BASE_URL), absolue et finie par / : ex. https://hote/test/learn-ai/" ;;
esac

EMAIL="${E2E_EMAIL:-${ACCEPTANCE_ACCOUNT_EMAIL:-}}"
PASSWORD="${E2E_PASSWORD:-${ACCEPTANCE_ACCOUNT_PASSWORD:-}}"
if [ -z "$PASSWORD" ] && [ -z "${E2E_EMAIL:-}" ] && [ -n "${ACCEPTANCE_ACCOUNT_PASSWORD_FILE:-}" ] \
    && [ -r "$ACCEPTANCE_ACCOUNT_PASSWORD_FILE" ]; then
  PASSWORD="$(cat "$ACCEPTANCE_ACCOUNT_PASSWORD_FILE")"
fi
if [ -z "$EMAIL" ] || [ -z "$PASSWORD" ]; then
  fail 4 "aucun compte de recette : ajouter ACCEPTANCE_ACCOUNT_EMAIL et ACCEPTANCE_ACCOUNT_PASSWORD à $ENV_FILE
delivery-acceptance: (le même .env que l'environnement déployé), redémarrer le backend, puis relancer
delivery-acceptance: (docs/06-recette-de-livraison.md, « Préparer le compte de recette »)."
fi

log "santé de $URL"
health="$("$CURL" -fsS --max-time "${DELIVERY_HEALTH_TIMEOUT:-20}" "${URL}api/health" 2>/dev/null || true)"
case "$health" in
  *'"UP"'*) log "application joignable (UP)" ;;
  *) fail 3 "${URL}api/health ne répond pas UP : l'application déployée est injoignable ou pas prête. Rien n'a été testé." ;;
esac

log "test de copie contre l'application déployée (compte $EMAIL)"
E2E_STACK=remote E2E_BASE_URL="$URL" E2E_EMAIL="$EMAIL" E2E_PASSWORD="$PASSWORD" bash "$E2E_SCRIPT"
rc=$?
unset PASSWORD E2E_PASSWORD ACCEPTANCE_ACCOUNT_PASSWORD

readers="$(python3 "$ROOT/scripts/screen-reader-check.py" --root "$ROOT" check 2>/dev/null | tail -n 1)"
commit="$(git -C "$ROOT" rev-parse HEAD 2>/dev/null || echo unknown)"
mkdir -p "$REPORT_DIR"
stamp="$(date -u +%Y%m%dT%H%M%SZ)"
report="$REPORT_DIR/delivery-$stamp.json"
REPORT="$report" URL="$URL" EMAIL="$EMAIL" RC="$rc" COMMIT="$commit" READERS="$readers" python3 - <<'PY'
import datetime, json, os
rc = int(os.environ["RC"])
json.dump({
    "date": datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
    "baseUrl": os.environ["URL"],
    "commit": os.environ["COMMIT"],
    "health": "UP",
    "acceptanceAccount": os.environ["EMAIL"],
    "copyTest": {"result": "passed" if rc == 0 else "failed", "exitCode": rc},
    "screenReaders": os.environ["READERS"],
    "manualStepsLeft": ["screen reader check (docs/06-recette-de-livraison.md), recorded with "
                        "scripts/screen-reader-check.py record"],
}, open(os.environ["REPORT"], "w", encoding="utf-8"), indent=2, ensure_ascii=False)
PY
log "compte rendu : $report"
log "lecteurs d'écran : $readers"
if [ "$rc" = "0" ]; then
  log "recette automatique RÉUSSIE contre $URL"
else
  log "recette automatique ÉCHOUÉE (code $rc) : trace dans e2e/test-results/" >&2
fi
exit "$rc"
