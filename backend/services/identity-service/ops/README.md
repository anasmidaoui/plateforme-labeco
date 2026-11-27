# identity-service — exploitation : comptes de démonstration et premier administrateur

Procédures **manuelles**, pour une base de production qui existe déjà. Rien ici
n'est lancé par Flyway ni par le déploiement : chaque étape modifie la base de
production et se fait sur décision de l'exploitant.

## Ce que fait le code, sans intervention

| Environnement (`LABECO_ENVIRONMENT`) | Comptes de démonstration (`db/demo`) |
|---|---|
| `development`, `test` | créés, comme avant (`LABECO_DEMO_DATA=false` pour s'en passer) |
| tout autre (`production`, `recette`…) | **jamais créés** |
| tout autre, avec `LABECO_DEMO_DATA=true` ou `classpath:db/demo` dans `FLYWAY_LOCATIONS` | **refus de démarrer**, avant toute migration |

`docker-compose.yml` vaut `production` quand `LABECO_ENVIRONMENT` n'est pas défini.

Une base qui a **déjà** reçu les comptes de démonstration (V1000 dans
`flyway_schema_history`) les garde : le code ne supprime ni ne modifie de
données existantes. C'est l'objet de la procédure 2.

## 1. Créer le premier administrateur (sans mot de passe nulle part)

L'exploitant ne fournit qu'une **adresse e-mail**, qui n'est pas un secret :

```bash
# .env du serveur (jamais versionné)
BOOTSTRAP_ADMIN_EMAIL=prenom.nom@labeco.ma
BOOTSTRAP_ADMIN_FIRST_NAME=Prénom        # facultatif
BOOTSTRAP_ADMIN_LAST_NAME=Nom            # facultatif

docker compose --profile full up -d identity-service
docker logs labeco-identity 2>&1 | grep "Premier administrateur"
```

Au démarrage, si aucun compte n'a cette adresse, identity-service crée le compte
administrateur avec un mot de passe aléatoire que personne ne connaît, puis
envoie à l'adresse un lien « choisir votre mot de passe » : le parcours « mot de
passe oublié » (jeton aléatoire, seul son haché en base, 15 min, usage unique).
Il faut donc un vrai serveur SMTP, ce que la production exige déjà
(`MAIL_HOST`, voir `.env.example`).

- Lien expiré : « Mot de passe oublié ? » sur la console en envoie un autre.
- L'adresse a déjà un compte : **rien n'est modifié** (ni promotion d'un compte
  client, ni changement de mot de passe), le journal le signale.
- Ensuite : **retirer `BOOTSTRAP_ADMIN_*` du `.env`**. Relancer avec la variable
  ne recrée rien, mais elle n'a plus de raison d'être.
- Vérifier la connexion à la console avec ce compte **avant** l'étape 2.

## 2. Désactiver les comptes de démonstration d'une base existante

Ne supprime rien : seuls `admin@labeco.ma` et `client@labeco.ma` **encore munis
du mot de passe public** sont désactivés, et leur mot de passe est remplacé par
un haché aléatoire. Leur laboratoire, ses sites, les commandes et les historiques
qui les citent restent intacts.

```bash
# a. Sauvegarde de la base, avant toute modification
docker exec labeco-postgres pg_dump -U labeco -Fc labeco_identity > labeco_identity-$(date +%F).dump

# b. Diagnostic (lecture seule)
docker exec -i labeco-postgres psql -U labeco -d labeco_identity -v ON_ERROR_STOP=1 \
  < backend/services/identity-service/ops/demo-accounts-check.sql
```

Lire le résultat :

1. aucune ligne pour la version 1000 : la base n'a jamais eu de comptes de
   démonstration, **s'arrêter là** ;
2. `autres_admins_actifs` = 0 : faire d'abord l'étape 1 ;
3. `mot_de_passe_public` = `t` : ces comptes-là seront désactivés.

```bash
# c. Désactivation (transaction ; sans effet si on la relance)
docker exec -i labeco-postgres psql -U labeco -d labeco_identity -v ON_ERROR_STOP=1 \
  < backend/services/identity-service/ops/demo-accounts-disable.sql

# d. Vérification : relancer le diagnostic (is_active = f, mot_de_passe_public = f), puis
curl -s -o /dev/null -w '%{http_code}\n' -H 'Content-Type: application/json' \
  -d '{"email":"admin@labeco.ma","password":"labeco","space":"console"}' \
  https://<console>/api/auth/login          # attendu : 401
```

### Sessions déjà ouvertes avec ces comptes

Un jeton déjà émis reste valable jusqu'à son expiration (2 h pour un
administrateur, 8 h pour un client) auprès des services autres
qu'identity-service, qui ne relisent pas la base. Pour les couper tout de suite :
changer la clé RSA de signature (`JWT_RSA_PRIVATE_KEY_PATH`, sans garder
l'ancienne dans `JWT_RSA_PREVIOUS_PUBLIC_KEY_PATHS`), ce qui déconnecte tout le
monde ; sinon, attendre 8 h.

### Revenir en arrière

La désactivation est voulue définitive : pas de script inverse. En cas d'erreur,
restaurer la sauvegarde de l'étape a (`pg_restore`).
