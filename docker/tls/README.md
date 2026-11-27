# HTTPS / TLS de LabEco

nginx (conteneur `frontend`) est la **seule entrée publique**. Il termine TLS et
sert les deux sites, chacun sur son sous-domaine, puis relaie l'API en HTTP sur
les réseaux Docker internes, que l'on ne peut pas joindre depuis Internet.

```
Navigateur ──HTTPS (TLS 1.2/1.3)──► nginx :443 ──HTTP (réseau interne)──► 8 microservices
            ──HTTP :80──► nginx : 301 vers https://…   (et défi ACME, rien d'autre)
                                    ▲ lecture seule
certbot (réseau de sortie) ──► Let's Encrypt     dossier TLS de l'hôte (live/, archive/)
```

| Fichier | Rôle |
|---|---|
| `frontend/nginx/templates/sites-*.conf.template` | Les trois configurations : HTTP (développement), HTTPS, attente ACME |
| `frontend/nginx/labeco-tls.conf` | Protocoles (TLS 1.2 et 1.3 seulement) et suites de chiffrement |
| `frontend/nginx/labeco-proxy.conf` | En-têtes transmis aux services (`X-Forwarded-*` écrits par nginx) |
| `frontend/nginx/labeco-headers.conf` | HSTS (et, plus tard, les autres en-têtes de sécurité) |
| `frontend/nginx/bin/labeco-sites.sh` | Contrôle de la configuration et des certificats, puis rendu |
| `frontend/nginx/bin/labeco-tls-watch.sh` | Rechargement de nginx après un renouvellement ; alerte d'expiration |
| `docker/tls/generate-test-certs.sh` | Autorité et certificats de **test** (développement, validation) |
| `docker/tls/obtain-certificates.sh` | Premiers certificats Let's Encrypt (essai à blanc par défaut) |
| `docker/tls/check-certs.sh` | Contrôle des fichiers et du site en ligne (cron, supervision) |
| `common-security` `TrustedProxies` | Les services ne croient `X-Forwarded-*` que de l'adresse de nginx |

## Notions

- **Clé privée** : un secret que seul le serveur détient (`privkey.pem`). Elle
  prouve, à chaque connexion, que le serveur est bien celui que nomme le certificat.
  Qui la possède peut se faire passer pour le site : elle ne quitte jamais le
  serveur, ni dans git, ni dans une image, ni dans une sauvegarde en clair.
- **Clé publique** : la moitié publique de la paire. Elle vérifie ce que la clé
  privée a signé. Elle est incluse dans le certificat.
- **Certificat** : un document signé qui associe une clé publique à un nom
  (`boutique.exemple.ma`), pour une durée limitée (90 jours chez Let's Encrypt).
- **Autorité de certification (AC)** : l'organisme qui signe les certificats
  après avoir vérifié que le demandeur contrôle le nom (Let's Encrypt : défi
  HTTP-01 sur le port 80). Les navigateurs font confiance à une liste d'AC
  racines ; la **chaîne** (`fullchain.pem` = certificat du site + intermédiaire)
  relie le certificat du site à l'une d'elles.
- **Autorité de test** (`generate-test-certs.sh`) : une AC créée sur le poste,
  connue de personne. Ses certificats ne sont acceptés que par un client à qui
  on la donne (`curl --cacert`). nginx les refuse en production.

**TLS, HTTPS, JWT, mTLS**

| | Ce que c'est | Ce qui est protégé dans LabEco |
|---|---|---|
| TLS | Le protocole qui chiffre et authentifie une connexion (clé privée TLS + certificat) | Le trajet navigateur ↔ nginx |
| HTTPS | HTTP transporté dans TLS | Les deux sites et l'API publique |
| JWT | Un jeton signé (RS256) qui dit **qui** fait la requête et ce qu'il peut faire | L'autorisation, dans chaque service ; indépendant du transport |
| mTLS | TLS où le **client** présente aussi un certificat | Pas encore en place entre les services (réseaux internes en HTTP) |

**Ne pas confondre les clés.** La clé RSA d'identity-service (`jwt_private_key`,
`docker/secrets/README.md`) signe les jetons ; la clé privée TLS de nginx
(`privkey.pem`) authentifie le serveur. Elles n'ont aucun lien. Ni l'une ni
l'autre ne remplace l'autre, et la rotation de l'une ne touche pas l'autre.

## Modes (`LABECO_TLS_MODE`)

| Mode | Usage | Environnements |
|---|---|---|
| `off` | HTTP seul : boutique `:80`, console `:8090` | development, test |
| `test` | HTTPS avec les certificats de `generate-test-certs.sh` | development, test |
| `letsencrypt` | HTTPS, certificats Let's Encrypt obtenus et renouvelés par `certbot` | tous (défaut de `docker-compose.yml`) |
| `provided` | HTTPS, certificats déposés par l'exploitant (autre AC) | tous |

En dehors de development et test (`LABECO_ENVIRONMENT`, `production` par défaut),
**nginx refuse de démarrer** dans les cas suivants (le message précise lequel) :
- HTTP seul ;
- certificats de test ;
- adresse en `http://`, `localhost`, adresse IP ou domaine réservé (`.test`, `.local`…) ;
- même hôte pour la boutique et la console ;
- certificat absent, expiré ou ne couvrant pas l'hôte ;
- clé privée ne correspondant pas au certificat ;
- clé trop courte (RSA de moins de 2048 bits, ECDSA de moins de 256 bits) ;
- signature SHA-1 ;
- chaîne non reconnue par les autorités publiques (autorité de test, certificat auto-signé, environnement de test de Let's Encrypt, intermédiaire manquant) ;
- clé privée accessible aux autres utilisateurs.

`deployment-guard` (mode `public`) refuse les mêmes erreurs de configuration
avant que la moindre base ne démarre.

Seule exception : en `letsencrypt`, sans certificat valide (premier déploiement),
nginx sert **uniquement** le défi ACME sur le port 80 et répond 503 partout
ailleurs. Rien n'est servi en clair. Il passe en HTTPS dès que les certificats existent.

## Développement

HTTP, comme avant (défaut de `docker-compose.dev.yml`) :
http://localhost:8080 et http://localhost:8090.

HTTPS local, avec des certificats de test :

```sh
sh docker/tls/generate-test-certs.sh              # -> ./secrets/tls-test (ignoré par git)
# .env LOCAL :
#   LABECO_TLS_MODE=test
#   SHOP_URL=https://boutique.labeco.test:8443
#   CONSOLE_URL=https://console.labeco.test:8443
# fichier hosts du poste : 127.0.0.1 boutique.labeco.test console.labeco.test
docker compose -f docker-compose.yml -f docker-compose.dev.yml --profile full up -d
curl --cacert secrets/tls-test/test-ca/ca.pem https://boutique.labeco.test:8443/
```

Pour un navigateur de test, importer `secrets/tls-test/test-ca/ca.pem` comme
autorité dans un **profil dédié**, jamais dans le magasin du système. La clé
`test-ca/ca.key` ne sort pas du poste. Le dossier `test-ca/` n'est pas monté dans nginx.

## Validation isolée

`docker-compose.validation.yml` est en mode `test`, avec `secrets/validation/tls`,
sur les ports 18080, 18090 et 18443 (127.0.0.1) et sur une plage interne distincte.
Commande inchangée (voir le fichier).

## Production

### 1. DNS (chez le registraire du domaine)

Aucun nom réel n'est supposé par le projet : choisir deux sous-domaines du
domaine de l'entreprise, par exemple `boutique.<domaine>` et `console.<domaine>`.

| Enregistrement | Valeur |
|---|---|
| `boutique.<domaine>` A (et AAAA si IPv6) | adresse IP publique du serveur |
| `console.<domaine>` A (et AAAA si IPv6) | adresse IP publique du serveur |
| `CAA` (facultatif, recommandé) sur `<domaine>` | `0 issue "letsencrypt.org"` |

Un enregistrement AAAA doit pointer vers une adresse IPv6 où le serveur répond
réellement : Let's Encrypt la préfère et échoue si elle est fausse. Si le
serveur est derrière une box, rediriger les ports 80 et 443 vers lui.

### 2. Pare-feu et ports

Le port 80 **et** le port 443 de l'hôte doivent arriver à nginx. Let's Encrypt
(HTTP-01) n'utilise que le port 80. Rien d'autre n'est publié.

### 3. `.env` du serveur (`.env.example`)

```
LABECO_TLS_MODE=letsencrypt
SHOP_URL=https://boutique.<domaine>
CONSOLE_URL=https://console.<domaine>
LABECO_TLS_DIR=/etc/labeco/tls
LABECO_HSTS_MAX_AGE=0
CONSOLE_ALLOW_FROM=<plage des bureaux ou du VPN>
```

### 4. Dossier des certificats, hors du dépôt

```sh
sudo install -d -m 700 -o root -g root /etc/labeco/tls
```

certbot (root, dans son conteneur) y écrit. nginx n'en reçoit que `live/` et
`archive/` en lecture seule : ni la clé du compte ACME (`accounts/`), ni les
réglages de renouvellement. Les clés privées sont créées en 600 par certbot.

### 5. Démarrage, puis certificats

```sh
docker compose down          # une fois : backend-network change de plage (jamais « -v »)
docker compose --profile full --profile monitoring up -d
# nginx attend les certificats (défi ACME seul, 503 ailleurs)
sh docker/tls/obtain-certificates.sh <e-mail> boutique.<domaine> console.<domaine>               # essai à blanc
sh docker/tls/obtain-certificates.sh <e-mail> boutique.<domaine> console.<domaine> --production  # vrais certificats
docker logs labeco-frontend | grep labeco-tls      # « nginx rechargé (sites-tls) »
sudo sh docker/tls/check-certs.sh /etc/labeco/tls boutique.<domaine> console.<domaine> --online
```

`obtain-certificates.sh` vérifie d'abord que le chemin du défi arrive bien à ce
nginx pour chaque nom. L'essai à blanc ne consomme aucune limite de Let's Encrypt.
Le script demande toujours une action explicite (`--production`).

### 6. HSTS, une fois le HTTPS validé

HSTS oblige le navigateur à n'utiliser que HTTPS pour ce nom, pendant `max-age`.
Une erreur de certificat devient alors bloquante, sans contournement possible.
Augmenter par paliers, en vérifiant les deux sites à chaque fois :

| Palier | `LABECO_HSTS_MAX_AGE` | Durée |
|---|---|---|
| 1 | `300` | 5 minutes |
| 2 | `86400` | 1 jour |
| 3 | `31536000` | 1 an |

`LABECO_HSTS_INCLUDE_SUBDOMAINS=true` étend HSTS aux sous-domaines de chaque
site (`*.boutique.<domaine>`). Le préchargement (`preload`) n'est pas proposé :
il engage tout le domaine, pour longtemps.

## Renouvellement (automatique)

- Le service `certbot` lance `certbot renew` toutes les 12 heures. Chaque
  certificat est renouvelé à 30 jours de sa fin, ou plus tôt si Let's Encrypt
  le demande (ARI).
- certbot écrit les nouveaux fichiers. Dans la minute, `labeco-tls-watch.sh`
  les contrôle avec les mêmes règles qu'au démarrage, lance `nginx -t`, puis
  `nginx -s reload`. Le rechargement se fait sans coupure, sans socket Docker
  et sans redémarrer le conteneur.
- Si le nouveau certificat est inutilisable, l'ancien reste servi et l'erreur est journalisée.
- Tester la chaîne de renouvellement sans rien changer :
  `docker compose run --rm --entrypoint certbot certbot renew --dry-run --webroot -w /var/www/acme`

## Surveillance de l'expiration

Let's Encrypt n'envoie plus d'e-mail avant l'expiration (depuis 2025). Trois sources :

1. `docker logs labeco-frontend` : une alerte par jour quand un certificat
   expire dans moins de `LABECO_TLS_WARN_DAYS` jours (21 par défaut).
   À 21 jours, un renouvellement a déjà échoué plusieurs fois.
2. `docker logs labeco-certbot` : le résultat de chaque `certbot renew`.
3. `check-certs.sh` en cron, avec alerte sur le code de sortie :

   ```
   0 8 * * * sh /chemin/labeco/docker/tls/check-certs.sh /etc/labeco/tls boutique.<domaine> console.<domaine> --online || <alerte>
   ```

## Clés privées : protection et sauvegarde

- Emplacement : `/etc/labeco/tls` (700, root), hors du dépôt. `/secrets/`,
  `*.pem` et `*.key` sont ignorés par git ; `.dockerignore` exclut `secrets/`.
- nginx : lecture seule, `live/` et `archive/` seulement. certbot : seul à
  écrire, sur le seul réseau de sortie. Aucun autre conteneur ne les voit
  (`tools/check-compose-isolation.py` le vérifie).
- Sauvegarde : facultative pour Let's Encrypt, car un certificat se redemande
  en une minute. Si l'on sauvegarde `/etc/labeco/tls` (compte ACME compris),
  le faire **chiffré** (par exemple `tar czf - /etc/labeco/tls | gpg -c`), jamais dans git.
- Fuite d'une clé privée : révoquer, puis redemander un certificat (nouvelle clé) :
  `docker compose run --rm --entrypoint certbot certbot revoke --cert-name <hôte> --reason keycompromise`,
  puis `obtain-certificates.sh … --production`.

## Certificats fournis (`provided`)

Déposer, pour chaque hôte, `live/<hôte>/fullchain.pem` (certificat puis
intermédiaires) et `live/<hôte>/privkey.pem` (PEM non chiffré, 600). Le
renouvellement est alors à la charge de l'exploitant ; nginx se recharge seul
quand les fichiers changent.

## Console : accès restreint

`CONSOLE_ALLOW_FROM` accepte des adresses et des plages séparées par des
espaces ou des virgules. Une option plus sûre qu'une liste d'adresses est un
VPN maillé (Tailscale, WireGuard) : la console n'est plus accessible que depuis
le réseau privé. `CONSOLE_ALLOW_FROM=100.64.0.0/10` (plage Tailscale) n'est
efficace que si le trafic du VPN arrive à nginx avec ces adresses. Avec un nom
`*.ts.net`, `tailscale cert` fournit aussi un certificat (mode `provided`).
L'autorisation réelle reste celle de Spring Security (rôle admin).

## Retour arrière

1. Code : revenir à la version précédente du dépôt et reconstruire `frontend`.
2. Ou, sans revenir en arrière, rester en HTTPS mais désactiver HSTS :
   `LABECO_HSTS_MAX_AGE=0`. Les navigateurs qui ont déjà reçu un HSTS long le
   gardent jusqu'à son expiration : d'où les paliers.
3. Repasser en HTTP n'est possible qu'avec `LABECO_ENVIRONMENT=development`,
   jamais en production (refus volontaire).
4. Le dossier `/etc/labeco/tls` peut rester en place : il n'est lu par rien d'autre.

## Dépannage

| Message (`docker logs labeco-frontend`) | Cause |
|---|---|
| `HTTPS obligatoire hors development et test` | `LABECO_TLS_MODE=off` en production |
| `seul le défi ACME est servi` | Pas encore de certificat : `obtain-certificates.sh` |
| `chaîne … non reconnue par les autorités publiques` | Certificat de test, de staging, ou `fullchain.pem` sans intermédiaire |
| `ne couvre pas le nom` | `SHOP_URL` ou `CONSOLE_URL` différent du nom certifié |
| `clé privée … accessible à tous` | `chmod 600` sur `privkey.pem` (et 700 sur les dossiers) |
| `ÉCHEC : nouveau certificat inutilisable, l'ancien reste servi` | Renouvellement défectueux : `check-certs.sh` |
