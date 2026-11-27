#!/bin/sh
# =============================================================================
# LabEco — contrôle d'un dossier de secrets avant déploiement (sur le serveur)
#
#   sh docker/secrets/check-secrets.sh /etc/labeco/secrets
#
# Vérifie, sans jamais afficher une valeur :
#   - dossier en 700, appartenant à l'utilisateur courant ;
#   - chaque fichier attendu présent, non modifiable par le groupe ni les autres ;
#   - clé RSA : PKCS#8 (BEGIN PRIVATE KEY), 2048 bits au moins ;
#   - force des secrets, unicité, hachages : docker/deployment-guard.sh, en production ;
#   - aucun fichier suivi par git.
# Code de sortie 1 si un contrôle échoue.
# =============================================================================
set -u

DIR=${1:?Usage : check-secrets.sh <dossier des secrets>}
HERE=$(cd "$(dirname "$0")" && pwd)
FAILED=0
ok()  { echo "ok    $1"; }
bad() { echo "ECHEC $1"; FAILED=1; }

REQUIRED="postgres_password redis_password grafana_admin_password catalog_service_secret order_service_secret
catalog_service_secret_hash order_service_secret_hash jwt_private_key mfa_encryption_keys"
OPTIONAL="smtp_password gemini_api_key"

[ -d "$DIR" ] || { echo "ECHEC $DIR n'existe pas (generate-secrets.sh le crée)"; exit 1; }

mode=$(stat -c '%a' "$DIR" 2>/dev/null)
[ "$mode" = "700" ] && ok "dossier en 700" || bad "dossier en $mode : chmod 700 $DIR"
owner=$(stat -c '%U' "$DIR" 2>/dev/null)
[ "$owner" = "$(id -un)" ] && ok "dossier appartenant à $owner" || bad "dossier appartenant à $owner, pas à $(id -un)"

for name in $REQUIRED $OPTIONAL; do
  file="$DIR/$name"
  if [ ! -f "$file" ]; then
    bad "$name absent"
    continue
  fi
  case " $REQUIRED " in
    *" $name "*) [ -s "$file" ] || bad "$name vide" ;;
  esac
  mode=$(stat -c '%a' "$file" 2>/dev/null)
  case "$mode" in
    *[2367]|*[2367]?) bad "$name modifiable par le groupe ou les autres (droits $mode) : chmod 644" ;;
    *) ok "$name présent, droits $mode" ;;
  esac
  if grep -q "$(printf '\r')" "$file" 2>/dev/null; then
    bad "$name contient des fins de ligne Windows (CRLF)"
  fi
done

if [ -s "$DIR/jwt_private_key" ]; then
  if head -1 "$DIR/jwt_private_key" | grep -q 'BEGIN PRIVATE KEY'; then
    bits=$(openssl pkey -in "$DIR/jwt_private_key" -noout -text 2>/dev/null | head -1 | grep -oE '[0-9]+ bit' | grep -oE '[0-9]+')
    if [ -n "$bits" ] && [ "$bits" -ge 2048 ]; then
      ok "clé RSA PKCS#8 de $bits bits"
    else
      bad "clé RSA illisible ou de moins de 2048 bits"
    fi
  else
    bad "clé RSA hors format PKCS#8 (openssl pkcs8 -topk8 -nocrypt la convertit)"
  fi
fi

# Clés du MFA : « v<n>:<base64 de 32 octets> », versions distinctes, jamais la clé de développement.
DEV_MFA_KEY="bGFiZWNvLWRldi1vbmx5LW1mYS1rZXktcHVibGljISE="  # gitleaks:allow (cle PUBLIQUE de developpement)
if [ -s "$DIR/mfa_encryption_keys" ]; then
  mfa_ok=1
  versions=""
  for entry in $(tr ',\n' '  ' < "$DIR/mfa_encryption_keys"); do
    version=$(printf '%s' "$entry" | sed -n 's/^v\([0-9][0-9]*\):.*$/\1/p')
    bytes=$(printf '%s' "${entry#*:}" | openssl base64 -d -A 2>/dev/null | wc -c | tr -d ' ')
    { [ -n "$version" ] && [ "$bytes" = 32 ]; } || mfa_ok=0
    case " $versions " in *" $version "*) mfa_ok=0 ;; esac
    versions="$versions $version"
    [ "${entry#*:}" = "$DEV_MFA_KEY" ] && mfa_ok=0
  done
  if [ "$mfa_ok" -eq 1 ]; then
    ok "cles MFA : versions${versions}, 256 bits chacune"
  else
    bad "mfa_encryption_keys : v<n>:<base64 de 32 octets>, versions distinctes, jamais la cle de developpement"
  fi
fi

if command -v git >/dev/null 2>&1 && git -C "$DIR" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  tracked=$(git -C "$DIR" ls-files -- . | wc -l)
  [ "$tracked" -eq 0 ] && ok "aucun fichier suivi par git" || bad "$tracked fichier(s) suivi(s) par git dans $DIR"
fi

# Force, unicité, hachages : les mêmes règles que le garde du déploiement, en production.
# RabbitMQ (identifiants dans le .env, pas dans ce dossier) est hors de ce contrôle :
# valeur FICTIVE, seulement pour que le garde ne s'arrête pas sur une variable absente.
RABBITMQ_HORS_PERIMETRE=controle-hors-perimetre-0000  # gitleaks:allow
if env -i PATH="$PATH" LABECO_ENVIRONMENT=production \
    POSTGRES_PASSWORD_FILE="$DIR/postgres_password" REDIS_PASSWORD_FILE="$DIR/redis_password" \
    CATALOG_SERVICE_SECRET_FILE="$DIR/catalog_service_secret" ORDER_SERVICE_SECRET_FILE="$DIR/order_service_secret" \
    CATALOG_SERVICE_SECRET_HASH_FILE="$DIR/catalog_service_secret_hash" \
    ORDER_SERVICE_SECRET_HASH_FILE="$DIR/order_service_secret_hash" \
    RABBITMQ_USER=controle RABBITMQ_PASSWORD="$RABBITMQ_HORS_PERIMETRE" \
    sh "$HERE/../deployment-guard.sh" infra >/dev/null 2>"$DIR/.guard.err"; then
  ok "garde infra : secrets forts, distincts, hachages bien formés"
else
  sed 's/^/      /' "$DIR/.guard.err"
  bad "garde infra"
fi
if env -i PATH="$PATH" LABECO_ENVIRONMENT=production GRAFANA_ADMIN_PASSWORD_FILE="$DIR/grafana_admin_password" \
    MAIL_HOST=smtp.controle.invalid sh "$HERE/../deployment-guard.sh" monitoring >/dev/null 2>"$DIR/.guard.err"; then
  ok "garde monitoring : mot de passe Grafana fort"
else
  sed 's/^/      /' "$DIR/.guard.err"
  bad "garde monitoring"
fi
rm -f "$DIR/.guard.err"

echo
[ "$FAILED" -eq 0 ] && echo "Dossier de secrets conforme." || echo "Dossier de secrets NON conforme."
[ "$FAILED" -eq 0 ]
