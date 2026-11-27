# shellcheck shell=sh
# =============================================================================
# LabEco — configuration des deux sites, contrôlée puis rendue avant nginx
#
# Bibliothèque chargée (« . ») par :
#   25-labeco-sites.sh     au démarrage du conteneur (docker-entrypoint.d) ;
#   labeco-tls-watch.sh    surveillance des certificats (rechargement, expiration).
#
# LABECO_TLS_MODE :
#   off          HTTP seul (boutique :80, console :8090) — development et test ;
#   test         HTTPS, certificats d'une autorité de TEST locale
#                (docker/tls/generate-test-certs.sh) — development et test ;
#   letsencrypt  HTTPS, certificats Let's Encrypt obtenus et renouvelés par le
#                service certbot ; sans certificat valide, seul le défi ACME est
#                servi (sites-acme) jusqu'à leur obtention ;
#   provided     HTTPS, certificats déposés par l'exploitant (autre autorité).
#
# Hors development et test (LABECO_ENVIRONMENT, production par défaut), seuls
# letsencrypt et provided sont acceptés, avec des adresses https publiques et
# des certificats dont la chaîne est vérifiée par les autorités publiques :
# un certificat de test ou auto-signé y est refusé, nginx ne démarre pas.
#
# Certificats : $LABECO_TLS_PATH/live/<hôte>/fullchain.pem et privkey.pem
# (disposition de certbot), un certificat par sous-domaine.
# Aucune valeur secrète n'est jamais affichée.
# =============================================================================

LABECO_NGINX_HOME=${LABECO_NGINX_HOME:-/etc/nginx/labeco}
LABECO_TLS_PATH=${LABECO_TLS_PATH:-/etc/labeco/tls}
LABECO_CA_BUNDLE=${LABECO_CA_BUNDLE:-/etc/ssl/certs/ca-certificates.crt}

LABECO_NL='
'

labeco_log() { printf 'labeco-tls: %s\n' "$*" >&2; }
labeco_refuse() { printf 'labeco-tls: REFUS : %s\n' "$*" >&2; LABECO_REFUSED=1; }
labeco_lower() { printf '%s' "$1" | tr 'A-Z' 'a-z'; }

labeco_environment() {
  labeco_lower "$(printf '%s' "${LABECO_ENVIRONMENT:-production}" | tr -d ' \t')"
}

# Vrai hors development et test : production, recette, faute de frappe…
# (même règle que DeploymentGuard côté Spring).
labeco_strict() {
  case "$(labeco_environment)" in
    development|test) return 1 ;;
    *) return 0 ;;
  esac
}

# Nom pour lequel une autorité publique ne délivre pas de certificat :
# localhost, domaines réservés (RFC 2606, 6761, 6762), adresse IP, nom sans point.
labeco_reserved_host() {
  case "$1" in
    localhost|*.localhost|*.test|*.example|*.invalid|*.local|*.internal|*.lan|*.home.arpa) return 0 ;;
    example.com|*.example.com|example.org|*.example.org|example.net|*.example.net) return 0 ;;
    *.*) ;;
    *) return 0 ;;
  esac
  printf '%s' "$1" | grep -Eq '^[0-9.]+$' && return 0
  return 1
}

# labeco_parse_url NOM VALEUR : URL_SCHEME, URL_HOST, URL_ORIGIN (sans / final).
# Origine seule (schéma, hôte, port) : ni chemin, ni guillemet, ni espace —
# la valeur est écrite dans la configuration de nginx et dans /env.js.
labeco_parse_url() {
  _name=$1
  _value=${2%/}
  case "$_value" in
    *"$LABECO_NL"*) labeco_refuse "$_name contient un saut de ligne"; return 1 ;;
  esac
  if ! printf '%s' "$_value" | grep -Eq '^[Hh][Tt][Tt][Pp][Ss]?://[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?(:[0-9]{1,5})?$'; then
    labeco_refuse "$_name « $_value » : origine attendue, ex. https://boutique.exemple.ma (sans chemin)"
    return 1
  fi
  _rest=${_value#*://}
  URL_SCHEME=$(labeco_lower "${_value%%://*}")
  URL_HOST=$(labeco_lower "${_rest%%:*}")
  URL_ORIGIN="$URL_SCHEME://$(labeco_lower "$_rest")"
  return 0
}

# CONSOLE_ALLOW_FROM : « all », ou des adresses et plages séparées par des
# espaces ou des virgules (ex. 196.200.10.0/24, 100.64.0.0/10 pour Tailscale).
labeco_console_access() {
  _list=$(printf '%s' "${CONSOLE_ALLOW_FROM:-all}" | tr ',' ' ')
  CONSOLE_ACCESS=
  for _entry in $_list; do
    if [ "$_entry" = all ]; then
      CONSOLE_ACCESS="allow all;"
      [ "$(printf '%s' "$_list" | wc -w)" -eq 1 ] || { labeco_refuse "CONSOLE_ALLOW_FROM : « all » seul, ou une liste d'adresses"; return 1; }
      continue
    fi
    if ! printf '%s' "$_entry" | grep -Eq '^([0-9]{1,3}(\.[0-9]{1,3}){3}|[0-9A-Fa-f:]*:[0-9A-Fa-f:]*)(/[0-9]{1,3})?$'; then
      labeco_refuse "CONSOLE_ALLOW_FROM : « $_entry » n'est ni une adresse IP ni une plage"
      return 1
    fi
    CONSOLE_ACCESS="${CONSOLE_ACCESS:+$CONSOLE_ACCESS$LABECO_NL    }allow $_entry;"
  done
  if [ -z "$CONSOLE_ACCESS" ]; then
    labeco_refuse "CONSOLE_ALLOW_FROM vide : « all » ou des adresses"
    return 1
  fi
  if [ "$CONSOLE_ACCESS" = "allow all;" ] && labeco_strict; then
    labeco_log "ATTENTION : console ouverte à toute adresse (CONSOLE_ALLOW_FROM=all) ; la restreindre aux bureaux ou au VPN."
  fi
  return 0
}

# HSTS : LABECO_HSTS_MAX_AGE (secondes, 0 = désactivé), seulement après
# validation du HTTPS (docker/tls/README.md). LABECO_HSTS_INCLUDE_SUBDOMAINS=true
# l'étend aux sous-domaines de chaque site.
labeco_hsts() {
  _age=${LABECO_HSTS_MAX_AGE:-0}
  HSTS_VALUE=
  if ! printf '%s' "$_age" | grep -Eq '^[0-9]{1,9}$'; then
    labeco_refuse "LABECO_HSTS_MAX_AGE « $_age » : nombre de secondes attendu (0 = désactivé)"
    return 1
  fi
  [ "$_age" -gt 0 ] || return 0
  if [ "$TLS_MODE" = off ]; then
    labeco_refuse "LABECO_HSTS_MAX_AGE sans HTTPS (LABECO_TLS_MODE=off)"
    return 1
  fi
  for _host in "$SHOP_HOST" "$CONSOLE_HOST"; do
    case "$_host" in
      localhost|*.localhost) labeco_refuse "HSTS refusé sur $_host : il s'imposerait à tous les sites locaux du navigateur"; return 1 ;;
    esac
  done
  HSTS_VALUE="max-age=$_age"
  case "$(labeco_lower "${LABECO_HSTS_INCLUDE_SUBDOMAINS:-false}")" in
    true|1|yes|oui) HSTS_VALUE="$HSTS_VALUE; includeSubDomains" ;;
  esac
  return 0
}

# Contrôle de la configuration (variables d'environnement), sans les certificats.
labeco_check_config() {
  LABECO_REFUSED=0
  ENVIRONMENT=$(labeco_environment)
  TLS_MODE=$(labeco_lower "${LABECO_TLS_MODE:-off}")
  case "$TLS_MODE" in
    off|test|letsencrypt|provided) ;;
    *) labeco_refuse "LABECO_TLS_MODE « $TLS_MODE » inconnu : off, test, letsencrypt ou provided"; return 1 ;;
  esac
  if labeco_strict; then
    case "$TLS_MODE" in
      off) labeco_refuse "HTTPS obligatoire hors development et test (LABECO_ENVIRONMENT=$ENVIRONMENT) : LABECO_TLS_MODE=letsencrypt ou provided" ;;
      test) labeco_refuse "certificats de TEST refusés hors development et test (LABECO_ENVIRONMENT=$ENVIRONMENT)" ;;
    esac
  fi

  if [ "$TLS_MODE" = off ]; then
    _shop=${SHOP_URL:-http://localhost:8080}
    _console=${CONSOLE_URL:-http://localhost:8090}
  else
    _shop=${SHOP_URL:-}
    _console=${CONSOLE_URL:-}
    [ -n "$_shop" ] || labeco_refuse "SHOP_URL obligatoire en HTTPS (ex. https://boutique.exemple.ma)"
    [ -n "$_console" ] || labeco_refuse "CONSOLE_URL obligatoire en HTTPS (ex. https://console.exemple.ma)"
    [ "$LABECO_REFUSED" -eq 0 ] || return 1
  fi
  labeco_parse_url SHOP_URL "$_shop" || return 1
  SHOP_SCHEME=$URL_SCHEME SHOP_HOST=$URL_HOST SHOP_ORIGIN=$URL_ORIGIN
  labeco_parse_url CONSOLE_URL "$_console" || return 1
  CONSOLE_SCHEME=$URL_SCHEME CONSOLE_HOST=$URL_HOST CONSOLE_ORIGIN=$URL_ORIGIN

  if [ "$TLS_MODE" != off ] || labeco_strict; then
    [ "$SHOP_SCHEME" = https ] || labeco_refuse "SHOP_URL doit être en https:// ($SHOP_ORIGIN)"
    [ "$CONSOLE_SCHEME" = https ] || labeco_refuse "CONSOLE_URL doit être en https:// ($CONSOLE_ORIGIN)"
  fi
  if [ "$TLS_MODE" != off ] && [ "$SHOP_HOST" = "$CONSOLE_HOST" ]; then
    labeco_refuse "boutique et console sur le même hôte ($SHOP_HOST) : deux sous-domaines distincts attendus (deux origines)"
  fi
  if labeco_strict; then
    for _host in "$SHOP_HOST" "$CONSOLE_HOST"; do
      labeco_reserved_host "$_host" && labeco_refuse "$_host n'est pas un nom de domaine public (LABECO_ENVIRONMENT=$ENVIRONMENT)"
    done
  fi
  labeco_console_access || return 1
  labeco_hsts || return 1
  [ "$LABECO_REFUSED" -eq 0 ]
}

labeco_not_after() {
  openssl x509 -in "$1" -noout -enddate 2>/dev/null | sed 's/^notAfter=//'
}

# Chaîne vérifiée par les autorités publiques (magasin du système) : refuse un
# certificat de test, auto-signé, de l'environnement « staging » de Let's
# Encrypt, ou une chaîne incomplète (intermédiaire manquant dans fullchain.pem).
labeco_verify_chain() {
  _vc_cert=$1 _vc_host=$2
  if [ ! -r "$LABECO_CA_BUNDLE" ]; then
    labeco_refuse "magasin des autorités absent ($LABECO_CA_BUNDLE) : chaîne de $_vc_host invérifiable"
    return 1
  fi
  _tmp=$(mktemp -d 2>/dev/null) || { labeco_refuse "dossier temporaire impossible"; return 1; }
  awk -v dir="$_tmp" '/-----BEGIN CERTIFICATE-----/ { n++ }
       n == 1 { print > (dir "/leaf.pem") }
       n > 1  { print > (dir "/chain.pem") }' "$_vc_cert"
  if [ -s "$_tmp/chain.pem" ]; then
    _out=$(openssl verify -purpose sslserver -verify_hostname "$_vc_host" -CAfile "$LABECO_CA_BUNDLE" \
      -untrusted "$_tmp/chain.pem" "$_tmp/leaf.pem" 2>&1)
  else
    _out=$(openssl verify -purpose sslserver -verify_hostname "$_vc_host" -CAfile "$LABECO_CA_BUNDLE" \
      "$_tmp/leaf.pem" 2>&1)
  fi
  _status=$?
  rm -rf "$_tmp"
  if [ $_status -ne 0 ] || ! printf '%s' "$_out" | grep -q ': OK$'; then
    labeco_refuse "chaîne du certificat de $_vc_host non reconnue par les autorités publiques : $(printf '%s' "$_out" | grep -m1 -E 'error|unable' | sed 's/^.*: //')"
    return 1
  fi
  return 0
}

# labeco_check_certificate HÔTE : 0 si le certificat est utilisable.
# Sinon CERT_PROBLEM = « absent » (aucun fichier) ou « invalide ».
labeco_check_certificate() {
  _host=$1
  _dir="$LABECO_TLS_PATH/live/$_host"
  _cert="$_dir/fullchain.pem"
  _key="$_dir/privkey.pem"
  CERT_PROBLEM=
  if [ ! -e "$_cert" ] && [ ! -e "$_key" ]; then
    CERT_PROBLEM=absent
    labeco_log "certificat de $_host absent ($_dir)"
    return 1
  fi
  CERT_PROBLEM=invalide
  _bad=0
  [ -r "$_cert" ] || { labeco_refuse "$_cert absent ou illisible"; _bad=1; }
  [ -r "$_key" ] || { labeco_refuse "$_key absente ou illisible"; _bad=1; }
  [ $_bad -eq 0 ] || return 1
  if ! openssl x509 -in "$_cert" -noout 2>/dev/null; then
    labeco_refuse "$_cert : certificat PEM illisible"
    return 1
  fi
  if ! openssl x509 -in "$_cert" -noout -checkend 0 >/dev/null 2>&1; then
    labeco_refuse "certificat de $_host expiré (fin de validité : $(labeco_not_after "$_cert"))"
    _bad=1
  fi
  if ! openssl x509 -in "$_cert" -noout -checkhost "$_host" 2>/dev/null | grep -q 'does match'; then
    labeco_refuse "le certificat de $_dir ne couvre pas le nom $_host"
    _bad=1
  fi
  _cert_pub=$(openssl x509 -in "$_cert" -noout -pubkey 2>/dev/null | openssl sha256 2>/dev/null)
  _key_pub=$(openssl pkey -in "$_key" -pubout 2>/dev/null | openssl sha256 2>/dev/null)
  if [ -z "$_key_pub" ]; then
    labeco_refuse "clé privée de $_host illisible (PEM non chiffré attendu)"
    _bad=1
  elif [ "$_cert_pub" != "$_key_pub" ]; then
    labeco_refuse "la clé privée de $_host ne correspond pas à son certificat"
    _bad=1
  fi
  _text=$(openssl x509 -in "$_cert" -noout -text 2>/dev/null)
  _bits=$(printf '%s\n' "$_text" | grep -m1 'Public-Key:' | grep -oE '[0-9]+' | head -1)
  case "$_text" in
    *rsaEncryption*) [ "${_bits:-0}" -ge 2048 ] || { labeco_refuse "clé RSA de $_host trop courte (${_bits:-?} bits, 2048 au moins)"; _bad=1; } ;;
    *id-ecPublicKey*) [ "${_bits:-0}" -ge 256 ] || { labeco_refuse "clé ECDSA de $_host trop courte (${_bits:-?} bits, 256 au moins)"; _bad=1; } ;;
    *) labeco_refuse "type de clé du certificat de $_host non pris en charge (RSA ou ECDSA attendu)"; _bad=1 ;;
  esac
  if printf '%s\n' "$_text" | grep -m1 'Signature Algorithm' | grep -qiE 'sha1|md5'; then
    labeco_refuse "certificat de $_host signé en SHA-1 ou MD5"
    _bad=1
  fi
  if labeco_strict; then
    # Clé privée : ni lisible ni modifiable par les autres utilisateurs de l'hôte.
    _mode=$(stat -L -c '%a' "$_key" 2>/dev/null)
    case "$_mode" in
      *0) ;;
      *) labeco_refuse "clé privée de $_host accessible à tous (droits ${_mode:-?}) : chmod 600"; _bad=1 ;;
    esac
    labeco_verify_chain "$_cert" "$_host" || _bad=1
  fi
  [ $_bad -eq 0 ] || return 1
  labeco_expiry_warning "$_host"
  CERT_PROBLEM=
  return 0
}

# Avertit quand l'échéance approche (LABECO_TLS_WARN_DAYS, 21 jours par défaut) :
# certbot renouvelle à 30 jours de la fin, un certificat plus proche signale
# un renouvellement qui échoue.
labeco_expiry_warning() {
  _cert="$LABECO_TLS_PATH/live/$1/fullchain.pem"
  _days=${LABECO_TLS_WARN_DAYS:-21}
  [ -r "$_cert" ] || return 0
  if ! openssl x509 -in "$_cert" -noout -checkend 0 >/dev/null 2>&1; then
    labeco_log "ALERTE : certificat de $1 EXPIRÉ depuis le $(labeco_not_after "$_cert")"
  elif ! openssl x509 -in "$_cert" -noout -checkend $((_days * 86400)) >/dev/null 2>&1; then
    labeco_log "ATTENTION : certificat de $1 valable moins de $_days jours (jusqu'au $(labeco_not_after "$_cert")) — renouvellement à vérifier"
  fi
  return 0
}

# Empreinte des fichiers de certificat : change à chaque renouvellement.
labeco_state() {
  for _host in "$SHOP_HOST" "$CONSOLE_HOST"; do
    for _file in fullchain.pem privkey.pem; do
      if [ -r "$LABECO_TLS_PATH/live/$_host/$_file" ]; then
        sha256sum "$LABECO_TLS_PATH/live/$_host/$_file" | cut -c1-64
      else
        echo absent
      fi
    done
  done | sha256sum | cut -c1-64
}

# labeco_render FICHIER : contrôle tout, puis écrit la configuration des sites.
# Rien n'est écrit si un contrôle échoue. LABECO_TEMPLATE : gabarit retenu.
labeco_render() {
  _out=$1
  labeco_check_config || return 1
  LABECO_TEMPLATE=sites-http
  if [ "$TLS_MODE" != off ]; then
    _missing=0
    _invalid=0
    for _host in "$SHOP_HOST" "$CONSOLE_HOST"; do
      if ! labeco_check_certificate "$_host"; then
        if [ "$CERT_PROBLEM" = absent ]; then _missing=1; else _invalid=1; fi
      fi
    done
    if [ $_missing -eq 0 ] && [ $_invalid -eq 0 ]; then
      LABECO_TEMPLATE=sites-tls
    elif [ "$TLS_MODE" = letsencrypt ]; then
      # Sans certificat valide, certbot doit pouvoir l'obtenir : seul le défi
      # ACME est servi, rien d'autre en clair.
      LABECO_REFUSED=0
      LABECO_TEMPLATE=sites-acme
      labeco_log "Let's Encrypt : certificat absent ou invalide, seul le défi ACME est servi (port 80) en attendant — docker/tls/README.md"
    else
      labeco_refuse "LABECO_TLS_MODE=$TLS_MODE : certificat absent ou invalide, nginx ne démarre pas"
      return 1
    fi
  fi
  TLS_PATH=$LABECO_TLS_PATH
  export SHOP_HOST SHOP_ORIGIN CONSOLE_HOST CONSOLE_ORIGIN CONSOLE_ACCESS HSTS_VALUE TLS_PATH
  # Seules ces variables sont remplacées : $host, $uri… restent celles de nginx.
  if ! envsubst '${SHOP_HOST} ${SHOP_ORIGIN} ${CONSOLE_HOST} ${CONSOLE_ORIGIN} ${CONSOLE_ACCESS} ${HSTS_VALUE} ${TLS_PATH}' \
      < "$LABECO_NGINX_HOME/templates/$LABECO_TEMPLATE.conf.template" > "$_out.tmp"; then
    rm -f "$_out.tmp"
    labeco_refuse "rendu du gabarit $LABECO_TEMPLATE impossible"
    return 1
  fi
  mv -f "$_out.tmp" "$_out"
  return 0
}
