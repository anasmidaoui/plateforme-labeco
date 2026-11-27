#!/bin/sh
# =============================================================================
# Vérification RÉELLE du HTTPS, sur une pile démarrée avec des certificats de TEST
# (pile de validation recommandée, docker-compose.validation.yml) :
#
#   sh docker/tests/verify-tls.sh
#   sh docker/tests/verify-tls.sh <https boutique> <https console> <autorité de test> <port HTTP>
#   (défauts : https://boutique.labeco.test:18443 https://console.labeco.test:18443
#              secrets/validation/tls/test-ca/ca.pem 18080)
#
# Les noms sont résolus vers 127.0.0.1 (curl --resolve) : aucun DNS, aucun
# fichier hosts. Chaque certificat est VÉRIFIÉ avec l'autorité de test, jamais
# ignoré (pas de -k).
# Facultatif :
#   MAILPIT=http://127.0.0.1:18025         lien de réinitialisation en https
#   RESET_EMAIL=<compte existant>          adresse qui reçoit ce lien
#   RENEW_DIR=secrets/validation/tls       renouvellement simulé (nouveau
#                                          certificat de test, rechargement sans redémarrage)
# =============================================================================
set -u
export MSYS2_ARG_CONV_EXCL="/O=;/CN="
SHOP=${1:-https://boutique.labeco.test:18443}
CONSOLE=${2:-https://console.labeco.test:18443}
CA=${3:-secrets/validation/tls/test-ca/ca.pem}
HTTP_PORT=${4:-18080}
PASSED=0
FAILED=0

ok() { PASSED=$((PASSED + 1)); echo "ok    $1"; }
ko() { FAILED=$((FAILED + 1)); echo "ECHEC $1"; }
host_of() { h=${1#https://}; echo "${h%%:*}"; }
port_of() { h=${1#https://}; p=${h#*:}; [ "$p" = "$h" ] && p=443; echo "$p"; }
SHOP_HOST=$(host_of "$SHOP"); CONSOLE_HOST=$(host_of "$CONSOLE"); PORT=$(port_of "$SHOP")
RESOLVE="--resolve $SHOP_HOST:$PORT:127.0.0.1 --resolve $CONSOLE_HOST:$PORT:127.0.0.1 --resolve $SHOP_HOST:$HTTP_PORT:127.0.0.1 --resolve $CONSOLE_HOST:$HTTP_PORT:127.0.0.1"
# shellcheck disable=SC2086
get() { curl -s --max-time 10 --cacert "$CA" $RESOLVE "$@"; }
code() { get -o /dev/null -w '%{http_code}' "$@"; }
handshake() { # handshake <SNI ou ""> [options s_client] : sortie de s_client
  sni=$1; shift
  if [ -n "$sni" ]; then set -- -servername "$sni" "$@"; else set -- -noservername "$@"; fi
  echo | openssl s_client -connect "127.0.0.1:$PORT" "$@" 2>&1
}

echo "== Les deux sites en HTTPS, certificat vérifié"
[ "$(code "$SHOP/")" = 200 ] && ok "boutique : 200 en HTTPS" || ko "boutique en HTTPS : $(code "$SHOP/")"
c=$(code "$CONSOLE/")
case "$c" in 200) ok "console : 200 en HTTPS" ;; 403) ok "console : 403 (CONSOLE_ALLOW_FROM restreint)" ;; *) ko "console en HTTPS : $c" ;; esac
for site in "$SHOP_HOST" "$CONSOLE_HOST"; do
  out=$(handshake "$site" -CAfile "$CA" -verify_hostname "$site" -verify_return_error -brief)
  printf '%s' "$out" | grep -q 'Verification: OK' && ok "$site : chaîne et nom vérifiés" || ko "$site : vérification du certificat"
  printf '%s' "$out" | grep -q "subject=.*CN *= *$site" && ok "$site : certificat propre à ce nom (SNI)" || ko "$site : certificat d'un autre nom"
done
# Sans l'autorité de test, le client refuse : la vérification est bien active.
# shellcheck disable=SC2086
curl -s --max-time 10 $RESOLVE -o /dev/null "$SHOP/"; status=$?
[ "$status" = 60 ] && ok "client sans l'autorité de test : certificat refusé (curl 60)" || ko "certificat accepté sans l'autorité de test (curl $status)"

echo "== Protocoles"
for v in tls1_2 tls1_3; do
  handshake "$SHOP_HOST" "-$v" -CAfile "$CA" | grep -qE 'Protocol *: *TLSv1\.[23]|New, TLSv1\.[23]' && ok "$v accepté" || ko "$v refusé"
done
for v in tls1 tls1_1; do
  if handshake "$SHOP_HOST" "-$v" -cipher 'DEFAULT:@SECLEVEL=0' | grep -qE 'Cipher is [A-Z0-9]' ; then
    handshake "$SHOP_HOST" "-$v" -cipher 'DEFAULT:@SECLEVEL=0' | grep -q 'Cipher is (NONE)' && ok "$v refusé" || ko "$v accepté"
  else
    ok "$v refusé"
  fi
done
out=$(handshake "$SHOP_HOST" -tls1_2 -cipher 'AES128-SHA:DES-CBC3-SHA:RC4-SHA:@SECLEVEL=0')
printf '%s' "$out" | grep -qE 'Cipher is (AES128-SHA|DES-CBC3-SHA|RC4-SHA)$' && ko "suite faible acceptée (sans ECDHE ni AEAD)" || ok "suites faibles (RSA statique, 3DES, RC4) refusées"
out=$(handshake "inconnu.labeco.test")
printf '%s' "$out" | grep -qiE 'alert|handshake failure|unrecognized name|errno' && ok "nom inconnu (SNI) : poignée de main refusée" || ko "nom inconnu servi"
out=$(handshake "")
printf '%s' "$out" | grep -q 'BEGIN CERTIFICATE\|Server certificate' && ko "sans SNI : un certificat est présenté" || ok "sans SNI : aucun certificat présenté"

echo "== HTTP"
loc=$(get -o /dev/null -w '%{http_code} %{redirect_url}' "http://$SHOP_HOST:$HTTP_PORT/catalogue?x=1")
[ "$loc" = "301 $SHOP/catalogue?x=1" ] && ok "boutique HTTP -> $SHOP (301, chemin gardé)" || ko "redirection boutique : $loc"
loc=$(get -o /dev/null -w '%{http_code} %{redirect_url}' "http://$CONSOLE_HOST:$HTTP_PORT/")
[ "$loc" = "301 $CONSOLE/" ] && ok "console HTTP -> $CONSOLE (301)" || ko "redirection console : $loc"
loc=$(get -o /dev/null -w '%{redirect_url}' -H "Host: pirate.example" "http://$SHOP_HOST:$HTTP_PORT/")
[ -z "$loc" ] && ok "hôte inconnu en HTTP : aucune redirection (connexion fermée)" || ko "hôte inconnu redirigé vers $loc"
[ "$(get -o /dev/null -w '%{http_code}' "http://$SHOP_HOST:$HTTP_PORT/api/catalog/categories")" = 301 ] \
  && ok "API en HTTP : jamais servie, redirigée" || ko "API servie en HTTP"
[ "$(get -o /dev/null -w '%{http_code}' "http://$SHOP_HOST:$HTTP_PORT/.well-known/acme-challenge/absent")" = 404 ] \
  && ok "défi ACME servi en HTTP (404 pour un jeton absent)" || ko "chemin du défi ACME"

echo "== En-têtes et contenu mixte"
headers=$(get -sI "$SHOP/" | tr -d '\r')
server=$(printf '%s\n' "$headers" | grep -i '^server:')
case "$server" in *[0-9]*) ko "version de nginx exposée ($server)" ;; *) ok "en-tête Server sans version (${server:-absent})" ;; esac
hsts=$(printf '%s\n' "$headers" | grep -i '^strict-transport-security:')
echo "      HSTS : ${hsts:-absent (LABECO_HSTS_MAX_AGE=0)}"
envjs=$(get "$SHOP/env.js")
printf '%s' "$envjs" | grep -q "boutique: '$SHOP', console: '$CONSOLE'" && ok "/env.js : adresses https des deux sites" || ko "/env.js : $envjs"
printf '%s' "$envjs" | grep -q "http://" && ko "/env.js contient une adresse http://" || ok "/env.js sans http://"
for site in "$SHOP" "$CONSOLE"; do
  page=$(get "$site/")
  printf '%s' "$page" | grep -oE '(src|href)="http://[^"]+' | head -1 | grep -q . \
    && ko "$site : ressource chargée en http:// (contenu mixte)" || ok "$site : aucune ressource en http:// (index.html)"
done

echo "== API, authentification et isolation par HTTPS"
[ "$(code "$SHOP/api/catalog/categories")" = 200 ] && ok "API publique par HTTPS (catalog-service)" || ko "API publique par HTTPS"
[ "$(code "$SHOP/api/auth/me")" = 401 ] && ok "route authentifiée sans jeton : 401" || ko "route authentifiée sans jeton"
[ "$(code -H 'Authorization: Bearer abc.def.ghi' "$SHOP/api/auth/me")" = 401 ] && ok "jeton forgé : 401" || ko "jeton forgé accepté"
[ "$(code "$SHOP/api/pricing/admin/prices")" = 404 ] && ok "boutique : API d'administration non relayée (404)" || ko "boutique relaie l'API d'administration"
for route in /api/catalog/variants/prices /api/orders/delivered-refs; do
  [ "$(code "$SHOP$route")" = 404 ] && ok "$route : route interne non relayée (404)" || ko "$route relayée"
done
# Hors de /api/, nginx ne relaie rien : ces chemins tombent sur l'application
# Angular (index.html), jamais sur un service.
for route in /actuator/health /.well-known/jwks.json /oauth2/token; do
  body=$(get "$SHOP$route")
  printf '%s' "$body" | grep -qE '"keys"|"status"|access_token|"error"' \
    && ko "$route : réponse d'un service" || ok "$route : aucun service joint (page de l'application)"
done

if [ -n "${MAILPIT:-}" ] && [ -n "${RESET_EMAIL:-}" ]; then
  echo "== Lien de réinitialisation"
  get -o /dev/null -H 'Content-Type: application/json' -d "{\"email\":\"$RESET_EMAIL\"}" "$SHOP/api/auth/password-reset"
  sleep 3
  id=$(curl -s "$MAILPIT/api/v1/messages?limit=1" | grep -oE '"ID":"[^"]+"' | head -1 | cut -d'"' -f4)
  link=$(curl -s "$MAILPIT/api/v1/message/$id" | grep -oE 'https?://[^" <>]+mot-de-passe/nouveau[^" <>]*' | head -1)
  case "$link" in
    "$SHOP/mot-de-passe/nouveau?jeton="*) ok "lien envoyé par e-mail en https ($SHOP/mot-de-passe/nouveau?jeton=…)" ;;
    *) ko "lien de réinitialisation : ${link%%jeton=*}" ;;
  esac
fi

if [ -n "${RENEW_DIR:-}" ]; then
  echo "== Renouvellement simulé (rechargement sans redémarrage)"
  before=$(handshake "$SHOP_HOST" | openssl x509 -noout -serial 2>/dev/null)
  sh "$(dirname "$0")/../tls/generate-test-certs.sh" "$RENEW_DIR" "$SHOP_HOST" "$CONSOLE_HOST" 45 >/dev/null
  after=$before
  for _ in $(seq 1 24); do
    sleep 5
    after=$(handshake "$SHOP_HOST" | openssl x509 -noout -serial 2>/dev/null)
    [ "$after" != "$before" ] && break
  done
  [ "$after" != "$before" ] && ok "nouveau certificat servi sans redémarrage ($before -> $after)" || ko "certificat inchangé après 2 minutes"
fi

echo
echo "$PASSED réussi(s), $FAILED échec(s)"
[ "$FAILED" -eq 0 ]
