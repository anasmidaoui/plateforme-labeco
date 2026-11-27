#!/bin/sh
# =============================================================================
# LabEco — surveillance des certificats TLS, en tâche de fond dans le
# conteneur nginx (démarrée par 25-labeco-sites.sh).
#
# Toutes les LABECO_TLS_WATCH_INTERVAL secondes (60 par défaut) :
#   - certificat changé (renouvellement par certbot, dépôt manuel, premier
#     certificat obtenu) : configuration recontrôlée et rendue, « nginx -t »,
#     puis « nginx -s reload » — sans coupure. Au moindre échec, la
#     configuration précédente reste en place et l'erreur est journalisée ;
#   - une fois par jour : alerte si un certificat expire dans moins de
#     LABECO_TLS_WARN_DAYS jours (21 par défaut), ou a expiré.
# Journal : docker logs labeco-frontend (préfixe « labeco-tls: »).
# =============================================================================
. "${LABECO_SITES_LIB:-/etc/nginx/labeco/labeco-sites.sh}"

CONF=${LABECO_NGINX_CONF:-/etc/nginx/conf.d/default.conf}
INTERVAL=${LABECO_TLS_WATCH_INTERVAL:-60}
printf '%s' "$INTERVAL" | grep -Eq '^[0-9]+$' && [ "$INTERVAL" -ge 5 ] || INTERVAL=60

labeco_check_config >/dev/null 2>&1 || exit 0
state=$(labeco_state)
last_report=$(date +%s)

while :; do
  sleep "$INTERVAL"
  current=$(labeco_state)
  if [ "$current" != "$state" ]; then
    state=$current
    labeco_log "certificats modifiés : contrôle et rechargement"
    cp -f "$CONF" "$CONF.previous"
    serving_https=no
    grep -q ssl_reject_handshake "$CONF.previous" && serving_https=yes
    if ! labeco_render "$CONF"; then
      cp -f "$CONF.previous" "$CONF"
      labeco_log "ÉCHEC : configuration précédente conservée, certificats à vérifier"
    elif [ "$serving_https/$LABECO_TEMPLATE" = yes/sites-acme ]; then
      # Un nouveau certificat inutilisable ne fait pas retomber un site HTTPS
      # qui fonctionne en simple attente ACME : l'ancien reste servi.
      cp -f "$CONF.previous" "$CONF"
      labeco_log "ÉCHEC : nouveau certificat inutilisable, l'ancien reste servi — certificats à vérifier"
    elif ! test_output=$(nginx -t 2>&1); then
      cp -f "$CONF.previous" "$CONF"
      labeco_log "ÉCHEC de nginx -t ($(printf '%s' "$test_output" | grep -m1 emerg)) : configuration précédente conservée"
    elif nginx -s reload; then
      labeco_log "nginx rechargé ($LABECO_TEMPLATE)"
    else
      labeco_log "ÉCHEC du rechargement de nginx"
    fi
  fi
  now=$(date +%s)
  if [ $((now - last_report)) -ge 86400 ]; then
    last_report=$now
    for host in "$SHOP_HOST" "$CONSOLE_HOST"; do
      labeco_expiry_warning "$host"
    done
  fi
done
