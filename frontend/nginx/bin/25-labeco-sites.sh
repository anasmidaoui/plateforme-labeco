#!/bin/sh
# =============================================================================
# LabEco — lancé par l'entrypoint officiel de nginx (docker-entrypoint.d),
# AVANT nginx : contrôle la configuration et les certificats, écrit
# /etc/nginx/conf.d/default.conf, puis démarre la surveillance des certificats.
#
# Configuration refusée (HTTP hors development et test, certificat de test ou
# invalide en production, adresse non https…) : code de sortie 1, l'entrypoint
# s'arrête et nginx ne démarre pas — mieux vaut un site arrêté, visible dans
# « docker compose ps », qu'un site servi sans HTTPS valable.
# =============================================================================
. "${LABECO_SITES_LIB:-/etc/nginx/labeco/labeco-sites.sh}"

if ! labeco_render "${LABECO_NGINX_CONF:-/etc/nginx/conf.d/default.conf}"; then
  labeco_log "configuration refusée : nginx ne démarre pas (docker/tls/README.md)"
  exit 1
fi
labeco_log "environnement $ENVIRONMENT, mode $TLS_MODE ($LABECO_TEMPLATE) : boutique $SHOP_ORIGIN, console $CONSOLE_ORIGIN"

# Renouvellement : certbot remplace les fichiers, la surveillance recharge
# nginx (sans socket Docker, sans redémarrer le conteneur).
if [ "$TLS_MODE" != off ]; then
  sh /etc/nginx/labeco/labeco-tls-watch.sh </dev/null &
fi
exit 0
