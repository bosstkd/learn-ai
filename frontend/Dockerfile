# Étape 1 : build de l'interface Vue.js
FROM node:22-alpine AS build
ARG BASE_HREF=/
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN BASE_HREF="$BASE_HREF" npm run build

# Étape 2 : Nginx sert l'interface, relaie /api vers le backend et termine TLS si TLS_ENABLED=true
FROM nginx:1.27-alpine
# openssl : génération d'un certificat autosigné de recette si aucun certificat n'est fourni.
RUN apk add --no-cache openssl \
    && rm -f /etc/nginx/conf.d/default.conf \
    && mkdir -p /etc/nginx/learnai /etc/nginx/certs
COPY nginx/locations.conf nginx/http.conf nginx/https.conf /etc/nginx/learnai/
COPY --chmod=755 nginx/40-learnai-site.sh /docker-entrypoint.d/40-learnai-site.sh
COPY --from=build /build/dist /usr/share/nginx/html
ENV TLS_ENABLED=false
EXPOSE 8080 8443
HEALTHCHECK --interval=15s --timeout=5s --start-period=10s --retries=5 \
    CMD wget -q -O /dev/null http://127.0.0.1:8080/nginx-health || exit 1
