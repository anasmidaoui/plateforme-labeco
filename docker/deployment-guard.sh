#!/bin/sh
# =============================================================================
# LabEco — garde de déploiement des conteneurs d'infrastructure
#
# Pendant, pour PostgreSQL, Redis, RabbitMQ, Grafana et Mailpit (qui ne sont
# pas des services Java), de DeploymentGuard / InfrastructureSecretsGuard
# (common-security). Lancé par docker-compose.yml en conteneur ponctuel, sans
# réseau, AVANT les conteneurs qu'il protège : s'il échoue, ils ne démarrent pas.
#
#   deployment-guard.sh infra       secrets PostgreSQL, Redis, RabbitMQ, OAuth2 des services
#   deployment-guard.sh public      HTTPS : mode TLS, adresses publiques des deux sites
#   deployment-guard.sh monitoring  mot de passe Grafana, SMTP réel des alertes
#   deployment-guard.sh dev-only    Mailpit et autres outils de développement
#   (plusieurs modes à la suite : deployment-guard.sh infra public)
#
# Les secrets sont lus dans les fichiers montés (secrets Docker) désignés par
# X_FILE. Hors development et test : refuse un secret absent, passé en
# variable d'environnement en clair, dans un fichier modifiable par tous,
# connu de tous (même liste que DeploymentGuard.KNOWN_DEFAULT_SECRETS),
# « dev-only-… », de moins de 16 caractères, ou partagé par deux services.
# Ne cite jamais une valeur.
# =============================================================================
set -u

MODES="${*:-infra}"
MODE=
# Sans valeur : production, comme docker-compose.yml.
ENVIRONMENT=$(printf '%s' "${LABECO_ENVIRONMENT:-production}" | tr -d '[:space:]' | tr '[:upper:]' '[:lower:]')
MIN_LENGTH=16
KNOWN_DEFAULTS="labeco postgres password passw0rd admin administrator root guest changeme change-me secret
redis rabbitmq grafana default test 123456 12345678 123456789 azerty qwerty motdepasse mot-de-passe"
BCRYPT='^\$2[aby]?\$[0-9]{2}\$[./0-9A-Za-z]{53}$'
FAILED=0

is_development() {
  [ "$ENVIRONMENT" = "development" ] || [ "$ENVIRONMENT" = "test" ]
}

refuse() {
  echo "REFUS ($MODE, LABECO_ENVIRONMENT=$ENVIRONMENT) : $1" >&2
  FAILED=1
}

# Raison du refus d'un secret, ou rien s'il convient.
weakness() {
  value=$1
  if [ -z "$(printf '%s' "$value" | tr -d '[:space:]')" ]; then
    echo "est vide"
    return
  fi
  lower=$(printf '%s' "$value" | tr '[:upper:]' '[:lower:]')
  case "$lower" in
    dev-only-*) echo "garde sa valeur de developpement (dev-only-...)"; return ;;
  esac
  for known in $KNOWN_DEFAULTS; do
    if [ "$lower" = "$known" ]; then
      echo "vaut un mot de passe connu de tous"
      return
    fi
  done
  if [ "${#value}" -lt "$MIN_LENGTH" ]; then
    echo "fait moins de $MIN_LENGTH caracteres"
  fi
}

# Variable d'environnement par son nom (noms fixes de ce script, jamais une saisie).
variable() {
  eval "printf '%s' \"\${$1:-}\""
}

# Fichier secret désigné par <NOM>_FILE, vérifié ; son chemin dans SECRET_PATH, vide s'il est
# inutilisable. Pas de « $(…) » ici : refuse() doit marquer l'échec dans CE shell.
resolve_secret_file() { # resolve_secret_file <NOM>
  name=$1
  SECRET_PATH=""
  file=$(variable "${name}_FILE")
  if [ -z "$file" ]; then
    if [ -n "$(variable "$name")" ]; then
      refuse "$name passe en variable d'environnement en clair : montez-le en fichier (secret Docker, ${name}_FILE)"
    else
      refuse "${name}_FILE n'est pas defini : secret non monte"
    fi
    return
  fi
  if [ -n "$(variable "$name")" ]; then
    refuse "$name est aussi defini en variable d'environnement en clair : retirez-le, ${name}_FILE suffit"
  fi
  if [ ! -f "$file" ] || [ ! -r "$file" ]; then
    refuse "${name}_FILE : fichier introuvable ou illisible ($file)"
    return
  fi
  # Droits de l'hôte, conservés par le montage : jamais modifiable par n'importe qui.
  mode=$(stat -c '%a' "$file" 2>/dev/null || echo "")
  case "$mode" in
    *[2367]) refuse "${name}_FILE : fichier modifiable par tous (droits $mode) ; chmod 644 et dossier en 700" ;;
  esac
  SECRET_PATH=$file
}

require_secret() { # require_secret <NOM> : fichier monté, et valeur forte
  resolve_secret_file "$1"
  [ -n "$SECRET_PATH" ] || return
  reason=$(weakness "$(cat "$SECRET_PATH")")
  [ -n "$reason" ] && refuse "$1 $reason"
}

require_hashes() { # require_hashes <NOM> : un ou deux hachages bcrypt (deux pendant une rotation)
  resolve_secret_file "$1"
  [ -n "$SECRET_PATH" ] || return
  lines=$(tr -d '\r' < "$SECRET_PATH" | grep -c '[^[:space:]]')
  if [ "$lines" -lt 1 ] || [ "$lines" -gt 2 ]; then
    refuse "$1 : un hachage bcrypt attendu (deux pendant une rotation), $lines trouve(s)"
    return
  fi
  if tr -d '\r' < "$SECRET_PATH" | grep '[^[:space:]]' | tr -d '[:blank:]' | grep -Eqv "$BCRYPT"; then
    refuse "$1 : hachage bcrypt attendu (\$2a\$, \$2b\$ ou \$2y\$), jamais le secret lui-meme"
  fi
}

require_distinct() { # require_distinct <NOM1> <NOM2> : chaque service a son propre secret
  first=$(variable "${1}_FILE")
  second=$(variable "${2}_FILE")
  if [ -r "$first" ] && [ -r "$second" ] && [ "$(cat "$first")" = "$(cat "$second")" ]; then
    refuse "$1 et $2 sont identiques : chaque service doit avoir son propre secret"
  fi
}

require_user() { # require_user <variable> <valeur>
  lower=$(printf '%s' "$2" | tr -d '[:space:]' | tr '[:upper:]' '[:lower:]')
  if [ -z "$lower" ]; then
    refuse "$1 est vide"
  elif [ "$lower" = "guest" ]; then
    refuse "$1 garde l'identifiant par defaut de l'image"
  fi
}

# RabbitMQ seul lit encore ses identifiants en variables (voir docker-compose.yml).
require_variable_secret() { # require_variable_secret <variable> <valeur>
  reason=$(weakness "$2")
  [ -n "$reason" ] && refuse "$1 $reason"
}

require_real_smtp() { # require_real_smtp <variable> <hote>
  host=$(printf '%s' "$2" | tr -d '[:space:]' | tr '[:upper:]' '[:lower:]')
  case "$host" in
    ""|mailpit|localhost|127.0.0.1|::1|"[::1]"|0.0.0.0)
      refuse "$1 designe un serveur de developpement (Mailpit, localhost) : les e-mails n'arriveraient a personne" ;;
  esac
}

# require_public_url <variable> <valeur> : https://<nom de domaine public>[:port], sans chemin.
# Hors development et test, HTTP n'est jamais servi (nginx refuse aussi de démarrer).
require_public_url() {
  value=${2%/}
  if ! printf '%s' "$value" | grep -Eq '^https://[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?(:[0-9]{1,5})?$'; then
    refuse "$1 doit etre une adresse https:// sans chemin (ex. https://boutique.exemple.ma)"
    return
  fi
  host=$(printf '%s' "$value" | sed -E 's#^https://##; s#:[0-9]+$##' | tr '[:upper:]' '[:lower:]')
  case "$host" in
    localhost|*.localhost|*.test|*.example|*.invalid|*.local|*.internal|*.lan|*.home.arpa|\
    example.com|*.example.com|example.org|*.example.org|example.net|*.example.net|*[!a-z0-9.-]*)
      refuse "$1 : $host n'est pas un nom de domaine public" ;;
    *.*)
      printf '%s' "$host" | grep -Eq '^[0-9.]+$' && refuse "$1 : une adresse IP au lieu d'un nom de domaine" ;;
    *)
      refuse "$1 : $host n'est pas un nom de domaine public" ;;
  esac
  PUBLIC_HOSTS="${PUBLIC_HOSTS:-} $host"
}

for MODE in $MODES; do
case "$MODE" in
  infra)
    if ! is_development; then
      require_secret POSTGRES_PASSWORD
      require_secret REDIS_PASSWORD
      require_secret CATALOG_SERVICE_SECRET
      require_secret ORDER_SERVICE_SECRET
      require_distinct CATALOG_SERVICE_SECRET ORDER_SERVICE_SECRET
      require_hashes CATALOG_SERVICE_SECRET_HASH
      require_hashes ORDER_SERVICE_SECRET_HASH
      require_user RABBITMQ_USER "${RABBITMQ_USER:-}"
      require_variable_secret RABBITMQ_PASSWORD "${RABBITMQ_PASSWORD:-}"
    fi
    ;;
  public)
    if ! is_development; then
      tls_mode=$(printf '%s' "${LABECO_TLS_MODE:-}" | tr -d '[:space:]' | tr '[:upper:]' '[:lower:]')
      case "$tls_mode" in
        letsencrypt|provided) ;;
        *) refuse "LABECO_TLS_MODE=${tls_mode:-(vide)} : HTTPS obligatoire, letsencrypt ou provided (docker/tls/README.md)" ;;
      esac
      PUBLIC_HOSTS=
      require_public_url SHOP_URL "${SHOP_URL:-}"
      require_public_url CONSOLE_URL "${CONSOLE_URL:-}"
      set -- $PUBLIC_HOSTS
      [ "$#" -eq 2 ] && [ "$1" = "$2" ] && refuse "SHOP_URL et CONSOLE_URL sur le meme hote : deux sous-domaines distincts attendus"
    fi
    ;;
  monitoring)
    if ! is_development; then
      require_secret GRAFANA_ADMIN_PASSWORD
      require_real_smtp "MAIL_HOST (alertes Grafana)" "${MAIL_HOST:-}"
    fi
    ;;
  dev-only)
    if ! is_development; then
      refuse "outil reserve au developpement et au test (Mailpit, ports de docker-compose.dev.yml)"
    fi
    ;;
  *)
    echo "Mode inconnu : $MODE (infra, public, monitoring ou dev-only)" >&2
    exit 2
    ;;
esac
done
MODE=$MODES

if [ "$FAILED" -ne 0 ]; then
  echo "Demarrage refuse. Corrigez les secrets (docker/secrets/README.md) ou le HTTPS (docker/tls/README.md) puis relancez docker compose." >&2
  exit 1
fi
echo "Garde de deploiement ($MODE, LABECO_ENVIRONMENT=$ENVIRONMENT) : OK"
