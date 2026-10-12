# Architecture de la base de données — LabEco Maroc

PostgreSQL 16+. Les fichiers s'exécutent dans l'ordre numérique.

| Fichier | Contenu |
|---|---|
| `01_extensions_types.sql` | Extensions, configuration de recherche française sans accents, types énumérés |
| `02_catalogue.sql` | Catégories, produits, variantes, médias, danger, lots, documents, avis |
| `03_prix_stock.sql` | TVA, barèmes dégressifs, listes de prix, change, entrepôts, stock, frais de port |
| `04_identite.sql` | Comptes laboratoires, sites, utilisateurs, sessions, favoris |
| `05_commerce.sql` | Panier, devis, commandes, factures, imports, audit |
| `06_vues_api.sql` | Vues et fonctions qui exposent le schéma dans la forme attendue par le front |

```bash
for f in db/0*.sql; do psql -d labeco -v ON_ERROR_STOP=1 -f "$f"; done
```

## Pourquoi PostgreSQL

Quatre besoins du projet le désignent sans hésitation :

1. **Recherche accent-insensible.** Le catalogue se cherche en « acetonitrile » et doit trouver « acétonitrile ». La configuration `fr_unaccent` déclarée en `01` combine `unaccent` et le stemmer français, et alimente une colonne `tsvector` indexée en GIN.

   Cette colonne est maintenue par **trigger** et non par une expression `GENERATED`. Raison vérifiée sur PostgreSQL 16 : `array_to_string()`, nécessaire pour indexer le tableau `keywords`, est `STABLE` et non `IMMUTABLE` — une colonne générée la refuse. La configuration `fr_unaccent`, elle, passe sans problème.
2. **Spécifications hétérogènes.** 32 catégories qui n'ont rien en commun — des gants nitrile et une colonne HPLC ne partagent aucun attribut. `JSONB` indexé évite 200 colonnes vides sans renoncer aux requêtes.
3. **Montants exacts.** `NUMERIC` partout. Un `float` sur des prix fait dériver les totaux de facture.
4. **Intégrité déclarative.** Clés étrangères, `CHECK`, index uniques partiels : les règles tiennent dans la base, pas seulement dans le code applicatif.

## La décision structurante : produit ≠ variante

L'export VWR contient **3 870 familles pour 31 031 articles**, et les **3 045 images sont nommées par famille**. La conclusion est sans ambiguïté :

- une **famille** est un produit — « Acétonitrile qualité gradient HPLC » ;
- un **article** en est une variante de conditionnement — 1 L, 2,5 L, 5 L — avec sa référence, son prix et son stock propres.

```
category ──< product (famille, 3 870) ──< variant (article, 31 031)
                 │                              ├──< price     (par liste tarifaire)
                 ├──< product_media             ├──< stock     (par entrepôt)
                 ├──< product_hazard            └──< lot ──< document (CoA)
                 └──< document (FDS, fiche technique)
```

**Conséquence sur le front, à traiter.** L'interface `Product` de `catalog.ts` est plate : elle porte à la fois `slug`/`name` (niveau famille) et `ref`/`packaging`/`price` (niveau article). La vue `v_product_card` la reproduit telle quelle, une ligne par variante — le catalogue et la recherche fonctionnent donc sans modification.

En revanche la **fiche produit a besoin d'un sélecteur de conditionnement**. Sans lui, trois formats d'acétonitrile apparaissent comme trois produits distincts. C'est le seul changement d'interface qu'impose ce schéma.

## Trois règles qui protègent les données

### 1. Les prix sont historisés, jamais écrasés

`price` porte `valid_from` / `valid_to`. Un changement de tarif clôt la ligne courante et en ouvre une nouvelle. Un index unique partiel garantit un seul prix actif par couple (liste, variante) :

```sql
CREATE UNIQUE INDEX price_current_idx
  ON price (price_list_id, variant_id) WHERE valid_to IS NULL;
```

### 2. Devis et commandes figent leurs lignes

`order_line` recopie `ref_snapshot`, `name_snapshot`, `unit_price_ht` et `tax_rate`. On ne rejoint **jamais** `price` pour réafficher une commande passée : sinon une hausse tarifaire réécrit rétroactivement l'historique et les factures cessent d'être justifiables. Même logique pour les adresses, recopiées sur la commande plutôt que référencées.

### 3. Les compteurs sensibles sont calculés

L'encours d'un compte vient de la vue `v_organization_credit`, pas d'une colonne incrémentée. Un compteur dénormalisé finit toujours par diverger de la comptabilité. `product.rating` et `review_count` restent en colonnes (lecture massive, écriture rare) mais doivent être rafraîchis par déclencheur sur `review`.

## Correction apportée au modèle utilisateur

`src/core/models/user.ts` place aujourd'hui `company`, `ice`, `creditLimit` et `accountManager` sur **l'utilisateur**. En B2B ces attributs appartiennent au **compte laboratoire** : trois acheteurs d'un même CHU partagent une raison sociale, un ICE et un encours uniques. Les laisser sur l'utilisateur produirait trois encours pour un seul client.

Le schéma les déplace donc sur `organization`, et distingue deux rôles :

- `app_user.role` — rôle plateforme (`client` / `admin`), celui que lisent les guards ;
- `app_user.org_role` — rôle dans le compte (`proprietaire`, `acheteur`, `approbateur`, `lecteur`), qui porte les droits d'achat évoqués dans l'espace client.

Une contrainte `CHECK` interdit les états incohérents : un client a toujours une organisation, un admin LabEco n'en a jamais.

## Reprise des données VWR

`variant.source_code` (le `code_article`) est la clé d'upsert : le ré-import est idempotent. `import_batch` et `import_error` conservent la trace de chaque passage — 31 031 lignes ne passent jamais du premier coup.

Quatre écarts entre l'export et ce que le site doit afficher :

| Constat dans l'export | Traitement |
|---|---|
| Prix **100 % en EUR**, site en DH | `variant_import_price` garde le montant source, la devise, le taux `fx_rate` et la marge appliquée. Le prix de vente en MAD vit dans `price`. |
| **87 % `outOfStock`** (27 016 / 31 031) | Ne pas importer tel quel : le catalogue paraîtrait vide. `stock` est alimenté par entrepôt à partir des approvisionnements réels ; l'indicateur VWR ne sert que d'amorçage. |
| **15,6 % sans image**, images par famille | `product.primary_media_id` est nullable ; prévoir un visuel générique par catégorie. |
| `statut_vente` et `discontinue` **vides à 99 %** | Colonnes ignorées à l'import. `is_discontinued` se déduit de l'absence de prix ou de tarif nul. |

Les 3 045 images, dédupliquées par `media.checksum`, tiennent dans 383 Mo — à servir depuis un stockage objet, pas depuis la base.

## Points à arbitrer

1. **Périmètre du catalogue.** Importer les 31 031 articles ou se limiter aux 32 catégories de `categories_cibles.csv` ? Le second choix donne un catalogue crédible et beaucoup plus rapide à qualifier.
2. **Politique de marge.** `variant_import_price.margin_pct` existe mais aucune règle n'est définie : marge unique, par catégorie, ou grille manuelle ?
3. **Isolation multi-comptes.** Avec `RLS` sur `order`, `quote` et `cart`, PostgreSQL garantit qu'un compte ne peut pas lire les commandes d'un autre même en cas de faille applicative. Recommandé dès que le portail multi-centres ouvre.
4. **Approbation des achats.** Le rôle `approbateur` existe ; le circuit de validation (seuil de montant, notification) reste à spécifier.

## Extensions prévues, non incluses

Fournisseurs et achats (`supplier`, `purchase_order`), transporteurs et expéditions détaillées, conversations de l'assistant IA, internationalisation FR/AR des libellés catalogue (table `product_translation`).
