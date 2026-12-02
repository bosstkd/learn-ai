#!/bin/sh
# Exécuté par l'image nginx au démarrage (/docker-entrypoint.d) : choisit la configuration HTTP ou HTTPS.
#   TLS_ENABLED=true  -> HTTPS sur 8443 (certificat TLS_CERT_FILE / TLS_KEY_FILE), 8080 redirige vers HTTPS.
#                        Certificat absent -> certificat autosigné généré pour TLS_SERVER_NAME (en attendant un
#                        vrai certificat : copié dans le volume ou obtenu par le service « acme »).
#                        HSTS (TLS_HSTS=auto|true|false) : auto = seulement si le certificat est reconnu par les
#                        autorités de TLS_CA_BUNDLE (jamais avec le certificat autosigné).
#                        Surveillance du certificat (TLS_WATCH_INTERVAL s, 0 = off) : tout changement régénère la
#                        configuration (HSTS compris) et recharge Nginx (learnai-cert-watch.sh).
#   TLS_ENABLED=false -> HTTP sur 8080 (défaut ; TLS et HSTS assurés par un proxy amont).
# TRUSTED_PROXIES : adresses/plages (CIDR, séparées par espaces ou virgules) des proxys amont de confiance ;
#   leur X-Forwarded-For donne l'adresse cliente réelle (limites par IP du backend). Vide = aucun (défaut).
# LEARNAI_SITE_RENDER_ONLY=1 : régénère seulement la configuration (appel par la surveillance).
set -eu

TEMPLATE_DIR="${LEARNAI_NGINX_DIR:-/etc/nginx/learnai}"
TARGET="${NGINX_SITE_CONF:-/etc/nginx/conf.d/default.conf}"
HEADERS_CONF="${LEARNAI_HEADERS_CONF:-/etc/nginx/learnai-security-headers.conf}"
TLS_ENABLED="${TLS_ENABLED:-false}"
CERT_DIR="${TLS_CERT_DIR:-/etc/nginx/certs}"
CERT_FILE="${TLS_CERT_FILE:-$CERT_DIR/tls.crt}"
KEY_FILE="${TLS_KEY_FILE:-$CERT_DIR/tls.key}"
SERVER_NAME="${TLS_SERVER_NAME:-localhost}"
HTTPS_PORT="${HTTPS_PUBLIC_PORT:-443}"
HSTS="${TLS_HSTS:-auto}"
HSTS_MAX_AGE="${TLS_HSTS_MAX_AGE:-31536000}"
CA_BUNDLE="${TLS_CA_BUNDLE:-/etc/ssl/certs/ca-certificates.crt}"
WATCH_INTERVAL="${TLS_WATCH_INTERVAL:-60}"
WATCH_STATE="${TLS_WATCH_STATE:-/var/run/learnai-cert.sum}"
WATCHER="${LEARNAI_CERT_WATCHER:-/usr/local/bin/learnai-cert-watch.sh}"
RENDER_ONLY="${LEARNAI_SITE_RENDER_ONLY:-0}"
REAL_IP_CONF="${LEARNAI_REAL_IP_CONF:-/etc/nginx/learnai-real-ip.conf}"
TRUSTED_PROXIES="${TRUSTED_PROXIES:-}"

log() { echo "learnai-site: $*"; }
die() { log "$*" >&2; exit 1; }

# Empreinte du couple certificat + clé (partagée avec learnai-cert-watch.sh).
fingerprint() { cat "$CERT_FILE" "$KEY_FILE" 2>/dev/null | cksum; }

# Certificat reconnu par une autorité de confiance (chaîne complète, non expiré) : jamais un autosigné.
trusted_certificate() {
  [ -s "$CA_BUNDLE" ] && openssl verify -CAfile "$CA_BUNDLE" -untrusted "$CERT_FILE" "$CERT_FILE" >/dev/null 2>&1
}

write_headers() { # write_headers on|off
  if [ "$1" = "on" ]; then
    printf '%s\n%s\n' "# Généré par 40-learnai-site.sh : HSTS (certificat de confiance ou TLS_HSTS=true)." \
      "add_header Strict-Transport-Security \"max-age=$HSTS_MAX_AGE\" always;" > "$HEADERS_CONF"
  else
    printf '%s\n' "# Généré par 40-learnai-site.sh : aucun en-tête HSTS (HTTP, certificat non reconnu ou TLS_HSTS=false)." \
      > "$HEADERS_CONF"
  fi
}

# Proxys amont de confiance : Nginx remplace $remote_addr par l'adresse la plus à droite de X-Forwarded-For
# qui n'est pas un proxy de confiance (real_ip_recursive) ; une valeur forgée par le client reste ignorée.
write_real_ip() {
  proxies=$(printf '%s' "$TRUSTED_PROXIES" | tr ',' ' ')
  {
    echo "# Généré par 40-learnai-site.sh à partir de TRUSTED_PROXIES."
    if [ -n "$(printf '%s' "$proxies" | tr -d ' ')" ]; then
      for proxy in $proxies; do
        case "$proxy" in
          *[!0-9A-Fa-f.:/]*) die "valeur invalide dans TRUSTED_PROXIES : $proxy (adresse IP ou plage CIDR attendue)" ;;
        esac
        echo "set_real_ip_from $proxy;"
      done
      echo "real_ip_header X-Forwarded-For;"
      echo "real_ip_recursive on;"
    fi
  } > "$REAL_IP_CONF.tmp" || exit 1
  mv "$REAL_IP_CONF.tmp" "$REAL_IP_CONF"
  if grep -q set_real_ip_from "$REAL_IP_CONF"; then
    log "adresse cliente lue dans X-Forwarded-For des proxys de confiance : $proxies"
  fi
}
write_real_ip

case "$TLS_ENABLED" in
  true|TRUE|1|yes)
    case "$HSTS" in
      auto|true|false) ;;
      *) die "valeur invalide pour TLS_HSTS : $HSTS (attendu auto, true ou false)" ;;
    esac
    case "$HSTS_MAX_AGE" in
      ''|*[!0-9]*) die "valeur invalide pour TLS_HSTS_MAX_AGE : $HSTS_MAX_AGE (secondes)" ;;
    esac
    case "$WATCH_INTERVAL" in
      ''|*[!0-9]*) die "valeur invalide pour TLS_WATCH_INTERVAL : $WATCH_INTERVAL (secondes, 0 = désactivé)" ;;
    esac
    if [ ! -s "$CERT_FILE" ] || [ ! -s "$KEY_FILE" ]; then
      log "certificat absent : génération d'un certificat autosigné pour $SERVER_NAME (avertissement du navigateur" \
        "jusqu'à l'installation d'un vrai certificat, voir docs/02-installation.md)"
      mkdir -p "$(dirname "$CERT_FILE")" "$(dirname "$KEY_FILE")"
      openssl req -x509 -nodes -newkey rsa:2048 -days 825 \
        -subj "/CN=$SERVER_NAME" \
        -addext "subjectAltName=DNS:$SERVER_NAME" \
        -keyout "$KEY_FILE" -out "$CERT_FILE" >/dev/null 2>&1
      chmod 600 "$KEY_FILE"
    fi
    if [ "$HTTPS_PORT" = "443" ]; then SUFFIX=""; else SUFFIX=":$HTTPS_PORT"; fi
    if [ "$HSTS" = "true" ] || { [ "$HSTS" = "auto" ] && trusted_certificate; }; then
      write_headers on
      if [ "$HSTS" = "true" ] && ! trusted_certificate; then
        log "ATTENTION : HSTS forcé avec un certificat non reconnu : l'avertissement du navigateur ne pourra plus être accepté"
      fi
      log "HSTS activé (max-age=$HSTS_MAX_AGE)"
    else
      write_headers off
      log "HSTS désactivé (TLS_HSTS=$HSTS, certificat non reconnu par une autorité de confiance ou HSTS refusé)"
    fi
    sed -e "s|__TLS_CERT_FILE__|$CERT_FILE|" \
        -e "s|__TLS_KEY_FILE__|$KEY_FILE|" \
        -e "s|__HTTPS_PORT_SUFFIX__|$SUFFIX|" \
        "$TEMPLATE_DIR/https.conf" > "$TARGET"
    log "HTTPS activé (8443, redirection depuis 8080 vers le port public $HTTPS_PORT)"
    if [ "$RENDER_ONLY" != "1" ]; then
      mkdir -p "$(dirname "$WATCH_STATE")"
      fingerprint > "$WATCH_STATE"
      if [ "$WATCH_INTERVAL" != "0" ]; then
        # Processus de fond : survit à ce script (Nginx devient le processus principal du conteneur).
        sh "$WATCHER" &
        log "surveillance du certificat toutes les ${WATCH_INTERVAL} s (rechargement automatique de Nginx)"
      fi
    fi
    ;;
  false|FALSE|0|no|"")
    write_headers off
    cp "$TEMPLATE_DIR/http.conf" "$TARGET"
    log "HTTP sur 8080 (TLS assuré en amont)"
    ;;
  *)
    die "valeur invalide pour TLS_ENABLED : $TLS_ENABLED (attendu true ou false)"
    ;;
esac
