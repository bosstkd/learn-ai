# Contexte de construction = RACINE du dépôt (story #155 ; .dockerignore racine en liste blanche) : les tests de
# l'étape RUN_TESTS=true lisent aussi des fichiers du backend (cours, jetons de la charte partagés avec les emails).
# Étape 1 : build de l'interface Vue.js
FROM node:22-alpine AS build
ARG BASE_HREF=/
# STYLEGUIDE=true : page de référence de la charte /styleguide incluse (environnement de test seulement, story #119).
ARG STYLEGUIDE=false
# Story #153 : RUN_TESTS=true (défaut false) => tests Vitest exécutés ICI avant le build ; un échec arrête la
# construction (aucune image), même via « docker compose up --build » direct. TOUS les tests y tournent (story #155) :
# les fichiers du backend qu'ils lisent sont copiés à la même place relative que dans le dépôt (../backend/...).
ARG RUN_TESTS=false
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
COPY backend/src/main/resources/courses /build/backend/src/main/resources/courses
COPY backend/src/main/resources/design-tokens.json /build/backend/src/main/resources/design-tokens.json
RUN if [ "$RUN_TESTS" = "true" ]; then \
        echo "RUN_TESTS=true : tests Vitest avant le build" && npm test; \
    else echo "RUN_TESTS=false : tests non exécutés dans l'image (CI, scripts/deploy.sh)"; fi
RUN BASE_HREF="$BASE_HREF" STYLEGUIDE="$STYLEGUIDE" npm run build

# Étape 2 : Nginx sert l'interface, relaie /api vers le backend et termine TLS si TLS_ENABLED=true
FROM nginx:1.27-alpine
# openssl : certificat autosigné de recette si aucun certificat n'est fourni, et contrôle du certificat (HSTS).
# /var/www/acme : défis ACME HTTP-01 (volume partagé avec le service « acme »).
RUN apk add --no-cache openssl ca-certificates \
    && rm -f /etc/nginx/conf.d/default.conf \
    && mkdir -p /etc/nginx/learnai /etc/nginx/certs /var/www/acme
COPY frontend/nginx/locations.conf frontend/nginx/http.conf frontend/nginx/https.conf /etc/nginx/learnai/
COPY --chmod=755 frontend/nginx/40-learnai-site.sh /docker-entrypoint.d/40-learnai-site.sh
COPY --chmod=755 frontend/nginx/learnai-cert-watch.sh /usr/local/bin/learnai-cert-watch.sh
COPY --from=build /build/frontend/dist /usr/share/nginx/html
ENV TLS_ENABLED=false
EXPOSE 8080 8443
HEALTHCHECK --interval=15s --timeout=5s --start-period=10s --retries=5 \
    CMD wget -q -O /dev/null http://127.0.0.1:8080/nginx-health || exit 1
