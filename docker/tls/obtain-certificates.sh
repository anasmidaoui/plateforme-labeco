#!/bin/sh
# =============================================================================
# LabEco — PREMIERS certificats Let's Encrypt, sur le serveur (une seule fois)
#
#   sh docker/tls/obtain-certificates.sh <e-mail> <hôte boutique> <hôte console>            essai à blanc
#   sh docker/tls/obtain-certificates.sh <e-mail> <hôte boutique> <hôte console> --production
#
# Prérequis (docker/tls/README.md) : les deux noms DNS pointent vers ce serveur,
# le port 80 de l'hôte arrive à nginx, la pile tourne avec
# LABECO_TLS_MODE=letsencrypt (nginx sert alors le défi ACME en attendant).
#
# Par défaut, ESSAI À BLANC (--dry-run) : défi ACME complet sur l'environnement
# de test de Let's Encrypt, aucun certificat enregistré, aucune limite de
# Let's Encrypt consommée. --production demande les vrais certificats.
#
# Un certificat par sous-domaine (--cert-name = hôte), clé ECDSA P-256 neuve,
# générée PAR certbot dans le dossier TLS du serveur : la clé privée ne
# transite jamais ailleurs. nginx la voit en lecture seule et se recharge
# seul dans la minute (labeco-tls-watch.sh). Renouvellement : service certbot.
# =============================================================================
set -eu

EMAIL=${1:-}
SHOP_HOST=${2:-}
CONSOLE_HOST=${3:-}
MODE=${4:---dry-run}
COMPOSE=${COMPOSE:-docker compose}

usage() {
  echo "Usage : obtain-certificates.sh <e-mail> <hôte boutique> <hôte console> [--production]" >&2
  exit 2
}
[ -n "$EMAIL" ] && [ -n "$SHOP_HOST" ] && [ -n "$CONSOLE_HOST" ] || usage
case "$MODE" in
  --dry-run) DRY_RUN=--dry-run ;;
  --production) DRY_RUN= ;;
  *) usage ;;
esac
printf '%s' "$EMAIL" | grep -Eq '^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$' || { echo "Adresse e-mail invalide." >&2; exit 2; }
for host in "$SHOP_HOST" "$CONSOLE_HOST"; do
  printf '%s' "$host" | grep -Eq '^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$' \
    || { echo "Nom d'hôte invalide : $host (minuscules, sans schéma ni port)" >&2; exit 2; }
  case "$host" in
    localhost|*.localhost|*.test|*.example|*.invalid|*.local|*.internal|*.lan|*.home.arpa)
      echo "$host : nom réservé, Let's Encrypt ne le certifie pas (certificats de test : generate-test-certs.sh)." >&2
      exit 2 ;;
  esac
done
[ "$SHOP_HOST" != "$CONSOLE_HOST" ] || { echo "Deux sous-domaines distincts attendus." >&2; exit 2; }

# 1. Le chemin du défi arrive-t-il bien à CE nginx, pour chaque nom ? Fichier
#    témoin déposé dans le volume du défi, relu en HTTP par le nom public.
PROBE="labeco-probe-$(date +%s)"
echo "== Vérification : DNS, port 80 et défi ACME servis par nginx"
$COMPOSE run --rm --no-deps --entrypoint sh certbot -c \
  "mkdir -p /var/www/acme/.well-known/acme-challenge && echo $PROBE > /var/www/acme/.well-known/acme-challenge/$PROBE" >/dev/null
FAILED=0
for host in "$SHOP_HOST" "$CONSOLE_HOST"; do
  body=$(curl -s --max-time 10 "http://$host/.well-known/acme-challenge/$PROBE" || true)
  if [ "$body" = "$PROBE" ]; then
    echo "ok    http://$host/.well-known/acme-challenge/ arrive à nginx"
  else
    echo "ECHEC http://$host/.well-known/acme-challenge/ : DNS (enregistrement A/AAAA vers ce serveur), pare-feu (port 80) ou LABECO_TLS_MODE=letsencrypt à vérifier"
    FAILED=1
  fi
done
$COMPOSE run --rm --no-deps --entrypoint sh certbot -c "rm -f /var/www/acme/.well-known/acme-challenge/$PROBE" >/dev/null
[ "$FAILED" -eq 0 ] || exit 1

# 2. Certificats.
echo
if [ -n "$DRY_RUN" ]; then
  echo "== Essai à blanc (environnement de test de Let's Encrypt, rien n'est enregistré)"
else
  echo "== Demande des certificats Let's Encrypt (production)"
fi
for host in "$SHOP_HOST" "$CONSOLE_HOST"; do
  # shellcheck disable=SC2086
  $COMPOSE run --rm --no-deps --entrypoint certbot certbot certonly \
    --webroot -w /var/www/acme \
    --cert-name "$host" -d "$host" \
    --key-type ecdsa --elliptic-curve secp256r1 \
    --email "$EMAIL" --agree-tos --no-eff-email --non-interactive $DRY_RUN
done

echo
if [ -n "$DRY_RUN" ]; then
  echo "Essai réussi. Pour les vrais certificats : même commande avec --production."
else
  echo "Certificats obtenus. nginx passe en HTTPS dans la minute (docker logs labeco-frontend)."
  echo "Contrôle : sh docker/tls/check-certs.sh <dossier TLS> $SHOP_HOST $CONSOLE_HOST --online"
fi
