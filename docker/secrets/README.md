# Secrets de LabEco — génération, stockage, rotation

Aucun secret dans git, dans une image Docker ni dans une variable
d'environnement : chaque secret est un **fichier**, monté en lecture seule dans
`/run/secrets/<nom>` des **seuls conteneurs qui en ont besoin** (secrets Docker
Compose, déclarés en fin de `docker-compose.yml`). Les services Spring le lisent
par la convention `X_FILE` (`SecretFiles`, common-security) ; PostgreSQL et
Grafana par la leur (`POSTGRES_PASSWORD_FILE`, `__FILE`) ; Redis par sa
commande de démarrage.

## Où vivent les secrets

| Environnement | Dossier | Versionné | Valeurs |
|---|---|---|---|
| Développement | `docker/dev-secrets/` (via `docker-compose.dev.yml`) | oui | publiques (`labeco`, `dev-only-…`), refusées en production |
| Validation | `secrets/validation/` (via `docker-compose.validation.yml`) | non | de test |
| Production | `LABECO_SECRETS_DIR`, recommandé `/etc/labeco/secrets` | **jamais** | générées sur le serveur |

| Fichier | Conteneurs qui le reçoivent |
|---|---|
| `jwt_private_key` | identity-service **seul** |
| `postgres_password` | postgres, les 7 services à base, deployment-guard |
| `redis_password` | redis, cart-service, deployment-guard |
| `catalog_service_secret` / `order_service_secret` | catalog-service / order-service, deployment-guard |
| `*_service_secret_hash` | identity-service, deployment-guard |
| `smtp_password` | identity-service, grafana |
| `grafana_admin_password` | grafana, monitoring-guard |
| `gemini_api_key` | catalog-service |
| `jwt-previous/*.pem` (publiques) | identity-service, pendant une rotation |

Exception : les identifiants RabbitMQ restent dans le `.env` (broker sans
client, image sans lecture de fichier) ; à passer en fichier le jour où un
service l'utilisera.

## 1. Générer (une fois, sur le serveur)

```bash
sh docker/secrets/generate-secrets.sh /etc/labeco/secrets   # dossier 700, fichiers 644
# Remplir si besoin : smtp_password (SMTP authentifié), gemini_api_key (assistant IA)
sh docker/secrets/check-secrets.sh /etc/labeco/secrets      # contrôle complet, sans afficher de valeur
echo 'LABECO_SECRETS_DIR=/etc/labeco/secrets' >> .env
```

- Aléatoires : `openssl rand -hex 24` (mots de passe), `-hex 32` (secrets des
  services) ; clé RSA 3072 bits PKCS#8 ; hachages bcrypt coût 12 (`htpasswd`,
  ou l'image `httpd`, secret passé par l'entrée standard).
- Aucun fichier existant n'est réécrit : relancer le script est sans risque.
- **Droits** : dossier `700` (personne d'autre sur l'hôte n'y entre), fichiers
  `644`. Docker Compose (hors Swarm) monte les fichiers tels quels, sans changer
  leur propriétaire : les conteneurs, qui tournent sous des utilisateurs non
  privilégiés (labeco, postgres, grafana…), doivent pouvoir les lire.
- **Base PostgreSQL existante** : le conteneur n'applique `postgres_password`
  qu'à la création du volume. Écrire dans le fichier le mot de passe actuel, ou
  changer celui de la base juste avant de redéployer :
  `docker exec -it labeco-postgres psql -U labeco -d postgres -c "\password labeco"`.
- **Grafana existant** : même chose, `grafana cli admin reset-admin-password`.

## 2. Ce qui refuse une mauvaise configuration (production)

| Contrôle | Où | Refuse |
|---|---|---|
| `deployment-guard` / `monitoring-guard` | conteneurs ponctuels, avant l'infrastructure | secret absent, en variable en clair, fichier modifiable par tous, faible ou connu, `dev-only-`, secrets de services identiques, hachage mal formé |
| `InfrastructureSecretsGuard` | chaque service, avant le contexte Spring | secret en variable d'environnement en clair ; mot de passe base, Redis, RabbitMQ faible |
| `ServiceCredentials` | catalog, order | secret de service absent, `dev-only-` ou faible |
| `ServiceClientRegistry` | identity | hachage mal formé, du secret de développement, partagé par deux services, plus de deux |
| `IdentitySigningKey` / `RsaKeys` | identity | clé absente (clé temporaire), moins de 2048 bits |
| `SecretFiles` | chaque service | `X_FILE` vers un fichier absent, illisible ou démesuré |

## 3. Rotations

Après toute modification d'un fichier secret : `docker compose ... up -d
--force-recreate <service>` (le service lit ses secrets au démarrage).

### Clé RSA des JWT (sans déconnecter personne)

```bash
sh docker/secrets/rotate-jwt-key.sh /etc/labeco/secrets
```

1. L'ancienne clé publique part dans `jwt-previous/`, la nouvelle clé privée
   remplace `jwt_private_key` (sur place). Son `kid` (empreinte RFC 7638)
   change avec elle.
2. Ajouter au `.env` le chemin indiqué
   (`JWT_RSA_PREVIOUS_PUBLIC_KEY_PATHS=/run/labeco/jwt-previous/…`), recréer
   identity-service : le JWKS publie les deux clés. Les services relisent le
   JWKS dès qu'un `kid` inconnu arrive (au plus toutes les 10 s), sinon toutes
   les 5 min.
3. Après la plus longue session (`JWT_TTL`, 8 h) : retirer le chemin, recréer
   identity-service, détruire `jwt_private_key.previous-*`.

En cas de **compromission**, ne pas garder l'ancienne clé publique : sauter
l'étape 2 (tout le monde est déconnecté, c'est voulu).

### Secret OAuth2 d'un service (sans coupure)

identity-service accepte deux hachages par service pendant la transition.

```bash
sh docker/secrets/rotate-service-secret.sh /etc/labeco/secrets catalog prepare
docker compose --profile full up -d --force-recreate identity-service
sh docker/secrets/rotate-service-secret.sh /etc/labeco/secrets catalog switch
docker compose --profile full up -d --force-recreate catalog-service
sh docker/secrets/rotate-service-secret.sh /etc/labeco/secrets catalog finish
docker compose --profile full up -d --force-recreate identity-service
```

Audiences, scopes, rôles et permissions ne changent pas : seul le secret change.

### Mots de passe PostgreSQL, Redis, Grafana

- PostgreSQL : nouveau fichier, puis `\password labeco` dans la base, puis
  recréer les 7 services à base (courte coupure).
- Redis : nouveau fichier, recréer redis puis cart-service (les paniers non
  persistés sont perdus, comme à tout redémarrage de Redis).
- Grafana : nouveau fichier, `grafana cli admin reset-admin-password`.

## 4. Clés d'API exposées : révocation et renouvellement

**Clé Google du MCP Stitch** : présente en clair dans `.mcp.json` depuis le
premier commit (`94d0371`), donc dans l'historique git et sur GitHub (dépôt
privé), même après son retrait du fichier. **À révoquer** :

1. Console Google Cloud → API et services → Identifiants : supprimer ou
   régénérer la clé, et restreindre la nouvelle (API Stitch seulement,
   adresses autorisées si possible).
2. La mettre dans l'environnement de l'utilisateur, jamais dans un fichier
   versionné : `.mcp.json` lit `${STITCH_API_KEY}`
   (Windows : `setx STITCH_API_KEY "<clé>"` ; puis redémarrer l'éditeur).
3. Vérifier les journaux d'usage de l'ancienne clé dans Google Cloud.

**Clé Gemini** : jamais versionnée (`.env` local ignoré par git). En
production, fichier `gemini_api_key`. Pour la renouveler : nouvelle clé sur
aistudio.google.com, fichier mis à jour, recréer catalog-service, puis
supprimer l'ancienne.

**Nettoyer l'historique git** (facultatif, après révocation ; réécrit
l'historique, donc à décider) : `git filter-repo --replace-text` sur une copie,
puis `git push --force` et re-clonage par tous les postes. La révocation, elle,
n'est pas facultative : une clé publiée doit être considérée comme compromise.

## 5. Détection des fuites (Gitleaks)

- Configuration : `.gitleaks.toml` (règles par défaut + clés Google « AQ. »,
  en-tête `X-Goog-Api-Key`, mots de passe et secrets LabEco écrits en dur).
  Aucune exclusion par chemin ; un faux positif s'autorise ligne par ligne
  (`gitleaks:allow`), relu en revue.
- CI : `.github/workflows/secret-scan.yml` analyse les commits de chaque push et
  pull request ; `deploy.yml` ne déploie pas sans lui.
- Local, valeurs masquées :
  `gitleaks git --config .gitleaks.toml --redact=100 .` (historique) et
  `gitleaks dir --config .gitleaks.toml --redact=100 .` (fichiers).

## 6. Limites de Docker Compose Secrets face à un coffre (Vault)

Les secrets Compose améliorent nettement les variables d'environnement
(invisibles dans `docker inspect` et `/proc/<pid>/environ`, montés dans les
seuls conteneurs déclarés, en lecture seule), mais restent des fichiers :

| | Compose Secrets (ici) | HashiCorp Vault (ou équivalent) |
|---|---|---|
| Stockage | fichiers en clair sur le disque de l'hôte, protégés par les droits | chiffré, déverrouillage par clés partagées |
| Accès | quiconque est root ou du groupe docker sur l'hôte | politiques par service, authentification de chaque client |
| Audit | aucun journal d'accès | chaque lecture journalisée |
| Rotation | manuelle (scripts de ce dossier), redémarrage requis | automatisable, secrets dynamiques à durée limitée (ex. identifiants PostgreSQL par service) |
| Révocation | manuelle | immédiate, par bail |
| Droits fins | aucun (bind mount, propriétaire de l'hôte) | oui |

Pour un serveur unique et une équipe réduite, Compose Secrets est un bon
compromis sans infrastructure supplémentaire. Un coffre deviendra pertinent
avec plusieurs serveurs, une rotation fréquente ou des exigences d'audit.
