#!/usr/bin/env python3
"""Generate Enclave's Concept 6 circuit-E assets from the SVG masters (ENC-483).

Masters: ic_launcher_foreground.svg / ic_launcher_monochrome.svg (108x108,
delivered geometry as-is, no scaling -- see ENC-483 scale adjudication).

Outputs, all generated from the masters (never hand-edited copies):
  * app/src/main/res/drawable/ic_launcher_foreground.xml
  * app/src/main/res/drawable/ic_launcher_monochrome.xml
  * app/src/main/res/drawable/ic_splash_foreground.xml (1.25 centre group)
  * feature/chat/src/main/res/drawable/enclave_icon.xml (2.0 centre group,
    for the empty-state portrait box)
  * design/icon/preview.png (512px mask tiles + 48dp density row, rendered
    as the central-72dp crop of the 108dp canvas)

Background colour is derived from values/ic_launcher_background.xml, the
single Android source. No legacy density mipmaps (app minSdk is 34, so
adaptive icons only) and no Play Console asset (AGENTS.md: no Google
Play, ever -- sideload only).

Requires: inkscape, Pillow. Run from anywhere:
    python3 design/icon/generate_assets.py
"""
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
DESIGN = ROOT / "design" / "icon"
APP_DRAWABLES = ROOT / "app" / "src" / "main" / "res" / "drawable"
CHAT_DRAWABLES = ROOT / "feature" / "chat" / "src" / "main" / "res" / "drawable"
SS = 2160  # 108 * 20 supersample render size


def background_rgba() -> tuple[int, int, int, int]:
    """Single source: values/ic_launcher_background.xml (#RRGGBB)."""
    text = (ROOT / "app/src/main/res/values/ic_launcher_background.xml").read_text()
    m = re.search(r'name="ic_launcher_background">#([0-9A-Fa-f]{6})<', text)
    if not m:
        raise ValueError("ic_launcher_background colour not found")
    h = m.group(1)
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)


def _fmt(v: float) -> str:
    return "%g" % v


def svg_vector_paths(svg: Path) -> list[str]:
    """Convert the master's stroke paths + node circles to VectorDrawable paths."""
    out: list[str] = []
    for el in ET.parse(svg).getroot():
        tag = el.tag.rsplit("}", 1)[-1]
        if tag == "path":
            d = " ".join(el.get("d", "").split())
            fill = "#00000000" if el.get("fill") == "none" else el.get("fill")
            attrs = [f'android:fillColor="{fill}"', f'android:pathData="{d}"']
            if el.get("stroke"):
                attrs.append(f'android:strokeWidth="{el.get("stroke-width")}"')
                attrs.append(f'android:strokeColor="{el.get("stroke")}"')
                attrs.append(f'android:strokeLineCap="{el.get("stroke-linecap", "butt")}"')
                if el.get("stroke-linejoin"):
                    attrs.append(f'android:strokeLineJoin="{el.get("stroke-linejoin")}"')
            out.append("    <path\n" + "\n".join(f"        {a}" for a in attrs) + "/>")
        elif tag == "circle":
            cx, cy, r = float(el.get("cx")), float(el.get("cy")), float(el.get("r"))
            d = (f"M{_fmt(cx - r)},{_fmt(cy)} a{_fmt(r)},{_fmt(r)} 0 1,0 {_fmt(2 * r)},0 "
                 f"a{_fmt(r)},{_fmt(r)} 0 1,0 -{_fmt(2 * r)},0")
            out.append("    <path\n"
                       f'        android:fillColor="{el.get("fill")}"\n'
                       f'        android:pathData="{d}"/>')
    return out


def write_vector(path: Path, paths: list[str], comment: str,
                 group_scale: float | None = None) -> None:
    body = "\n".join(paths)
    if group_scale is not None:
        body = (f'    <group\n        android:pivotX="54"\n        android:pivotY="54"\n'
                f'        android:scaleX="{_fmt(group_scale)}"\n'
                f'        android:scaleY="{_fmt(group_scale)}">\n{body}\n    </group>')
    xml = ('<?xml version="1.0" encoding="utf-8"?>\n'
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
           '    android:width="108dp"\n    android:height="108dp"\n'
           '    android:viewportWidth="108"\n    android:viewportHeight="108">\n'
           f'    <!-- {comment} -->\n{body}\n</vector>\n')
    path.write_text(xml)
    print(f"wrote {path.relative_to(ROOT)}")


def render_master(svg: Path, size: int) -> Image.Image:
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp) / "render.png"
        subprocess.run(
            ["inkscape", "--export-type=png", f"--export-filename={out}",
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


def apply_mask(img: Image.Image, mask: Image.Image) -> Image.Image:
    out = img.convert("RGBA").copy()
    out.putalpha(mask)
    return out


def tile(fg_crop: Image.Image, bg: tuple[int, int, int, int], size: int,
         circle: bool = False) -> Image.Image:
    base = Image.new("RGBA", (size, size), bg)
    base.alpha_composite(resize(fg_crop, size))
    return apply_mask(base, mask_image("circle", size)) if circle else base


def main() -> None:
    bg = background_rgba()
    fg_paths = svg_vector_paths(DESIGN / "ic_launcher_foreground.svg")
    mono_paths = svg_vector_paths(DESIGN / "ic_launcher_monochrome.svg")
    gen = "Generated by design/icon/generate_assets.py from the SVG master - do not hand-edit"
    write_vector(APP_DRAWABLES / "ic_launcher_foreground.xml", fg_paths,
                 f"Concept 6 circuit-E (ENC-483). {gen}")
    write_vector(APP_DRAWABLES / "ic_launcher_monochrome.xml", mono_paths,
                 f"Concept 6 circuit-E monochrome (ENC-483). {gen}")
    write_vector(APP_DRAWABLES / "ic_splash_foreground.xml", fg_paths,
                 f"Concept 6 circuit-E (ENC-483), scaled up so the splash circular mask does not undersize it. {gen}",
                 group_scale=1.25)
    write_vector(CHAT_DRAWABLES / "enclave_icon.xml", fg_paths,
                 f"Concept 6 circuit-E (ENC-483). {gen} Group scale 2.0 about centre keeps the large empty-state presence in its portrait box.",
                 group_scale=2.0)

    fg_crop = crop72(render_master(DESIGN / "ic_launcher_foreground.svg", SS))
    mono_crop = crop72(render_master(DESIGN / "ic_launcher_monochrome.svg", SS))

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
            t = apply_mask(tile(crop, bg, big), mask_image(kind, big))
            sheet.alpha_composite(t, (label_w + col * (big + 8), y))
        y += row_h
    draw.text((12, y + 4), "48dp density (circle)", fill=(255, 255, 255, 255), font=font)
    y += 40
    for crop in (fg_crop, mono_crop):
        x = label_w
        for px in density_px:
            t = tile(crop, bg, px, circle=True)
            sheet.alpha_composite(t, (x, y + (192 - px)))
            draw.text((x, y + 196), f"{px}px", fill=(255, 255, 255, 255), font=font_small)
            x += px + 16
        y += 192 + 28
    sheet.save(DESIGN / "preview.png")
    print(f"wrote preview {sheet.size}")


if __name__ == "__main__":
    main()
