#!/bin/sh
# =============================================================================
# LabEco — certificats de TEST pour le HTTPS local (LABECO_TLS_MODE=test)
#
#   sh docker/tls/generate-test-certs.sh [dossier] [hôte boutique] [hôte console] [jours]
#   (défauts : ./secrets/tls-test boutique.labeco.test console.labeco.test 30)
#
# Crée une autorité de certification de TEST (clé et certificat dans
# <dossier>/test-ca), puis un certificat par hôte, signé par elle, dans la
# disposition de certbot : <dossier>/live/<hôte>/fullchain.pem et privkey.pem.
#
# Ces certificats ne valent rien hors de ce poste : seul un client à qui l'on
# donne <dossier>/test-ca/ca.pem les accepte (curl --cacert, ou import manuel
# dans un navigateur de test). nginx les REFUSE hors development et test
# (chaîne non reconnue par les autorités publiques). Jamais les clés de
# production ; jamais dans git (dossier secrets/ ignoré) ni dans une image.
#
# Domaine .test : réservé aux tests (RFC 6761), jamais délivré publiquement.
# Résolution locale : curl --resolve boutique.labeco.test:8443:127.0.0.1, ou
# une ligne « 127.0.0.1 boutique.labeco.test console.labeco.test » dans le
# fichier hosts du poste.
# =============================================================================
set -eu
# Git Bash (Windows) : « /O=…/CN=… » ne doit pas être converti en chemin (sans effet ailleurs).
export MSYS2_ARG_CONV_EXCL="/O=;/CN="

DIR=${1:-./secrets/tls-test}
SHOP_HOST=${2:-boutique.labeco.test}
CONSOLE_HOST=${3:-console.labeco.test}
DAYS=${4:-30}

for host in "$SHOP_HOST" "$CONSOLE_HOST"; do
  printf '%s' "$host" | grep -Eq '^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$' || { echo "Nom d'hôte invalide : $host" >&2; exit 1; }
done

umask 077
mkdir -p "$DIR/test-ca" "$DIR/live"
CA_KEY="$DIR/test-ca/ca.key"
CA_CERT="$DIR/test-ca/ca.pem"

if [ ! -s "$CA_KEY" ] || [ ! -s "$CA_CERT" ]; then
  openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$CA_KEY" 2>/dev/null
  openssl req -x509 -new -key "$CA_KEY" -sha256 -days "$DAYS" \
    -subj "/O=LabEco TEST/CN=LabEco TEST CA - ne pas utiliser en production" \
    -addext "basicConstraints=critical,CA:TRUE,pathlen:0" \
    -addext "keyUsage=critical,keyCertSign,cRLSign" \
    -out "$CA_CERT"
  echo "Autorité de test créée : $CA_CERT"
fi

for host in "$SHOP_HOST" "$CONSOLE_HOST"; do
  out="$DIR/live/$host"
  mkdir -p "$out"
  ext="$out/.ext.cnf"
  printf '%s\n' "subjectAltName=DNS:$host" "basicConstraints=critical,CA:FALSE" \
    "keyUsage=critical,digitalSignature" "extendedKeyUsage=serverAuth" > "$ext"
  openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$out/privkey.pem" 2>/dev/null
  openssl req -new -key "$out/privkey.pem" -subj "/O=LabEco TEST/CN=$host" -out "$out/.csr.pem"
  openssl x509 -req -in "$out/.csr.pem" -CA "$CA_CERT" -CAkey "$CA_KEY" -CAcreateserial \
    -sha256 -days "$DAYS" -extfile "$ext" -out "$out/cert.pem" 2>/dev/null
  # fullchain : le certificat du site (l'autorité de test n'a pas d'intermédiaire).
  cp "$out/cert.pem" "$out/fullchain.pem"
  rm -f "$ext" "$out/.csr.pem"
  chmod 600 "$out/privkey.pem"
  chmod 644 "$out/cert.pem" "$out/fullchain.pem"
  echo "Certificat de test : $out (jusqu'au $(openssl x509 -in "$out/cert.pem" -noout -enddate | cut -d= -f2))"
done
rm -f "$DIR/test-ca/ca.srl"
chmod 700 "$DIR" "$DIR/test-ca" "$DIR/live"

echo
echo "Clients de test : faire confiance à $CA_CERT seulement, par exemple"
echo "  curl --cacert $CA_CERT --resolve $SHOP_HOST:8443:127.0.0.1 https://$SHOP_HOST:8443/"
