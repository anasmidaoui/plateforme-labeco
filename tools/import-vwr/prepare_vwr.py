"""Prépare l'export VWR pour le chargement dans les bases LabEco.

Produit des fichiers TSV plats destinés à des tables de transit (`\\copy`), que
le SQL d'import transforme ensuite en lignes normalisées. Ce découpage évite de
faire 31 031 INSERT ligne à ligne et laisse PostgreSQL faire le travail de
résolution des clés.

Sortie dans tools/import-vwr/out/ :
  categories.tsv  — 8 rubriques + 32 catégories
  catalog.tsv     — 31 031 lignes de transit (marque, famille, article, image)
"""
import csv
import hashlib
import json
import pathlib
import re
import sys
import unicodedata
from collections import OrderedDict, defaultdict

csv.field_size_limit(10 ** 9)

ROOT = pathlib.Path(__file__).resolve().parents[2]
SRC = ROOT / "donnees_vwr"
OUT = pathlib.Path(__file__).resolve().parent / "out"
OUT.mkdir(exist_ok=True)

# Pictogrammes Material Symbols par rubrique, pour les cartes de division
ICONS = {
    "Produits pour les sciences de la vie": "biotech",
    "Mobilier de laboratoire": "table_restaurant",
    "Consommables de laboratoire": "colorize",
    "Équipements et Instruments": "cyclone",
    "Chromatographie": "bubble_chart",
    "Santé": "health_and_safety",
    "Environnement contrôlés, Sécurité & EPI": "masks",
    "Gestion des fluides": "water_drop",
}

# Mentions de danger déduites du texte : l'export VWR ne porte pas de colonne
# SGH structurée. Conservateur — on n'étiquette que sur un mot sans ambiguïté.
HAZARD_HINTS = [
    ("inflammable", ("inflammable", "flammable")),
    ("toxique", ("toxique", "toxic", "poison")),
    ("corrosif", ("corrosif", "corrosive")),
    ("irritant", ("irritant", "irritation")),
    ("comburant", ("comburant", "oxidiz", "oxydant")),
    ("environnement", ("dangereux pour l'environnement", "écotoxique")),
]


def slugify(value: str, maxlen: int = 80) -> str:
    v = unicodedata.normalize("NFKD", value or "")
    v = v.encode("ascii", "ignore").decode("ascii").lower()
    v = re.sub(r"[^a-z0-9]+", "-", v).strip("-")
    return v[:maxlen].strip("-") or "item"


def clean(v: str) -> str:
    """Neutralise tabulations et retours ligne : le format de transit est TSV."""
    if not v:
        return ""
    return re.sub(r"[\t\r\n]+", " ", v).strip()


def parse_specs(designation: str) -> str:
    """« Serum, Origine: Animal, Frozen » -> [{label, value}] pour le JSONB.

    Les segments sans « : » sont conservés comme caractéristiques simples.
    """
    items = []
    for seg in (designation or "").split(","):
        seg = seg.strip()
        if not seg:
            continue
        if ":" in seg:
            label, _, value = seg.partition(":")
            label, value = label.strip(), value.strip()
            if label and value:
                items.append({"label": label, "value": value, "mono": False})
        elif len(seg) <= 60:
            items.append({"label": seg, "value": "", "mono": False})
        if len(items) >= 12:
            break
    return json.dumps(items, ensure_ascii=False)


def detect_hazards(text: str) -> str:
    low = (text or "").lower()
    found = [h for h, words in HAZARD_HINTS if any(w in low for w in words)]
    return ",".join(found)


def seeded_qty(ref: str) -> int:
    """Quantité d'amorçage déterministe.

    L'export VWR ne contient aucun stock réel : 87 % des articles sont marqués
    outOfStock, ce qui donnerait un catalogue vide. On amorce donc les articles
    disponibles avec une quantité reproductible, volontairement variable pour
    que les pastilles « stock limité » apparaissent aussi. Ce n'est PAS une
    donnée métier — le stock réel viendra des approvisionnements.
    """
    h = int(hashlib.md5(ref.encode()).hexdigest()[:8], 16)
    return 3 + h % 118


CAS_PATTERN = re.compile(r"(?<![\d-])(\d{2,7})-(\d{2})-(\d)(?![\d-])")


def extract_cas(*texts: str) -> str:
    """Premier numéro CAS valide trouvé dans les textes, sinon chaîne vide.

    L'export VWR n'a pas de colonne CAS : quelques articles le portent dans leur
    nom (« … CAS 342-10-9 »). Le chiffre de contrôle est vérifié — somme des
    chiffres pondérés par leur rang depuis la droite, modulo 10 — pour ne pas
    prendre une référence fournisseur de même forme pour un CAS.
    """
    for text in texts:
        for match in CAS_PATTERN.finditer(text or ""):
            digits, check = match.group(1) + match.group(2), int(match.group(3))
            total = sum((rank + 1) * int(d) for rank, d in enumerate(reversed(digits)))
            if total % 10 == check:
                return match.group(0)
    return ""


def main() -> int:
    rows = list(csv.DictReader(open(SRC / "catalogue_vwr.csv", encoding="utf-8-sig", newline="")))
    print(f"lignes lues : {len(rows)}")

    # --- Catégories : rubrique (niveau 1) -> catégorie (niveau 2) ------------
    rubriques = OrderedDict()
    categories = OrderedDict()
    for r in rows:
        rub = clean(r["rubrique"])
        cat_id = clean(r["categorie_id"])
        if rub and rub not in rubriques:
            rubriques[rub] = slugify(rub)
        if cat_id and cat_id not in categories:
            categories[cat_id] = (clean(r["categorie"]), rub)

    with open(OUT / "categories.tsv", "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, delimiter="\t", lineterminator="\n", quoting=csv.QUOTE_MINIMAL)
        # niveau, slug, nom, slug_parent, icone, vwr_id
        for pos, (rub, slug) in enumerate(rubriques.items()):
            w.writerow([1, slug, rub, "", ICONS.get(rub, "science"), ""])
        for cat_id, (nom, rub) in categories.items():
            w.writerow([2, f"{slugify(nom)}-{cat_id}", nom, rubriques[rub], "", cat_id])
    print(f"categories.tsv : {len(rubriques)} rubriques + {len(categories)} categories")

    # --- Familles : attributs pris sur l'article de position la plus basse ---
    best = {}
    for r in rows:
        fam = clean(r["famille"])
        if not fam:
            continue
        try:
            pos = int(r["position"] or 9999)
        except ValueError:
            pos = 9999
        if fam not in best or pos < best[fam][0]:
            best[fam] = (pos, r)

    # --- CAS par famille : le premier trouvé parmi ses articles ---------------
    cas_by_family = {}
    for r in rows:
        fam = clean(r["famille"])
        if fam and not cas_by_family.get(fam):
            cas_by_family[fam] = extract_cas(
                r["nom_article"], r["designation"], r["famille_nom"], r["description_complete"])

    # --- Fichier de transit : une ligne par article -------------------------
    with open(OUT / "catalog.tsv", "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, delimiter="\t", lineterminator="\n", quoting=csv.QUOTE_MINIMAL)
        for r in rows:
            fam = clean(r["famille"])
            head = best[fam][1]
            fam_nom = clean(head["famille_nom"]) or clean(r["nom_article"]) or f"Famille {fam}"
            desc = clean(head["description_complete"])
            certif = clean(head["certifications"])
            image = clean(head["image_locale"])

            short = fam_nom if len(fam_nom) <= 70 else fam_nom[:67].rsplit(" ", 1)[0] + "…"
            brand = clean(r["fournisseur"])
            cat_id = clean(r["categorie_id"])

            keywords = " ".join(sorted({
                *re.findall(r"[A-Za-zÀ-ÿ0-9]{4,}", fam_nom.lower()),
                *(brand.lower().split() if brand else ()),
            }))[:400]

            try:
                prix = float(r["prix_valeur"] or 0)
            except ValueError:
                prix = 0.0

            w.writerow([
                clean(r["code_article"]),          # 0  cle d'upsert de la variante
                clean(r["reference_vwr"]),         # 1  ref affichee
                clean(r["numero_article_vwr"]),    # 2  sku
                clean(r["reference_fournisseur"]), # 3
                clean(r["designation"]),           # 4
                clean(r["conditionnement"]) or "1 unité",  # 5 packaging
                r["position"] or "0",              # 6
                fam,                               # 7  id famille VWR
                f"{slugify(fam_nom, 60)}-{fam}",   # 8  slug produit
                fam_nom,                           # 9
                short,                             # 10 short_name
                desc,                              # 11
                certif,                            # 12
                parse_specs(head["designation"]),  # 13 specs JSONB
                keywords,                          # 14
                detect_hazards(f"{desc} {clean(head['designation'])}"),  # 15
                brand,                             # 16
                slugify(brand) if brand else "",   # 17
                cat_id,                            # 18
                image,                             # 19 image_locale
                f"{prix:.2f}",                     # 20 prix source EUR
                clean(r["devise"]) or "EUR",       # 21
                clean(r["stock"]),                 # 22
                str(seeded_qty(clean(r["reference_vwr"]))),  # 23 amorcage stock
                cas_by_family.get(fam, ""),        # 24 CAS de la famille
            ])

    print(f"catalog.tsv    : {len(rows)} articles, {len(best)} familles")
    marques = {clean(r['fournisseur']) for r in rows if clean(r['fournisseur'])}
    images = {clean(r['image_locale']) for r in rows if clean(r['image_locale'])}
    print(f"                 {len(marques)} marques, {len(images)} images referencees")
    print(f"                 {sum(1 for c in cas_by_family.values() if c)} familles avec un CAS")
    return 0


if __name__ == "__main__":
    sys.exit(main())
