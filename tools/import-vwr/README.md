# Import du catalogue VWR

Charge les 31 031 articles de `donnees_vwr/` dans les bases LabEco.

## Exécution

```bash
cd tools/import-vwr
python prepare_vwr.py                       # produit out/*.tsv

P="docker exec -i labeco-postgres psql -U labeco -v ON_ERROR_STOP=1 -q"

# 1. Catalogue
$P -d labeco_catalog < 01_staging.sql
cat out/categories.tsv | $P -d labeco_catalog -c "\copy stg_category FROM STDIN WITH (FORMAT csv, DELIMITER E'\t')"
cat out/catalog.tsv    | $P -d labeco_catalog -c "\copy stg_catalog  FROM STDIN WITH (FORMAT csv, DELIMITER E'\t')"
$P -d labeco_catalog < 01_import_catalog.sql

# 2. Correspondance des identifiants de variantes
docker exec labeco-postgres psql -U labeco -d labeco_catalog -tAc \
  "\copy (SELECT v.id, v.ref, s.src_price, s.src_currency, s.stock_flag, s.seed_qty \
          FROM variant v JOIN stg_catalog s ON s.source_code = v.source_code ORDER BY v.id) \
   TO STDOUT WITH (FORMAT csv, DELIMITER E'\t')" > out/variant_map.tsv

# 3. Prix puis stock : la correspondance est rechargée dans chaque base
for db in labeco_pricing labeco_inventory; do
  $P -d $db < 02_staging_variant_map.sql
  cat out/variant_map.tsv | $P -d $db -c "\copy stg_variant_map FROM STDIN WITH (FORMAT csv, DELIMITER E'\t')"
done
$P -d labeco_pricing   < 02_import_pricing.sql
$P -d labeco_inventory < 03_import_inventory.sql

# 4. catalog-service garde une copie des prix et du stock (variant_offer),
#    rafraîchie toutes les 10 minutes : on la force tout de suite.
docker restart labeco-catalog
```

**Sous Windows (PowerShell)**, ne pas utiliser les redirections `<` / `|` :
PowerShell réencode le texte et abîme les accents. Copier plutôt les fichiers
dans le conteneur et y lancer `psql -f` :

```powershell
docker cp tools/import-vwr/. labeco-postgres:/tmp/import
# puis, pour chaque étape : psql -f /tmp/import/<script>.sql, et pour les
# chargements : \copy <table> FROM '/tmp/import/out/<fichier>.tsv' WITH (FORMAT csv, DELIMITER E'\t')
```

## Résultat obtenu

| Base | Contenu |
|---|---|
| `labeco_catalog` | 40 catégories, 219 marques, 3 045 médias, **3 870 produits**, **31 031 variantes**, 169 mentions de danger |
| `labeco_pricing` | 28 191 prix en DH HT, 28 191 lignes de traçabilité source |
| `labeco_inventory` | 31 031 lignes de stock, 4 015 articles disponibles |

## Pourquoi trois étapes

Les identifiants de variantes sont générés par `catalog-service`. `pricing-service`
et `inventory-service` vivent dans d'autres bases et ne peuvent pas les deviner :
une jointure inter-bases n'existe pas. L'étape 2 exporte donc la correspondance
`variant_id ↔ ref` et la rejoue dans les deux autres bases.

C'est la conséquence concrète du découpage en microservices, et elle se paiera à
chaque import.

## Hypothèses assumées — à confirmer

### Taux de change EUR → MAD : 11,00

Valeur de travail. Elle est enregistrée dans `fx_rate` avec sa date, donc chaque
prix reste justifiable et le recalcul est rejouable avec le taux réel.

### Marge commerciale : 0 %

Aucune politique n'a été définie, le prix de vente est donc le prix VWR converti.
`variant_import_price.margin_pct` attend la grille réelle — marge unique, par
catégorie, ou saisie manuelle.

### Le stock est amorcé, pas importé

L'export marque **27 016 articles sur 31 031 (87 %) en `outOfStock`**. Repris tel
quel, le catalogue serait vide et inutilisable pour une démonstration.

Les articles disponibles reçoivent donc une quantité déterministe entre 3 et 120,
dérivée d'un hachage de la référence (`seeded_qty` dans `prepare_vwr.py`). Cela
produit 4 015 articles disponibles dont 108 sous le seuil bas, ce qui fait
apparaître les trois états de pastille.

**Ce n'est pas une donnée métier.** Le stock réel viendra des approvisionnements.

### 2 840 articles sans prix

Ces articles ont un `prix_valeur` nul dans l'export. Ils sont importés au
catalogue mais n'ont aucun prix : ils ne sont donc pas vendables en l'état. À
traiter — soit obtenir les tarifs, soit les désactiver.

## Ce que l'import ne fait pas

- **Les images ne sont pas servies.** Les 3 045 fichiers sont référencés dans
  `media.storage_key` sous la forme `images/<famille>.jpg`, mais restent dans
  `donnees_vwr/images/` (383 Mo). `media-service` devra monter ce dossier, ou les
  fichiers devront partir vers un stockage objet.
- **Les mentions de danger sont déduites du texte**, pas d'une colonne structurée
  — l'export VWR n'en fournit pas. Seulement 169 produits étiquetés, sur des mots
  sans ambiguïté. Un vrai catalogue de réactifs en compterait bien davantage : les
  phrases H/P devront venir des fiches de données de sécurité.
- **Les spécifications** viennent du champ `designation` de l'article de tête de
  chaque famille, découpé sur les virgules. Correct pour la plupart des lignes,
  approximatif pour certaines.

## Numéros CAS

L'export n'a pas de colonne CAS. `prepare_vwr.py` en extrait des noms et
descriptions d'articles, en vérifiant le chiffre de contrôle pour ne pas prendre
une référence fournisseur de même forme. Résultat sur cet export : **5 familles
seulement**, des peptides. Le catalogue VWR importé est surtout du consommable
et de l'équipement ; la recherche par formule ne servira qu'une fois des
réactifs importés avec leurs données chimiques.

Pour reporter les CAS sur un catalogue **déjà importé** (01_import_catalog.sql
n'écrase pas les produits existants) :

```bash
$P -d labeco_catalog < 01_staging.sql
cat out/catalog.tsv | $P -d labeco_catalog -c "\copy stg_catalog FROM STDIN WITH (FORMAT csv, DELIMITER E'\t')"
$P -d labeco_catalog < 04_enrich_catalog.sql
```

## Idempotence

`variant.source_code` (le `code_article` VWR) et `product.vwr_family_id` sont des
clés naturelles avec index uniques. Un ré-import ne duplique rien : les `INSERT`
portent tous un `ON CONFLICT`. Relancer la chaîne complète est sans danger.
