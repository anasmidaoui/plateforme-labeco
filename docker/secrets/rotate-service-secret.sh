#!/bin/sh
# =============================================================================
# LabEco — rotation SANS COUPURE du secret OAuth2 d'un service (catalog, order)
#
#   sh docker/secrets/rotate-service-secret.sh <dossier> <catalog|order> prepare
#   sh docker/secrets/rotate-service-secret.sh <dossier> <catalog|order> switch
#   sh docker/secrets/rotate-service-secret.sh <dossier> <catalog|order> finish
#
# identity-service accepte deux hachages par service pendant la rotation
# (ServiceClientRegistry) ; à chaque étape, un seul conteneur à recréer, et le
# service ne cesse jamais d'obtenir ses jetons :
#   prepare  nouveau secret mis de côté ; hachages = nouveau + ancien  -> recréer identity-service
#   switch   le service passe au nouveau secret                        -> recréer <service>-service
#   finish   seul le nouveau hachage reste                             -> recréer identity-service
# Écritures sur place (mêmes fichiers montés). Aucune valeur affichée.
# Hachage bcrypt : comme generate-secrets.sh (LABECO_BCRYPT_CMD, htpasswd ou Docker).
# =============================================================================
set -eu

DIR=${1:?Usage : rotate-service-secret.sh <dossier> <catalog|order> <prepare|switch|finish>}
SERVICE=${2:?Service attendu : catalog ou order}
STEP=${3:?Étape attendue : prepare, switch ou finish}
case "$SERVICE" in catalog|order) ;; *) echo "Service inconnu : $SERVICE (catalog ou order)" >&2; exit 2 ;; esac
umask 077

SECRET="$DIR/${SERVICE}_service_secret"
HASH="$DIR/${SERVICE}_service_secret_hash"
NEXT="$DIR/.${SERVICE}_service_secret.next"

bcrypt() {
  if [ -n "${LABECO_BCRYPT_CMD:-}" ]; then
    sh -c "$LABECO_BCRYPT_CMD"
  elif command -v htpasswd >/dev/null 2>&1; then
    htpasswd -niBC 12 "" | tr -d ':\n\r'
  else
    docker run --rm -i httpd:2.4-alpine htpasswd -niBC 12 "" | tr -d ':\n\r'
  fi
}

replace() { # replace <fichier> <contenu> : sur place, le montage du conteneur reste valable
  printf '%s' "$2" > "$1"
  chmod 644 "$1"
}

current_hash() { tr -d '\r' < "$HASH" | grep -m1 '[^[:space:]]' | tr -d '[:space:]'; }

case "$STEP" in
  prepare)
    [ -s "$HASH" ] || { echo "REFUS : $HASH absent ou vide." >&2; exit 1; }
    [ ! -e "$NEXT" ] || { echo "REFUS : une rotation est déjà en cours ($NEXT existe) : passez à switch." >&2; exit 1; }
    if [ "$(tr -d '\r' < "$HASH" | grep -c '[^[:space:]]')" -ne 1 ]; then
      echo "REFUS : $HASH contient déjà deux hachages : terminez la rotation précédente (finish)." >&2
      exit 1
    fi
    secret=$(openssl rand -hex 32 | tr -d '\r\n')
    new_hash=$(printf '%s' "$secret" | bcrypt)
    if ! printf '%s' "$new_hash" | grep -Eq '^\$2[aby]\$[0-9]{2}\$[./0-9A-Za-z]{53}$'; then
      echo "ECHEC : hachage bcrypt impossible (htpasswd ou Docker requis, ou LABECO_BCRYPT_CMD)." >&2
      exit 1
    fi
    printf '%s' "$secret" > "$NEXT"
    chmod 600 "$NEXT"
    unset secret
    replace "$HASH" "$new_hash
$(current_hash)"
    echo "Nouveau secret mis de côté, deux hachages acceptés."
    echo "Ensuite : docker compose --profile full up -d --force-recreate identity-service"
    echo "puis     : sh $0 $DIR $SERVICE switch"
    ;;
  switch)
    [ -s "$NEXT" ] || { echo "REFUS : aucune rotation préparée (lancez prepare)." >&2; exit 1; }
    replace "$SECRET" "$(cat "$NEXT")"
    rm -f "$NEXT"
    echo "$SERVICE-service utilisera le nouveau secret."
    echo "Ensuite : docker compose --profile full up -d --force-recreate $SERVICE-service"
    echo "puis     : sh $0 $DIR $SERVICE finish"
    ;;
  finish)
    [ ! -e "$NEXT" ] || { echo "REFUS : la bascule n'est pas faite (lancez switch)." >&2; exit 1; }
    replace "$HASH" "$(current_hash)"
    echo "Ancien hachage retiré : l'ancien secret n'est plus accepté."
    echo "Ensuite : docker compose --profile full up -d --force-recreate identity-service"
    ;;
  *)
    echo "Étape inconnue : $STEP (prepare, switch ou finish)" >&2
    exit 2
    ;;
esac
