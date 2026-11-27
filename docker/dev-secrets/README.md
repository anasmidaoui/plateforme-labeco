# Secrets de DÉVELOPPEMENT (publics)

Fichiers montés par `docker-compose.dev.yml` à la place des vrais secrets.
Leurs valeurs sont **publiques** : ce sont les valeurs de développement déjà
écrites dans le code et le compose (`labeco`, `dev-only-…`, `admin`). En
production, les gardes les refusent toutes (`DeploymentGuard`,
`InfrastructureSecretsGuard`, `docker/deployment-guard.sh`).

| Fichier | Valeur | Effet en développement |
|---|---|---|
| `postgres_password` | `labeco` | celle du volume local existant |
| `redis_password` | `dev-only-redis-password` | même défaut que cart-service lancé en natif |
| `catalog_service_secret`, `order_service_secret` | `dev-only-<service>-secret` | secrets de développement des services |
| `*_service_secret_hash` | vides | identity accepte alors les secrets de développement |
| `grafana_admin_password` | `admin` | |
| `smtp_password` | vide | Mailpit, sans authentification |
| `gemini_api_key` | vide | assistant local ; une vraie clé passe par `GEMINI_API_KEY` dans le `.env` LOCAL, jamais ici |
| `jwt_private_key` | vide | inutilisé : en développement, identity génère une clé temporaire |
| `mfa_encryption_keys` | `v1:` + base64 de `labeco-dev-only-mfa-key-public!!` | clé AES de développement des secrets TOTP (identity), la même que celle du code ; refusée hors development et test |

**N'écrivez jamais un vrai secret dans ce dossier** : il est versionné.
Gitleaks (`.gitleaks.toml`, CI) le signalerait.
