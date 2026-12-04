#!/bin/sh
# Crochet certbot (--deploy-hook) : copie le certificat obtenu ou renouvelé (RENEWED_LINEAGE) dans le volume
# web-certs sous les noms attendus par Nginx (tls.crt = chaîne complète, tls.key). Clé puis certificat, chacun
# remplacé atomiquement (mv) ; la surveillance du service web ne recharge qu'une paire validée par nginx -t.
set -eu

LINEAGE="${RENEWED_LINEAGE:?RENEWED_LINEAGE manquant (crochet appelé hors certbot)}"
CERTS_DIR="${TLS_CERT_DIR:-/certs}"

umask 077
mkdir -p "$CERTS_DIR"
cp "$LINEAGE/privkey.pem" "$CERTS_DIR/.tls.key.new"
cp "$LINEAGE/fullchain.pem" "$CERTS_DIR/.tls.crt.new"
chmod 600 "$CERTS_DIR/.tls.key.new"
chmod 644 "$CERTS_DIR/.tls.crt.new"
mv -f "$CERTS_DIR/.tls.key.new" "$CERTS_DIR/tls.key"
mv -f "$CERTS_DIR/.tls.crt.new" "$CERTS_DIR/tls.crt"
echo "learnai-acme: certificat installé dans $CERTS_DIR"
