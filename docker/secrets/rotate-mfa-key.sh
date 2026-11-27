#!/bin/sh
# =============================================================================
# LabEco — rotation de la clé qui chiffre les secrets TOTP (MFA des administrateurs)
#
#   sh docker/secrets/rotate-mfa-key.sh /etc/labeco/secrets            1. nouvelle clé en tête
#   docker compose up -d identity-service                              2. rechiffrement au démarrage
#   docker logs labeco-identity | grep "MFA :"                         3. « tous les secrets sont
#                                                                         chiffres par la cle vN »
#   sh docker/secrets/rotate-mfa-key.sh /etc/labeco/secrets --retirer  4. anciennes clés retirées
#   docker compose up -d identity-service
#
# Étape 1 : une clé AES-256 neuve (version suivante) est ajoutée EN TÊTE de
# mfa_encryption_keys ; les anciennes restent derrière, pour déchiffrer.
# Étape 2 : au démarrage, identity-service rechiffre chaque secret TOTP avec la
# clé courante (MfaConfig) et journalise combien il en reste sous une ancienne.
# Étape 4, seulement quand il n'en reste aucun : seule la première clé est gardée.
# Un secret encore chiffré par une clé retirée deviendrait illisible : son
# administrateur devrait reconfigurer son MFA (réinitialisation exceptionnelle).
#
# Indépendante de la clé RSA des jetons (rotate-jwt-key.sh) : aucune session
# n'est fermée, aucun administrateur ne reconfigure son application.
# N'affiche jamais une clé. Copie de sauvegarde : mfa_encryption_keys.previous-<date>.
# =============================================================================
set -eu

DIR=${1:?Usage : rotate-mfa-key.sh <dossier des secrets> [--retirer]}
ACTION=${2:-}
FILE="$DIR/mfa_encryption_keys"
umask 077

[ -s "$FILE" ] || { echo "ECHEC : $FILE absent (generate-secrets.sh le crée)." >&2; exit 1; }
entries=$(tr ',\n\r' '   ' < "$FILE")
stamp=$(date -u +%Y%m%dT%H%M%SZ)
cp "$FILE" "$FILE.previous-$stamp"
chmod 600 "$FILE.previous-$stamp"

write() { # write <contenu> : remplace le fichier d'un coup (pas de fichier à moitié écrit)
  printf '%s' "$1" > "$FILE.tmp"
  chmod 644 "$FILE.tmp"
  mv "$FILE.tmp" "$FILE"
}

if [ "$ACTION" = "--retirer" ]; then
  first=$(printf '%s\n' $entries | head -1)
  count=$(printf '%s\n' $entries | grep -c .)
  write "$first"
  echo "Gardée : ${first%%:*} ; retirée(s) : $((count - 1)). Copie : $FILE.previous-$stamp"
  echo "Redémarrez identity-service ; un secret encore sous une ancienne clé deviendrait illisible."
  exit 0
fi
[ -z "$ACTION" ] || { echo "Option inconnue : $ACTION (--retirer)" >&2; exit 2; }

max=0
for entry in $entries; do
  version=$(printf '%s' "$entry" | sed -n 's/^v\([0-9][0-9]*\):.*$/\1/p')
  [ -n "$version" ] || { echo "ECHEC : entrée mal formée dans $FILE (v<n>:<base64>)." >&2; exit 1; }
  [ "$version" -gt "$max" ] && max=$version
done
next=$((max + 1))
key=$(openssl rand -base64 32 | tr -d '\r\n')
write "v$next:$key,$(printf '%s,' $entries | sed 's/,$//')"
unset key
echo "Nouvelle clé courante : v$next (les anciennes restent pour déchiffrer). Copie : $FILE.previous-$stamp"
echo "Ensuite : redémarrer identity-service, vérifier « MFA : tous les secrets sont chiffres par la cle v$next »,"
echo "puis : sh docker/secrets/rotate-mfa-key.sh $DIR --retirer"
