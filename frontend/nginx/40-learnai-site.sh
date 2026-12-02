#!/bin/sh
# Exécuté par l'image nginx au démarrage (/docker-entrypoint.d) : choisit la configuration HTTP ou HTTPS.
#   TLS_ENABLED=true  -> HTTPS sur 8443 (certificat TLS_CERT_FILE / TLS_KEY_FILE), 8080 redirige vers HTTPS.
#                        Certificat absent -> certificat autosigné généré pour TLS_SERVER_NAME (recette).
#   TLS_ENABLED=false -> HTTP sur 8080 (défaut ; TLS terminé par un proxy amont).
set -eu

TEMPLATE_DIR="${LEARNAI_NGINX_DIR:-/etc/nginx/learnai}"
TARGET="${NGINX_SITE_CONF:-/etc/nginx/conf.d/default.conf}"
TLS_ENABLED="${TLS_ENABLED:-false}"
CERT_DIR="${TLS_CERT_DIR:-/etc/nginx/certs}"
CERT_FILE="${TLS_CERT_FILE:-$CERT_DIR/tls.crt}"
KEY_FILE="${TLS_KEY_FILE:-$CERT_DIR/tls.key}"
SERVER_NAME="${TLS_SERVER_NAME:-localhost}"
HTTPS_PORT="${HTTPS_PUBLIC_PORT:-443}"

log() { echo "learnai-site: $*"; }

case "$TLS_ENABLED" in
  true|TRUE|1|yes)
    if [ ! -s "$CERT_FILE" ] || [ ! -s "$KEY_FILE" ]; then
      log "certificat absent : génération d'un certificat autosigné pour $SERVER_NAME (recette uniquement)"
      mkdir -p "$(dirname "$CERT_FILE")" "$(dirname "$KEY_FILE")"
      openssl req -x509 -nodes -newkey rsa:2048 -days 825 \
        -subj "/CN=$SERVER_NAME" \
        -addext "subjectAltName=DNS:$SERVER_NAME" \
        -keyout "$KEY_FILE" -out "$CERT_FILE" >/dev/null 2>&1
      chmod 600 "$KEY_FILE"
    fi
    if [ "$HTTPS_PORT" = "443" ]; then SUFFIX=""; else SUFFIX=":$HTTPS_PORT"; fi
    sed -e "s|__TLS_CERT_FILE__|$CERT_FILE|" \
        -e "s|__TLS_KEY_FILE__|$KEY_FILE|" \
        -e "s|__HTTPS_PORT_SUFFIX__|$SUFFIX|" \
        "$TEMPLATE_DIR/https.conf" > "$TARGET"
    log "HTTPS activé (8443, redirection depuis 8080 vers le port public $HTTPS_PORT)"
    ;;
  false|FALSE|0|no|"")
    cp "$TEMPLATE_DIR/http.conf" "$TARGET"
    log "HTTP sur 8080 (TLS assuré en amont)"
    ;;
  *)
    log "valeur invalide pour TLS_ENABLED : $TLS_ENABLED (attendu true ou false)" >&2
    exit 1
    ;;
esac
