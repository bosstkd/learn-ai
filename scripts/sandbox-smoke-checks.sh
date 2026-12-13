#!/usr/bin/env bash
# Story #156 : contrôles RÉELS du bac à sable des exercices de code (file de fichiers partagée avec le backend).
# Appelé par scripts/docker-smoke-test.sh pour chaque pile démarrée (DOCKER_SMOKE=1, job CI « images ») avec des
# préfixes `docker compose ... exec -T <service>` ; exécuté aussi SANS Docker par deploy-tests/sandbox-smoke.test.mjs
# contre un vrai sandbox_server.py local (préfixes vides).
#
#   1. battement du serveur : récent, uid du SERVEUR = SANDBOX_EXPECTED_UID (1001 : pas root, pas nobody), isolation
#      mesurée (Landlock exigé si SANDBOX_EXPECTED_ISOLATION=landlock) ;
#   2. un travail déposé PAR LE BACKEND (son utilisateur, écrit puis renommé comme SandboxQueueRunner) est exécuté :
#      statut ok, 2/2 tests, résultat écrit par l'uid attendu et relisible/supprimable par le backend ;
#   3. un travail qui tente de lire la file partagée (battement) depuis le code de l'apprenant est REFUSÉ.
#
# Variables : SANDBOX_EXEC (préfixe de commande dans le conteneur sandbox ; vide = local), BACKEND_EXEC (idem
# backend), SANDBOX_QUEUE (/var/lib/learnai-sandbox), SANDBOX_EXPECTED_UID (1001), SANDBOX_EXPECTED_ISOLATION
# (landlock | kernel (story #161 : Landlock ou noyau gVisor) | any, défaut landlock), SANDBOX_SMOKE_LABEL (sandbox),
# SANDBOX_SMOKE_TIMEOUT (30 s), SANDBOX_SMOKE_REPORT (story #161 : fichier auquel une ligne JSON {label, uid,
# isolation, runIsolation, escapeBlocked, at} est AJOUTÉE si tout passe : preuve d'un passage réel, gardée par la CI).
# Prérequis : python3 sur la machine qui lance le script (lecture du JSON). Code non nul au premier échec.
set -euo pipefail

QUEUE="${SANDBOX_QUEUE:-/var/lib/learnai-sandbox}"
EXPECTED_UID="${SANDBOX_EXPECTED_UID:-1001}"
EXPECTED_ISOLATION="${SANDBOX_EXPECTED_ISOLATION:-landlock}"
LABEL="${SANDBOX_SMOKE_LABEL:-sandbox}"
TIMEOUT="${SANDBOX_SMOKE_TIMEOUT:-30}"
read -r -a SANDBOX_CMD <<< "${SANDBOX_EXEC:-}"
read -r -a BACKEND_CMD <<< "${BACKEND_EXEC:-}"

log() { echo "[smoke] $*"; }
fail() { echo "[smoke] ÉCHEC : $LABEL : $*" >&2; exit 1; }
in_backend() { "${BACKEND_CMD[@]+"${BACKEND_CMD[@]}"}" "$@"; }
in_sandbox() { "${SANDBOX_CMD[@]+"${SANDBOX_CMD[@]}"}" "$@"; }
json_field() { # json_field <expression python sur d> (JSON sur l'entrée standard)
  python3 -c 'import json, sys
d = json.load(sys.stdin)
print(eval(sys.argv[1], {"d": d}))' "$1"
}

case "$EXPECTED_ISOLATION" in landlock|kernel|any) ;; *) fail "SANDBOX_EXPECTED_ISOLATION doit valoir landlock, kernel ou any" ;; esac
isolated() { # isolated <isolation mesurée> : conforme à l'attente ?
  case "$EXPECTED_ISOLATION:$1" in
    any:*|landlock:landlock-v*|kernel:landlock-v*|kernel:gvisor*) return 0 ;;
    *) return 1 ;;
  esac
}
case "$EXPECTED_ISOLATION" in landlock) WANTED="Landlock" ;; kernel) WANTED="Landlock ou gVisor" ;; *) WANTED="any" ;; esac
command -v python3 >/dev/null 2>&1 || fail "python3 est requis"

# --- 1. Battement : serveur vivant, uid, isolation ------------------------------------------------------------
beat=""
for _ in $(seq 1 "$TIMEOUT"); do
  beat="$(in_backend cat "$QUEUE/heartbeat" 2>/dev/null || true)"
  [ -n "$beat" ] && break
  sleep 1
done
[ -n "$beat" ] || fail "aucun battement dans $QUEUE/heartbeat (bac à sable arrêté ou file non partagée)"
age="$(printf '%s' "$beat" | json_field 'int(__import__("time").time() * 1000) - d["at"]')"
[ "$age" -le 15000 ] || fail "battement vieux de ${age} ms"
server_uid="$(printf '%s' "$beat" | json_field 'd.get("uid", "absent")')"
[ "$server_uid" = "$EXPECTED_UID" ] || fail "le serveur tourne sous l'uid $server_uid (attendu $EXPECTED_UID)"
isolation="$(printf '%s' "$beat" | json_field 'd.get("isolation", "absent")')"
isolated "$isolation" || fail "isolation $WANTED absente : $isolation"
log "OK  $LABEL : serveur vivant sous l'uid $server_uid, isolation $isolation"
if [ -n "${SANDBOX_EXEC:-}" ]; then
  exec_uid="$(in_sandbox id -u)"
  [ "$exec_uid" = "$EXPECTED_UID" ] || fail "le conteneur sandbox s'exécute sous l'uid $exec_uid (attendu $EXPECTED_UID)"
fi

# --- 2. et 3. Travaux déposés par le backend -----------------------------------------------------------------
submit() { # submit <id> <code> <test> : JSON écrit à côté puis renommé (comme SandboxQueueRunner)
  python3 -c 'import json, sys, time
print(json.dumps({"id": sys.argv[1], "code": sys.argv[2], "timeoutSeconds": 5,
                  "submittedAt": int(time.time() * 1000),
                  "tests": [{"name": "first", "code": sys.argv[3]}, {"name": "second", "code": "assert True"}]}))' \
    "$1" "$2" "$3" \
    | in_backend sh -c 'cat > "$1/jobs/$2.json.tmp" && mv "$1/jobs/$2.json.tmp" "$1/jobs/$2.json"' submit "$QUEUE" "$1" \
    || fail "le backend ne peut pas déposer un travail dans $QUEUE/jobs"
}
result_of() { # result_of <id> : attend results/<id>.json, l'affiche puis le supprime (droits du backend)
  local out=""
  for _ in $(seq 1 $((TIMEOUT * 4))); do
    out="$(in_backend cat "$QUEUE/results/$1.json" 2>/dev/null || true)"
    [ -n "$out" ] && break
    sleep 0.25
  done
  [ -n "$out" ] || fail "aucun résultat pour le travail $1"
  local owner
  owner="$(in_backend stat -c %u "$QUEUE/results/$1.json")"
  [ "$owner" = "$EXPECTED_UID" ] || fail "résultat écrit par l'uid $owner (attendu $EXPECTED_UID)"
  in_backend rm -f "$QUEUE/results/$1.json" || fail "le backend ne peut pas supprimer le résultat $1"
  printf '%s' "$out"
}

RUN_ID="smoke-$(date +%s)-$RANDOM"
submit "$RUN_ID-ok" 'def square(x):
    return x * x' 'assert square(3) == 9'
ok="$(result_of "$RUN_ID-ok")"
summary="$(printf '%s' "$ok" | json_field '"%s %s/%s" % (d["status"], d["passed"], d["total"])')"
[ "$summary" = "ok 2/2" ] || fail "exécution réelle : $summary (attendu ok 2/2) : $ok"
run_isolation="$(printf '%s' "$ok" | json_field 'd.get("isolation")')"
isolated "$run_isolation" || fail "exécution non isolée par $WANTED : $run_isolation"
log "OK  $LABEL : travail déposé par le backend exécuté (2/2, isolation $run_isolation), résultat de l'uid $EXPECTED_UID"

submit "$RUN_ID-escape" '' "open('$QUEUE/heartbeat').read()"
escape="$(result_of "$RUN_ID-escape")"
verdict="$(printf '%s' "$escape" | json_field '"%s|%s" % (d["tests"][0]["passed"], d["tests"][0]["message"])')"
case "$verdict" in
  False\|*Blocked*) ;;
  *) fail "le code de l'apprenant a pu lire la file partagée : $verdict" ;;
esac
log "OK  $LABEL : la file partagée est inaccessible au code de l'apprenant"
if [ -n "${SANDBOX_SMOKE_REPORT:-}" ]; then
  python3 -c 'import json, sys, time
print(json.dumps({"label": sys.argv[1], "uid": int(sys.argv[2]), "isolation": sys.argv[3], "runIsolation": sys.argv[4],
                  "expectedIsolation": sys.argv[5], "escapeBlocked": True, "at": int(time.time() * 1000)}))' \
    "$LABEL" "$server_uid" "$isolation" "$run_isolation" "$EXPECTED_ISOLATION" >> "$SANDBOX_SMOKE_REPORT"
  log "OK  $LABEL : passage consigné dans $SANDBOX_SMOKE_REPORT"
fi
