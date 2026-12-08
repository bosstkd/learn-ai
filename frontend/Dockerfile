# Étape 1 : build de l'interface Vue.js
FROM node:22-alpine AS build
ARG BASE_HREF=/
# STYLEGUIDE=true : page de référence de la charte /styleguide incluse (environnement de test seulement, story #119).
ARG STYLEGUIDE=false
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN BASE_HREF="$BASE_HREF" STYLEGUIDE="$STYLEGUIDE" npm run build

# Étape 2 : Nginx sert l'interface, relaie /api vers le backend et termine TLS si TLS_ENABLED=true
FROM nginx:1.27-alpine
# openssl : certificat autosigné de recette si aucun certificat n'est fourni, et contrôle du certificat (HSTS).
# /var/www/acme : défis ACME HTTP-01 (volume partagé avec le service « acme »).
RUN apk add --no-cache openssl ca-certificates \
    && rm -f /etc/nginx/conf.d/default.conf \
    && mkdir -p /etc/nginx/learnai /etc/nginx/certs /var/www/acme
COPY nginx/locations.conf nginx/http.conf nginx/https.conf /etc/nginx/learnai/
COPY --chmod=755 nginx/40-learnai-site.sh /docker-entrypoint.d/40-learnai-site.sh
COPY --chmod=755 nginx/learnai-cert-watch.sh /usr/local/bin/learnai-cert-watch.sh
COPY --from=build /build/dist /usr/share/nginx/html
ENV TLS_ENABLED=false
EXPOSE 8080 8443
HEALTHCHECK --interval=15s --timeout=5s --start-period=10s --retries=5 \
    CMD wget -q -O /dev/null http://127.0.0.1:8080/nginx-health || exit 1
