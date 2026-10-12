# LabEco Maroc — Backend

Services du cœur métier de la plateforme B2B, en Spring Boot 3.5.3 / Java 17,
organisés en projet Maven multi-modules.

## Démarrer

Le `docker-compose.yml` est **à la racine du projet**, pas ici : il orchestre
aussi le front.

### Mode développement (défaut)

```bash
docker compose up -d          # PostgreSQL, Redis, RabbitMQ seuls
mvn clean install             # compile les 11 modules et joue les tests

cd services/catalog-service
mvn spring-boot:run           # http://localhost:8082/actuator/health
```

### Mode tout conteneurisé

```bash
docker compose --profile full up -d
```

Front sur **http://localhost:8080**, services sur 8081–8088. Voir le README
racine pour le détail.

## Modules

### Bibliothèques partagées

| Module | Rôle |
|---|---|
| `common-core` | `Money`, `BusinessException`, types transverses |
| `common-security` | Format et vérification des JWT (`JwtKeys`), auteur d'un appel (`Caller`), API publique à routes d'administration (`AdminRoutes`), refus de démarrer en production avec une configuration de développement (`DeploymentGuard`) |
| `common-events` | Contrats des événements inter-services |

### Services

| Service | Port | Base | Responsabilité |
|---|---|---|---|
| `identity-service` | 8081 | `labeco_identity` | Comptes laboratoires, sites, utilisateurs, sessions |
| `catalog-service` | 8082 | `labeco_catalog` | Produits, variantes, catégories, danger, documents |
| `pricing-service` | 8083 | `labeco_pricing` | Listes tarifaires, barèmes dégressifs, TVA, frais de port |
| `inventory-service` | 8084 | `labeco_inventory` | Stock par entrepôt, réservations |
| `cart-service` | 8085 | Redis | Paniers vivants |
| `order-service` | 8086 | `labeco_order` | Commandes, cycle de vie, orchestration |
| `quote-service` | 8087 | `labeco_quote` | Devis proforma B2B |
| `billing-service` | 8088 | `labeco_billing` | Factures, encours |

## Structure d'un service

```
services/catalog-service/
├── src/main/java/ma/labeco/catalog/
│   ├── api/                contrôleurs REST, DTO, validation
│   ├── application/        cas d'usage
│   ├── domain/             entités et règles métier — sans Spring, sans JPA
│   ├── infrastructure/     dépôts, clients, bus d'événements
│   └── config/
├── src/main/resources/
│   ├── application.yml
│   └── db/migration/       Flyway
└── src/test/java/...
```

Le paquet `domain` ne connaît ni HTTP ni SQL. C'est ce qui permet de tester les
règles sans base : `PriceCalculatorTest` et `OrderTotalsCalculatorTest` tournent
en quelques centièmes de seconde.

## Une base par service

Chaque service possède sa base et personne d'autre n'y écrit. La conséquence
la plus visible : **les clés étrangères qui traversent une frontière de service
disparaissent**.

```sql
-- Dans order-service, organization_id est un simple bigint :
organization_id  bigint NOT NULL,   -- identity-service, sans FK
```

PostgreSQL ne garantit plus cette intégrité — c'est l'application qui en
répond. C'est le prix du découpage, et il faut l'assumer consciemment : chaque
commentaire `sans FK` dans les migrations marque un endroit où une donnée
orpheline devient possible.

`db/migration/V1__init.sql` de chaque service est l'extrait du schéma consolidé
(`../db/`) correspondant à son périmètre : 39 tables au total.

| Base | Tables |
|---|---|
| `labeco_identity` | 7 |
| `labeco_catalog` | 15 |
| `labeco_pricing` | 8 |
| `labeco_inventory` | 3 |
| `labeco_order` | 3 |
| `labeco_quote` | 2 |
| `labeco_billing` | 1 |

Les sept migrations ont été exécutées contre PostgreSQL 16 et la recherche
plein texte a été testée fonctionnellement (« acetonitrile » trouve
« Acétonitrile », le CAS et les mots-clés sont indexés, le trigger se
rafraîchit à l'UPDATE).

## Règles métier implémentées

Deux services portent déjà leur logique, avec tests :

- **`pricing-service`** — barème dégressif 1/5/10/25 unités pour 0/−4/−9/−14 %,
  résolution du palier, prix par palier, économie de volume. 9 tests.
- **`order-service`** — TVA marocaine 20 %, franco de port au-delà de 3 000 DH HT
  sinon 180 DH, cumul multi-lignes. 7 tests.

Le franco s'apprécie sur le montant **remisé**, pas sur le brut : un client ne
doit pas franchir le seuil grâce à une remise qu'il ne paie pas.

Depuis, les autres services ont aussi leur API, chacun avec ses tests :

- **`cart-service`** — panier invité (`X-Cart-Id`) ou de compte (jeton) dans
  Redis, fusion à la connexion, écritures concurrentes en WATCH/MULTI/EXEC.
- **`billing-service`** — factures recopiées de la commande à l'expédition,
  numérotation continue sans trou par année, échéances par mode de règlement,
  encours.
- **`catalog-service`, `pricing-service`, `inventory-service`** — routes
  `/admin` (jeton administrateur) pour modifier les fiches, les prix
  (historisés) et le stock par dépôt ; la lecture reste publique.
- **`identity-service`** — messages de la page Contact, enregistrés puis
  transmis au service client.

Seul `quote-service` reste un squelette : les devis sont simulés par le front.
Le détail des API est dans le README racine, section « État du projet ».

## API du catalogue

`catalog-service` sert les 31 031 articles importés depuis VWR.

| Route | Réponse |
|---|---|
| `GET /api/catalog/products` | Page de cartes produit. Paramètres : `q`, `category`, `brand`, `sort`, `page`, `size` (plafonné à 96) |
| `GET /api/catalog/products/{slug}` | Fiche complète avec **tous les conditionnements** et leur barème |
| `GET /api/catalog/categories` | Les 8 divisions avec leur nombre de produits |
| `GET /api/catalog/facets` | Compteurs par catégorie et par marque, sur le filtre courant |

Les noms de champs reprennent l'interface `Product` du front : aucune traduction
côté Angular.

### Une carte par famille, pas par article

La liste retourne **3 870 cartes** et non 31 031 : une par famille, avec son
conditionnement de plus petite position et un `variantCount`. Sans cela, une
recherche sur « sérum » renverrait vingt-sept fois le même produit.

C'est un écart assumé avec ce que décrit `db/README.md`, qui annonçait une ligne
par variante. La fiche produit expose la liste complète des conditionnements —
c'est là que le choix se fait.

### Prix et stock : un appel par page, jamais par ligne

`catalog-service` ne détient ni les tarifs ni le stock. Il appelle
`pricing-service` et `inventory-service` **une fois par page**, avec la liste
des variantes concernées :

```
POST /api/pricing/prices        { "variantIds": [1, 2, 3, ...] }
POST /api/inventory/availability { "variantIds": [1, 2, 3, ...] }
```

Une requête par ligne donnerait 72 appels pour une page de 24 produits. Le POST
est délibéré : la liste d'identifiants dépasse vite la longueur d'une URL.

Ces appels passent par `PricingPort` et `InventoryPort`. Le jour où
`catalog-service` maintiendra un modèle de lecture alimenté par les événements
`PriceChanged` et `StockLevelChanged`, seuls les adaptateurs changent.

### Dégradation vérifiée

Si un service voisin ne répond pas, l'adaptateur renvoie une carte vide et
journalise un avertissement. Testé en arrêtant `pricing-service` : le catalogue
répond **HTTP 200 en 0,14 s** avec `price: null`, le stock continue d'être servi.
Un catalogue sans prix reste consultable ; un catalogue en erreur 500 ne l'est
pas.

### Pourquoi du SQL et pas JPA

`catalog-service`, `pricing-service` et `inventory-service` lisent via
`JdbcClient`, avec `ddl-auto: none`. Ces services renvoient des projections, pas
des agrégats à modifier : mapper quinze tables en entités pour n'en lire que des
colonnes coûterait plus que ça ne rapporte. Les services d'écriture (commande,
devis) justifieront JPA.

### Démarrage

```bash
docker compose up -d
(cd services/pricing-service   && mvn spring-boot:run)   # 8083
(cd services/inventory-service && mvn spring-boot:run)   # 8084
(cd services/catalog-service   && mvn spring-boot:run)   # 8082

curl "http://localhost:8082/api/catalog/products?q=acetonitrile&size=3"
```

## Java 17 plutôt que 21

Le JDK 21 est installé sur la machine, mais `JAVA_HOME` pointe sur le 17 et
Maven tourne dessus. Cibler 17 évite tout bricolage d'environnement. Pour
passer à 21 : faire pointer `JAVA_HOME` sur le JDK 21 et remplacer
`<java.version>17</java.version>` dans le POM racine.

## Reste à faire

- API de `quote-service` (devis proforma)
- `api-gateway` / BFF pour l'Angular
- Publication et consommation des événements (RabbitMQ + pattern outbox)
- Tests d'intégration sur base réelle (Testcontainers)
- Import du catalogue VWR vers `catalog-service`
