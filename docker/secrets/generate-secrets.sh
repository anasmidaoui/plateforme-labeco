#!/bin/sh
# =============================================================================
# LabEco — création des fichiers secrets d'un déploiement
#
#   sh docker/secrets/generate-secrets.sh /etc/labeco/secrets
#
# Crée, dans un dossier fermé (700), chaque fichier secret ABSENT : aucun
# fichier existant n'est jamais réécrit (relancer le script ne change rien).
# N'affiche jamais une valeur. Voir docker/secrets/README.md.
#
#   postgres_password, redis_password, grafana_admin_password   aléatoires
#   catalog_service_secret, order_service_secret                 aléatoires, distincts
#   *_service_secret_hash                                        hachage bcrypt (coût 12)
#   jwt_private_key                                              RSA 3072 bits, PKCS#8
#   mfa_encryption_keys                                          clé AES-256 « v1:base64 » (secrets TOTP)
#   smtp_password, gemini_api_key                                vides, à remplir
#   jwt-previous/                                                clés publiques d'une rotation
#
# Hachage bcrypt : LABECO_BCRYPT_CMD s'il est défini (commande qui lit le
# secret sur l'entrée standard et écrit le hachage), sinon htpasswd, sinon
# l'image Docker httpd. Le secret passe par l'entrée standard, jamais en
# argument (visible dans « ps »).
# =============================================================================
set -eu

DIR=${1:?Usage : generate-secrets.sh <dossier des secrets>}
umask 077

bcrypt() { # lit le secret sur l'entrée standard, écrit son hachage bcrypt
  if [ -n "${LABECO_BCRYPT_CMD:-}" ]; then
    sh -c "$LABECO_BCRYPT_CMD"
  elif command -v htpasswd >/dev/null 2>&1; then
    htpasswd -niBC 12 "" | tr -d ':\n\r'
  else
    docker run --rm -i httpd:2.4-alpine htpasswd -niBC 12 "" | tr -d ':\n\r'
  fi
}

# « \r » aussi : openssl sous Windows termine ses lignes par CRLF.
random_hex() { openssl rand -hex "$1" | tr -d '\r\n'; }

# Dans le dépôt, le dossier doit être ignoré par git : jamais de secret commité.
if command -v git >/dev/null 2>&1 && git -C "$(dirname "$DIR")" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  mkdir -p "$DIR"
  if ! git -C "$(dirname "$DIR")" check-ignore -q "$DIR/probe" 2>/dev/null; then
    echo "REFUS : $DIR est dans le dépôt git sans y être ignoré. Choisissez un dossier ignoré ou hors du dépôt." >&2
    exit 1
  fi
fi

mkdir -p "$DIR/jwt-previous"
chmod 700 "$DIR"
chmod 755 "$DIR/jwt-previous"

created=""
kept=""
write() { # write <nom> <commande qui produit la valeur>
  if [ -e "$DIR/$1" ]; then
    kept="$kept $1"
    return
  fi
  tmp="$DIR/.$1.tmp"
  sh -c "$2" > "$tmp"
  # Lisible par l'utilisateur des conteneurs (montage sans changement de propriétaire) ;
  # le dossier, lui, reste fermé (700).
  chmod 644 "$tmp"
  mv "$tmp" "$DIR/$1"
  created="$created $1"
}

write postgres_password      "openssl rand -hex 24 | tr -d '\r\n'"
write redis_password         "openssl rand -hex 24 | tr -d '\r\n'"
write grafana_admin_password "openssl rand -hex 24 | tr -d '\r\n'"
write smtp_password          ":"
write gemini_api_key         ":"

# Un secret propre à chaque service appelant, et son hachage pour identity-service.
for service in catalog order; do
  if [ ! -e "$DIR/${service}_service_secret" ]; then
    secret=$(random_hex 32)
    printf '%s' "$secret" > "$DIR/.${service}_service_secret.tmp"
    printf '%s' "$secret" | bcrypt > "$DIR/.${service}_service_secret_hash.tmp"
    unset secret
    if ! grep -Eq '^\$2[aby]\$[0-9]{2}\$[./0-9A-Za-z]{53}$' "$DIR/.${service}_service_secret_hash.tmp"; then
      rm -f "$DIR/.${service}_service_secret.tmp" "$DIR/.${service}_service_secret_hash.tmp"
      echo "ECHEC : hachage bcrypt impossible (htpasswd ou Docker requis, ou LABECO_BCRYPT_CMD)." >&2
      exit 1
    fi
    chmod 644 "$DIR/.${service}_service_secret.tmp" "$DIR/.${service}_service_secret_hash.tmp"
    mv "$DIR/.${service}_service_secret.tmp" "$DIR/${service}_service_secret"
    mv "$DIR/.${service}_service_secret_hash.tmp" "$DIR/${service}_service_secret_hash"
    created="$created ${service}_service_secret ${service}_service_secret_hash"
  else
    kept="$kept ${service}_service_secret"
  fi
done

write jwt_private_key "openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 2>/dev/null"
# MFA : 32 octets aléatoires (AES-256), version 1 ; rotation : rotate-mfa-key.sh.
write mfa_encryption_keys "printf 'v1:%s' \"\$(openssl rand -base64 32 | tr -d '\r\n')\""

echo "Dossier des secrets : $DIR (700)"
[ -n "$created" ] && echo "Créés :$created"
[ -n "$kept" ] && echo "Conservés (déjà présents) :$kept"
echo "À compléter si besoin : smtp_password (serveur SMTP authentifié), gemini_api_key (assistant IA)."
echo "Base PostgreSQL existante : alignez son mot de passe sur postgres_password (docker/secrets/README.md)."
