"""Vérifie l'isolation réseau de LabEco sur la configuration Compose résolue.

Lit la sortie de « docker compose config --format json » (aucun démon Docker
requis) et contrôle, d'après les dépendances réelles du code :
  - les ports publiés sur l'hôte (production : nginx seul, Grafana sur 127.0.0.1) ;
  - les membres exacts de chaque réseau, internes sauf frontend et egress ;
  - les paires de conteneurs qui peuvent communiquer (réseaux partagés) ;
  - les gardes de déploiement (sans réseau, avant l'infrastructure) ;
  - HTTPS : nginx seul publié (80, 443), certificats en lecture seule dans nginx,
    certbot seul à les écrire, adresse fixe de nginx = LABECO_TRUSTED_PROXIES.
N'affiche jamais les variables d'environnement (elles contiennent des secrets).

    docker compose --env-file .env.example -f docker-compose.yml \\
        --profile full --profile monitoring --profile dev config --format json \\
      | python -I tools/check-compose-isolation.py production

Modes : production, development (avec docker-compose.dev.yml), validation
(avec docker-compose.validation.yml). Code de sortie 1 si une règle échoue.
"""
import ipaddress
import itertools
import json
import sys

SERVICES = ["identity-service", "catalog-service", "pricing-service", "inventory-service",
            "cart-service", "order-service", "quote-service", "billing-service"]
DB_SERVICES = [s for s in SERVICES if s != "cart-service"]

# Membres attendus de chaque réseau : le moindre privilège d'après le code.
EXPECTED_NETWORKS = {
    "frontend-network": {"frontend"},
    "backend-network": {"frontend", *SERVICES},
    "database-network": {"postgres", *DB_SERVICES},
    "cache-network": {"redis", "cart-service"},
    "messaging-network": {"rabbitmq"},
    "metrics-network": {"prometheus", *SERVICES},
    "monitoring-network": {"prometheus", "grafana"},
    "mail-network": {"mailpit", "identity-service"},
    "alert-mail-network": {"mailpit", "grafana"},
    "egress-network": {"identity-service", "catalog-service", "grafana", "certbot"},
}
# Seuls réseaux qui sortent vers Internet ou portent des ports publiés.
EXTERNAL_NETWORKS = {"frontend-network", "egress-network"}
# Réseaux d'accès depuis l'hôte, propres aux surcharges de développement et de validation.
HOST_ACCESS_NETWORKS = {"development": "host-access", "validation": "validation-host"}
GUARDS = {"deployment-guard", "monitoring-guard", "dev-only-guard"}
ICC = "com.docker.network.bridge.enable_icc"

# Secrets Docker de chaque conteneur : ceux dont il a besoin, et eux seuls.
DB = {"postgres_password"}
EXPECTED_SECRETS = {
    "deployment-guard": {"postgres_password", "redis_password", "catalog_service_secret", "order_service_secret",
                         "catalog_service_secret_hash", "order_service_secret_hash"},
    "monitoring-guard": {"grafana_admin_password"},
    "dev-only-guard": set(),
    "postgres": DB,
    "redis": {"redis_password"},
    "rabbitmq": set(),
    "mailpit": set(),
    "identity-service": DB | {"jwt_private_key", "catalog_service_secret_hash", "order_service_secret_hash",
                              "smtp_password", "mfa_encryption_keys"},
    "catalog-service": DB | {"catalog_service_secret", "gemini_api_key"},
    "pricing-service": DB,
    "inventory-service": DB,
    "quote-service": DB,
    "billing-service": DB,
    "cart-service": {"redis_password"},
    "order-service": DB | {"order_service_secret"},
    "frontend": set(),
    "certbot": set(),
    "prometheus": set(),
    "grafana": {"grafana_admin_password", "smtp_password"},
}
# Variables qui ne doivent jamais porter une valeur : le secret passe par un fichier.
SECRET_VARIABLES = {"POSTGRES_PASSWORD", "DB_PASSWORD", "REDIS_PASSWORD", "CATALOG_SERVICE_SECRET",
                    "ORDER_SERVICE_SECRET", "CATALOG_SERVICE_SECRET_HASH", "ORDER_SERVICE_SECRET_HASH",
                    "MAIL_PASSWORD", "SPRING_MAIL_PASSWORD", "SPRING_DATASOURCE_PASSWORD", "GEMINI_API_KEY",
                    "GF_SECURITY_ADMIN_PASSWORD", "GF_SMTP_PASSWORD", "RABBITMQ_PASSWORD", "RABBITMQ_DEFAULT_PASS",
                    "GRAFANA_ADMIN_PASSWORD", "JWT_RSA_PRIVATE_KEY", "MFA_ENCRYPTION_KEYS"}
# Exceptions documentées : RabbitMQ (aucun client, l'image ne lit pas de fichier) ;
# la clé Gemini locale en développement seulement (docker-compose.dev.yml).
ALLOWED_SECRET_VARIABLES = {
    ("rabbitmq", "RABBITMQ_DEFAULT_PASS"): {"production", "development", "validation"},
    ("deployment-guard", "RABBITMQ_PASSWORD"): {"production", "development", "validation"},
    ("catalog-service", "GEMINI_API_KEY"): {"development"},
}


def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else "production"
    config = json.load(sys.stdin)
    services = config["services"]
    networks = config.get("networks", {})
    failures = []

    def fail(message):
        failures.append(message)

    def icc_enabled(network):
        return str(networks.get(network, {}).get("driver_opts", {}).get(ICC, "true")).lower() != "false"

    # --- Ports publiés --------------------------------------------------------
    print(f"== Ports publies sur l'hote ({mode})")
    published = []
    for name, service in sorted(services.items()):
        for port in service.get("ports", []):
            host_ip = port.get("host_ip") or "0.0.0.0"
            published.append((name, host_ip, port.get("published"), port.get("target")))
            print(f"  {name:<20} {host_ip}:{port.get('published')} -> {port.get('target')}")
    if not published:
        print("  (aucun)")
    for name, host_ip, host_port, target in published:
        public = host_ip in ("0.0.0.0", "::", "")
        if name == "frontend" and target in (80, 443):
            continue  # le point d'entrée public : redirection et ACME (80), HTTPS (443)
        if mode == "production" and name == "grafana" and target == 3000 and not public:
            continue  # administration : 127.0.0.1 ou adresse Tailscale (GRAFANA_BIND)
        if mode in ("development", "validation") and host_ip == "127.0.0.1":
            continue  # postes de développement et pile de validation : boucle locale seulement
        fail(f"port publie non autorise : {name} {host_ip}:{host_port} -> {target}")

    # --- Réseaux ---------------------------------------------------------------
    print("\n== Reseaux et membres")
    members = {}
    for name, service in services.items():
        if service.get("network_mode") == "host":
            fail(f"{name} utilise le reseau de l'hote")
        if service.get("privileged"):
            fail(f"{name} est privilegie")
        for network in (service.get("networks") or {}):
            members.setdefault(network, set()).add(name)
    host_access = HOST_ACCESS_NETWORKS.get(mode)
    for network in sorted(set(networks) | set(members)):
        definition = networks.get(network, {})
        flags = ("interne" if definition.get("internal") else "EXTERNE") + ("" if icc_enabled(network) else ", sans ICC")
        print(f"  {network:<20} [{flags}] {', '.join(sorted(members.get(network, [])))}")
        if network == host_access:
            if icc_enabled(network):
                fail(f"{network} doit interdire les echanges entre conteneurs (enable_icc=false)")
            continue
        if network == "default":
            fail("des conteneurs utilisent encore le reseau « default » plat")
            continue
        if network not in EXPECTED_NETWORKS:
            fail(f"reseau inattendu : {network}")
            continue
        if bool(definition.get("internal")) == (network in EXTERNAL_NETWORKS):
            fail(f"{network} devrait etre {'externe' if network in EXTERNAL_NETWORKS else 'interne'}")
    if icc_enabled("egress-network"):
        fail("egress-network doit interdire les echanges entre conteneurs (enable_icc=false)")
    present = set(services)
    for network, expected in EXPECTED_NETWORKS.items():
        expected = expected & present
        actual = members.get(network, set())
        if actual != expected:
            fail(f"{network} : membres {sorted(actual)}, attendus {sorted(expected)}")

    # --- Communications possibles ---------------------------------------------
    allowed = {}
    for network, names in members.items():
        if not icc_enabled(network):
            continue
        for a, b in itertools.combinations(sorted(names), 2):
            allowed.setdefault((a, b), set()).add(network)
    expected_pairs = set()
    for network, names in EXPECTED_NETWORKS.items():
        if network == "egress-network":
            continue  # sortie vers Internet seulement : ses membres ne se parlent pas
        for a, b in itertools.combinations(sorted(names & present), 2):
            expected_pairs.add((a, b))
    print("\n== Paires de conteneurs qui peuvent communiquer (reseau partage)")
    for (a, b), via in sorted(allowed.items()):
        print(f"  {a:<18} <-> {b:<18} {', '.join(sorted(via))}")
    for pair in sorted(set(allowed) - expected_pairs):
        fail(f"communication non prevue : {pair[0]} <-> {pair[1]} via {sorted(allowed[pair])}")
    for pair in sorted(expected_pairs - set(allowed)):
        fail(f"communication necessaire absente : {pair[0]} <-> {pair[1]}")
    forbidden = [("frontend", "postgres"), ("frontend", "redis"), ("frontend", "rabbitmq"),
                 ("frontend", "prometheus"), ("frontend", "grafana"), ("cart-service", "postgres"),
                 ("grafana", "identity-service"), ("grafana", "postgres"), ("mailpit", "postgres")]
    for a, b in forbidden:
        if tuple(sorted((a, b))) in allowed:
            fail(f"interdit : {a} joint {b}")

    # --- Gardes ------------------------------------------------------------------
    for guard in GUARDS & present:
        if services[guard].get("network_mode") != "none":
            fail(f"{guard} doit tourner sans reseau")

    def depends(name, guard):
        dependency = (services.get(name, {}).get("depends_on") or {}).get(guard, {})
        return dependency.get("condition") == "service_completed_successfully"

    for name in ("postgres", "redis", "rabbitmq"):
        if name in present and not depends(name, "deployment-guard"):
            fail(f"{name} doit attendre deployment-guard")
    if "grafana" in present and not depends("grafana", "monitoring-guard"):
        fail("grafana doit attendre monitoring-guard")
    if "mailpit" in present:
        if not depends("mailpit", "dev-only-guard"):
            fail("mailpit doit attendre dev-only-guard")
        if mode == "production" and "dev" not in (services["mailpit"].get("profiles") or []):
            fail("mailpit doit rester dans le profil « dev »")

    # --- HTTPS -------------------------------------------------------------------
    print("\n== HTTPS : certificats, proxy de confiance")
    tls_targets = ("/etc/labeco/tls", "/etc/letsencrypt")
    for name in sorted(present):
        for volume in services[name].get("volumes") or []:
            target = str(volume.get("target", ""))
            if not target.startswith(tls_targets):
                continue
            read_only = bool(volume.get("read_only"))
            print(f"  {name:<20} {target} ({'lecture seule' if read_only else 'ECRITURE'})")
            if name == "frontend" and not read_only:
                fail(f"frontend : {target} doit etre monte en lecture seule")
            if name not in ("frontend", "certbot"):
                fail(f"{name} : n'a pas a lire les certificats TLS ({target})")
        if name == "frontend":
            targets = {str(v.get("target", "")) for v in services[name].get("volumes") or []}
            if "/etc/letsencrypt" in targets:
                fail("frontend : le dossier certbot complet (cle du compte ACME) ne doit pas etre monte")
            acme = [v for v in services[name].get("volumes") or [] if v.get("target") == "/var/www/acme"]
            if acme and not acme[0].get("read_only"):
                fail("frontend : le defi ACME doit etre monte en lecture seule")
    if "frontend" in present:
        backend = (services["frontend"].get("networks") or {}).get("backend-network") or {}
        proxy_ip = backend.get("ipv4_address")
        subnets = [c.get("subnet") for c in (networks.get("backend-network", {}).get("ipam", {}).get("config") or [])]
        print(f"  nginx sur backend-network : {proxy_ip or '(adresse non fixee)'} dans {', '.join(map(str, subnets)) or '?'}")
        if not proxy_ip:
            fail("frontend : adresse fixe sur backend-network attendue (seule source crue des X-Forwarded-*)")
        elif not any(subnet and ipaddress.ip_address(proxy_ip) in ipaddress.ip_network(subnet) for subnet in subnets):
            fail(f"frontend : {proxy_ip} hors de la plage de backend-network {subnets}")
        for name in SERVICES:
            if name not in present:
                continue
            trusted = (services[name].get("environment") or {}).get("LABECO_TRUSTED_PROXIES")
            if trusted != proxy_ip:
                fail(f"{name} : LABECO_TRUSTED_PROXIES={trusted}, attendu {proxy_ip} (adresse de nginx)")
        tls_mode = str((services["frontend"].get("environment") or {}).get("LABECO_TLS_MODE", ""))
        print(f"  mode TLS de nginx : {tls_mode}")
        if mode == "production" and tls_mode not in ("letsencrypt", "provided"):
            fail(f"production : LABECO_TLS_MODE={tls_mode}, letsencrypt ou provided attendu")
    guard = services.get("deployment-guard", {})
    if guard and "public" not in (guard.get("command") or []):
        fail("deployment-guard doit controler le HTTPS (mode « public »)")

    # --- Secrets -----------------------------------------------------------------
    print("\n== Secrets montes (/run/secrets/, lecture seule) par conteneur")
    for name in sorted(present):
        mounted = {(s if isinstance(s, str) else s.get("source")) for s in (services[name].get("secrets") or [])}
        print(f"  {name:<20} {', '.join(sorted(mounted)) or '-'}")
        expected = EXPECTED_SECRETS.get(name)
        if expected is None:
            fail(f"{name} : conteneur inconnu de la matrice des secrets")
        elif mounted != expected:
            fail(f"{name} : secrets {sorted(mounted)}, attendus {sorted(expected)}")
        # Noms seulement : les valeurs des variables ne sont jamais lues ni affichées.
        for variable, value in (services[name].get("environment") or {}).items():
            if variable in SECRET_VARIABLES and value not in (None, ""):
                if mode not in ALLOWED_SECRET_VARIABLES.get((name, variable), set()):
                    fail(f"{name} : secret en variable d'environnement en clair ({variable}) ; utiliser un fichier")
    holders = [n for n in present if "jwt_private_key" in {(s if isinstance(s, str) else s.get("source"))
                                                            for s in (services[n].get("secrets") or [])}]
    if holders and holders != ["identity-service"]:
        fail(f"la cle privee RSA doit n'etre montee que dans identity-service, pas dans {sorted(holders)}")
    for secret, definition in (config.get("secrets") or {}).items():
        source = str(definition.get("file", "")).replace("\\", "/")
        if mode == "production" and "dev-secrets" in source:
            fail(f"secret {secret} : fichier de developpement dans la configuration de production")
        if mode == "development" and "dev-secrets" not in source:
            fail(f"secret {secret} : en developpement, docker/dev-secrets est attendu")

    print()
    if failures:
        for message in failures:
            print(f"ECHEC : {message}")
        sys.exit(1)
    print(f"OK ({mode}) : {len(published)} port(s) publie(s), {len(members)} reseau(x), "
          f"{len(allowed)} paire(s) autorisee(s), secrets au moindre privilege, toutes les regles respectees.")


if __name__ == "__main__":
    main()
