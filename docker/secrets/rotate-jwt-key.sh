#!/bin/sh
# =============================================================================
# LabEco — rotation de la clé RSA qui signe les JWT (identity-service)
#
#   sh docker/secrets/rotate-jwt-key.sh /etc/labeco/secrets
#
# Manuel, jamais automatique. Ne redémarre rien : affiche les étapes.
#   1. l'ancienne clé PUBLIQUE est copiée dans jwt-previous/ : identity-service
#      la publiera encore dans son JWKS (même kid qu'avant), et les jetons
#      qu'elle a signés restent vérifiables jusqu'à leur expiration ;
#   2. une nouvelle clé (RSA 3072, PKCS#8) remplace jwt_private_key, écrite SUR
#      PLACE (même fichier) ; son kid, empreinte RFC 7638, change avec elle ;
#   3. l'ancienne clé privée est gardée à part, 600, pour un retour arrière
#      pendant la transition, puis à détruire.
# Aucune valeur n'est affichée.
# =============================================================================
set -eu

DIR=${1:?Usage : rotate-jwt-key.sh <dossier des secrets>}
KEY="$DIR/jwt_private_key"
umask 077

if [ ! -s "$KEY" ]; then
  echo "REFUS : $KEY absent ou vide : rien à faire tourner (generate-secrets.sh crée la première clé)." >&2
  exit 1
fi
if ! openssl pkey -in "$KEY" -noout 2>/dev/null; then
  echo "REFUS : $KEY n'est pas une clé privée lisible." >&2
  exit 1
fi

STAMP=$(date -u +%Y%m%dT%H%M%SZ)
mkdir -p "$DIR/jwt-previous"
PUBLIC="$DIR/jwt-previous/jwt-public-$STAMP.pem"
BACKUP="$DIR/jwt_private_key.previous-$STAMP"

openssl pkey -in "$KEY" -pubout -out "$PUBLIC"
chmod 644 "$PUBLIC"
cp "$KEY" "$BACKUP"
chmod 600 "$BACKUP"

NEW="$DIR/.jwt_private_key.new"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out "$NEW" 2>/dev/null
# Sur place : le fichier monté dans le conteneur reste le même.
cat "$NEW" > "$KEY"
rm -f "$NEW"
chmod 644 "$KEY"

cat <<EOF
Nouvelle clé de signature écrite : $KEY
Ancienne clé publique, à publier pendant la transition : $PUBLIC
Ancienne clé privée (retour arrière seulement, à détruire ensuite) : $BACKUP

Étapes :
  1. Dans le .env du serveur, ajoutez le chemin vu DANS le conteneur :
       JWT_RSA_PREVIOUS_PUBLIC_KEY_PATHS=/run/labeco/jwt-previous/jwt-public-$STAMP.pem
     (séparez par des virgules s'il y en a déjà une).
  2. docker compose --profile full up -d --force-recreate identity-service
     Le JWKS publie alors les deux clés ; les services relisent le JWKS sur un kid inconnu.
  3. Après la plus longue durée de session (JWT_TTL, 8 h par défaut) :
     retirez ce chemin du .env, recréez identity-service, puis supprimez
       $BACKUP
     (et, si vous le souhaitez, l'ancienne clé publique).
EOF
