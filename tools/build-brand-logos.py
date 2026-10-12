"""Regénère les logos de la section « Nos marques en stock » de l'accueil.

Les fichiers fournis ont des marges blanches très inégales (BODE n'occupe
qu'un tiers de son image) et parfois un cadre gris (VWR). Chaque logo est
recadré sur son contenu, puis posé sur un canevas blanc commun de 360 x 160
avec une surface visuelle constante : à hauteur égale, un logo carré
écraserait un logo allongé.

    python tools/build-brand-logos.py            # écrit frontend/public/assets/img/marques/
    python tools/build-brand-logos.py --apercu   # + planche de contrôle (couleurs et gris)

Ajouter une marque : déposer l'image dans « logo des marque/ », l'ajouter à
LOGOS ci-dessous, relancer, puis la déclarer dans
frontend/src/app/features/home/home-page.ts.
"""
import pathlib
import sys
import tempfile

import numpy as np
from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parents[1]
SRC = ROOT / "logo des marque"
DEST = ROOT / "frontend" / "public" / "assets" / "img" / "marques"

W, H = 360, 160          # canevas commun, affiché entre 96 et 176 px de large
AREA = 0.30              # part du canevas occupée par un logo de facteur 1
MAX_W, MAX_H = 0.94, 0.86

# Fichier source -> (nom publié, facteur de surface). Le facteur corrige le
# poids visuel : < 1 pour un logo plein (MP, BODE), > 1 pour un logo fin ou
# aéré (Lenz et son erlenmeyer vide). Un logo déjà calé en hauteur ne réduit
# qu'en dessous de la limite MAX_H, d'où le 0,7 de BODE.
LOGOS = {
    "images (2).jpg": ("vwr-collection", 1.2),
    "images (3).png": ("cytiva", 1.0),
    "images (12).png": ("dupont", 1.0),
    "images (13).png": ("sioen", 0.9),
    "images (1).png": ("palbam", 1.0),
    "images.png": ("medicom", 1.0),
    "images (2).png": ("mp-biomedicals", 0.85),
    "images (4).png": ("vitlab", 1.0),
    "images.jpg": ("gemini-bio-products", 1.0),
    "images (5).png": ("bode", 0.7),
    "images (6).png": ("surescreen", 1.0),
    "images (9).png": ("bochem", 1.0),
    "images (7).png": ("tuttnauer", 1.0),
    "images (1).jpg": ("treston", 0.9),
    "images (10).png": ("ahlstrom", 1.0),
    "images (8).png": ("rockland", 1.2),
    "images (11).png": ("lenz", 1.35),
}


def flatten(im: Image.Image) -> np.ndarray:
    im = im.convert("RGBA")
    bg = Image.new("RGBA", im.size, (255, 255, 255, 255))
    return np.asarray(Image.alpha_composite(bg, im).convert("RGB"))


def strip_uniform_edges(a: np.ndarray, tol: int = 14) -> np.ndarray:
    """Retire les lignes de bord uniformes : marges blanches, mais aussi un
    cadre gris. Une ligne n'est retirée que si aucun pixel ne s'écarte de sa
    médiane : l'étoile gris clair de Tuttnauer est conservée."""
    def uniform(line: np.ndarray) -> bool:
        return bool(np.abs(line.astype(int) - np.median(line, axis=0)).max() <= tol)

    while a.shape[0] > 2 and a.shape[1] > 2:
        if uniform(a[0]):
            a = a[1:]
        elif uniform(a[-1]):
            a = a[:-1]
        elif uniform(a[:, 0]):
            a = a[:, 1:]
        elif uniform(a[:, -1]):
            a = a[:, :-1]
        else:
            break
    return a


def normalize(path: pathlib.Path, factor: float) -> Image.Image:
    a = strip_uniform_edges(flatten(Image.open(path)))
    ys, xs = np.nonzero(a.min(axis=2) < 235)
    logo = Image.fromarray(a[ys.min():ys.max() + 1, xs.min():xs.max() + 1])

    w, h = logo.size
    s = (AREA * factor * W * H / (w * h)) ** 0.5
    s = min(s, MAX_W * W / w, MAX_H * H / h)
    size = (max(1, round(w * s)), max(1, round(h * s)))

    canvas = Image.new("RGB", (W, H), (255, 255, 255))
    canvas.paste(logo.resize(size, Image.LANCZOS), ((W - size[0]) // 2, (H - size[1]) // 2))
    return canvas


def contact_sheet(logos: list[Image.Image]) -> pathlib.Path:
    """Grille desktop simulée (cartes de 192 px) : couleurs, puis niveaux de
    gris tels qu'affichés avant le survol."""
    card_w, pad, gap, cols = 192, 16, 16, 6
    img_w = card_w - 2 * pad
    img_h = round(img_w * H / W)
    card_h = img_h + 2 * pad
    rows = -(-len(logos) // cols)
    sheet = Image.new("RGB", (cols * (card_w + gap) + gap, 2 * rows * (card_h + gap) + gap + 30),
                      (243, 246, 251))
    draw = ImageDraw.Draw(sheet)
    for grey in (False, True):
        for i, im in enumerate(logos):
            x = gap + (i % cols) * (card_w + gap)
            y = gap + (rows * grey + i // cols) * (card_h + gap) + 30 * grey
            draw.rounded_rectangle([x, y, x + card_w, y + card_h], 8, fill=(255, 255, 255),
                                   outline=(221, 233, 255))
            shown = im.resize((img_w, img_h), Image.LANCZOS)
            sheet.paste(shown.convert("L").convert("RGB") if grey else shown, (x + pad, y + pad))
    out = pathlib.Path(tempfile.gettempdir()) / "marques-apercu.png"
    sheet.save(out)
    return out


def main() -> int:
    DEST.mkdir(parents=True, exist_ok=True)
    built = []
    for name, (slug, factor) in LOGOS.items():
        src = SRC / name
        if not src.exists():
            print(f"introuvable : {src}", file=sys.stderr)
            return 1
        canvas = normalize(src, factor)
        dest = DEST / f"{slug}.png"
        canvas.quantize(colors=256, method=Image.Quantize.MEDIANCUT).save(dest, optimize=True)
        print(f"{name:<16} -> {dest.name:<24} {dest.stat().st_size // 1024:>3} Ko")
        built.append(canvas)

    if "--apercu" in sys.argv:
        print(f"aperçu : {contact_sheet(built)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
