"""Bilan de complétude du catalogue, par catégorie.

Croise les trois bases : catalog (produits, images, descriptions),
pricing (tarifs) et inventory (stock). Elles sont séparées, donc aucune
jointure SQL n'est possible — on rapproche les identifiants en mémoire.

    python tools/bilan-categories.py
"""
import subprocess
import sys
from collections import defaultdict

PG = "labeco-postgres"


def q(db: str, sql: str) -> list[list[str]]:
    """Exécute une requête et rend les lignes découpées sur la tabulation."""
    out = subprocess.run(
        ["docker", "exec", "-i", PG, "psql", "-U", "labeco", "-d", f"labeco_{db}",
         "-tAF", "\t", "-c", sql],
        capture_output=True, text=True, encoding="utf-8", timeout=180)
    if out.returncode != 0:
        print(out.stderr, file=sys.stderr)
        raise SystemExit(f"échec de la requête sur labeco_{db}")
    return [l.split("\t") for l in out.stdout.strip().splitlines() if l.strip()]


# --- 1. Catalogue : produits par catégorie et qualité éditoriale -------------
cats = q("catalog", """
SELECT c.id, c.slug, c.name,
       COALESCE(par.name, c.name)                               AS rubrique,
       count(DISTINCT p.id)                                     AS produits,
       count(DISTINCT p.id) FILTER (WHERE p.primary_media_id IS NOT NULL) AS avec_image,
       count(DISTINCT p.id) FILTER (WHERE p.description IS NOT NULL
                                      AND length(p.description) > 40)     AS avec_desc,
       count(DISTINCT p.id) FILTER (WHERE p.brand_id IS NOT NULL)         AS avec_marque,
       count(DISTINCT p.id) FILTER (WHERE jsonb_array_length(p.specs) > 0) AS avec_specs,
       count(v.id)                                              AS variantes
FROM category c
LEFT JOIN category par ON par.id = c.parent_id
LEFT JOIN product p    ON p.category_id = c.id AND p.is_active
LEFT JOIN variant v    ON v.product_id = p.id AND v.is_active
WHERE c.level = 2
GROUP BY c.id, c.slug, c.name, par.name
ORDER BY produits DESC;
""")

# --- 2. Rattachement variante -> catégorie ----------------------------------
links = q("catalog", """
SELECT v.id, p.category_id
FROM variant v JOIN product p ON p.id = v.product_id
WHERE v.is_active AND p.is_active;
""")
cat_of_variant = {int(v): int(c) for v, c in links}

# --- 3. Tarifs (base pricing) -----------------------------------------------
priced = {int(r[0]) for r in q("pricing",
    "SELECT variant_id FROM price WHERE valid_to IS NULL;")}

# --- 4. Stock (base inventory) ----------------------------------------------
in_stock = {int(r[0]) for r in q("inventory",
    "SELECT variant_id FROM stock GROUP BY variant_id HAVING SUM(qty_available) > 0;")}

# --- 5. Agrégation ----------------------------------------------------------
per_cat_priced = defaultdict(int)
per_cat_stock = defaultdict(int)
per_cat_total = defaultdict(int)
for vid, cid in cat_of_variant.items():
    per_cat_total[cid] += 1
    if vid in priced:
        per_cat_priced[cid] += 1
    if vid in in_stock:
        per_cat_stock[cid] += 1


def pct(n, d):
    return 100.0 * n / d if d else 0.0


rows = []
for cid, slug, name, rubrique, prod, img, desc, marque, specs, var in cats:
    cid, prod, img, desc, marque, specs, var = map(
        int, (cid, prod, img, desc, marque, specs, var))
    tot = per_cat_total[cid]
    r = {
        "nom": name, "rubrique": rubrique, "produits": prod, "variantes": var,
        "img": pct(img, prod), "desc": pct(desc, prod), "marque": pct(marque, prod),
        "specs": pct(specs, prod),
        "prix": pct(per_cat_priced[cid], tot),
        "stock": pct(per_cat_stock[cid], tot),
    }
    # Score : les quatre critères qui rendent une fiche vendable.
    r["score"] = (r["img"] + r["desc"] + r["prix"] + r["marque"]) / 4
    rows.append(r)

rows.sort(key=lambda x: -x["score"])

TOT_PROD = sum(r["produits"] for r in rows)
TOT_VAR = sum(r["variantes"] for r in rows)
rubriques = sorted({r["rubrique"] for r in rows})

print()
print("=" * 104)
print("BILAN DE COMPLETUDE DU CATALOGUE")
print("=" * 104)
print(f"  {len(rubriques)} rubriques · {len(rows)} categories · "
      f"{TOT_PROD} produits · {TOT_VAR} variantes")
print()
print(f"{'CATEGORIE':<42}{'PROD':>6}{'VAR':>7}{'IMG':>7}{'DESC':>7}"
      f"{'MARQ':>7}{'PRIX':>7}{'STOCK':>7}{'SCORE':>8}")
print("-" * 104)
for r in rows:
    print(f"{r['nom'][:41]:<42}{r['produits']:>6}{r['variantes']:>7}"
          f"{r['img']:>6.0f}%{r['desc']:>6.0f}%{r['marque']:>6.0f}%"
          f"{r['prix']:>6.0f}%{r['stock']:>6.0f}%{r['score']:>7.0f}%")

print()
print("=" * 104)
print("SYNTHESE")
print("=" * 104)

complete = [r for r in rows if r["score"] >= 95]
good = [r for r in rows if 80 <= r["score"] < 95]
partial = [r for r in rows if 50 <= r["score"] < 80]
weak = [r for r in rows if r["score"] < 50]

for label, group in (("COMPLETES (>= 95%)", complete),
                     ("BONNES (80-95%)", good),
                     ("PARTIELLES (50-80%)", partial),
                     ("INSUFFISANTES (< 50%)", weak)):
    n_prod = sum(r["produits"] for r in group)
    print(f"\n{label} : {len(group)} categories, {n_prod} produits "
          f"({pct(n_prod, TOT_PROD):.0f}% du catalogue)")
    for r in group:
        manque = []
        if r["img"] < 95:
            manque.append(f"image {r['img']:.0f}%")
        if r["desc"] < 95:
            manque.append(f"description {r['desc']:.0f}%")
        if r["marque"] < 95:
            manque.append(f"marque {r['marque']:.0f}%")
        if r["prix"] < 95:
            manque.append(f"prix {r['prix']:.0f}%")
        detail = ("  -> manque : " + ", ".join(manque)) if manque else ""
        print(f"   {r['nom'][:44]:<46} {r['produits']:>4} prod{detail}")

# --- Vue par rubrique -------------------------------------------------------
print()
print("=" * 104)
print("PAR RUBRIQUE")
print("=" * 104)
print(f"{'RUBRIQUE':<48}{'CAT':>5}{'PROD':>7}{'VAR':>8}{'SCORE':>8}")
print("-" * 104)
by_rub = defaultdict(list)
for r in rows:
    by_rub[r["rubrique"]].append(r)
for rub, group in sorted(by_rub.items(), key=lambda kv: -sum(x["produits"] for x in kv[1])):
    p = sum(x["produits"] for x in group)
    v = sum(x["variantes"] for x in group)
    s = sum(x["score"] * x["produits"] for x in group) / p if p else 0
    print(f"{rub[:47]:<48}{len(group):>5}{p:>7}{v:>8}{s:>7.0f}%")
