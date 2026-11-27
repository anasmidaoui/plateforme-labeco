#!/bin/sh
# =============================================================================
# LabEco — contrôle des certificats TLS (serveur, ou tâche cron de surveillance)
#
#   sh docker/tls/check-certs.sh <dossier TLS> <hôte boutique> <hôte console> [--online] [--warn-days N]
#   ex. sh docker/tls/check-certs.sh /etc/labeco/tls boutique.exemple.ma console.exemple.ma --online
#
# Fichiers (mêmes règles que nginx en production, frontend/nginx/bin/labeco-sites.sh) :
#   présents, lisibles, couvrant l'hôte, non expirés, clé correspondante,
#   clé de 2048 bits (RSA) ou 256 bits (ECDSA) au moins, chaîne reconnue par les
#   autorités publiques, clé privée non lisible par les autres ; dossiers en 700 ;
#   aucun fichier suivi par git ; jours restants (alerte sous --warn-days, 21).
# --online, en plus, sur le site réellement servi :
#   certificat présenté et chaîne vérifiés (aucune vérification désactivée),
#   TLS 1.2 et 1.3 acceptés, TLS 1.0 et 1.1 refusés, HTTP redirigé vers HTTPS,
#   en-tête Server sans version.
# Code de sortie 1 au moindre problème : à brancher sur une alerte (cron, supervision).
# Let's Encrypt n'envoie plus d'e-mail avant l'expiration : c'est cette alerte qui prévient.
# =============================================================================
set -u

DIR=${1:-}
SHOP_HOST=${2:-}
CONSOLE_HOST=${3:-}
[ -n "$DIR" ] && [ -n "$SHOP_HOST" ] && [ -n "$CONSOLE_HOST" ] || {
  echo "Usage : check-certs.sh <dossier TLS> <hôte boutique> <hôte console> [--online] [--warn-days N]" >&2
  exit 2
}
shift 3
ONLINE=0
WARN_DAYS=21
while [ $# -gt 0 ]; do
  case "$1" in
    --online) ONLINE=1 ;;
    --warn-days) shift; WARN_DAYS=${1:-21} ;;
    *) echo "Option inconnue : $1" >&2; exit 2 ;;
  esac
  shift
done

HERE=$(cd "$(dirname "$0")" && pwd)
LIB="$HERE/../../frontend/nginx/bin/labeco-sites.sh"
[ -r "$LIB" ] || { echo "Bibliothèque introuvable : $LIB" >&2; exit 2; }
# Règles de production, quel que soit l'environnement local.
LABECO_ENVIRONMENT=production
LABECO_TLS_PATH=$DIR
LABECO_TLS_WARN_DAYS=$WARN_DAYS
# Magasin des autorités publiques du serveur (Debian/Ubuntu/Alpine, puis RHEL).
if [ -z "${LABECO_CA_BUNDLE:-}" ]; then
  for candidate in /etc/ssl/certs/ca-certificates.crt /etc/pki/tls/certs/ca-bundle.crt /etc/ssl/cert.pem \
                   /mingw64/etc/ssl/certs/ca-bundle.crt; do
    [ -r "$candidate" ] && { LABECO_CA_BUNDLE=$candidate; break; }
  done
fi
# shellcheck source=../../frontend/nginx/bin/labeco-sites.sh
. "$LIB"

FAILED=0
ok() { echo "ok    $1"; }
bad() { echo "ECHEC $1"; FAILED=1; }

for sub in "" /live /archive; do
  [ -d "$DIR$sub" ] || continue
  mode=$(stat -L -c '%a' "$DIR$sub" 2>/dev/null)
  case "$mode" in
    700|750|710) ok "dossier ${DIR}${sub} en $mode" ;;
    *) bad "dossier ${DIR}${sub} en ${mode:-?} : chmod 700" ;;
  esac
done

for host in "$SHOP_HOST" "$CONSOLE_HOST"; do
  echo "--- $host"
  output=$(labeco_check_certificate "$host" 2>&1)
  status=$?
  printf '%s\n' "$output" | sed -n 's/^labeco-tls: /      /p'
  if [ $status -eq 0 ]; then
    ok "certificat utilisable (chaîne publique, nom, clé, validité)"
  else
    bad "certificat de $host refusé par les règles de production"
  fi
  cert="$DIR/live/$host/fullchain.pem"
  if [ -r "$cert" ]; then
    end=$(labeco_not_after "$cert")
    end_epoch=$(date -d "$end" +%s 2>/dev/null || true)
    if [ -n "$end_epoch" ]; then
      days=$(( (end_epoch - $(date +%s)) / 86400 ))
      if [ "$days" -lt "$WARN_DAYS" ]; then
        bad "expire dans $days jour(s) ($end) : renouvellement à vérifier (docker logs labeco-certbot)"
      else
        ok "expire dans $days jours ($end)"
      fi
    fi
  fi
done

if command -v git >/dev/null 2>&1 && git -C "$DIR" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  tracked=$(git -C "$DIR" ls-files -- . | wc -l)
  [ "$tracked" -eq 0 ] && ok "aucun fichier suivi par git" || bad "$tracked fichier(s) de $DIR suivi(s) par git"
fi

if [ "$ONLINE" -eq 1 ]; then
  for host in "$SHOP_HOST" "$CONSOLE_HOST"; do
    echo "--- https://$host (en ligne)"
    # Vérification complète de la chaîne et du nom : jamais désactivée.
    if echo | openssl s_client -connect "$host:443" -servername "$host" -verify_hostname "$host" \
         -verify_return_error -brief </dev/null 2>&1 | grep -q 'Verification: OK'; then
      ok "certificat présenté valide, chaîne et nom vérifiés"
    else
      bad "certificat présenté invalide (chaîne, nom ou expiration)"
    fi
    for version in tls1_2 tls1_3; do
      if echo | openssl s_client -connect "$host:443" -servername "$host" "-$version" </dev/null >/dev/null 2>&1; then
        ok "$version accepté"
      else
        bad "$version refusé"
      fi
    done
    # SECLEVEL=0 côté client : OpenSSL 3 refuserait sinon lui-même TLS 1.0/1.1,
    # et le test ne dirait rien du serveur.
    for version in tls1 tls1_1; do
      if echo | openssl s_client -connect "$host:443" -servername "$host" "-$version" \
           -cipher 'DEFAULT:@SECLEVEL=0' </dev/null >/dev/null 2>&1; then
        bad "$version accepté : protocole obsolète"
      else
        ok "$version refusé"
      fi
    done
    location=$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' --max-time 10 "http://$host/labeco-controle")
    case "$location" in
      "301 https://$host"*) ok "HTTP redirigé vers HTTPS ($location)" ;;
      *) bad "HTTP non redirigé vers https://$host ($location)" ;;
    esac
    server=$(curl -sI --max-time 10 "https://$host/" | tr -d '\r' | grep -i '^server:' || true)
    case "$server" in
      *[0-9]*) bad "en-tête Server avec version ($server) : server_tokens off attendu" ;;
      *) ok "en-tête Server sans version (${server:-absent})" ;;
    esac
  done
fi

echo
[ "$FAILED" -eq 0 ] && echo "Certificats conformes." || echo "Certificats NON conformes."
[ "$FAILED" -eq 0 ]
