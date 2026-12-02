#!/bin/sh
# Surveillance du certificat TLS (lancée en arrière-plan par 40-learnai-site.sh en HTTPS) : dès que tls.crt ou
# tls.key change (copie manuelle dans le volume web-certs ou renouvellement par le service « acme »), la
# configuration est régénérée (HSTS selon le nouveau certificat), validée par `nginx -t`, puis Nginx est
# rechargé sans coupure. Configuration invalide (ex. clé et certificat pas encore cohérents pendant une copie) :
# rien n'est rechargé, nouvel essai au tour suivant.
# À chaque contrôle, l'entretien du certificat (LEARNAI_SITE_MODE=certificate de 40-learnai-site.sh) renouvelle le
# certificat de l'autorité locale avant son expiration et signale (une fois par jour) un certificat fourni qui
# expire bientôt ; le renouvellement change l'empreinte et suit donc le même chemin (nginx -t puis reload).
# Usage : learnai-cert-watch.sh [--once]   (--once : un seul contrôle, pour les tests)
set -u

SITE_SCRIPT="${LEARNAI_SITE_SCRIPT:-/docker-entrypoint.d/40-learnai-site.sh}"
CERT_DIR="${TLS_CERT_DIR:-/etc/nginx/certs}"
CERT_FILE="${TLS_CERT_FILE:-$CERT_DIR/tls.crt}"
KEY_FILE="${TLS_KEY_FILE:-$CERT_DIR/tls.key}"
WATCH_STATE="${TLS_WATCH_STATE:-/var/run/learnai-cert.sum}"
WATCH_INTERVAL="${TLS_WATCH_INTERVAL:-60}"

log() { echo "learnai-cert-watch: $*"; }
fingerprint() { cat "$CERT_FILE" "$KEY_FILE" 2>/dev/null | cksum; }

check_once() {
  LEARNAI_SITE_MODE=certificate sh "$SITE_SCRIPT" || log "entretien du certificat en échec : nouvel essai au prochain contrôle"
  current="$(fingerprint)"
  previous="$(cat "$WATCH_STATE" 2>/dev/null || true)"
  [ "$current" = "$previous" ] && return 0
  if [ ! -s "$CERT_FILE" ] || [ ! -s "$KEY_FILE" ]; then
    log "certificat ou clé absent : configuration conservée"
    return 0
  fi
  log "certificat modifié : régénération de la configuration"
  if ! LEARNAI_SITE_RENDER_ONLY=1 sh "$SITE_SCRIPT"; then
    log "régénération en échec : nouvel essai au prochain contrôle"
    return 1
  fi
  if ! output="$(nginx -t 2>&1)"; then
    log "configuration refusée par nginx -t (nouvel essai au prochain contrôle) : $output"
    return 1
  fi
  nginx -s reload && echo "$current" > "$WATCH_STATE" && log "Nginx rechargé avec le nouveau certificat"
}

if [ "${1:-}" = "--once" ]; then
  check_once
  exit $?
fi
while sleep "$WATCH_INTERVAL"; do
  check_once || true
done
