# LabEco Maroc — plateforme B2B d'équipements de laboratoire

Front Angular, huit services Spring Boot, PostgreSQL. Catalogue de 3 870 produits
et 31 031 conditionnements importés depuis VWR.

```
labeco/
├── frontend/          Angular 21 — boutique + console, 92 tests
├── backend/           11 modules Maven — 8 services, 172 tests
├── db/                schéma consolidé de référence — 42 tables
├── tools/import-vwr/  chaîne d'import du catalogue
├── donnees_vwr/       export source (CSV + 3 045 images, 433 Mo)
├── docker-compose.yml orchestration
└── .env.example       configuration de production, à recopier en .env
```

## Deux façons de lancer

### Développement — infrastructure conteneurisée, code en natif

C'est le mode par défaut, et celui à utiliser au quotidien.

```bash
# Une fois pour toutes, dans le .env LOCAL (jamais celui du serveur) :
#   LABECO_ENVIRONMENT=development
#   COMPOSE_FILE=docker-compose.yml;docker-compose.dev.yml   (« : » sous Linux/macOS)
docker compose up -d        # PostgreSQL, Redis, RabbitMQ, Mailpit, sur 127.0.0.1

cd frontend && npm start              # boutique : http://localhost:4200
cd frontend && npm run start:admin    # console  : http://localhost:4201
```

`docker-compose.yml` seul est la configuration de **production** : rien n'y est
publié sauf nginx. `docker-compose.dev.yml` publie sur 127.0.0.1 les ports dont
le développement natif a besoin (5432, 6379, 5672, 15672, 1025, 8025, 8081 à
8088, 9090) et démarre Mailpit ; il refuse de démarrer hors `development` et
`test`. Redis exige un mot de passe même en développement :
`dev-only-redis-password` par défaut, côté conteneur comme côté cart-service
lancé en natif.

**Deux sites.** La boutique (clients) et la console d'administration (personnel
LabEco) sont deux applications Angular servies à deux adresses : le navigateur
isole leurs sessions, le jeton d'un administrateur n'est jamais stocké par la
boutique. Voir « Boutique et console : deux sites » plus bas.

Pour le backend, chaque service dans son terminal :

```bash
cd backend/services/identity-service  && mvn spring-boot:run   # 8081
cd backend/services/pricing-service   && mvn spring-boot:run   # 8083
cd backend/services/inventory-service && mvn spring-boot:run   # 8084
cd backend/services/catalog-service   && mvn spring-boot:run   # 8082
cd backend/services/cart-service      && mvn spring-boot:run   # 8085
cd backend/services/order-service     && mvn spring-boot:run   # 8086
cd backend/services/billing-service   && mvn spring-boot:run   # 8088
```

Le proxy de `npm start` (`frontend/proxy.conf.json`) envoie chaque préfixe
d'API au bon service, comme nginx en mode conteneurisé.

Le rechargement à chaud d'Angular et le redémarrage de Spring passent mal à
travers un conteneur : on garde le code en natif et on conteneurise seulement
ce qui est pénible à installer.

### Tout conteneurisé

```bash
docker compose --profile full up -d
```

Adresses ci-dessous : poste de développement (`docker-compose.dev.yml`, HTTP,
127.0.0.1). En production, nginx sert les deux sites **en HTTPS** sur leurs
sous-domaines (`SHOP_URL`, `CONSOLE_URL`), le port 80 ne fait que rediriger ;
HTTPS local avec des certificats de test : [`docker/tls/README.md`](docker/tls/README.md).

| Adresse | Contenu |
|---|---|
| http://localhost:8080 | La boutique (clients), servie par nginx |
| http://localhost:8090 | La console d'administration (personnel LabEco), servie par le même nginx |
| http://localhost:8080/api/… | API relayée par nginx : `/api/auth` et `/api/contact` vers identity (et `/api/identity/admin` par la console), `/api/cart` vers cart, `/api/orders` vers order, `/api/quotes` vers quote, `/api/invoices` vers billing, `/api/pricing/admin` et `/api/inventory/admin` vers pricing et inventory, le reste vers catalog |
| http://localhost:8080/vwr/images/… | Les 3 045 images VWR |
| 127.0.0.1:8081 – 8088 | Les huit services, **avec docker-compose.dev.yml seulement** ; en production, joignables par nginx uniquement |
| http://localhost:15672 | Console RabbitMQ, avec docker-compose.dev.yml seulement (`RABBITMQ_USER` / `RABBITMQ_PASSWORD`) |
| http://localhost:8025 | Mailpit, avec docker-compose.dev.yml seulement : les e-mails envoyés par le site (« mot de passe oublié », messages de la page Contact), capturés sans partir |
| http://localhost:3001 | Grafana (profil `monitoring`, voir « Supervision »), sur 127.0.0.1 ou `GRAFANA_BIND` |

Le profil sert à démontrer, tester l'intégration ou déployer. Les services sans
clé `profiles` — les trois briques d'infrastructure — démarrent dans les deux
modes.

**Réseaux.** Chaque conteneur ne rejoint que les réseaux Docker dont il a
besoin, internes sauf deux : `frontend-network` (ports de nginx) et
`egress-network` (sortie SMTP et Gemini, sans échanges entre ses membres).
PostgreSQL ne voit que les 7 services qui ont une base, Redis que cart-service,
Prometheus que les ports de gestion ; RabbitMQ, inutilisé, n'a aucun client.
Schéma et règles : fin de `docker-compose.yml`. Vérification :
`tools/check-compose-isolation.py` (configuration) et
`docker/tests/verify-network.sh` (pile démarrée). Hors `development` et
`test`, `docker/deployment-guard.sh` et `InfrastructureSecretsGuard`
refusent les mots de passe d'infrastructure absents, connus de tous ou de
développement.

## Ce que fait le conteneur du front

Construction en deux étapes : Node compile, **nginx sert**. L'image finale pèse
**81 Mo** au lieu des ~400 Mo qu'occuperait une image Node avec `node_modules`.

nginx y fait trois choses au-delà de servir les fichiers :

1. **Routage SPA** — `/catalogue`, `/produit/xxx` n'existent pas sur le disque,
   tout retombe sur `index.html`.
2. **Relais de l'API** — chaque préfixe de `/api/` est transmis au service qui
   le sert (catalogue, comptes et contact, panier, commandes, factures, saisie
   des prix et du stock). Le navigateur ne voit qu'une seule origine, donc plus
   de CORS.
3. **Images VWR** — `donnees_vwr/images` est monté en lecture seule et servi sur
   `/vwr/`. Ces 383 Mo sont montés et non embarqués : une image Docker n'a pas
   à les transporter.
4. **HTTPS** — nginx termine TLS (1.2 et 1.3 seulement), redirige HTTP vers
   HTTPS et relaie l'API en HTTP sur les réseaux internes. Il écrit lui-même
   les en-têtes `X-Forwarded-*`, que les services ne croient que de son adresse
   (`LABECO_TRUSTED_PROXIES`). Au démarrage, `nginx/bin/labeco-sites.sh` contrôle
   la configuration et les certificats ; hors development et test, il refuse de
   démarrer en HTTP, avec un certificat de test, invalide ou expiré. Les
   certificats Let's Encrypt sont renouvelés par le service `certbot`, et nginx
   se recharge seul. Voir [`docker/tls/README.md`](docker/tls/README.md).

## Images produites

| Image | Taille |
|---|---|
| `labeco-frontend` | 81 Mo |
| `labeco-catalog-service` | 365 Mo |
| `labeco-pricing-service` | 365 Mo |
| `labeco-inventory-service` | 365 Mo |

Les services tournent sur `eclipse-temurin:17-jre-alpine`, **sans JDK ni Maven**,
et **sous un utilisateur non privilégié**. `MaxRAMPercentage` remplace un `-Xmx`
fixe pour que la JVM respecte la limite mémoire du conteneur au lieu de
l'ignorer.

## Polices : auto-hébergées, pas de CDN

Le site ne charge **rien depuis fonts.googleapis.com**. Les polices sont dans
`frontend/src/fonts/` et embarquées par le build avec une empreinte de contenu.

C'était un bug visible : hors ligne ou derrière un réseau filtré, les icônes
Material Symbols s'affichaient **en toutes lettres** — « local_shipping »,
« arrow_forward », « expand_more » — parce que la ligature n'était pas
appliquée faute de police.

| Police | Poids |
|---|---|
| IBM Plex Sans (variable, latin + latin-ext) | 75 Ko |
| Inter (variable, latin + latin-ext) — chiffres et références | 133 Ko |
| JetBrains Mono (variable, latin + latin-ext) — déclarée, plus utilisée | 42 Ko |
| Material Symbols — **sous-ensemble de 118 icônes** | 123 Ko |

La police d'icônes complète pèse **3,9 Mo** ; seules les 118 icônes réellement
utilisées sont embarquées, soit 32 fois moins.

### Ajouter une icône

Après avoir utilisé une nouvelle icône dans un gabarit, il faut régénérer le
sous-ensemble, sinon elle s'affichera en toutes lettres :

```bash
python tools/build-icon-font.py
cd frontend && npm run build
```

Le script lit les gabarits `.html` **et** `.ts` — plusieurs composants portent
leur gabarit en ligne — et suit aussi les icônes venant des données
(`{{ category.icon }}`). Il affiche la liste incluse pour contrôle.

`font-display: block` sur la police d'icônes : pendant son chargement, rien ne
s'affiche plutôt que le nom de la ligature.

### Les images produit sont sous `/vwr/`, pas `/media/`

Angular émet ses polices dans `media/`. La première version de la configuration
nginx servait les images VWR sous `/media/`, ce qui interceptait la requête de
la police d'icônes et répondait 404 — mêmes symptômes. Les images sont donc
servies sous `/vwr/`.

## Logos des marques (accueil)

La section « Nos marques en stock » affiche 17 logos depuis
`frontend/public/assets/img/marques/`. Ce ne sont pas les fichiers fournis
tels quels : `tools/build-brand-logos.py` les recadre (marges, cadre gris du
logo VWR) et les pose sur un canevas commun de 360 × 160 à **surface visuelle
égale** — à hauteur égale, le logo carré de BODE écraserait celui, allongé,
d'Ahlstrom.

### Ajouter une marque

1. Déposer l'image dans `logo des marque/` (dossier source, hors build).
2. L'ajouter au dictionnaire `LOGOS` du script, avec son nom publié.
3. Lancer `python tools/build-brand-logos.py --apercu` et contrôler la planche ;
   ajuster le facteur de surface si le logo paraît trop lourd ou trop léger.
4. Déclarer la marque dans `BRANDS` de
   `frontend/src/core/data/brands.ts` (ordre : nombre de produits) : elle
   apparaît sur l'accueil et sur la page Partenaires.

Les logos sont affichés en couleurs ; au survol, la carte prend une ombre et
le logo un léger zoom.

Ces 17 logos de l'accueil sont distincts de ceux déposés dans la console
(page **Marques**, stockés par catalog-service) : l'accueil ne lit pas encore
ces derniers.


## Commandes utiles

```bash
docker compose ps                        # état des conteneurs
docker compose --profile full build      # reconstruire toutes les images
docker compose --profile full down       # tout arrêter (données conservées)
docker compose down -v                   # tout arrêter ET EFFACER les données

cd frontend && npx ng test labeco --watch=false # 92 tests (boutique, console, code commun)
cd backend  && mvn clean install         # 172 tests
```

## Tester le front rendu

`tools/test-frontend.js` parcourt 24 routes des deux sites (dont la page
Contact, les pages d'information et la connexion de la console) et détecte
automatiquement :

- **les icônes non rendues** — il mesure la largeur du *texte* de chaque
  `.material-symbols-outlined`. Un glyphe fait ~24 px ; si la ligature n'est
  pas appliquée, « local_shipping » en fait plus de 100. Au-delà de 45 px,
  l'icône est signalée.
- les images cassées (`naturalWidth === 0`)
- les erreurs JavaScript et de console
- les requêtes en 4xx / 5xx

```bash
# Playwright n'est pas installable ici (réseau) : on le prend dans le cache npx
NODE_PATH="$HOME/AppData/Local/npm-cache/_npx/e41f203b7505f1fb/node_modules"   node tools/test-frontend.js http://localhost:8080 http://localhost:8090

# Rejouer le cas « Google Fonts injoignable »
OFFLINE_FONTS=1 NODE_PATH=... node tools/test-frontend.js http://localhost:8080
```

Le script sort en code 1 dès qu'un problème est trouvé : utilisable en CI.

Mesurer le **texte** et non la boîte de l'élément est important : dans un
conteneur `flex-col`, un span d'icône s'étire sur toute la largeur alors que le
glyphe reste petit, ce qui produisait de faux positifs.


## Recherche et assistant

**La recherche est faite par `catalog-service`, pas par le navigateur.**

| Endpoint | Rôle |
|---|---|
| `GET /api/catalog/suggest?q=&limit=` | Suggestions pendant la frappe : sans prix ni stock, donc sans appel à pricing ou inventory |
| `GET /api/catalog/products?q=&stock=&sort=&page=&size=` | Page de résultats classée, filtrée et paginée |
| `GET /api/catalog/facets?q=&stock=` | Répartition par division |
| `POST /api/catalog/assistant` | Assistant technique adossé à Gemini (Google), compte connecté requis |

- **Correspondance par préfixe** (`to_tsquery` avec `:*`) : « gants nitr » trouve
  « Gants en nitrile » pendant la frappe, sans accents ni casse.
- **Pertinence** : les mêmes paliers que l'ancien classement du front
  (référence ou CAS exacts, puis contenus, puis nom, puis marque), puis les
  produits disponibles, puis `ts_rank`.
- **Filtre de stock et tri par prix en SQL** grâce à la table `variant_offer`,
  une copie locale des prix et du stock synchronisée depuis pricing-service et
  inventory-service au démarrage puis toutes les 10 minutes
  (`OFFERS_REFRESH_EVERY`). Les cartes, elles, affichent toujours les valeurs
  vivantes des deux services.
- **« Stock immédiat »** veut dire en stock ou stock limité. « Sur commande »
  n'en fait plus partie : avant, le filtre ne retirait rien, puisqu'aucun
  produit réel n'est en rupture franche.
- **Côté front**, les suggestions attendent 200 ms après la dernière frappe, et
  une nouvelle frappe annule la requête en cours. Tout l'état de `/recherche`
  est dans l'URL (`q`, `tri`, `stock`, `page`).

**Assistant IA.** Il interroge le catalogue via deux outils (`search_catalog`,
`get_product`) et propose d'ouvrir une recherche, sans jamais naviguer
d'office. Il s'appuie sur **l'API Gemini** de Google (méthode
`generateContent`, appelée en REST par `GeminiClient`) et est **désactivé tant
que `GEMINI_API_KEY` n'est pas fournie** à catalog-service ; le front retombe
alors sur ses réponses locales. La clé reste côté serveur, dans l'en-tête
`x-goog-api-key`. Le modèle se règle avec `GEMINI_MODEL` (par défaut
`gemini-3.5-flash-lite` : stable, environ 1 s par appel) et la réflexion avec
`GEMINI_THINKING_LEVEL` (`low` par défaut, vide pour un modèle qui ne
l'accepte pas). Un refus de Google (quota, panne) répond 502 et le front prend
le relais.

Chaque question consomme le quota Gemini : l'assistant est **réservé aux
comptes connectés**. catalog-service répond 401 sans jeton client (ou
administrateur), et le panneau affiche à un visiteur « Se connecter » à la
place du champ de saisie. Le bouton ⟳ du panneau ouvre une nouvelle
discussion ; la conversation est aussi effacée à la déconnexion.

```bash
# Natif
GEMINI_API_KEY=... mvn spring-boot:run   # dans backend/services/catalog-service
# Conteneurisé : la variable de l'hôte est transmise par docker-compose.yml
```

## Pièges connus

- **`docker compose down -v` efface le volume** et donc les 31 031 produits. La
  réimportation est scriptée : voir [tools/import-vwr/README.md](tools/import-vwr/README.md).
- **Le nom de projet Docker est figé à `labeco`** dans le compose. Sans cela, il
  serait déduit du nom du dossier et le volume changerait de nom au moindre
  renommage — donc perte des données.
- **Les sondes de santé visent `127.0.0.1`, pas `localhost`.** Dans un conteneur,
  `localhost` résout d'abord en IPv6 alors que nginx et Spring n'écoutent qu'en
  IPv4 : la sonde échouait et le conteneur était marqué `unhealthy` à tort.
- **En natif, `npm start` ne marche que depuis `frontend/`**, plus depuis la racine.
- **Après une mise à jour du front, forcer le rechargement** (Ctrl+Shift+R).
  nginx envoie bien `no-cache` sur `/` et les routes SPA, mais un onglet resté
  ouvert continue d'afficher l'ancienne page tant qu'il n'est pas rechargé.
- **RabbitMQ peut échouer à son tout premier démarrage** (`.erlang.cookie:
  eacces` dans `docker logs labeco-rabbitmq`) : sa sonde de santé, lancée en
  root, a créé le cookie avant le serveur. Sans perte de données, son volume
  étant neuf : `docker compose up -d --force-recreate --renew-anon-volumes rabbitmq`.
- **Les services se retrouvent seuls après un redémarrage de Docker** : PostgreSQL,
  Redis, RabbitMQ et Mailpit sont en `restart: unless-stopped`, et nginx résout
  les services à chaque requête (`resolver` dans `frontend/nginx/labeco-common.conf`). Avant,
  il gardait l'ancienne IP et tout le site répondait 502.

## État du projet

**Opérationnels** — `catalog-service`, `pricing-service`, `inventory-service`,
`order-service`, `identity-service`, `cart-service`, `billing-service`. Le
catalogue est servi, avec recherche plein texte accent-insensible, facettes,
barèmes dégressifs et disponibilité ; l'administration le modifie depuis la
console.

`identity-service` gère les comptes :

| Endpoint | Rôle |
|---|---|
| `POST /api/auth/register` | Inscription d'un laboratoire : organisation (en validation), adresse, propriétaire |
| `POST /api/auth/login` | Connexion ; renvoie un JWT RS256 valable 8 h (`JWT_TTL`), 2 h pour la console (`JWT_ADMIN_TTL`) |
| `GET /api/auth/me` | Profil du porteur du jeton (relu chaque minute par le front : un compte supprimé ou désactivé y perd sa session) |
| `GET/POST /api/auth/me/sites`, `PUT/DELETE /api/auth/me/sites/{id}`, `PUT /api/auth/me/sites/{id}/main` | Sites de livraison du laboratoire connecté ; le site principal ne se supprime pas |
| `GET /api/auth/me/favorites`, `PUT/DELETE /api/auth/me/favorites/{productId}` | Favoris du client connecté, par identifiant de carte produit |
| `POST /api/auth/password-reset` | Envoie par e-mail un lien vers `/mot-de-passe/nouveau?jeton=…` |
| `POST /api/auth/password-reset/confirm` | Nouveau mot de passe, avec le jeton du lien |
| `GET /api/identity/admin/clients` | Console : comptes clients avec leur laboratoire (admin) |
| `POST /api/identity/admin/clients/{id}/organization/validation` | Console : valide le laboratoire du client, avec son encours et son délai de paiement (admin) |
| `PATCH /api/identity/admin/clients/{id}/active` | Console : désactive ou réactive un compte client (admin) |
| `DELETE /api/identity/admin/clients/{id}` | Console : supprime un compte client, et son laboratoire s'il n'en a plus aucun (admin) |

- Mots de passe hachés en **BCrypt** ; e-mail et ICE uniques.
- **5 échecs verrouillent le compte 15 min**, même message pour un e-mail
  inconnu et un mauvais mot de passe.
- **Mot de passe oublié** : lien à usage unique valable 15 min, un e-mail par
  minute au plus. La base ne garde que le hache SHA-256 du jeton. Le nouveau
  mot de passe invalide tous les liens en cours et lève le verrouillage. La
  réponse est la même que l'adresse ait un compte ou non, et l'e-mail part en
  tâche de fond pour que la durée de la réponse ne le trahisse pas non plus.
- **E-mails** : Mailpit en développement. En production, `MAIL_HOST`,
  `MAIL_PORT`, `SPRING_MAIL_USERNAME` / `SPRING_MAIL_PASSWORD` vers un vrai
  serveur SMTP, et `FRONT_URL` pour l'adresse du site dans les liens.
- Les comptes de démonstration (`client@labeco.ma`, `admin@labeco.ma`, mot de
  passe `labeco`) sont créés par `db/demo`, hachés par `pgcrypto`, **en
  développement et en test seulement** (`DemoDataFlywayConfig`, common-security).
  Ailleurs ils ne sont jamais créés, et `LABECO_DEMO_DATA=true` ou `db/demo`
  dans `FLYWAY_LOCATIONS` bloquent le démarrage. La console ne propose le compte
  de démonstration que dans sa compilation de développement (`ng serve admin`).
- **Premier administrateur** d'une base de production : `BOOTSTRAP_ADMIN_EMAIL`
  (une adresse, aucun mot de passe) ; un lien pour choisir le mot de passe y est
  envoyé. Procédure, et désactivation des comptes de démonstration d'une base
  existante : [`ops/README.md`](backend/services/identity-service/ops/README.md).
- **Tous les jetons sont signés en RS256 par identity-service**, avec une clé
  privée RSA qu'il est seul à détenir (secret Docker `jwt_private_key`, monté
  dans son seul conteneur, voir `docker/secrets/README.md`). Les sept autres services
  vérifient avec la clé publique, lue dans le JWKS
  (`GET /.well-known/jwks.json`, variable `JWT_JWKS_URI`) : aucun secret partagé,
  et aucun service autre qu'identity ne peut fabriquer un jeton. Sans clé, une
  clé temporaire sert en développement (les sessions sont alors perdues à
  chaque redémarrage d'identity-service) ; en production, identity-service
  refuse de démarrer.
- **Deux catégories de jetons, jamais interchangeables**, bien que signées par
  la même clé : la session d'une personne (audience `labeco-api`, rôle `client`
  ou `admin`) et le jeton de service (audience = le service appelé, rôle
  `service`, permissions dans `scope`). Une session est refusée sur les routes
  réservées aux services, un jeton de service sur les routes des personnes.
- Le format des jetons (algorithme, émetteur, audiences, claims `role` et `org`)
  est défini une seule fois, dans `common-security` (`JwtKeys`,
  `IdentityPublicKeys`) : qui signe et qui vérifie ne peuvent pas diverger.

`order-service` expose `GET /api/orders`, `POST /api/orders` et
`PATCH /api/orders/{id}/status`. Les totaux sont recalculés côté serveur
(TVA 20 %, franco de port), les transitions de statut sont contrôlées (étape
suivante ou annulation, jamais après livraison) et historisées dans
`order_status_history`. Les 14 commandes de démonstration de `db/demo`
(V1000, V1001) sont retirées par `V1002__remove_demo_orders.sql` : la console
ne montre plus que les vraies commandes, numérotées à partir de
`CMD-<année>-0500`.

**Les commandes exigent un jeton** :

| Qui | Lister / lire | Commander | Changer un statut |
|---|---|---|---|
| Sans compte | 401 | 401 | 401 |
| Client | les commandes **de son laboratoire** (claim `org`) ; celle d'un autre répond 404 | oui, pour son laboratoire | 403 |
| Administrateur | toutes | 403 | oui |

Le laboratoire vient toujours du jeton, jamais du corps de la requête. Côté
front, un 401 sur un appel authentifié ferme la session et renvoie vers la
connexion, et `/commande` demande d'être connecté.

**Les prix d'une commande sont ceux du serveur.** À chaque commande,
order-service redemande à catalog-service (`POST /api/catalog/variants/prices`,
qui interroge pricing-service) le tarif de chaque référence, et applique le
même palier dégressif que le panier (`LinePricing`, miroir de `repriceLine`
dans `cart-service.ts`) :

- prix affiché différent du prix vérifié (modifié entre-temps, ou dans le
  navigateur) → **409, commande refusée** avec le bon prix : le client ne paie
  jamais un autre prix que celui qu'il a vu ;
- référence retirée du catalogue → 400 ; tarifs injoignables → 503, rien n'est
  enregistré ;
- la remise de volume enregistrée est la vraie (prix de base − prix du palier).

Limites connues : catalogue, prix et stock restent publics, ce qui est voulu
pour une vitrine.

### Panier — cart-service (Redis)

Le panier est conservé par le serveur, plus seulement dans le navigateur.

| Endpoint | Rôle |
|---|---|
| `GET /api/cart` | Panier courant : celui du compte (jeton), sinon celui de l'en-tête `X-Cart-Id` |
| `POST /api/cart/lines` | Ajoute une quantité (`{ ref, quantity }`) |
| `PUT /api/cart/lines` | Fixe la quantité ; 0 retire la ligne |
| `PUT /api/cart` | Remplace tout le contenu (reprise d'un panier tenu par le navigateur) |
| `DELETE /api/cart` | Vide le panier (après une commande) |
| `POST /api/cart/merge` | À la connexion : le panier invité rejoint celui du compte, puis disparaît |

- **Sans compte**, le navigateur tire un UUID au hasard (`X-Cart-Id`) : le
  panier survit à la fermeture du navigateur, 30 jours sans modification
  (`CART_GUEST_TTL`). **Connecté**, c'est le panier du compte, retrouvé sur tous
  les appareils, 90 jours (`CART_USER_TTL`).
- Aucun prix n'est stocké : références et quantités seulement. Le front affiche
  le tarif du catalogue, order-service le revérifie à la commande.
- Écritures en `WATCH`/`MULTI`/`EXEC` : deux onglets qui ajoutent en même temps
  s'additionnent au lieu de s'écraser. Limites : 200 lignes, 9 999 par ligne.
- Côté front (`cart-service.ts`), chaque clic s'applique tout de suite puis part
  dans une file ordonnée ; si cart-service ne répond pas, le panier reste sur
  l'appareil et sera renvoyé en entier au prochain échange. À la déconnexion,
  il quitte l'appareil (poste partagé) mais reste sur le compte.

### Facturation — billing-service

| Endpoint | Qui | Rôle |
|---|---|---|
| `GET /api/invoices` | client, admin | Factures du laboratoire du jeton (toutes pour l'admin) |
| `GET /api/invoices/{id}` | client, admin | Facture et ses lignes ; celle d'un autre laboratoire répond 404 |
| `GET /api/invoices/encours` | client, admin | Reste à régler, dont en retard |
| `POST /api/invoices` | admin | Émet la facture d'une commande (`{ orderId }`) |
| `PATCH /api/invoices/{id}/status` | admin | `payee` (avec la référence du règlement) ou `annulee` (motif obligatoire) |

- **Une commande se facture à l'expédition** (statut expédiée ou livrée), une
  seule fois : une facture annulée libère la commande, qui peut être refacturée.
- La facture **recopie** la commande (société, ICE, adresse, lignes, totaux) :
  billing-service la lit dans order-service (`GET /api/orders/{id}/billing`,
  réservé à l'admin) **avec le jeton de l'administrateur** qui facture. Les
  totaux sont vérifiés avant émission (lignes, remise, port, TVA).
- **Numérotation continue sans trou** par année (`FAC-2026-00001`) : un compteur
  incrémenté dans la transaction qui crée la facture, et non une séquence
  PostgreSQL, qui saute des numéros quand une transaction échoue.
- Échéance selon le règlement : compte B2B 30 jours, bon de commande
  administratif 60 jours, virement et carte à réception. « En retard » se
  calcule à la lecture (calendrier marocain), sans tâche planifiée.
- Côté front : bouton **Facturer** sur les commandes expédiées
  (`/admin/commandes`), page **Facturation** (`/admin/factures`) pour encaisser
  ou annuler, rubrique **Factures & encours** dans l'espace client, et facture
  imprimable `/facture/:id` (« Imprimer / enregistrer en PDF »), avec le montant
  en toutes lettres. L'encours affiché dans l'espace client vient de
  billing-service.

### Gestion du catalogue — console d'administration

Chaque donnée est écrite par le service qui la possède ; seules les routes
d'administration exigent un jeton administrateur, la lecture reste publique.

| Endpoint | Service | Rôle |
|---|---|---|
| `GET/PUT /api/catalog/admin/products/{slug}` | catalog | Fiche : désignation, marque (créée si besoin), catégorie, CAS (chiffre de contrôle vérifié), description, points forts, mots-clés, nouveauté, promotion |
| `PATCH /api/catalog/admin/products/{slug}/active` | catalog | Archiver / restaurer (jamais d'effacement) |
| `POST /api/catalog/admin/products` | catalog | Créer une fiche et son premier conditionnement |
| `GET /api/catalog/admin/products/archived`, `/categories` | catalog | Références archivées, catégories de rattachement |
| `GET/POST /api/catalog/admin/brands`, `PUT …/brands/{slug}` | catalog | Marques : liste, ajout, modification du nom et du site (le slug ne change pas) |
| `PUT/DELETE /api/catalog/admin/brands/{slug}/logo` | catalog | Logo : le fichier brut, PNG, JPEG ou WebP reconnu à son contenu, 512 Ko au plus ; gardé en base (`brand_logo`) |
| `GET /api/catalog/brands/{slug}/logo` | catalog | Logo servi publiquement, en cache un an (l'adresse change à chaque nouveau logo) |
| `PUT /api/pricing/admin/prices/{variantId}`, `GET …/history` | pricing | Nouveau prix HT : l'ancien est clos, l'historique gardé ; le barème dégressif suit |
| `GET/PUT /api/inventory/admin/stock/{variantId}` | inventory | Stock par dépôt, seuil d'alerte, délai, réapprovisionnement ; jamais sous les quantités réservées |
| `PUT /api/inventory/admin/supply` | inventory | Délai moyen d'approvisionnement d'un produit (tous ses conditionnements), 1 à 365 jours, ou `null` pour le retirer |
| `GET/POST /api/inventory/admin/warehouses`, `PUT/DELETE /api/inventory/admin/warehouses/{code}` | inventory | Dépôts (page Dépôts de la console) ; un dépôt ne se supprime que vide. Les dépôts et le stock d'exemple de l'import sont retirés par `V2__remove_seed_warehouses.sql` |

Dans `/admin/catalogue` : bouton **Modifier** (panneau fiche, prix & stock par
conditionnement), **Archiver** (ligne ou sélection), **Ajouter un produit**,
**Exporter en CSV** (liste filtrée, lisible par Excel) et liste des références
archivées à restaurer. Les modifications se voient aussitôt dans la boutique ;
la copie locale servant aux tris par prix (`variant_offer`) se resynchronise
dans les 10 minutes. La console est chargée à la demande : les visiteurs ne la
téléchargent pas.

### Stock des commandes — order-service et inventory-service

Le stock suit chaque commande, sans saisie dans la console :

| Étape de la commande | Effet sur le stock (éditeur « Stock par dépôt ») |
|---|---|
| Passée en boutique | La quantité est **réservée** (colonne « Réservé ») : elle n'est plus disponible à la vente |
| Expédiée | Elle **quitte le stock** : « En stock » et « Réservé » baissent ensemble |
| Annulée avant expédition | La réservation est **rendue** : la quantité redevient disponible |
| Annulée après expédition | Rien : la marchandise est partie, on ressaisit le stock si elle revient |

**Les cinq pastilles de disponibilité**, calculées à la lecture (jamais stockées) :

| Pastille | Quand |
|---|---|
| En stock (48h) | Disponible au-dessus du seuil d'alerte ; le délai est celui saisi par dépôt |
| Stock limité | Disponible, mais au seuil d'alerte ou en dessous |
| **Délai moyen : 5 j** | Plus de stock, et un délai moyen est réglé pour le produit (console, onglet « Prix & stock ») : LabEco l'approvisionne à la demande, la référence se commande |
| Sur commande | Plus de stock, pas de délai moyen, mais un réapprovisionnement daté |
| Rupture | Rien de tout cela : la commande est refusée |

Le stock disponible passe toujours avant le délai moyen. Une commande d'un
produit à délai moyen réserve ce qui existe ; le reste doit être en stock pour
l'expédier, comme pour « Sur commande ».

- **Tout ou rien** : si une seule ligne manque de stock, la commande est
  refusée (409, `OUT_OF_STOCK`) avec le nom du produit et la quantité
  disponible, et rien n'est réservé.
- **« Sur commande »** (stock à 0 mais réapprovisionnement prévu) : la commande
  passe, on réserve ce qui existe. Le reste doit être en stock pour expédier,
  sinon l'expédition est refusée (`STOCK_TOO_LOW`) jusqu'à la mise à jour du
  stock.
- **Plusieurs dépôts** : le dépôt le mieux fourni sert d'abord, pour qu'une
  commande parte d'un seul dépôt autant que possible.
- **Appels internes** : order-service appelle `PUT/DELETE
  /api/inventory/internal/orders/{id}/reservation` et `POST
  …/{id}/shipment` avec un jeton de service RS256 qu'identity-service lui
  délivre (`POST /oauth2/token`, secret `ORDER_SERVICE_SECRET`, permission
  `inventory:reserve`, valable cinq minutes) ; inventory-service le vérifie
  avec la clé publique d'identity-service (JWKS). order-service n'en signe
  aucun lui-même. nginx ne relaie pas ces routes. Chaque appel est rejouable
  sans réserver ni retirer deux fois.
- Si inventory-service ne répond pas, ou si identity-service ne peut pas
  délivrer le jeton de service, la commande, l'expédition ou l'annulation
  est refusée (503, `INVENTORY_UNAVAILABLE`) plutôt que d'être enregistrée sans
  toucher au stock. Une commande refusée après la réservation rend aussitôt ce
  qui avait été réservé.

### Avis laboratoires — catalog-service

Un avis n'est jamais inventé ni écrit par n'importe qui :

1. **Qui peut écrire** : un client connecté dont le laboratoire a **reçu** le
   produit, c'est-à-dire qu'une commande contenant l'une de ses références est
   passée à « Livrée ». catalog-service le vérifie auprès d'order-service avec
   le jeton du client (`POST /api/orders/delivered-refs`) : il ne peut se
   renseigner que sur le laboratoire de ce jeton.
2. **Signature** : « type de laboratoire — ville », lus dans le profil du
   compte (`GET /api/auth/me`), jamais le nom du laboratoire.
3. **Modération** : l'avis attend dans la console (**Avis clients**) ; il
   n'apparaît sur la fiche, et ne compte dans la note, qu'une fois publié. Un
   avis modifié par son auteur repasse en attente.
4. **Note du produit** : `product.rating` (moyenne au dixième) et
   `product.review_count` sont recalculés à chaque publication, retrait ou
   modification. La migration `V4__reviews.sql` les a remis à zéro : les notes
   affichées jusque-là ne reposaient sur aucun avis.

| Route | Accès | Rôle |
|---|---|---|
| `GET /api/catalog/products/{slug}/reviews` | public | Avis publiés (50 plus récents) |
| `GET/PUT /api/catalog/my-reviews/{slug}` | client connecté | Peut-il noter ce produit ? Écrire ou modifier son avis (note 1 à 5, titre facultatif, 10 à 2 000 caractères) |
| `GET /api/catalog/admin/reviews` | administrateur | Avis à modérer, publiés, refusés |
| `PUT /api/catalog/admin/reviews/{id}/status` | administrateur | `published` ou `rejected` |

Côté boutique, sans avis publié, la fiche affiche « Aucun avis pour le
moment », les étoiles des cartes produit sont masquées et le tri « Mieux
notés » disparaît. Si order-service ne répond pas, l'avis est refusé (503,
`REVIEWS_UNAVAILABLE`) plutôt qu'accepté sans preuve de livraison.

### Supervision — Prometheus et Grafana

```bash
docker compose --profile full --profile monitoring up -d   # le déploiement fait de même
```

| Adresse | Contenu |
|---|---|
| http://localhost:3001 (serveur : tunnel `ssh -L 3001:127.0.0.1:3001`, ou `http://<adresse Tailscale>:3001` avec `GRAFANA_BIND`) | **Grafana**, utilisateur `GRAFANA_ADMIN_USER`, mot de passe `GRAFANA_ADMIN_PASSWORD` (refusé s'il vaut `admin` en production) |
| http://localhost:9090 | Prometheus brut, avec docker-compose.dev.yml seulement ; en production, ses requêtes se font dans Grafana (Explorer) |

- **Mesures** : chaque service publie `/actuator/prometheus` sur un **port de
  gestion** (port de l'API + 1000 : 9081 à 9088), jamais publié sur l'hôte.
  Prometheus le lit dans le réseau Docker toutes les 15 s et garde 15 jours.
  Le `HEALTHCHECK` des Dockerfiles interroge aussi ce port.
- **Tableaux de bord** (dossier LabEco) : *État des services* (en ligne,
  requêtes, temps de réponse, erreurs 5xx, mémoire, processeur, base, disque,
  routes les plus appelées) et *Activité* (commandes, devis, connexions,
  comptes créés, assistant IA et échecs de Gemini, avis à modérer). Ils sont
  versionnés dans `docker/monitoring/grafana/dashboards/` et se modifient là.
- **Alertes par e-mail** à `ALERT_EMAIL`, par le serveur SMTP de la boutique
  (Mailpit tant que `MAIL_HOST` n'est pas réglé) : service arrêté depuis
  2 min, plus de 5 % d'erreurs 5xx, 95 % des requêtes au-delà de 2 s, mémoire
  Java au-delà de 85 % après nettoyage, disque au-delà de 90 %, au moins
  5 échecs de Gemini en 15 min. Définies dans
  `docker/monitoring/grafana/provisioning/alerting/labeco.yml`.
- **Rien n'agit sur les conteneurs** : la supervision observe et prévient.
  `restart: unless-stopped` relance déjà un service qui plante.
- Mesure métier : `labeco_reviews_pending` (avis à modérer, catalog-service).
  Le reste vient des mesures HTTP standard de Spring Boot
  (`http_server_requests_seconds`, étiquette `application`).

### Historique — console d'administration

Page **Historique** (`/historique` de la console). L'administrateur choisit
d'abord quoi retracer, puis l'élément ; l'adresse garde ces choix
(`?type=commande&id=600`), le lien se partage. Chaque commande de la page
Commandes y mène aussi (icône historique).

| Historique | Ce qu'on y voit | D'où ça vient |
|---|---|---|
| **Une commande** | Dossier complet (client, contact, livraison, facturation, paiement, bon de commande, lignes, montants, transport) et chaque étape datée : passée en ligne, validée, mise en préparation, expédiée, livrée ou annulée, avec le compte qui l'a faite et sa note ; stock réservé, sorti, rendu ; facture émise et réglée | order-service (`GET /api/orders/{id}/history`, table `order_status_history` + colonne `actor`), inventory-service, billing-service |
| **Un produit** | Création de la fiche, chaque modification champ par champ (avant → après), archivage, restauration, évolution des prix de chaque conditionnement | catalog-service (`GET /api/catalog/admin/products/{slug}/history`, table `product_event`), pricing-service |
| **Un stock** | Saisies de la console par dépôt (stock, seuil, délai, réapprovisionnement : avant → après), délai moyen, réservations, sorties à l'expédition, retours à l'annulation, avec un lien vers la commande | inventory-service (`GET /api/inventory/admin/history/{variantId}`, table `stock_event` + `stock_reservation`) |

- L'auteur est l'**e-mail du compte** lu dans le jeton (`Actor.of`, module
  common-security) : le client pour la commande passée, l'administrateur ensuite.
- Le suivi des auteurs et des modifications commence avec ces migrations
  (catalog `V5`, order `V3`, inventory `V5`) : avant, les étapes de commande
  existent sans auteur, et les fiches importées affichent seulement leur date
  de création.
- Rien n'est effacé ni réécrit : l'historique s'ajoute, ligne après ligne.

### Ce qu'un visiteur peut faire

Un visiteur **consulte** le catalogue, les fiches produit, la recherche et les
pages d'information. Toute autre action le mène à la connexion, qui le ramène
ensuite à la page en cours : ajouter au panier, acheter, favoris, panier, devis,
commande, compte, assistant IA, avis, formulaire de contact. Les pages entières
sont gardées par `authGuard` ; les boutons des pages ouvertes par `VisitorGate`.

Sur la fiche produit, la disponibilité cite les **dépôts réels** (page Dépôts
de la console) : ceux qui ont du stock, avec la quantité et leur délai
d'expédition, ou la date du prochain réapprovisionnement
(`POST /api/inventory/availability/warehouses`, repris par catalog-service).

### Contact et pages d'information

- **`/contact`** : formulaire par objet (commercial, commande, SAV, catalogue,
  compte, autre), pré-rempli pour un client connecté. identity-service
  **enregistre** le message puis le **transmet par e-mail** au service client
  (`CONTACT_TO`, réponse directe à l'expéditeur par Reply-To) : un SMTP en panne
  ne perd rien. 3 messages par adresse et par quart d'heure, champ piège contre
  les robots, aucun e-mail envoyé à l'adresse saisie. Les messages se lisent et
  se marquent traités dans `/admin/messages`.
- **Pages du pied de page** : à propos, partenaires, accréditations, dépôts,
  recrutement, mentions légales, CGV, confidentialité, transport des matières
  dangereuses. Une seule mise en page (`features/info`), le contenu dans
  `core/data/info-pages.ts`. Un test vérifie qu'aucun lien du pied de page ne
  renvoie à l'accueil ni vers une route inexistante.

### Boutique et console : deux sites

```
frontend/src/
├── app/      la boutique (clients)            ng serve labeco → 4200   nginx → 8080
├── admin/    la console (personnel LabEco)    ng serve admin  → 4201   nginx → 8090
├── core/     commun : API, modèles, services, données, gardes
└── shared/   commun : pipes, utilitaires, composants, facture imprimable
```

- **Deux origines, deux sessions.** Le navigateur isole le stockage de chaque
  site : une faille sur une page publique de la boutique ne peut pas lire la
  session d'un administrateur, qui n'y est jamais stockée.
- **Chaque site n'ouvre que son rôle.** La connexion envoie le site
  (`space` : `boutique` ou `console`) et identity-service refuse un compte admin
  sur la boutique et un compte client sur la console (403 `WRONG_SPACE`). Le
  contrôle se fait après le mot de passe : un mauvais mot de passe ne révèle
  pas qu'une adresse appartient à un administrateur.
- **Session de la console plus courte** : 2 h (`JWT_ADMIN_TTL`) contre 8 h pour
  la boutique (`JWT_TTL`).
- **La boutique ne relaie pas l'API d'administration** (`/api/catalog/admin`,
  `/api/pricing/admin`, `/api/inventory/admin` y répondent 404). La protection
  réelle reste côté serveur : chaque route d'administration exige le rôle admin.
- **Accès à la console restreignable** : `CONSOLE_ALLOW_FROM` (une plage
  d'adresses, par exemple le réseau des bureaux) ; `all` par défaut.
- **Adresses sans recompiler** : chaque site lit `/env.js` au chargement. En
  développement c'est `public/env.js` (4200 et 4201) ; en conteneur, nginx le
  génère d'après `SHOP_URL` et `CONSOLE_URL`. Les liens d'un site vers l'autre
  (« Retour à la boutique », fiche produit publique, lien vers la console) en
  dépendent.
- Chaque bundle ne contient que son site : la boutique n'embarque rien de la
  console, la console rien du panier ni des pages publiques.
- Un ancien lien `/admin` sur la boutique renvoie vers la console.

### Mise en production

1. **Secrets** : `sh docker/secrets/generate-secrets.sh /etc/labeco/secrets`
   crée les fichiers secrets (clé RSA d'identity-service, secrets des services
   et leurs hachages, mots de passe PostgreSQL, Redis, Grafana), puis
   `check-secrets.sh` les contrôle ; aucun secret dans le `.env`. Rotations et
   révocations : [`docker/secrets/README.md`](docker/secrets/README.md).
   **Configuration** : copier `.env.example` en `.env` (à côté de
   `docker-compose.yml`) et le remplir : `LABECO_SECRETS_DIR`,
   serveur SMTP (`MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, mot de passe dans le fichier `smtp_password`,
   `MAIL_SMTP_AUTH`, `MAIL_STARTTLS`, `MAIL_FROM`), `CONTACT_TO`, et les adresses
   publiques des deux sites, en https : `SHOP_URL` (aussi utilisée pour les liens
   envoyés par e-mail) et `CONSOLE_URL`. Restreindre la console avec
   `CONSOLE_ALLOW_FROM`.
2. **HTTPS** : deux sous-domaines dans le DNS (enregistrements A/AAAA vers le
   serveur), ports 80 et 443 ouverts, `LABECO_TLS_MODE=letsencrypt` et
   `LABECO_TLS_DIR=/etc/labeco/tls` dans le `.env`, puis
   `sh docker/tls/obtain-certificates.sh` (essai à blanc, puis `--production`)
   et `check-certs.sh --online`. HSTS (`LABECO_HSTS_MAX_AGE`) seulement une
   fois le HTTPS validé, par paliers. Procédure complète :
   [`docker/tls/README.md`](docker/tls/README.md).
3. **`LABECO_ENVIRONMENT=production`** : les services **refusent de démarrer**
   tant qu'il reste une clé RSA temporaire, un secret de service de développement, Mailpit ou localhost comme
   serveur SMTP, ou une `FRONT_URL` qui n'est pas une adresse publique en https.
   Le message au démarrage dit laquelle.
4. **Identité de l'entreprise** : remplir chaque `[à compléter]` de
   `frontend/src/core/data/company.ts` — RC, ICE, IF, patente, CNSS,
   capital, siège, RIB, hébergeur, directeur de la publication, adresses des
   dépôts. Ces valeurs s'impriment sur les factures (mentions obligatoires) et
   les mentions légales ; tant qu'elles manquent, la facture le signale à l'écran.
5. **Textes juridiques** : CGV, mentions légales et politique de confidentialité
   décrivent le fonctionnement réel du site mais restent des projets, à faire
   valider par un juriste (politique de retour, juridiction, déclaration CNDP).
6. Données de démonstration : rien à configurer, `LABECO_ENVIRONMENT=production`
   ne les charge jamais (identity-service, order-service). Sur une base qui les a
   déjà reçues : créer le vrai administrateur puis désactiver les comptes de
   démonstration, voir [`ops/README.md`](backend/services/identity-service/ops/README.md).

### Devis — quote-service

| Endpoint | Qui | Rôle |
|---|---|---|
| `POST /api/quotes` | tous (avec ou sans compte) | Demande de devis depuis la boutique ; connecté, elle est rattachée au laboratoire du jeton |
| `GET /api/quotes` | client, admin | Un client lit les devis de son laboratoire, l'administration tous |
| `PATCH /api/quotes/{id}` | admin | Statut et chiffrage (montant HT, remise, validité) depuis la page Devis de la console |

- Référence `DEV-<année>-<n°>` ; une demande arrive « Demande reçue »
  (`brouillon`) et le reste tant qu'elle n'est pas chiffrée.
- Envoyer un devis exige un montant ; la date d'envoi (`issued_at`) et la
  validité (30 jours par défaut) se posent alors. Le délai moyen d'émission du
  tableau de bord en découle.
- Un devis envoyé dont la validité est passée s'affiche « Expiré », sans tâche
  planifiée.
- Anti-robot : champ piège, et 5 demandes par adresse et par heure au plus.

**Manquants** — `api-gateway` et `media-service`. Le relais nginx tient
provisoirement leur rôle en mode conteneurisé.

**Le front** lit le catalogue, la recherche, le panier, les commandes, les
devis, les factures et les comptes sur l'API. Les implémentations `Mock…` ne
servent plus qu'aux tests.
