#!/bin/sh
# =============================================================================
# Tests du contrôle et du rendu de la configuration HTTPS de nginx
# (frontend/nginx/bin/labeco-sites.sh, 25-labeco-sites.sh, labeco-tls-watch.sh),
# sans Docker ni nginx :
#   sh docker/tests/nginx-tls.test.sh
#
# Certificats d'une autorité de TEST générée pour l'occasion (dossier
# temporaire, effacé à la fin), noms en .test (réservés, RFC 6761) et un nom
# fictif pour le cas « autorité non publique ». La surveillance des
# certificats est testée avec un faux « nginx » qui note ses appels.
# =============================================================================
set -u
export MSYS2_ARG_CONV_EXCL="/O=;/CN="
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
NGINX_HOME="$ROOT/frontend/nginx"
LIB="$NGINX_HOME/bin/labeco-sites.sh"
DIR=$(mktemp -d)
WATCH_PID=
trap '[ -n "$WATCH_PID" ] && kill "$WATCH_PID" 2>/dev/null; rm -rf "$DIR"' EXIT
TLS="$DIR/tls"
OUT="$DIR/default.conf"
PASSED=0
FAILED=0
SKIPPED=0

# Magasin des autorités publiques du système (Linux, Alpine, Git Bash).
BUNDLE=
for candidate in /etc/ssl/certs/ca-certificates.crt /mingw64/etc/ssl/certs/ca-bundle.crt /etc/pki/tls/certs/ca-bundle.crt; do
  [ -r "$candidate" ] && { BUNDLE=$candidate; break; }
done

sh "$ROOT/docker/tls/generate-test-certs.sh" "$TLS" >/dev/null 2>&1 || { echo "génération des certificats de test impossible"; exit 1; }
CA_KEY="$TLS/test-ca/ca.key"
CA_CERT="$TLS/test-ca/ca.pem"

# leaf <hôte> [options de « openssl x509 -req »] : certificat signé par l'autorité de test.
leaf() {
  host=$1
  shift
  mkdir -p "$TLS/live/$host"
  key="$TLS/live/$host/privkey.pem"
  [ -s "$key" ] || openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$key" 2>/dev/null
  printf 'subjectAltName=DNS:%s\nextendedKeyUsage=serverAuth\n' "$host" > "$DIR/ext.cnf"
  openssl req -new -key "$key" -subj "/CN=$host" 2>/dev/null |
    openssl x509 -req -CA "$CA_CERT" -CAkey "$CA_KEY" -set_serial "0x$(openssl rand -hex 8)" -sha256 \
      -extfile "$DIR/ext.cnf" "$@" -out "$TLS/live/$host/fullchain.pem" 2>/dev/null
  chmod 600 "$key" 2>/dev/null
}

# Cas particuliers.
leaf expire.labeco.test -not_before 20240101000000Z -not_after 20240201000000Z
mkdir -p "$TLS/live/autre.labeco.test"
cp "$TLS/live/boutique.labeco.test/"*.pem "$TLS/live/autre.labeco.test/"
leaf melange.labeco.test -days 30
cp "$TLS/live/console.labeco.test/privkey.pem" "$TLS/live/melange.labeco.test/privkey.pem"
mkdir -p "$TLS/live/faible.labeco.test"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:1024 -out "$TLS/live/faible.labeco.test/privkey.pem" 2>/dev/null
leaf faible.labeco.test -days 30
mkdir -p "$TLS/live/vide.labeco.test"
: > "$TLS/live/vide.labeco.test/fullchain.pem"
: > "$TLS/live/vide.labeco.test/privkey.pem"
leaf boutique.exemple-non-reel.ma -days 30
leaf console.exemple-non-reel.ma -days 30

# NTFS (Git Bash) : pas de droits POSIX, le contrôle des droits de la clé ne se vérifie pas.
chmod 600 "$TLS/live/boutique.exemple-non-reel.ma/privkey.pem"
POSIX_PERMS=0
[ "$(stat -L -c '%a' "$TLS/live/boutique.exemple-non-reel.ma/privkey.pem")" = 600 ] && POSIX_PERMS=1

report() { # report <nom> <ok 0|1> [détails]
  if [ "$2" -eq 1 ]; then
    PASSED=$((PASSED + 1))
    echo "ok    $1"
  else
    FAILED=$((FAILED + 1))
    echo "ECHEC $1"
    [ -n "${3:-}" ] && printf '%s\n' "$3" | sed 's/^/      /'
  fi
}

# render <nom> <code attendu> <texte attendu ou ""> VAR=valeur... : rend dans $OUT.
render() {
  name=$1 expected=$2 needle=$3
  shift 3
  rm -f "$OUT"
  output=$(env -i PATH="$PATH" LABECO_NGINX_HOME="$NGINX_HOME" LABECO_TLS_PATH="$TLS" \
    LABECO_CA_BUNDLE="${BUNDLE:-/absent}" "$@" sh -c '. "$0"; labeco_render "$1"' "$LIB" "$OUT" 2>&1)
  code=$?
  ok=1
  [ "$code" -eq "$expected" ] || ok=0
  [ -z "$needle" ] || printf '%s' "$output" | grep -qF -- "$needle" || ok=0
  # Refus : rien n'est écrit.
  [ "$expected" -eq 0 ] || [ ! -e "$OUT" ] || ok=0
  # Jamais le contenu d'une clé privée dans les messages.
  printf '%s' "$output" | grep -q 'PRIVATE KEY' && ok=0
  report "$name" $ok "code $code
$output"
}

# contains <nom> <texte>... : la configuration rendue contient chaque texte.
contains() {
  name=$1
  shift
  ok=1
  missing=
  for text in "$@"; do
    grep -qF -- "$text" "$OUT" 2>/dev/null || { ok=0; missing="$missing
manque : $text"; }
  done
  # Aucune variable du gabarit laissée sans valeur.
  grep -qE '\$\{(SHOP|CONSOLE|HSTS|TLS)_[A-Z]+\}' "$OUT" 2>/dev/null && { ok=0; missing="$missing
variable non remplacée"; }
  report "$name" $ok "$missing"
}

absent() { # absent <nom> <texte>
  if grep -qF -- "$2" "$OUT" 2>/dev/null; then report "$1" 0 "présent : $2"; else report "$1" 1; fi
}

DEV=LABECO_ENVIRONMENT=development
SITES_TEST="SHOP_URL=https://boutique.labeco.test:8443 CONSOLE_URL=https://console.labeco.test:8443"

echo "--- Mode HTTP (développement)"
render "development, mode off : HTTP sur 80 et 8090" 0 "" $DEV LABECO_TLS_MODE=off
contains "  configuration HTTP rendue" "listen 80 default_server;" "listen 8090 default_server;" \
  'map $host $labeco_shop_url    { default "http://localhost:8080"; }' \
  'map $host $labeco_console_url { default "http://localhost:8090"; }' "allow all;" "include /etc/nginx/snippets/labeco-http.conf;"
absent "  aucun certificat en HTTP" "ssl_certificate"
render "test (environnement), mode off accepté" 0 "" LABECO_ENVIRONMENT=test
render "console restreinte à deux plages" 0 "" $DEV CONSOLE_ALLOW_FROM="196.200.10.0/24, 100.64.0.0/10"
contains "  une règle allow par plage" "allow 196.200.10.0/24;" "allow 100.64.0.0/10;" "deny all;"

echo "--- Production : HTTPS obligatoire"
render "production, mode off refusé" 1 "HTTPS obligatoire" LABECO_ENVIRONMENT=production LABECO_TLS_MODE=off
render "environnement absent = production, refusé" 1 "HTTPS obligatoire" LABECO_TLS_MODE=off
render "recette (autre nom) = règles de production" 1 "HTTPS obligatoire" LABECO_ENVIRONMENT=recette LABECO_TLS_MODE=off
render "production, certificats de test refusés" 1 "certificats de TEST refusés" LABECO_ENVIRONMENT=production LABECO_TLS_MODE=test $SITES_TEST
render "production, adresse en http refusée" 1 "doit être en https" LABECO_ENVIRONMENT=production LABECO_TLS_MODE=provided \
  SHOP_URL=http://boutique.exemple-non-reel.ma CONSOLE_URL=https://console.exemple-non-reel.ma
render "production, localhost refusé" 1 "pas un nom de domaine public" LABECO_ENVIRONMENT=production LABECO_TLS_MODE=provided \
  SHOP_URL=https://localhost CONSOLE_URL=https://console.exemple-non-reel.ma
render "production, domaine .test refusé" 1 "pas un nom de domaine public" LABECO_ENVIRONMENT=production LABECO_TLS_MODE=provided $SITES_TEST
render "production, adresse IP refusée" 1 "pas un nom de domaine public" LABECO_ENVIRONMENT=production LABECO_TLS_MODE=provided \
  SHOP_URL=https://203.0.113.10 CONSOLE_URL=https://console.exemple-non-reel.ma
if [ -n "$BUNDLE" ]; then
  render "production, chaîne d'une autorité non publique refusée" 1 "non reconnue par les autorités publiques" \
    LABECO_ENVIRONMENT=production LABECO_TLS_MODE=provided \
    SHOP_URL=https://boutique.exemple-non-reel.ma CONSOLE_URL=https://console.exemple-non-reel.ma
else
  SKIPPED=$((SKIPPED + 1)); echo "saut  magasin des autorités publiques introuvable"
fi
if [ "$POSIX_PERMS" -eq 1 ]; then
  # L'autorité de test tient lieu d'autorité publique : la vérification de
  # chaîne réussit, tout le reste du contrôle de production s'applique.
  render "production, chaîne reconnue, clé en 600 : accepté" 0 "" LABECO_ENVIRONMENT=production LABECO_TLS_MODE=provided \
    LABECO_CA_BUNDLE="$CA_CERT" SHOP_URL=https://boutique.exemple-non-reel.ma CONSOLE_URL=https://console.exemple-non-reel.ma
  chmod 644 "$TLS/live/boutique.exemple-non-reel.ma/privkey.pem"
  render "production, clé privée lisible par tous refusée" 1 "accessible à tous" LABECO_ENVIRONMENT=production LABECO_TLS_MODE=provided \
    LABECO_CA_BUNDLE="$CA_CERT" SHOP_URL=https://boutique.exemple-non-reel.ma CONSOLE_URL=https://console.exemple-non-reel.ma
  chmod 600 "$TLS/live/boutique.exemple-non-reel.ma/privkey.pem"
else
  SKIPPED=$((SKIPPED + 2)); echo "saut  droits POSIX indisponibles (NTFS) : clé en 600 / lisible par tous"
fi

echo "--- HTTPS local avec l'autorité de test"
render "development, mode test : HTTPS" 0 "" $DEV LABECO_TLS_MODE=test $SITES_TEST
contains "  configuration HTTPS rendue" \
  "server_name boutique.labeco.test;" "server_name console.labeco.test;" \
  "/live/boutique.labeco.test/fullchain.pem;" \
  "/live/console.labeco.test/privkey.pem;" \
  'return 301 https://boutique.labeco.test:8443$request_uri;' \
  'return 301 https://console.labeco.test:8443$request_uri;' \
  "ssl_reject_handshake on;" "return 444;" "include /etc/nginx/snippets/labeco-tls.conf;" \
  "include /etc/nginx/snippets/labeco-acme.conf;" 'map $scheme $labeco_hsts      { https ""; default ""; }' \
  'map $host $labeco_shop_url    { default "https://boutique.labeco.test:8443"; }'
absent "  pas de console en HTTP (8090) en mode HTTPS" "listen 8090"
render "SHOP_URL obligatoire en HTTPS" 1 "SHOP_URL obligatoire" $DEV LABECO_TLS_MODE=test CONSOLE_URL=https://console.labeco.test
render "adresse en http refusée en mode HTTPS" 1 "doit être en https" $DEV LABECO_TLS_MODE=test \
  SHOP_URL=http://boutique.labeco.test CONSOLE_URL=https://console.labeco.test
render "même hôte pour les deux sites refusé" 1 "deux sous-domaines distincts" $DEV LABECO_TLS_MODE=test \
  SHOP_URL=https://boutique.labeco.test CONSOLE_URL=https://boutique.labeco.test:9443
render "certificat expiré refusé" 1 "expiré" $DEV LABECO_TLS_MODE=test \
  SHOP_URL=https://expire.labeco.test CONSOLE_URL=https://console.labeco.test
render "certificat d'un autre nom refusé" 1 "ne couvre pas le nom autre.labeco.test" $DEV LABECO_TLS_MODE=test \
  SHOP_URL=https://autre.labeco.test CONSOLE_URL=https://console.labeco.test
render "clé privée d'un autre certificat refusée" 1 "ne correspond pas" $DEV LABECO_TLS_MODE=test \
  SHOP_URL=https://melange.labeco.test CONSOLE_URL=https://console.labeco.test
render "clé RSA de 1024 bits refusée" 1 "trop courte" $DEV LABECO_TLS_MODE=test \
  SHOP_URL=https://faible.labeco.test CONSOLE_URL=https://console.labeco.test
render "fichiers vides refusés" 1 "certificat PEM illisible" $DEV LABECO_TLS_MODE=test \
  SHOP_URL=https://vide.labeco.test CONSOLE_URL=https://console.labeco.test
render "certificat absent (mode test) refusé" 1 "absent ou invalide" $DEV LABECO_TLS_MODE=test \
  SHOP_URL=https://inconnu.labeco.test CONSOLE_URL=https://console.labeco.test
render "certificat absent (Let's Encrypt) : défi ACME seul" 0 "seul le défi ACME est servi" $DEV LABECO_TLS_MODE=letsencrypt \
  SHOP_URL=https://inconnu.labeco.test CONSOLE_URL=https://console.labeco.test
contains "  configuration d'attente ACME" "include /etc/nginx/snippets/labeco-acme.conf;" 'return 503 "LabEco'
absent "  rien des sites servi en attente ACME" "labeco-shop.conf"

echo "--- Valeurs injectées dans la configuration"
render "guillemet dans SHOP_URL refusé" 1 "origine attendue" $DEV SHOP_URL="https://a.labeco.test/';alert(1)//"
render "chemin dans SHOP_URL refusé" 1 "origine attendue" $DEV SHOP_URL="https://a.labeco.test/boutique"
render "saut de ligne dans CONSOLE_URL refusé" 1 "saut de ligne" $DEV CONSOLE_URL="https://a.labeco.test
include /etc/passwd"
render "directive dans CONSOLE_ALLOW_FROM refusée" 1 "ni une adresse IP" $DEV CONSOLE_ALLOW_FROM="all; include /etc/passwd"
render "« all » mêlé à des plages refusé" 1 "« all » seul" $DEV CONSOLE_ALLOW_FROM="all 10.0.0.0/8"
render "mode TLS inconnu refusé" 1 "inconnu" $DEV LABECO_TLS_MODE=https

echo "--- HSTS"
render "HSTS 300 s" 0 "" $DEV LABECO_TLS_MODE=test $SITES_TEST LABECO_HSTS_MAX_AGE=300
contains "  max-age=300 en HTTPS seulement" 'map $scheme $labeco_hsts      { https "max-age=300"; default ""; }'
render "HSTS avec sous-domaines" 0 "" $DEV LABECO_TLS_MODE=test $SITES_TEST LABECO_HSTS_MAX_AGE=31536000 LABECO_HSTS_INCLUDE_SUBDOMAINS=true
contains "  includeSubDomains" '{ https "max-age=31536000; includeSubDomains"; default ""; }'
render "HSTS sans HTTPS refusé" 1 "sans HTTPS" $DEV LABECO_TLS_MODE=off LABECO_HSTS_MAX_AGE=300
render "HSTS non numérique refusé" 1 "nombre de secondes" $DEV LABECO_TLS_MODE=test $SITES_TEST LABECO_HSTS_MAX_AGE="1; preload"

echo "--- Démarrage du conteneur (25-labeco-sites.sh)"
output=$(env -i PATH="$PATH" LABECO_SITES_LIB="$LIB" LABECO_NGINX_HOME="$NGINX_HOME" LABECO_NGINX_CONF="$OUT" \
  LABECO_ENVIRONMENT=production LABECO_TLS_MODE=off sh "$NGINX_HOME/bin/25-labeco-sites.sh" 2>&1)
code=$?
[ "$code" -eq 1 ] && printf '%s' "$output" | grep -q "nginx ne démarre pas"
report "production en HTTP : code 1, nginx ne démarre pas" $([ $? -eq 0 ] && echo 1 || echo 0) "$output"
output=$(env -i PATH="$PATH" LABECO_SITES_LIB="$LIB" LABECO_NGINX_HOME="$NGINX_HOME" LABECO_NGINX_CONF="$OUT" \
  LABECO_ENVIRONMENT=development LABECO_TLS_MODE=off sh "$NGINX_HOME/bin/25-labeco-sites.sh" 2>&1)
code=$?
report "development en HTTP : code 0" $([ "$code" -eq 0 ] && [ -s "$OUT" ] && echo 1 || echo 0) "$output"

echo "--- Surveillance : renouvellement et rechargement"
mkdir -p "$DIR/fakebin"
cat > "$DIR/fakebin/nginx" <<FAKE
#!/bin/sh
echo "nginx \$*" >> "$DIR/nginx.calls"
exit 0
FAKE
chmod +x "$DIR/fakebin/nginx"
: > "$DIR/nginx.calls"
watch_env() {
  env -i PATH="$DIR/fakebin:$PATH" LABECO_SITES_LIB="$LIB" LABECO_NGINX_HOME="$NGINX_HOME" LABECO_NGINX_CONF="$OUT"     LABECO_TLS_PATH="$TLS" LABECO_ENVIRONMENT=development LABECO_TLS_MODE=letsencrypt LABECO_TLS_WATCH_INTERVAL=5     SHOP_URL=https://boutique.labeco.test CONSOLE_URL=https://console.labeco.test "$@"
}
watch_env sh -c '. "$0"; labeco_render "$1"' "$LIB" "$OUT" 2>/dev/null
grep -q ssl_reject_handshake "$OUT"
report "configuration HTTPS initiale" $([ $? -eq 0 ] && echo 1 || echo 0)
# Lancée directement (pas par une fonction) : $! est bien la surveillance, arrêtée à la fin.
env -i PATH="$DIR/fakebin:$PATH" LABECO_SITES_LIB="$LIB" LABECO_NGINX_HOME="$NGINX_HOME" LABECO_NGINX_CONF="$OUT"   LABECO_TLS_PATH="$TLS" LABECO_ENVIRONMENT=development LABECO_TLS_MODE=letsencrypt LABECO_TLS_WATCH_INTERVAL=5   SHOP_URL=https://boutique.labeco.test CONSOLE_URL=https://console.labeco.test   sh "$NGINX_HOME/bin/labeco-tls-watch.sh" >/dev/null 2>"$DIR/watch.log" </dev/null &
WATCH_PID=$!
sleep 2
# Renouvellement : nouveau certificat valide pour la boutique.
leaf boutique.labeco.test -days 60
sleep 7
grep -q "nginx -t" "$DIR/nginx.calls" && grep -q "nginx -s reload" "$DIR/nginx.calls" && grep -q ssl_reject_handshake "$OUT"
report "certificat renouvelé : nginx -t puis rechargement" $([ $? -eq 0 ] && echo 1 || echo 0) "$(cat "$DIR/nginx.calls" "$DIR/watch.log")"
# Nouveau certificat inutilisable (expiré) : l'ancien reste servi, pas de rechargement.
reloads=$(grep -c "reload" "$DIR/nginx.calls")
cp "$TLS/live/expire.labeco.test/fullchain.pem" "$TLS/live/boutique.labeco.test/fullchain.pem"
sleep 7
[ "$(grep -c "reload" "$DIR/nginx.calls")" -eq "$reloads" ] && grep -q ssl_reject_handshake "$OUT" \
  && grep -q "l'ancien reste servi" "$DIR/watch.log"
report "certificat invalide : aucun rechargement, configuration HTTPS gardée" $([ $? -eq 0 ] && echo 1 || echo 0) "$(cat "$DIR/watch.log")"
kill "$WATCH_PID" 2>/dev/null
WATCH_PID=

echo
echo "$PASSED réussi(s), $FAILED échec(s), $SKIPPED sauté(s)"
[ "$FAILED" -eq 0 ]
