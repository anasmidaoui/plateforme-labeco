#!/bin/sh
# =============================================================================
# Vérification RÉELLE de l'isolation réseau, sur une pile démarrée.
# Complète tools/check-compose-isolation.py (qui lit la configuration) en
# testant les connexions depuis les vrais conteneurs.
#
#   Pile de validation (recommandé, HTTPS avec l'autorité de test) :
#     sh docker/tests/verify-network.sh labeco-val https://boutique.labeco.test:18443
#   Pile « labeco » de développement (HTTP) :
#     sh docker/tests/verify-network.sh labeco 8080
#
# Préfixe des conteneurs, puis adresse https de la boutique (vérifiée avec
# l'autorité de test, 3e argument) ou port HTTP sur 127.0.0.1. Ne modifie rien.
# =============================================================================
set -u
P=${1:-labeco-val}
TARGET=${2:-https://boutique.labeco.test:18443}
CA=${3:-secrets/validation/tls/test-ca/ca.pem}
case "$TARGET" in
  https://*)
    # Nom résolu vers 127.0.0.1, certificat vérifié par l'autorité de test (jamais -k).
    SHOP=${TARGET%/}
    hostport=${SHOP#https://}
    host=${hostport%%:*}
    port=${hostport#*:}
    [ "$port" = "$hostport" ] && port=443
    CURL_TLS="--cacert $CA --resolve $host:$port:127.0.0.1" ;;
  *)
    SHOP=http://127.0.0.1:$TARGET
    CURL_TLS= ;;
esac
PASSED=0
FAILED=0

ok()   { PASSED=$((PASSED + 1)); echo "ok    $1"; }
ko()   { FAILED=$((FAILED + 1)); echo "ECHEC $1"; }
expect() { # expect <description> <0 = doit réussir | 1 = doit échouer> <commande...>
  label=$1 want=$2; shift 2
  if "$@" >/dev/null 2>&1; then got=0; else got=1; fi
  [ "$got" = "$want" ] && ok "$label" || ko "$label"
}
# Connexion TCP depuis un conteneur (busybox nc, présent dans les images alpine).
tcp() { docker exec "$P-$1" sh -c "nc -z -w 3 $2 $3"; }
# shellcheck disable=SC2086
http_code() { curl -s $CURL_TLS -o /dev/null -w '%{http_code}' "$1"; }

echo "== Ports publiés sur l'hôte"
docker ps --filter "name=^$P-" --format '{{.Names}}\t{{.Ports}}' | sed 's/^/   /'
for c in postgres redis rabbitmq identity catalog pricing inventory cart order quote billing prometheus; do
  ports=$(docker port "$P-$c" 2>/dev/null | grep -v '127.0.0.1' || true)
  [ -z "$ports" ] && ok "$c non publié sur une interface publique" || ko "$c publié : $ports"
done

echo "== Passage par nginx"
[ "$(http_code "$SHOP/api/catalog/categories")" = 200 ] && ok "boutique -> catalog-service (200)" || ko "boutique -> catalog-service"
[ "$(http_code "$SHOP/api/cart")" != 502 ] && ok "boutique -> cart-service (pas de 502)" || ko "boutique -> cart-service : 502"
for route in /api/catalog/variants/prices /api/orders/delivered-refs /api/orders/1/billing; do
  [ "$(http_code "$SHOP$route")" = 404 ] && ok "route interne fermée : $route" || ko "route interne relayée : $route"
done
[ "$(http_code "$SHOP/.well-known/jwks.json")" != 200 ] || ko "JWKS relayé par nginx"

echo "== Communications autorisées"
expect "nginx -> identity-service:8081"        0 tcp frontend identity-service 8081
expect "catalog -> pricing-service:8083"       0 tcp catalog pricing-service 8083
expect "order -> inventory-service:8084"       0 tcp order inventory-service 8084
expect "billing -> order-service:8086"         0 tcp billing order-service 8086
expect "order -> postgres:5432"                0 tcp order postgres 5432
expect "cart -> redis:6379"                    0 tcp cart redis 6379
expect "prometheus -> identity-service:9081"   0 tcp prometheus identity-service 9081
expect "grafana -> prometheus:9090"            0 tcp grafana prometheus 9090

echo "== Communications interdites"
expect "nginx -/-> postgres"                   1 tcp frontend postgres 5432
expect "nginx -/-> redis"                      1 tcp frontend redis 6379
expect "nginx -/-> rabbitmq"                   1 tcp frontend rabbitmq 5672
expect "cart -/-> postgres"                    1 tcp cart postgres 5432
expect "order -/-> redis"                      1 tcp order redis 6379
expect "grafana -/-> identity-service"         1 tcp grafana identity-service 8081
expect "grafana -/-> postgres"                 1 tcp grafana postgres 5432
expect "prometheus -/-> postgres"              1 tcp prometheus postgres 5432
expect "rabbitmq -/-> postgres"                1 tcp rabbitmq postgres 5432

echo "== Redis exige un mot de passe"
expect "redis-cli sans mot de passe refusé"    1 sh -c "docker exec $P-redis redis-cli ping | grep -q PONG"
expect "redis-cli avec le mot de passe"        0 sh -c "docker exec $P-redis sh -c 'REDISCLI_AUTH=\"\$REDIS_PASSWORD\" redis-cli ping' | grep -q PONG"

echo "== Sortie vers Internet (réseaux internes)"
expect "pricing sans accès Internet"           1 docker exec "$P-pricing" wget -q -T 5 -O /dev/null https://www.google.com
expect "catalog avec accès Internet (Gemini)"  0 docker exec "$P-catalog" wget -q -T 5 -O /dev/null https://www.google.com

echo
echo "$PASSED réussi(s), $FAILED échec(s)"
[ "$FAILED" -eq 0 ]
