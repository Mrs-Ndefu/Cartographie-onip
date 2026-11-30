# Image du proxy HTTPS (Caddy) qui sert aussi l'application web de saisie (React).
# Contexte de construction : la racine du dépôt (cf. docker-compose.prod.yml).

FROM node:20-alpine AS web
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci
COPY index.html vite.config.ts tsconfig*.json eslint.config.js ./
COPY public ./public
COPY src ./src
# Adresse publique de l'API, figée dans l'application au moment de la construction.
ARG VITE_API_URL
ENV VITE_API_URL=${VITE_API_URL}
RUN npm run build

FROM caddy:2-alpine
COPY deploy/Caddyfile /etc/caddy/Caddyfile
COPY --from=web /src/dist /srv/web
