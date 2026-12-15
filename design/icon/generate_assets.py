#!/usr/bin/env python3
"""Regenerate Enclave launcher assets from the Concept 6 masters (ENC-483).

Masters: ic_launcher_foreground.svg / ic_launcher_monochrome.svg (108x108,
delivered geometry as-is, no scaling -- see ENC-483 scale adjudication).
Outputs (legacy densities, Play PNG, preview sheet) are rendered from the
masters, never from a presentation image.

No legacy density webps: app minSdk is 34, so every supported device
uses the adaptive icon (mipmap-anydpi-v26 vectors) and pre-API-26
fallback mipmaps are unreachable. The Play PNG below is still required
by Play Console (512x512). Tile mapping for Play/preview: the adaptive
108dp canvas displays as its central 72x72dp crop, scaled to the tile
size on the #181A20 background.

Requires: inkscape, Pillow (pip: Pillow). Run from anywhere:
    python3 design/icon/generate_assets.py
"""
import subprocess
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
DESIGN = ROOT / "design" / "icon"
RES = ROOT / "app" / "src" / "main" / "res"
BG = (24, 26, 32, 255)  # #181A20
SS = 2160  # 108 * 20 supersample render size


def render_master(svg: Path, size: int) -> Image.Image:
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp) / "render.png"
        subprocess.run(
            ["inkscape", f"--export-type=png", f"--export-filename={out}",
             f"--export-width={size}", f"--export-height={size}", str(svg)],
            check=True, capture_output=True,
        )
        return Image.open(out).convert("RGBA").copy()


def resize(img: Image.Image, size: int) -> Image.Image:
    return img.resize((size, size), Image.LANCZOS)


def crop72(img: Image.Image) -> Image.Image:
    """Central 72x72 of the 108 canvas (18 inset per side)."""
    w = img.size[0]
    lo = w * 18 // 108
    hi = w - lo
    return img.crop((lo, lo, hi, hi))


def circle_mask(size: int) -> Image.Image:
    ss = 4
    m = Image.new("L", (size * ss, size * ss), 0)
    d = ImageDraw.Draw(m)
    d.ellipse([0, 0, size * ss - 1, size * ss - 1], fill=255)
    return m.resize((size, size), Image.LANCZOS)


def apply_mask(img: Image.Image, mask: Image.Image) -> Image.Image:
    out = img.convert("RGBA").copy()
    out.putalpha(mask)
    return out


def tile(fg_at_tile: Image.Image, size: int, circle: bool = False) -> Image.Image:
    base = Image.new("RGBA", (size, size), BG)
    art = resize(fg_at_tile, size)
    base.alpha_composite(art)
    return apply_mask(base, circle_mask(size)) if circle else base


def save_webp(img: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, format="WEBP", lossless=True)


def mask_image(kind: str, size: int) -> Image.Image:
    ss = 4
    s = size * ss
    m = Image.new("L", (s, s), 0)
    d = ImageDraw.Draw(m)
    if kind == "circle":
        d.ellipse([0, 0, s - 1, s - 1], fill=255)
    elif kind == "squircle":
        d.rounded_rectangle([0, 0, s - 1, s - 1], radius=int(s * 0.30), fill=255)
    elif kind == "rounded-square":
        d.rounded_rectangle([0, 0, s - 1, s - 1], radius=int(s * 0.18), fill=255)
    elif kind == "teardrop":
        inset = int(s * 0.11)
        d.ellipse([0, inset, s - inset, s - 1], fill=255)
        d.polygon([(s // 2, inset), (s - 1, 0), (s - 1, s // 2)], fill=255)
    else:
        raise ValueError(kind)
    return m.resize((size, size), Image.LANCZOS)


def main() -> None:
    fg_full = render_master(DESIGN / "ic_launcher_foreground.svg", SS)
    mono_full = render_master(DESIGN / "ic_launcher_monochrome.svg", SS)
    fg_crop = crop72(fg_full)
    mono_crop = crop72(mono_full)

    play = tile(fg_crop, 512)
    play.save(ROOT / "app" / "src" / "main" / "ic_launcher-playstore.png")

    # ---- Preview sheet (ENC-483 acceptance): 512px mask tiles + 48dp density row.
    try:
        font = ImageFont.load_default(size=28)
        font_small = ImageFont.load_default(size=22)
    except TypeError:
        font = ImageFont.load_default()
        font_small = font
    big = 512
    label_w = 220
    sheet_w = label_w + big * 2 + 24
    masks = ["circle", "squircle", "teardrop", "rounded-square"]
    density_px = [192, 144, 96, 72, 48]
    row_h = big + 16
    density_block_h = 24 + 2 * (192 + 28)
    sheet_h = row_h * len(masks) + density_block_h + 40
    sheet = Image.new("RGBA", (sheet_w, sheet_h), (18, 18, 18, 255))
    draw = ImageDraw.Draw(sheet)
    y = 8
    for kind in masks:
        draw.text((12, y + big // 2 - 14), kind, fill=(255, 255, 255, 255), font=font)
        for col, crop in enumerate((fg_crop, mono_crop)):
            t = tile(crop, big)
            t = apply_mask(t, mask_image(kind, big))
            sheet.alpha_composite(t, (label_w + col * (big + 8), y))
        y += row_h
    draw.text((12, y + 4), "48dp density (circle)", fill=(255, 255, 255, 255), font=font)
    y += 40
    for crop in (fg_crop, mono_crop):
        x = label_w
        for px in density_px:
            t = tile(crop, px, circle=True)
            sheet.alpha_composite(t, (x, y + (192 - px)))
            draw.text((x, y + 196), f"{px}px", fill=(255, 255, 255, 255), font=font_small)
            x += px + 16
        y += 192 + 28
    sheet.save(DESIGN / "preview.png")
    print(f"wrote play PNG 512, preview {sheet.size}")


if __name__ == "__main__":
    main()
