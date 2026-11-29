# Étape 1 : build de l'interface Vue.js
FROM node:22-alpine AS build
ARG BASE_HREF=/
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN BASE_HREF="$BASE_HREF" npm run build

# Étape 2 : Nginx sert l'interface et relaie /api vers le backend
FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /build/dist /usr/share/nginx/html
EXPOSE 8080
