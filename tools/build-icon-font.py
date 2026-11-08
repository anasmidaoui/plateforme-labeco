"""Regénère le sous-ensemble de la police Material Symbols.

Le site n'embarque que les icônes réellement utilisées : 97 Ko au lieu de
3,9 Mo pour la police complète. À relancer après avoir ajouté une icône dans
un gabarit, sinon elle s'affichera en toutes lettres.

    python tools/build-icon-font.py
"""
import pathlib
import re
import sys
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[1]
SRC = ROOT / "frontend" / "src"
DEST = SRC / "fonts" / "material-symbols-subset.woff2"

UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/120.0 Safari/537.36")

# Un <span class="material-symbols-outlined …"> … </span> complet.
SPAN = re.compile(
    r'<(?:span|i)[^>]*material-symbols-outlined[^>]*>(.*?)</(?:span|i)>', re.S)
BARE = re.compile(r'^\s*([a-z0-9_]+)\s*$')
QUOTED = re.compile(r"'([a-z][a-z0-9_]*)'")

# Les icônes des divisions viennent des données, pas des gabarits : elles sont
# affectées à l'import (tools/import-vwr/prepare_vwr.py) et stockées en base.
DATA_ICONS = re.compile(r'''icon["']?\s*[:=]\s*["']([a-z][a-z0-9_]*)["']''')

# prepare_vwr.py les déclare dans un dictionnaire ICONS = {"Santé": "health_and_safety", …} :
# la clé n'est pas « icon », DATA_ICONS ne les voit donc pas. Sans ce relevé,
# une division dont l'icône n'apparaît dans aucun gabarit s'affiche en
# toutes lettres (« health_and_safety » pour Santé).
IMPORT_ICONS_BLOCK = re.compile(r"ICONS\s*=\s*\{(.*?)\}", re.S)
IMPORT_ICON_VALUE = re.compile(r''':\s*["']([a-z][a-z0-9_]*)["']''')


def collect() -> set[str]:
    names: set[str] = set()

    # .ts aussi : plusieurs composants portent leur gabarit en ligne
    # (rating-stars.ts par exemple), et leurs icônes seraient sinon oubliées.
    for f in list(SRC.rglob("*.html")) + list(SRC.rglob("*.ts")):
        text = f.read_text(encoding="utf-8")
        for content in SPAN.findall(text):
            m = BARE.match(content)
            if m:
                names.add(m.group(1))
            else:
                # Interpolation : {{ cond ? 'expand_less' : 'expand_more' }}
                names.update(QUOTED.findall(content))

    # Icônes portées par les données (divisions du catalogue, accès rapides…)
    importer = ROOT / "tools" / "import-vwr" / "prepare_vwr.py"
    for f in list(SRC.rglob("*.ts")) + [importer]:
        if f.exists():
            names.update(DATA_ICONS.findall(f.read_text(encoding="utf-8")))
    if importer.exists():
        block = IMPORT_ICONS_BLOCK.search(importer.read_text(encoding="utf-8"))
        if block:
            names.update(IMPORT_ICON_VALUE.findall(block.group(1)))

    # Quelques mots-clés attrapés par erreur dans les interpolations.
    noise = {"true", "false", "null", "fr", "ar", "and", "or"}
    return {n for n in names if n not in noise and len(n) > 2}


def main() -> int:
    names = sorted(collect())
    print(f"icônes détectées : {len(names)}")

    url = ("https://fonts.googleapis.com/css2?family=Material+Symbols+Outlined:"
           "opsz,wght,FILL,GRAD@20..48,100..700,0..1,-50..200"
           f"&icon_names={','.join(names)}&display=block")

    req = urllib.request.Request(url, headers={"User-Agent": UA})
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            css = r.read().decode("utf-8")
    except Exception as e:                      # noqa: BLE001
        print(f"échec de la requête Google Fonts : {e}", file=sys.stderr)
        return 1

    m = re.search(r"src:\s*url\(([^)]+)\)", css)
    if not m:
        print("aucune URL de police dans la réponse", file=sys.stderr)
        print(css[:400], file=sys.stderr)
        return 1

    req = urllib.request.Request(m.group(1), headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=60) as r:
        data = r.read()

    if data[:4] != b"wOF2":
        print("le fichier reçu n'est pas un woff2", file=sys.stderr)
        return 1

    DEST.parent.mkdir(parents=True, exist_ok=True)
    DEST.write_bytes(data)
    print(f"écrit : {DEST.relative_to(ROOT)}  ({len(data)/1024:.0f} Ko)")
    print()
    print("icônes incluses :")
    for i in range(0, len(names), 6):
        print("   " + "  ".join(f"{n:<22}" for n in names[i:i + 6]).rstrip())
    return 0


if __name__ == "__main__":
    sys.exit(main())
