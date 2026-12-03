#!/bin/sh
# Exécuté par l'image nginx au démarrage (/docker-entrypoint.d) : choisit la configuration HTTP ou HTTPS.
#   TLS_ENABLED=true  -> HTTPS sur 8443 (certificat TLS_CERT_FILE / TLS_KEY_FILE), 8080 redirige vers HTTPS.
#                        Certificat absent -> AUTORITÉ LOCALE (TLS_LOCAL_CA_DIR, persistante dans le volume, limitée
#                        aux noms de TLS_SERVER_NAME par nameConstraints) qui émet le certificat du site ; une fois
#                        son certificat (servi sur /learnai-local-ca.crt) installé dans le navigateur ou le système,
#                        plus d'avertissement. Ce certificat local est renouvelé automatiquement
#                        TLS_RENEW_BEFORE_DAYS jours avant expiration (ou si TLS_SERVER_NAME change) ; un certificat
#                        fourni (copié, service acme) n'est jamais remplacé : avertissement quotidien dans le journal
#                        avant son expiration.
#                        HSTS (TLS_HSTS=auto|true|false) : auto = seulement si le certificat est reconnu par les
#                        autorités de TLS_CA_BUNDLE (système) ou de TLS_TRUSTED_CA_FILE (autorité interne
#                        d'entreprise déployée sur les postes), jamais avec l'autorité locale.
#                        TLS_HSTS_INCLUDE_SUBDOMAINS / TLS_HSTS_PRELOAD (false) complètent l'en-tête.
#                        Surveillance du certificat (TLS_WATCH_INTERVAL s, 0 = off) : renouvellement local, alertes
#                        d'expiration ; tout changement régénère la configuration (HSTS compris) et recharge Nginx
#                        (learnai-cert-watch.sh).
#   TLS_ENABLED=false -> HTTP sur 8080 (défaut ; TLS et HSTS assurés par un proxy amont).
# TRUSTED_PROXIES : adresses/plages (CIDR, séparées par espaces ou virgules) des proxys amont de confiance ;
#   leur X-Forwarded-For donne l'adresse cliente réelle (limites par IP du backend). Vide = aucun (défaut).
#   Requête d'un de ces proxys SANS X-Forwarded-For : l'adresse vue est celle du proxy, commune à tous les
#   visiteurs ; Nginx le signale au backend (en-tête X-LearnAI-Shared-Address = SECRET partagé avec le backend,
#   fichier généré learnai-client-address.conf) qui applique alors des limites adaptées au lieu de bloquer tout le
#   monde. Secret : SHARED_ADDRESS_SECRET, sinon contenu de SHARED_ADDRESS_SECRET_FILE (fichier généré par le
#   backend sur un volume partagé, monté en lecture seule ici) ; sans secret, l'adresse partagée n'est pas signalée
#   (avertissement). Un client qui joint le backend directement ne peut pas forger l'en-tête.
# LEARNAI_SITE_RENDER_ONLY=1 : régénère seulement la configuration (appel par la surveillance).
# LEARNAI_SITE_MODE=certificate : seulement l'entretien du certificat (renouvellement local, alerte d'expiration),
#   jamais d'émission si absent (appel périodique par la surveillance).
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
HSTS_INCLUDE_SUBDOMAINS="${TLS_HSTS_INCLUDE_SUBDOMAINS:-false}"
HSTS_PRELOAD="${TLS_HSTS_PRELOAD:-false}"
CA_BUNDLE="${TLS_CA_BUNDLE:-/etc/ssl/certs/ca-certificates.crt}"
TRUSTED_CA_FILE="${TLS_TRUSTED_CA_FILE:-$CERT_DIR/trusted-ca.pem}"
LOCAL_CA_DIR="${TLS_LOCAL_CA_DIR:-$CERT_DIR/local-ca}"
# Copie publique du certificat de l'autorité (le dossier de l'autorité, qui contient sa clé, reste en 700 :
# illisible par les processus de Nginx qui servent les fichiers).
LOCAL_CA_PUBLIC="${TLS_LOCAL_CA_PUBLIC:-$CERT_DIR/learnai-local-ca.crt}"
LOCAL_CA_DAYS="${TLS_LOCAL_CA_DAYS:-3650}"
LOCAL_CERT_DAYS="${TLS_LOCAL_CERT_DAYS:-365}"
RENEW_BEFORE_DAYS="${TLS_RENEW_BEFORE_DAYS:-30}"
WATCH_INTERVAL="${TLS_WATCH_INTERVAL:-60}"
WATCH_STATE="${TLS_WATCH_STATE:-/var/run/learnai-cert.sum}"
EXPIRY_WARN_STATE="${TLS_EXPIRY_WARN_STATE:-$WATCH_STATE.expiry-warning}"
WATCHER="${LEARNAI_CERT_WATCHER:-/usr/local/bin/learnai-cert-watch.sh}"
RENDER_ONLY="${LEARNAI_SITE_RENDER_ONLY:-0}"
MODE="${LEARNAI_SITE_MODE:-full}"
REAL_IP_CONF="${LEARNAI_REAL_IP_CONF:-/etc/nginx/learnai-real-ip.conf}"
CLIENT_ADDRESS_CONF="${LEARNAI_CLIENT_ADDRESS_CONF:-/etc/nginx/learnai-client-address.conf}"
TRUSTED_PROXIES="${TRUSTED_PROXIES:-}"
SHARED_ADDRESS_SECRET="${SHARED_ADDRESS_SECRET:-}"
SHARED_ADDRESS_SECRET_FILE="${SHARED_ADDRESS_SECRET_FILE:-}"

log() { echo "learnai-site: $*"; }
die() { log "$*" >&2; exit 1; }

# Empreinte du couple certificat + clé (partagée avec learnai-cert-watch.sh).
fingerprint() { cat "$CERT_FILE" "$KEY_FILE" 2>/dev/null | cksum; }

# --- Autorité locale (aucun vrai certificat) -------------------------------------------------------------------

# Noms couverts (subjectAltName) : localhost => aussi 127.0.0.1 ; adresse IPv4 => IP ; sinon nom DNS.
local_names() {
  case "$SERVER_NAME" in
    localhost) echo "DNS:localhost,IP:127.0.0.1" ;;
    *[!0-9.]*) echo "DNS:$SERVER_NAME" ;;
    *) echo "IP:$SERVER_NAME" ;;
  esac
}

# nameConstraints : l'autorité locale ne peut certifier QUE ces noms (sa clé volée ne permettrait pas d'usurper
# d'autres sites auprès des navigateurs qui lui font confiance).
name_constraints() {
  local_names | tr ',' '\n' | while read -r name; do
    case "$name" in
      IP:*) printf 'permitted;%s/255.255.255.255\n' "$name" ;;
      *) printf 'permitted;%s\n' "$name" ;;
    esac
  done | tr '\n' ',' | sed 's/,$//'
}

valid_for_days() { # valid_for_days <certificat> <jours> : encore valable dans <jours> jours
  openssl x509 -noout -checkend $(( $2 * 86400 )) -in "$1" >/dev/null 2>&1
}

issued_by_local_ca() {
  [ -s "$LOCAL_CA_DIR/ca.crt" ] && [ -s "$CERT_FILE" ] \
    && openssl verify -no_check_time -CAfile "$LOCAL_CA_DIR/ca.crt" "$CERT_FILE" >/dev/null 2>&1
}

# Ancien certificat autosigné généré par une version précédente de ce script : émetteur = sujet = CN du site.
legacy_self_signed() {
  subject="$(openssl x509 -noout -subject -in "$CERT_FILE" 2>/dev/null | sed 's/^subject= *//' | tr -d ' ')"
  issuer="$(openssl x509 -noout -issuer -in "$CERT_FILE" 2>/dev/null | sed 's/^issuer= *//' | tr -d ' ')"
  [ -n "$subject" ] && [ "$subject" = "$issuer" ] && [ "$subject" = "CN=$SERVER_NAME" ]
}

# Clé et certificat cohérents (sinon copie manuelle en cours : ne rien toucher).
pair_consistent() {
  [ "$(openssl x509 -noout -pubkey -in "$CERT_FILE" 2>/dev/null)" = "$(openssl pkey -pubout -in "$KEY_FILE" 2>/dev/null)" ]
}

ensure_local_ca() {
  if [ -s "$LOCAL_CA_DIR/ca.crt" ] && [ -s "$LOCAL_CA_DIR/ca.key" ] \
     && [ "$(cat "$LOCAL_CA_DIR/names" 2>/dev/null)" = "$(local_names)" ] \
     && valid_for_days "$LOCAL_CA_DIR/ca.crt" "$LOCAL_CERT_DAYS"; then
    publish_local_ca
    return 0
  fi
  log "nouvelle autorité locale pour $(local_names) (à installer dans le navigateur, voir docs/02-installation.md)"
  mkdir -p "$LOCAL_CA_DIR"
  chmod 700 "$LOCAL_CA_DIR"
  {
    echo "[req]"
    echo "distinguished_name = dn"
    echo "x509_extensions = ca"
    echo "prompt = no"
    echo "[dn]"
    echo "CN = learn AI local CA ($SERVER_NAME)"
    echo "[ca]"
    echo "basicConstraints = critical,CA:TRUE,pathlen:0"
    echo "keyUsage = critical,keyCertSign,cRLSign"
    echo "subjectKeyIdentifier = hash"
    echo "nameConstraints = critical,$(name_constraints)"
  } > "$LOCAL_CA_DIR/ca.cnf"
  (umask 077 && openssl req -x509 -nodes -newkey rsa:2048 -days "$LOCAL_CA_DAYS" -config "$LOCAL_CA_DIR/ca.cnf" \
      -keyout "$LOCAL_CA_DIR/ca.key.new" -out "$LOCAL_CA_DIR/ca.crt.new" >/dev/null 2>&1) \
    || die "création de l'autorité locale en échec"
  chmod 644 "$LOCAL_CA_DIR/ca.crt.new"
  mv -f "$LOCAL_CA_DIR/ca.key.new" "$LOCAL_CA_DIR/ca.key"
  mv -f "$LOCAL_CA_DIR/ca.crt.new" "$LOCAL_CA_DIR/ca.crt"
  local_names > "$LOCAL_CA_DIR/names"
  publish_local_ca
}

publish_local_ca() {
  mkdir -p "$(dirname "$LOCAL_CA_PUBLIC")"
  cp "$LOCAL_CA_DIR/ca.crt" "$LOCAL_CA_PUBLIC.new" && chmod 644 "$LOCAL_CA_PUBLIC.new" \
    && mv -f "$LOCAL_CA_PUBLIC.new" "$LOCAL_CA_PUBLIC"
}

issue_local_certificate() {
  ensure_local_ca
  mkdir -p "$(dirname "$CERT_FILE")" "$(dirname "$KEY_FILE")"
  {
    echo "[leaf]"
    echo "basicConstraints = critical,CA:FALSE"
    echo "keyUsage = critical,digitalSignature,keyEncipherment"
    echo "extendedKeyUsage = serverAuth"
    echo "subjectAltName = $(local_names)"
    echo "subjectKeyIdentifier = hash"
    echo "authorityKeyIdentifier = keyid"
  } > "$LOCAL_CA_DIR/leaf.cnf"
  work="$LOCAL_CA_DIR/.issue"
  rm -rf "$work"
  mkdir -m 700 "$work"
  if ! (umask 077 \
    && openssl req -new -nodes -newkey rsa:2048 -subj "/CN=$SERVER_NAME" -keyout "$work/tls.key" -out "$work/tls.csr" \
    && openssl x509 -req -in "$work/tls.csr" -CA "$LOCAL_CA_DIR/ca.crt" -CAkey "$LOCAL_CA_DIR/ca.key" \
         -set_serial "0x$(openssl rand -hex 16)" -days "$LOCAL_CERT_DAYS" \
         -extfile "$LOCAL_CA_DIR/leaf.cnf" -extensions leaf -out "$work/tls.crt") >/dev/null 2>&1; then
    rm -rf "$work"
    die "émission du certificat local en échec"
  fi
  chmod 600 "$work/tls.key"
  chmod 644 "$work/tls.crt"
  # Clé puis certificat, chacun remplacé atomiquement (même ordre que le crochet acme).
  mv -f "$work/tls.key" "$KEY_FILE"
  mv -f "$work/tls.crt" "$CERT_FILE"
  rm -rf "$work"
  log "certificat émis par l'autorité locale pour $(local_names), valable $LOCAL_CERT_DAYS jours (renouvelé automatiquement)"
}

# Certificat fourni bientôt expiré : avertissement (surveillance : au plus une fois par jour).
warn_expiry() {
  today="$(date +%F)"
  if [ "$MODE" = "certificate" ] && [ "$(cat "$EXPIRY_WARN_STATE" 2>/dev/null)" = "$today" ]; then
    return 0
  fi
  end="$(openssl x509 -noout -enddate -in "$CERT_FILE" 2>/dev/null | sed 's/^notAfter=//')"
  log "ATTENTION : le certificat fourni expire le ${end:-?} (moins de $RENEW_BEFORE_DAYS jours) et n'est PAS" \
    "renouvelé automatiquement : remplacez tls.crt/tls.key dans le volume ou utilisez le service acme"
  { mkdir -p "$(dirname "$EXPIRY_WARN_STATE")" && echo "$today" > "$EXPIRY_WARN_STATE"; } 2>/dev/null || true
}

# Émet (absent, au démarrage seulement), renouvelle (certificat local) ou signale (certificat fourni).
maintain_certificate() {
  if [ ! -s "$CERT_FILE" ] || [ ! -s "$KEY_FILE" ]; then
    [ "$MODE" = "certificate" ] && return 0 # copie en cours : jamais d'émission par la surveillance
    log "certificat absent : certificat de l'autorité locale pour $SERVER_NAME (avertissement du navigateur tant" \
      "que cette autorité n'est pas installée, voir docs/02-installation.md)"
    issue_local_certificate
  elif issued_by_local_ca; then
    if ! pair_consistent; then
      log "clé et certificat incohérents (copie en cours ?) : rien n'est renouvelé"
    elif [ "$(cat "$LOCAL_CA_DIR/names" 2>/dev/null)" != "$(local_names)" ]; then
      log "TLS_SERVER_NAME modifié : nouveau certificat local"
      issue_local_certificate
    elif ! valid_for_days "$CERT_FILE" "$RENEW_BEFORE_DAYS" || ! valid_for_days "$LOCAL_CA_DIR/ca.crt" "$RENEW_BEFORE_DAYS"; then
      log "certificat local expirant dans moins de $RENEW_BEFORE_DAYS jours : renouvellement"
      issue_local_certificate
    fi
  elif [ "$MODE" != "certificate" ] && legacy_self_signed; then
    log "ancien certificat autosigné généré : remplacé par un certificat de l'autorité locale"
    issue_local_certificate
  elif ! valid_for_days "$CERT_FILE" "$RENEW_BEFORE_DAYS"; then
    warn_expiry
  fi
}

# --- HSTS ------------------------------------------------------------------------------------------------------

# Certificat reconnu (chaîne complète, non expiré) par les autorités du système (TLS_CA_BUNDLE) ou par l'autorité
# interne déclarée (TLS_TRUSTED_CA_FILE) ; jamais l'autorité locale ni un autosigné.
trusted_certificate() {
  issued_by_local_ca && return 1
  for bundle in "$CA_BUNDLE" "$TRUSTED_CA_FILE"; do
    if [ -s "$bundle" ] && openssl verify -CAfile "$bundle" -untrusted "$CERT_FILE" "$CERT_FILE" >/dev/null 2>&1; then
      return 0
    fi
  done
  return 1
}

hsts_value() {
  value="max-age=$HSTS_MAX_AGE"
  [ "$HSTS_INCLUDE_SUBDOMAINS" = "true" ] && value="$value; includeSubDomains"
  [ "$HSTS_PRELOAD" = "true" ] && value="$value; preload"
  echo "$value"
}

write_headers() { # write_headers on|off
  if [ "$1" = "on" ]; then
    printf '%s\n%s\n' "# Généré par 40-learnai-site.sh : HSTS (certificat de confiance ou TLS_HSTS=true)." \
      "add_header Strict-Transport-Security \"$(hsts_value)\" always;" > "$HEADERS_CONF"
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
  # Niveau http : $learnai_shared_address = SECRET si le pair TCP est un proxy de confiance et n'a pas envoyé
  # X-Forwarded-For (adresse commune à tous les visiteurs), vide sinon (en-tête alors retiré : une valeur envoyée
  # par le client n'atteint jamais le backend).
  secret=$(shared_address_secret)
  if [ -n "$(printf '%s' "$proxies" | tr -d ' ')" ] && [ -z "$secret" ]; then
    log "ATTENTION : TRUSTED_PROXIES sans SHARED_ADDRESS_SECRET ni SHARED_ADDRESS_SECRET_FILE lisible : une adresse partagée (proxy sans X-Forwarded-For) ne sera pas signalée au backend"
  fi
  {
    echo "# Généré par 40-learnai-site.sh à partir de TRUSTED_PROXIES."
    echo "geo \$realip_remote_addr \$learnai_trusted_peer {"
    echo "    default 0;"
    for proxy in $proxies; do
      echo "    $proxy 1;"
    done
    echo "}"
    echo "map \"\$learnai_trusted_peer:\$http_x_forwarded_for\" \$learnai_shared_address {"
    echo "    default \"\";"
    if [ -n "$secret" ]; then
      echo "    \"1:\" \"$secret\";"
    fi
    echo "}"
  } > "$CLIENT_ADDRESS_CONF.tmp" || exit 1
  mv "$CLIENT_ADDRESS_CONF.tmp" "$CLIENT_ADDRESS_CONF"
  if grep -q set_real_ip_from "$REAL_IP_CONF"; then
    log "adresse cliente lue dans X-Forwarded-For des proxys de confiance : $proxies"
  fi
}

# Secret de l'en-tête X-LearnAI-Shared-Address (vide si aucun) ; valeur invalide => échec.
shared_address_secret() {
  value="$SHARED_ADDRESS_SECRET"
  if [ -z "$value" ] && [ -n "$SHARED_ADDRESS_SECRET_FILE" ] && [ -r "$SHARED_ADDRESS_SECRET_FILE" ]; then
    value=$(tr -d ' \r\n' < "$SHARED_ADDRESS_SECRET_FILE")
  fi
  [ -z "$value" ] && return 0
  case "$value" in
    *[!A-Za-z0-9_-]*) die "secret d'adresse partagée invalide (caractères A-Z a-z 0-9 - _ attendus)" ;;
  esac
  [ "${#value}" -ge 32 ] || die "secret d'adresse partagée trop court (32 caractères minimum)"
  printf '%s' "$value"
}

validate_tls_settings() {
  case "$HSTS" in
    auto|true|false) ;;
    *) die "valeur invalide pour TLS_HSTS : $HSTS (attendu auto, true ou false)" ;;
  esac
  case "$HSTS_MAX_AGE" in
    ''|*[!0-9]*) die "valeur invalide pour TLS_HSTS_MAX_AGE : $HSTS_MAX_AGE (secondes)" ;;
  esac
  case "$HSTS_INCLUDE_SUBDOMAINS" in
    true|false) ;;
    *) die "valeur invalide pour TLS_HSTS_INCLUDE_SUBDOMAINS : $HSTS_INCLUDE_SUBDOMAINS (true ou false)" ;;
  esac
  case "$HSTS_PRELOAD" in
    true|false) ;;
    *) die "valeur invalide pour TLS_HSTS_PRELOAD : $HSTS_PRELOAD (true ou false)" ;;
  esac
  if [ "$HSTS_PRELOAD" = "true" ] && { [ "$HSTS_INCLUDE_SUBDOMAINS" != "true" ] || [ "$HSTS_MAX_AGE" -lt 31536000 ]; }; then
    die "TLS_HSTS_PRELOAD=true exige TLS_HSTS_INCLUDE_SUBDOMAINS=true et TLS_HSTS_MAX_AGE >= 31536000 (règles de hstspreload.org)"
  fi
  case "$WATCH_INTERVAL" in
    ''|*[!0-9]*) die "valeur invalide pour TLS_WATCH_INTERVAL : $WATCH_INTERVAL (secondes, 0 = désactivé)" ;;
  esac
  for setting in "TLS_LOCAL_CA_DAYS=$LOCAL_CA_DAYS" "TLS_LOCAL_CERT_DAYS=$LOCAL_CERT_DAYS" \
                 "TLS_RENEW_BEFORE_DAYS=$RENEW_BEFORE_DAYS"; do
    case "${setting#*=}" in
      ''|*[!0-9]*|0) die "valeur invalide pour ${setting%%=*} : ${setting#*=} (nombre de jours > 0)" ;;
    esac
  done
  [ "$RENEW_BEFORE_DAYS" -lt "$LOCAL_CERT_DAYS" ] || die "TLS_RENEW_BEFORE_DAYS doit être inférieur à TLS_LOCAL_CERT_DAYS"
  [ "$LOCAL_CERT_DAYS" -lt "$LOCAL_CA_DAYS" ] || die "TLS_LOCAL_CERT_DAYS doit être inférieur à TLS_LOCAL_CA_DAYS"
}

if [ "$MODE" = "certificate" ]; then
  case "$TLS_ENABLED" in true|TRUE|1|yes) ;; *) exit 0 ;; esac
  validate_tls_settings
  maintain_certificate
  exit 0
fi

write_real_ip

case "$TLS_ENABLED" in
  true|TRUE|1|yes)
    validate_tls_settings
    maintain_certificate
    if [ "$HTTPS_PORT" = "443" ]; then SUFFIX=""; else SUFFIX=":$HTTPS_PORT"; fi
    if [ "$HSTS" = "true" ] || { [ "$HSTS" = "auto" ] && trusted_certificate; }; then
      write_headers on
      if [ "$HSTS" = "true" ] && ! trusted_certificate; then
        log "ATTENTION : HSTS forcé avec un certificat non reconnu : l'avertissement du navigateur ne pourra plus être accepté"
      fi
      log "HSTS activé ($(hsts_value))"
    else
      write_headers off
      log "HSTS désactivé (TLS_HSTS=$HSTS, certificat non reconnu par une autorité de confiance ou HSTS refusé)"
    fi
    sed -e "s|__TLS_CERT_FILE__|$CERT_FILE|" \
        -e "s|__TLS_KEY_FILE__|$KEY_FILE|" \
        -e "s|__HTTPS_PORT_SUFFIX__|$SUFFIX|" \
        -e "s|__TLS_LOCAL_CA_FILE__|$LOCAL_CA_PUBLIC|" \
        "$TEMPLATE_DIR/https.conf" > "$TARGET"
    log "HTTPS activé (8443, redirection depuis 8080 vers le port public $HTTPS_PORT)"
    if issued_by_local_ca; then
      log "autorité locale : installez https://$SERVER_NAME$SUFFIX/learnai-local-ca.crt dans le navigateur ou le système" \
        "(empreinte SHA-256 $(openssl x509 -noout -fingerprint -sha256 -in "$LOCAL_CA_DIR/ca.crt" | sed 's/^.*=//'))"
    fi
    if [ "$RENDER_ONLY" != "1" ]; then
      mkdir -p "$(dirname "$WATCH_STATE")"
      fingerprint > "$WATCH_STATE"
      if [ "$WATCH_INTERVAL" != "0" ]; then
        # Processus de fond : survit à ce script (Nginx devient le processus principal du conteneur).
        sh "$WATCHER" &
        log "surveillance du certificat toutes les ${WATCH_INTERVAL} s (renouvellement local, rechargement de Nginx)"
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
