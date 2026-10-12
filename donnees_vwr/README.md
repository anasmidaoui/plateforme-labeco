# Catalogue VWR — données collectées

Extraction du catalogue produits de **vwr.com (France, langue FR, devise EUR)**.
Les données proviennent de l'API publique du site (`occapi.avantorsciences.com`), la
même que celle utilisée par le site lui-même pour afficher ses pages produits.

**Date de collecte : 14 septembre 2026.** Les prix et surtout les états de stock sont
un instantané à cette date, ils ne sont pas mis à jour automatiquement.

## Chiffres clés

| Mesure | Valeur |
|---|---|
| Articles (lignes du catalogue) | **31 031** |
| Familles de produits | 3 870 |
| Catégories collectées | 32 |
| Rubriques (niveau 1) | 8 |
| Fournisseurs / marques distincts | 219 |
| Images produit téléchargées | 3 045 |
| Articles avec un prix chiffré | 28 191 |
| Articles avec des certifications | 13 112 |

> **Article ≠ famille.** Une *famille* est la fiche produit publiée sur le site
> (ex. « VWR® Beakers, Low Form, Borosilicate 3.3 Glass »). Un *article* est une
> variante vendable de cette famille : une capacité, une taille, un conditionnement
> précis, avec son propre code et son propre prix. Une ligne du catalogue = un article.

## Contenu du dossier

```
donnees_vwr/
├── README.md              ce fichier
├── catalogue_vwr.csv      LE fichier principal : 31 031 articles, 26 colonnes
├── categories.csv         l'arbre complet des catégories du site (641 entrées)
├── categories_cibles.csv  les 32 catégories retenues pour la collecte
├── par_categorie/         le catalogue éclaté en 32 fichiers, mêmes colonnes
├── images/                3 045 images produit (.jpg), nommées <famille>.jpg
└── test_initial/          jeu d'essai sur une seule catégorie (Béchers) + exploration
```

Le dossier est autonome : la colonne `image_locale` du catalogue contient un chemin
relatif (`images/13256802.jpg`) qui fonctionne tel quel depuis ce dossier.

## Comment ouvrir les fichiers

- **Encodage : UTF-8 avec BOM**, séparateur **virgule**, guillemets doubles.
- Les descriptions contiennent des **retours à la ligne à l'intérieur des cellules**.
  Conséquence : un fichier de 31 031 articles fait ~228 000 lignes physiques. Ne comptez
  pas les enregistrements avec `wc -l` ou un éditeur de texte — utilisez un vrai lecteur CSV.
- Excel : *Données ▸ Obtenir des données ▸ À partir d'un fichier texte/CSV* (le
  double-clic direct fonctionne aussi grâce au BOM, mais le passage par l'import
  évite qu'Excel transforme des références en dates).
- Python :
  ```python
  import pandas as pd
  df = pd.read_csv("catalogue_vwr.csv", encoding="utf-8-sig")
  ```

---

# Dictionnaire des données

## `catalogue_vwr.csv` — fichier principal (26 colonnes)

Une ligne = un article vendable. Les colonnes 1 à 5 situent l'article dans
l'arborescence, les colonnes 6 à 13 l'identifient, 14 à 21 décrivent son offre
commerciale, 22 à 26 son contenu éditorial.

### Rattachement

| # | Colonne | Type | Description | Exemple |
|---|---|---|---|---|
| 1 | `rubrique` | texte | Rubrique de niveau 1 du site | `Produits pour les sciences de la vie` |
| 2 | `categorie` | texte | Catégorie collectée (une des 32) | `Sérums` |
| 3 | `categorie_id` | entier | Identifiant VWR de la catégorie | `8116937` |
| 4 | `famille` | entier | Identifiant de la fiche produit parente | `13256802` |
| 5 | `famille_nom` | texte | Nom commercial de la fiche produit | `Foetal bovine serum (FBS), South American origin` |

### Identifiants de l'article

| # | Colonne | Type | Description | Exemple |
|---|---|---|---|---|
| 6 | `code_article` | texte | Code interne unique de la variante (clé primaire) | `EU1915079` |
| 7 | `designation` | texte | Spécifications techniques : capacité, dimensions, origine… | `Serum, Origine du sérum: Animal, Veau, fétal…` |
| 8 | `nom_article` | texte | Libellé commercial de la variante, conditionnement inclus | `FETAL BOVINE SERUM (S.AMERICA ORIGIN) 1 * 100 mL` |
| 9 | `reference_vwr` | texte | Référence catalogue VWR, celle qu'on cite pour commander | `S1810-100` |
| 10 | `numero_article_vwr` | texte | Numéro d'article VWR (référence préfixée du fournisseur) | `BWSTS1810-100` |
| 11 | `numero_materiel` | texte | Numéro matériel SAP, sur 18 chiffres | `000000000001915079` |
| 12 | `fournisseur` | texte | Marque / fabricant | `Biowest` |
| 13 | `reference_fournisseur` | texte | Référence chez le fournisseur (souvent vide) | `S1810-100` |

### Offre commerciale

| # | Colonne | Type | Description | Exemple |
|---|---|---|---|---|
| 14 | `prix` | texte | Prix tel qu'affiché sur le site, format français | `71,50 €` |
| 15 | `prix_valeur` | décimal | Le même prix, exploitable en calcul (point décimal) | `71.5` |
| 16 | `devise` | texte | Toujours `EUR` sur cette collecte | `EUR` |
| 17 | `conditionnement` | texte | Unité de vente à laquelle le prix s'applique | `1 * 100 mL` |
| 18 | `stock` | énum | `inStock` (disponible) ou `outOfStock` | `outOfStock` |
| 19 | `statut_vente` | énum | `ON_SALE` si promotion, vide sinon (283 articles) | `ON_SALE` |
| 20 | `discontinue` | énum | `oui` si l'article est arrêté, vide sinon (243 articles) | `oui` |
| 21 | `position` | entier | Ordre d'affichage de la variante dans sa famille | `2` |

**Le prix s'applique au conditionnement, pas à l'unité.** `71,50 €` pour
`1 * 100 mL` signifie 71,50 € le flacon de 100 mL. Toute comparaison de prix entre
articles doit passer par la colonne `conditionnement`.

### Contenu éditorial

| # | Colonne | Type | Description |
|---|---|---|---|
| 22 | `description_complete` | texte long | Description marketing de la famille : paragraphes, puces (`- …`) et ligne `Certifications: …`. **Contient des retours à la ligne.** Identique pour tous les articles d'une même famille. |
| 23 | `certifications` | texte | Certifications extraites de la description, séparées par des virgules (ex. `ISO 9001, CE`). Vide si aucune. |
| 24 | `image` | URL | Image du produit sur le serveur d'Avantor (lien distant, peut expirer) |
| 25 | `image_locale` | chemin | Chemin relatif de l'image téléchargée : `images/<famille>.jpg`. Vide si aucune image n'était disponible. |
| 26 | `url_famille` | URL | Page produit d'origine sur vwr.com, pour vérification manuelle |

---

## `categories.csv` — arbre des catégories du site (641 entrées, 8 colonnes)

Le menu complet de vwr.com, tel qu'il a été déplié avant de choisir les cibles.
Sert à situer n'importe quelle catégorie dans la hiérarchie.

| Colonne | Description |
|---|---|
| `niveau` | Profondeur dans l'arbre : 0 = racine, 1 = rubrique, 2, 3… |
| `racine` | Rubrique de niveau 1 dont dépend l'entrée |
| `chemin` | Chemin complet, séparé par ` > ` |
| `nom` | Nom de la catégorie |
| `url` | Lien vers la page de catégorie |
| `type` | Nature de l'entrée (catégorie, lien, autre) |
| `id_categorie` | Identifiant VWR, celui qu'on retrouve dans `categorie_id` |
| `a_des_enfants` | `True` si la catégorie a des sous-catégories |

## `categories_cibles.csv` — les 32 catégories collectées (7 colonnes)

La sélection retenue, extraite de l'arbre ci-dessus : c'est l'entrée du crawler.

| Colonne | Description |
|---|---|
| `rubrique` | Rubrique de niveau 1 |
| `rang` | Rang de la catégorie dans sa rubrique |
| `nom` | Nom de la catégorie |
| `id_categorie` | Identifiant VWR |
| `niveau` | Profondeur dans l'arbre |
| `chemin` | Chemin complet depuis la racine |
| `url` | Page de catégorie sur vwr.com |

## `par_categorie/` — le catalogue éclaté (32 fichiers)

Un fichier par catégorie, nommé `<id_categorie>_<nom>.csv`, avec **exactement les
26 colonnes de `catalogue_vwr.csv`**. Leur concaténation reconstitue le catalogue :
même contenu, découpage différent. Utile pour travailler sur une catégorie sans
charger les 50 Mo du fichier central.

## `images/` — 3 045 visuels produit

Fichiers `.jpg` nommés d'après l'identifiant de famille (`13256802.jpg`), donc
**une image par famille, pas par article** : les variantes d'une même fiche
partagent le visuel. 26 187 des 31 031 articles ont une image ; pour les autres,
le site n'en publiait aucune.

## `test_initial/` — jeu d'essai et exploration

Collecte de validation menée sur une seule catégorie (Béchers) avant de lancer les
32, plus le relevé d'exploration du site. Ces fichiers sont conservés pour
traçabilité — **le catalogue complet contient déjà ces données**.

| Fichier | Enregistrements | Colonnes |
|---|---|---|
| `produits_urls.csv` | 40 | `categorie`, `categorie_id`, `page`, `position`, `nom`, `url`, `reference`, `fournisseur`, `resume`, `nb_articles`, `image` — familles relevées en lisant les pages HTML du listing (1re méthode, abandonnée au profit de l'API) |
| `produits_bechers.csv` | 146 | `categorie`, `categorie_id`, `famille`, `code_article`, `nom`, `nom_liste`, `prix`, `nb_articles`, `fournisseur`, `reference_vwr`, `stock`, `description`, `description_complete`, `certifications`, `image`, `image_locale`, `url`, `requete` — niveau **famille** via l'API ; `requete` garde le mot-clé de recherche utilisé |
| `articles_bechers.csv` | 921 | les 26 colonnes du catalogue **sans** `rubrique` — niveau **article**, structure validée ici puis généralisée |
| `buttons.csv` | 732 | `tag`, `role`, `text`, `href`, `absolute_url`, `aria_label`, `title`, `visible` — inventaire des éléments cliquables d'une page, relevé technique de repérage (aucune donnée produit) |

---

# Limites à connaître avant d'exploiter les données

**1. 2 840 articles affichent un prix de 0,00 €.** Ce n'est pas un prix : l'API
renvoie simplement zéro pour ces références (du sérum de veau fœtal n'est pas
gratuit). À traiter comme *prix non communiqué*, donc à **exclure de toute moyenne
ou de tout minimum de prix** — un filtre `prix_valeur > 0` est indispensable.

**2. Six catégories sont tronquées à 300 familles.** Certaines catégories sont hors
d'échelle (Anticorps en annonce plus de 460 000 chez VWR) ; les lire entièrement
aurait demandé des semaines d'appels. Un plafond de 300 familles par catégorie a été
appliqué. Les catégories concernées sont marquées **(tronquée)** dans le tableau de
couverture ci-dessous : pour elles, les données sont un échantillon, pas un
inventaire exhaustif. Les 26 autres catégories sont complètes.

**3. Le site plafonne toute recherche à 40 résultats.** Contournement : chaque
catégorie est découpée en sous-requêtes par facette (fournisseur, attribut) pour
passer sous le plafond, puis les résultats sont dédupliqués par identifiant de
famille. C'est pourquoi le nombre de familles collectées peut différer du total
annoncé par le site.

**4. Les stocks sont très majoritairement `outOfStock`** (27 016 sur 31 031). C'est
l'état renvoyé par l'API pour un visiteur anonyme, sans compte client ni pays de
livraison défini — ce n'est pas nécessairement la disponibilité réelle pour un
client identifié.

**5. `statut_vente` est vide dans 99 % des cas.** Seuls 283 articles portent
`ON_SALE`. Colonne peu exploitable telle quelle.

**6. Les descriptions sont au niveau famille.** `description_complete`,
`certifications`, `image` et `image_locale` sont identiques pour tous les articles
d'une même famille. Pour un comptage par description ou par image, dédupliquer
d'abord sur `famille`.

---

# Couverture par catégorie

| Rubrique | Catégorie | Familles | Articles | Prix médian |
|---|---|---|---|---|
| Chromatographie | Colonnes de préparation des échantillons **(tronquée)** | 300 | 7335 | 817,00 € |
| Chromatographie | Extracteurs automatiques | 8 | 17 | 12 810,00 € |
| Chromatographie | Filtres-seringue | 117 | 1418 | 370,00 € |
| Chromatographie | Plaques d'extraction de phase pour échantillons | 84 | 206 | 546,00 € |
| Consommables de laboratoire | Béchers | 146 | 921 | 69,80 € |
| Consommables de laboratoire | Eprouvettes graduées | 121 | 834 | 53,60 € |
| Consommables de laboratoire | Fioles | 258 | 2190 | 383,00 € |
| Consommables de laboratoire | Tubes de culture | 45 | 209 | 211,00 € |
| Environnement contrôlés, Sécurité & EPI | Chaussures **(tronquée)** | 300 | 4616 | 103,00 € |
| Environnement contrôlés, Sécurité & EPI | Gants et Protection des mains **(tronquée)** | 300 | 1439 | 85,40 € |
| Environnement contrôlés, Sécurité & EPI | Tenue de travail | 243 | 3098 | 58,80 € |
| Environnement contrôlés, Sécurité & EPI | Vêtements à usage unique **(tronquée)** | 300 | 1451 | 363,00 € |
| Gestion des fluides | Pompes centrifuges | 22 | 105 | 1 590,00 € |
| Gestion des fluides | Pompes de transfert/fûts | 93 | 276 | 555,00 € |
| Gestion des fluides | Pompes à membrane | 17 | 64 | 708,00 € |
| Gestion des fluides | Pompes à seringues | 7 | 22 | 3 980,00 € |
| Mobilier de laboratoire | Bancs pour vestiaires | 5 | 14 | 1 460,00 € |
| Mobilier de laboratoire | Plans de travail | 59 | 693 | 2 350,00 € |
| Mobilier de laboratoire | Étagères | 80 | 639 | 365,00 € |
| Mobilier de laboratoire | Étagères et Racks pour vestiaires | 16 | 77 | 2 180,00 € |
| Produits pour les sciences de la vie | Anticorps **(tronquée)** | 300 | 365 | 495,00 € |
| Produits pour les sciences de la vie | Compléments alimentaires et antibiotiques | 261 | 499 | 279,00 € |
| Produits pour les sciences de la vie | Cytokines, Facteurs de Croissance et Inhibiteurs **(tronquée)** | 300 | 606 | 510,00 € |
| Produits pour les sciences de la vie | Sérums | 126 | 415 | 275,00 € |
| Santé | Bioprocédés en amont | 36 | 100 | 174,00 € |
| Santé | Chimie et Immunoessai | 87 | 166 | 1 160,00 € |
| Santé | Tests de dépistage de drogues | 13 | 31 | 65,30 € |
| Santé | Tests sérologiques | 28 | 235 | 187,00 € |
| Équipements et Instruments | Autoclaves et Stérilisateurs | 38 | 168 | 13 300,00 € |
| Équipements et Instruments | Balances d'humidité | 22 | 42 | 1 710,00 € |
| Équipements et Instruments | Balances de laboratoire | 108 | 2675 | 12 160,00 € |
| Équipements et Instruments | Mini-centrifugeuses | 30 | 105 | 3 980,00 € |
| **Total** | **32 catégories** | **3870** | **31031** | |

---

# Reproduire ou compléter la collecte

Les scripts sont dans `../vwr_crawler/` (Python 3 + Playwright, `pip install -r
requirements.txt`). L'enchaînement :

| Étape | Script | Produit |
|---|---|---|
| 1 | `menu_categories.py` | `categories.csv` — déplie l'arbre du site |
| 2 | `choisir_categories.py` | `categories_cibles.csv` — sélectionne les 32 cibles |
| 3 | `collecte_tout.py` | `par_categorie/*.csv` puis `catalogue_vwr.csv` |
| 4 | `telecharge_images.py` | `images/` + la colonne `image_locale` |
| 5 | `exporte_site.py` | les JSON du site de démonstration |

La collecte est reprenable : une catégorie déjà écrite dans `par_categorie/` est
sautée au relancement. Une pause de 0,4 s est respectée entre deux appels à l'API.
Pour aller au-delà des 300 familles, modifier `PLAFOND_FAMILLES` dans
`collecte_tout.py`.
