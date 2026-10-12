# =============================================================================
# LabEco — front Angular : la boutique et la console d'administration
#
# Deux étapes : on compile avec Node, on sert avec nginx. L'image finale ne
# contient ni Node ni node_modules — une quarantaine de mégaoctets au lieu de
# plusieurs centaines.
#
# Un seul nginx, deux sites : la boutique sur le port 80, la console sur le
# port 8090 (voir nginx/default.conf.template).
# =============================================================================

# --- Étape 1 : compilation ---------------------------------------------------
FROM node:22-alpine AS build
WORKDIR /app

# Les dépendances d'abord : cette couche n'est reconstruite que si
# package.json bouge, pas à chaque modification de code.
COPY package.json package-lock.json ./
RUN npm ci

COPY . .
# Construit les deux applications : dist/labeco (boutique) et dist/admin (console).
RUN npm run build

# --- Étape 2 : service -------------------------------------------------------
FROM nginx:1.27-alpine

# Gabarit : au démarrage, l'image y remplace les variables ci-dessous, et
# seulement elles — $host, $uri… sont des variables nginx à laisser intactes.
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY nginx/labeco-common.conf nginx/labeco-admin-api.conf /etc/nginx/snippets/
ENV NGINX_ENVSUBST_FILTER="^(SHOP_URL|CONSOLE_URL|CONSOLE_ALLOW_FROM)$" \
    SHOP_URL=http://localhost:8080 \
    CONSOLE_URL=http://localhost:8090 \
    CONSOLE_ALLOW_FROM=all

COPY --from=build /app/dist/labeco/browser /usr/share/nginx/html
COPY --from=build /app/dist/admin/browser /usr/share/nginx/admin

# Les 3 045 images VWR sont montées ici par docker-compose : elles pèsent
# 383 Mo et n'ont rien à faire dans une image.
RUN mkdir -p /srv/media

EXPOSE 80 8090

# 127.0.0.1 et non localhost : dans le conteneur, localhost résout d'abord en
# IPv6 (::1) alors que nginx n'écoute qu'en IPv4 — la sonde échouait.
HEALTHCHECK --interval=10s --timeout=3s --retries=5 \
  CMD wget -qO- http://127.0.0.1/healthz || exit 1
