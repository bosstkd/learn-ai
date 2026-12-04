#!/bin/sh
# Obtention puis renouvellement automatique du certificat TLS par ACME (Let's Encrypt par défaut).
#   TLS_SERVER_NAME     nom de domaine public pointant vers ce serveur (port 80 joignable depuis Internet)
#   ACME_EMAIL          adresse de contact de l'autorité (expiration, incidents)
#   ACME_STAGING        true : autorité de test de Let's Encrypt (certificat non reconnu, pour essayer)
#   ACME_SERVER         URL d'annuaire ACME d'une autre autorité (facultatif)
#   ACME_RENEW_INTERVAL secondes entre deux tentatives de renouvellement (défaut 43200 = 12 h ; certbot ne
#                       renouvelle qu'à moins de 30 jours de l'expiration)
#   ACME_ONCE=1         une seule passe puis sortie (tests)
# Chaque certificat obtenu ou renouvelé est copié dans TLS_CERT_DIR (volume web-certs) par le crochet
# learnai-acme-deploy-hook.sh.
set -eu

DOMAIN="${TLS_SERVER_NAME:-}"
EMAIL="${ACME_EMAIL:-}"
WEBROOT="${ACME_WEBROOT:-/var/www/acme}"
CONFIG_DIR="${ACME_CONFIG_DIR:-/etc/letsencrypt}"
CERT_NAME="${ACME_CERT_NAME:-learnai}"
STAGING="${ACME_STAGING:-false}"
SERVER="${ACME_SERVER:-}"
INTERVAL="${ACME_RENEW_INTERVAL:-43200}"
HOOK="${ACME_DEPLOY_HOOK:-/usr/local/bin/learnai-acme-deploy-hook.sh}"
CERTBOT="${CERTBOT:-certbot}"

log() { echo "learnai-acme: $*"; }
die() { log "$*" >&2; exit 1; }

[ -n "$EMAIL" ] || die "ACME_EMAIL est requis (adresse de contact de l'autorité de certification)"
case "$EMAIL" in *@*.*) ;; *) die "ACME_EMAIL invalide : $EMAIL" ;; esac
case "$DOMAIN" in
  ''|localhost|*.localhost|*[!a-zA-Z0-9.-]*|*.) die "TLS_SERVER_NAME doit être un nom de domaine public (reçu : « $DOMAIN »)" ;;
  *.*) ;;
  *) die "TLS_SERVER_NAME doit être un nom de domaine public (reçu : « $DOMAIN »)" ;;
esac
case "$DOMAIN" in
  *[!0-9.]*) ;;
  *) die "TLS_SERVER_NAME doit être un nom de domaine, pas une adresse IP (reçu : « $DOMAIN »)" ;;
esac
case "$STAGING" in true|false) ;; *) die "ACME_STAGING : true ou false (reçu : $STAGING)" ;; esac
case "$INTERVAL" in ''|*[!0-9]*|0) die "ACME_RENEW_INTERVAL : nombre de secondes > 0 (reçu : $INTERVAL)" ;; esac

set -- --non-interactive --config-dir "$CONFIG_DIR" --webroot -w "$WEBROOT" --deploy-hook "$HOOK"
[ "$STAGING" = "true" ] && set -- "$@" --test-cert
[ -n "$SERVER" ] && set -- "$@" --server "$SERVER"

LINEAGE="$CONFIG_DIR/live/$CERT_NAME"

obtain() {
  log "demande ou contrôle du certificat de $DOMAIN"
  "$CERTBOT" certonly "$@" --agree-tos --email "$EMAIL" --no-eff-email --keep-until-expiring \
    --cert-name "$CERT_NAME" -d "$DOMAIN"
}

renew() {
  "$CERTBOT" renew "$@"
}

# Certificat déjà obtenu (redémarrage, volume web-certs recréé) : recopié tel quel.
if [ -s "$LINEAGE/fullchain.pem" ] && [ -s "$LINEAGE/privkey.pem" ]; then
  RENEWED_LINEAGE="$LINEAGE" "$HOOK" || log "copie du certificat existant en échec"
fi

obtain "$@" || log "échec de l'obtention (DNS, port 80, limite de l'autorité ?) : nouvel essai dans $INTERVAL s"
[ "${ACME_ONCE:-0}" = "1" ] && exit 0
while sleep "$INTERVAL"; do
  if [ -s "$LINEAGE/fullchain.pem" ]; then
    renew "$@" || log "échec du renouvellement : nouvel essai dans $INTERVAL s"
  else
    obtain "$@" || log "échec de l'obtention : nouvel essai dans $INTERVAL s"
  fi
done
