# =============================================================================
# LabEco — front Angular : la boutique et la console d'administration
#
# Deux étapes : on compile avec Node, on sert avec nginx. L'image finale ne
# contient ni Node ni node_modules — une quarantaine de mégaoctets au lieu de
# plusieurs centaines.
#
# Un seul nginx, deux sites : la boutique et la console, chacune sur son
# sous-domaine en HTTPS (443) ; en développement, HTTP sur les ports 80 et 8090.
# Configuration contrôlée et rendue au démarrage : nginx/bin/labeco-sites.sh,
# certificats et procédure : docker/tls/README.md.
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

# openssl : contrôle des certificats avant chaque (re)chargement de nginx.
RUN apk add --no-cache openssl

# Pas de dossier /etc/nginx/templates : l'envsubst automatique de l'image ne
# s'applique pas. Les gabarits sont rendus par 25-labeco-sites.sh, après
# contrôle de chaque valeur (labeco-sites.sh) et des certificats.
COPY nginx/templates/ /etc/nginx/labeco/templates/
COPY nginx/bin/labeco-sites.sh nginx/bin/labeco-tls-watch.sh /etc/nginx/labeco/
COPY nginx/bin/25-labeco-sites.sh /docker-entrypoint.d/25-labeco-sites.sh
COPY nginx/labeco-common.conf nginx/labeco-admin-api.conf nginx/labeco-proxy.conf \
     nginx/labeco-headers.conf nginx/labeco-http.conf nginx/labeco-tls.conf \
     nginx/labeco-acme.conf nginx/labeco-shop.conf nginx/labeco-console.conf /etc/nginx/snippets/
RUN chmod 755 /docker-entrypoint.d/25-labeco-sites.sh \
 && chmod 644 /etc/nginx/labeco/*.sh /etc/nginx/snippets/*.conf /etc/nginx/labeco/templates/*

# Par défaut, la configuration la plus stricte : production, donc HTTPS avec
# des certificats valides montés dans /etc/labeco/tls (docker-compose.yml).
# Le développement le dit explicitement (docker-compose.dev.yml).
ENV LABECO_ENVIRONMENT=production \
    LABECO_TLS_MODE=letsencrypt \
    LABECO_HSTS_MAX_AGE=0 \
    CONSOLE_ALLOW_FROM=all

COPY --from=build /app/dist/labeco/browser /usr/share/nginx/html
COPY --from=build /app/dist/admin/browser /usr/share/nginx/admin

# Les 3 045 images VWR sont montées ici par docker-compose : elles pèsent
# 383 Mo et n'ont rien à faire dans une image.
# /var/www/acme : défi ACME de Let's Encrypt (volume partagé avec certbot).
RUN mkdir -p /srv/media /var/www/acme /etc/labeco/tls

EXPOSE 80 443 8090

# 127.0.0.1 et non localhost : dans le conteneur, localhost résout d'abord en
# IPv6 (::1) alors que nginx n'écoute qu'en IPv4 — la sonde échouait.
# Port 80 dans tous les modes : /healthz n'y répond qu'à 127.0.0.1.
HEALTHCHECK --interval=10s --timeout=3s --retries=5 \
  CMD wget -qO- http://127.0.0.1/healthz || exit 1
