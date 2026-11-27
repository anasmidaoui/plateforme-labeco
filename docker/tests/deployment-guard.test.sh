#!/bin/sh
# =============================================================================
# Tests de docker/deployment-guard.sh, sans Docker :
#   sh docker/tests/deployment-guard.test.sh
# Chaque cas lance le garde dans un environnement propre (env -i), avec des
# fichiers secrets de test dans un dossier temporaire, et vérifie son code de
# sortie, ses messages, et qu'aucune valeur secrète n'apparaît dans sa sortie.
# Valeurs FICTIVES, propres à ce test.
# =============================================================================
set -u
GUARD="$(cd "$(dirname "$0")/.." && pwd)/deployment-guard.sh"
DIR=$(mktemp -d)
trap 'rm -rf "$DIR"' EXIT
PASSED=0
FAILED=0
SKIPPED=0

secret() { # secret <fichier> <valeur> : écrit un fichier secret de test, sans fin de ligne
  printf '%s' "$2" > "$DIR/$1"
  chmod 644 "$DIR/$1" 2>/dev/null
}

# Hachages bcrypt au bon FORMAT (60 caractères), fictifs.
HASH_A='$2a$12$abcdefghijklmnopqrstuuABCDEFGHIJKLMNOPQRSTUVWXYZ01234'  # gitleaks:allow
HASH_B='$2y$12$ZYXWVUTSRQPONMLKJIHGFeabcdefghijklmnopqrstuvwxyz98765'  # gitleaks:allow
secret pg      "pg-9f2c4e71b8a05d36c1e4f7a2"           # gitleaks:allow
secret redis   "redis-4b1d9e07c3a2f856e9d0b7c1"        # gitleaks:allow
secret catalog "catalog-c0ffee12d4e5f6a7b8c9d0e1"      # gitleaks:allow
secret order   "order-71e0a9b8c7d6e5f4a3b2c1d0"        # gitleaks:allow
secret grafana "grafana-5a6b7c8d9e0f1a2b3c4d5e6f"      # gitleaks:allow
secret hash_catalog "$HASH_A"
secret hash_order   "$HASH_B"
secret hash_two     "$HASH_A
$HASH_B"
secret hash_three   "$HASH_A
$HASH_B
$HASH_A"
secret hash_plain   "secret-en-clair-pas-un-hachage"   # gitleaks:allow
secret empty        ""
secret weak_labeco  "labeco"
secret weak_dev     "dev-only-redis-password"
secret short        "a1b2c3d4e5f6a7b"
HIDDEN="pg-9f2c4e71b8a05d36c1e4f7a2 redis-4b1d9e07c3a2f856e9d0b7c1 catalog-c0ffee12d4e5f6a7b8c9d0e1
order-71e0a9b8c7d6e5f4a3b2c1d0 grafana-5a6b7c8d9e0f1a2b3c4d5e6f secret-en-clair-pas-un-hachage a1b2c3d4e5f6a7b"

# check <nom> <code attendu> <texte attendu ou ""> <mode> VAR=valeur...
check() {
  name=$1 expected=$2 needle=$3 mode=$4
  shift 4
  output=$(env -i PATH="$PATH" "$@" sh "$GUARD" "$mode" 2>&1)
  code=$?
  ok=1
  [ "$code" -eq "$expected" ] || ok=0
  if [ -n "$needle" ]; then
    printf '%s' "$output" | grep -qF -- "$needle" || ok=0
  fi
  for value in $HIDDEN; do
    if printf '%s' "$output" | grep -qF -- "$value"; then
      ok=0
      echo "    fuite d'une valeur secrete dans la sortie"
    fi
  done
  if [ "$ok" -eq 1 ]; then
    PASSED=$((PASSED + 1))
    echo "ok    $name"
  else
    FAILED=$((FAILED + 1))
    echo "ECHEC $name (code $code, attendu $expected)"
    printf '%s\n' "$output" | sed 's/^/    /'
  fi
}

P=LABECO_ENVIRONMENT=production
PG="POSTGRES_PASSWORD_FILE=$DIR/pg"
REDIS="REDIS_PASSWORD_FILE=$DIR/redis"
CAT="CATALOG_SERVICE_SECRET_FILE=$DIR/catalog"
ORD="ORDER_SERVICE_SECRET_FILE=$DIR/order"
HCAT="CATALOG_SERVICE_SECRET_HASH_FILE=$DIR/hash_catalog"
HORD="ORDER_SERVICE_SECRET_HASH_FILE=$DIR/hash_order"
RMQ="RABBITMQ_USER=labeco-broker"
RMQP="RABBITMQ_PASSWORD=rabbit-0a1b2c3d4e5f6a7b8c9d"  # gitleaks:allow

# --- infra -------------------------------------------------------------------
check "development : rien n'est exige" 0 "OK" infra LABECO_ENVIRONMENT=development POSTGRES_PASSWORD=labeco
check "test : rien n'est exige" 0 "OK" infra LABECO_ENVIRONMENT=test
check "production : tous les secrets en fichiers, forts et distincts" 0 "OK" infra \
  $P "$PG" "$REDIS" "$CAT" "$ORD" "$HCAT" "$HORD" $RMQ $RMQP
check "production : secret PostgreSQL en variable en clair refuse" 1 "POSTGRES_PASSWORD passe en variable d'environnement en clair" infra \
  $P POSTGRES_PASSWORD=pg-9f2c4e71b8a05d36c1e4f7a2 "$REDIS" "$CAT" "$ORD" "$HCAT" "$HORD" $RMQ $RMQP  # gitleaks:allow
check "production : fichier ET variable en clair refuses" 1 "POSTGRES_PASSWORD est aussi defini en variable" infra \
  $P "$PG" POSTGRES_PASSWORD=pg-9f2c4e71b8a05d36c1e4f7a2 "$REDIS" "$CAT" "$ORD" "$HCAT" "$HORD" $RMQ $RMQP  # gitleaks:allow
check "production : secret non monte refuse" 1 "REDIS_PASSWORD_FILE n'est pas defini" infra \
  $P "$PG" "$CAT" "$ORD" "$HCAT" "$HORD" $RMQ $RMQP
check "production : fichier introuvable refuse" 1 "POSTGRES_PASSWORD_FILE : fichier introuvable" infra \
  $P "POSTGRES_PASSWORD_FILE=$DIR/absent" "$REDIS" "$CAT" "$ORD" "$HCAT" "$HORD" $RMQ $RMQP
check "production : mot de passe PostgreSQL connu de tous refuse" 1 "POSTGRES_PASSWORD vaut un mot de passe connu de tous" infra \
  $P "POSTGRES_PASSWORD_FILE=$DIR/weak_labeco" "$REDIS" "$CAT" "$ORD" "$HCAT" "$HORD" $RMQ $RMQP
check "production : Redis de developpement refuse" 1 "REDIS_PASSWORD garde sa valeur de developpement" infra \
  $P "$PG" "REDIS_PASSWORD_FILE=$DIR/weak_dev" "$CAT" "$ORD" "$HCAT" "$HORD" $RMQ $RMQP
check "production : 15 caracteres refuses" 1 "REDIS_PASSWORD fait moins de 16 caracteres" infra \
  $P "$PG" "REDIS_PASSWORD_FILE=$DIR/short" "$CAT" "$ORD" "$HCAT" "$HORD" $RMQ $RMQP
check "production : meme secret pour catalog et order refuse" 1 "CATALOG_SERVICE_SECRET et ORDER_SERVICE_SECRET sont identiques" infra \
  $P "$PG" "$REDIS" "$CAT" "ORDER_SERVICE_SECRET_FILE=$DIR/catalog" "$HCAT" "$HORD" $RMQ $RMQP
check "production : secret en clair a la place du hachage refuse" 1 "CATALOG_SERVICE_SECRET_HASH : hachage bcrypt attendu" infra \
  $P "$PG" "$REDIS" "$CAT" "$ORD" "CATALOG_SERVICE_SECRET_HASH_FILE=$DIR/hash_plain" "$HORD" $RMQ $RMQP
check "production : deux hachages (rotation) acceptes" 0 "OK" infra \
  $P "$PG" "$REDIS" "$CAT" "$ORD" "CATALOG_SERVICE_SECRET_HASH_FILE=$DIR/hash_two" "$HORD" $RMQ $RMQP
check "production : trois hachages refuses" 1 "3 trouve(s)" infra \
  $P "$PG" "$REDIS" "$CAT" "$ORD" "CATALOG_SERVICE_SECRET_HASH_FILE=$DIR/hash_three" "$HORD" $RMQ $RMQP
check "production : hachage vide refuse" 1 "ORDER_SERVICE_SECRET_HASH : un hachage bcrypt attendu" infra \
  $P "$PG" "$REDIS" "$CAT" "$ORD" "$HCAT" "ORDER_SERVICE_SECRET_HASH_FILE=$DIR/empty" $RMQ $RMQP
check "production : RabbitMQ guest refuse" 1 "RABBITMQ_USER garde l'identifiant par defaut" infra \
  $P "$PG" "$REDIS" "$CAT" "$ORD" "$HCAT" "$HORD" RABBITMQ_USER=guest $RMQP
check "production : mot de passe RabbitMQ par defaut refuse" 1 "RABBITMQ_PASSWORD vaut un mot de passe connu de tous" infra \
  $P "$PG" "$REDIS" "$CAT" "$ORD" "$HCAT" "$HORD" $RMQ RABBITMQ_PASSWORD=labeco
check "sans LABECO_ENVIRONMENT : production, comme docker-compose.yml" 1 "LABECO_ENVIRONMENT=production" infra \
  "POSTGRES_PASSWORD_FILE=$DIR/weak_labeco"
check "recette : refusee comme la production" 1 "LABECO_ENVIRONMENT=recette" infra \
  LABECO_ENVIRONMENT=recette "POSTGRES_PASSWORD_FILE=$DIR/weak_labeco"

# Fichier modifiable par tous : seulement là où chmod a un effet (pas sur NTFS).
cp "$DIR/pg" "$DIR/pg_open" && chmod 666 "$DIR/pg_open" 2>/dev/null
if [ "$(stat -c '%a' "$DIR/pg_open" 2>/dev/null)" = "666" ]; then
  check "production : fichier secret modifiable par tous refuse" 1 "modifiable par tous" infra \
    $P "POSTGRES_PASSWORD_FILE=$DIR/pg_open" "$REDIS" "$CAT" "$ORD" "$HCAT" "$HORD" $RMQ $RMQP
else
  SKIPPED=$((SKIPPED + 1))
  echo "saute production : fichier modifiable par tous (droits POSIX sans effet sur ce systeme de fichiers)"
fi

# --- monitoring --------------------------------------------------------------
check "monitoring development : admin tolere" 0 "OK" monitoring LABECO_ENVIRONMENT=development
check "monitoring production : Grafana admin refuse" 1 "GRAFANA_ADMIN_PASSWORD vaut un mot de passe connu de tous" monitoring \
  $P "GRAFANA_ADMIN_PASSWORD_FILE=$DIR/weak_labeco" MAIL_HOST=smtp.example.ma
check "monitoring production : mot de passe Grafana en clair refuse" 1 "GRAFANA_ADMIN_PASSWORD passe en variable" monitoring \
  $P GRAFANA_ADMIN_PASSWORD=grafana-5a6b7c8d9e0f1a2b3c4d5e6f MAIL_HOST=smtp.example.ma  # gitleaks:allow
check "monitoring production : alertes vers Mailpit refusees" 1 "designe un serveur de developpement" monitoring \
  $P "GRAFANA_ADMIN_PASSWORD_FILE=$DIR/grafana" MAIL_HOST=mailpit
check "monitoring production : configuration sure acceptee" 0 "OK" monitoring \
  $P "GRAFANA_ADMIN_PASSWORD_FILE=$DIR/grafana" MAIL_HOST=smtp.example.ma

# --- dev-only ----------------------------------------------------------------
check "dev-only development : Mailpit autorise" 0 "OK" dev-only LABECO_ENVIRONMENT=development
check "dev-only test : Mailpit autorise" 0 "OK" dev-only LABECO_ENVIRONMENT=test
check "dev-only production : Mailpit refuse" 1 "reserve au developpement" dev-only $P
check "dev-only sans LABECO_ENVIRONMENT : refuse" 1 "reserve au developpement" dev-only

# --- public : HTTPS ----------------------------------------------------------
# Noms fictifs (exemple-non-reel.ma) : seule la forme de l'adresse est contrôlée.
SITES="SHOP_URL=https://boutique.exemple-non-reel.ma CONSOLE_URL=https://console.exemple-non-reel.ma"
check "public development : HTTP local tolere" 0 "OK" public LABECO_ENVIRONMENT=development \
  LABECO_TLS_MODE=off SHOP_URL=http://localhost:8080 CONSOLE_URL=http://localhost:8090
check "public production : Let's Encrypt, deux sous-domaines https" 0 "OK" public $P LABECO_TLS_MODE=letsencrypt $SITES
check "public production : certificats deposes acceptes" 0 "OK" public $P LABECO_TLS_MODE=provided $SITES
check "public production : HTTP refuse" 1 "HTTPS obligatoire" public $P LABECO_TLS_MODE=off $SITES
check "public production : certificats de test refuses" 1 "HTTPS obligatoire" public $P LABECO_TLS_MODE=test $SITES
check "public production : mode absent refuse" 1 "LABECO_TLS_MODE=(vide)" public $P $SITES
check "public production : adresse http refusee" 1 "SHOP_URL doit etre une adresse https://" public $P \
  LABECO_TLS_MODE=letsencrypt SHOP_URL=http://boutique.exemple-non-reel.ma CONSOLE_URL=https://console.exemple-non-reel.ma
check "public production : localhost refuse" 1 "localhost n'est pas un nom de domaine public" public $P \
  LABECO_TLS_MODE=letsencrypt SHOP_URL=https://localhost:8443 CONSOLE_URL=https://console.exemple-non-reel.ma
check "public production : domaine .test refuse" 1 "n'est pas un nom de domaine public" public $P \
  LABECO_TLS_MODE=letsencrypt SHOP_URL=https://boutique.labeco.test CONSOLE_URL=https://console.exemple-non-reel.ma
check "public production : adresse IP refusee" 1 "une adresse IP" public $P \
  LABECO_TLS_MODE=letsencrypt SHOP_URL=https://203.0.113.10 CONSOLE_URL=https://console.exemple-non-reel.ma
check "public production : chemin dans l'adresse refuse" 1 "sans chemin" public $P \
  LABECO_TLS_MODE=letsencrypt SHOP_URL=https://boutique.exemple-non-reel.ma/shop CONSOLE_URL=https://console.exemple-non-reel.ma
check "public production : meme hote pour les deux sites refuse" 1 "deux sous-domaines distincts" public $P \
  LABECO_TLS_MODE=letsencrypt SHOP_URL=https://boutique.exemple-non-reel.ma CONSOLE_URL=https://boutique.exemple-non-reel.ma:8443
check "public production : adresses absentes refusees" 1 "CONSOLE_URL doit etre une adresse https://" public $P LABECO_TLS_MODE=letsencrypt
check "infra et public a la suite : les deux controles" 1 "HTTPS obligatoire" "infra public" $P LABECO_TLS_MODE=off $SITES \
  "POSTGRES_PASSWORD_FILE=$DIR/pg" "REDIS_PASSWORD_FILE=$DIR/redis" "CATALOG_SERVICE_SECRET_FILE=$DIR/catalog" \
  "ORDER_SERVICE_SECRET_FILE=$DIR/order" "CATALOG_SERVICE_SECRET_HASH_FILE=$DIR/hash_catalog" \
  "ORDER_SERVICE_SECRET_HASH_FILE=$DIR/hash_order" RABBITMQ_USER=controle RABBITMQ_PASSWORD=rabbit-0f1e2d3c4b5a69788796  # gitleaks:allow

check "mode inconnu" 2 "Mode inconnu" autre LABECO_ENVIRONMENT=development

echo
echo "$PASSED reussi(s), $FAILED echec(s), $SKIPPED saute(s)"
[ "$FAILED" -eq 0 ]
