#!/usr/bin/env python3
"""Generate Enclave's cybernetic hippo icon assets from the SVG masters.

Masters (108x108 viewBox, fill-rule="evenodd", centered within the 66dp safe zone):
  * design/icon/ic_launcher_foreground.svg
  * design/icon/ic_launcher_monochrome.svg

Outputs, all generated from the masters:
  * app/src/main/res/drawable/ic_launcher_foreground.xml (1.0x, 66dp safe zone)
  * app/src/main/res/drawable/ic_launcher_monochrome.xml (1.0x, themed icon)
  * app/src/main/res/drawable/ic_splash_foreground.xml   (1.08x centre group for
    Android 12+ 72dp/36dp-radius splash circle mask)
  * feature/chat/src/main/res/drawable/enclave_icon.xml  (tight-centered to 96dp
    width inside 108x108 viewport for single-color tinted in-app usage)
  * design/icon/preview.png (rendered preview sheet using Pillow + numpy)

No legacy density mipmaps (app minSdk is 34, adaptive icons only) and no Google
Play Console asset (AGENTS.md: sideload only).
"""

from __future__ import annotations

import math
from pathlib import Path
import xml.etree.ElementTree as ET

REPO_ROOT = Path(__file__).resolve().parents[2]
DESIGN_DIR = Path(__file__).resolve().parent
APP_DRAWABLES = REPO_ROOT / "app" / "src" / "main" / "res" / "drawable"
CHAT_DRAWABLES = REPO_ROOT / "feature" / "chat" / "src" / "main" / "res" / "drawable"

BG_HEX = "#0D0F1C"
SPLASH_SCALE = 1.08
ENCLAVE_ICON_TARGET_WIDTH = 96.0


def load_svg_paths(svg_path: Path) -> list[tuple[str, str]]:
    root = ET.parse(svg_path).getroot()
    paths: list[tuple[str, str]] = []
    for elem in root.iter():
        if elem.tag.endswith("path") and "d" in elem.attrib:
            fill = elem.attrib.get("fill", "#FFFFFF")
            paths.append((fill, elem.attrib["d"]))
    return paths


def parse_points(path_data: str) -> list[tuple[float, float]]:
    pts: list[tuple[float, float]] = []
    for seg in path_data.split("M"):
        seg = seg.strip()
        if not seg:
            continue
        for token in seg.replace("Z", "").split("L"):
            x_str, y_str = token.split(",")
            pts.append((float(x_str), float(y_str)))
    return pts


def transform_path(path_data: str, scale: float, tx: float, ty: float) -> str:
    subpaths: list[str] = []
    for seg in path_data.split("M"):
        seg = seg.strip()
        if not seg:
            continue
        new_pts = []
        for token in seg.replace("Z", "").split("L"):
            x_str, y_str = token.split(",")
            nx = (float(x_str) + tx) * scale + 54.0
            ny = (float(y_str) + ty) * scale + 54.0
            new_pts.append((nx, ny))
        cmds = [f"M{new_pts[0][0]:.2f},{new_pts[0][1]:.2f}"]
        cmds.extend(f"L{nx:.2f},{ny:.2f}" for nx, ny in new_pts[1:])
        cmds.append("Z")
        subpaths.append("".join(cmds))
    return "".join(subpaths)


def write_vector(
    out_path: Path,
    paths: list[tuple[str, str]],
    comment: str,
    group_scale: float = 1.0,
) -> None:
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        f"<!-- {comment} -->",
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        '    android:width="108dp"',
        '    android:height="108dp"',
        '    android:viewportWidth="108"',
        '    android:viewportHeight="108">',
    ]
    indent = "    "
    if group_scale != 1.0:
        lines.extend(
            [
                "    <group",
                '        android:pivotX="54"',
                '        android:pivotY="54"',
                f'        android:scaleX="{group_scale}"',
                f'        android:scaleY="{group_scale}">',
            ]
        )
        indent = "        "
    for fill, d in paths:
        lines.extend(
            [
                f"{indent}<path",
                f'{indent}    android:fillColor="{fill}"',
                f'{indent}    android:fillType="evenOdd"',
                f'{indent}    android:pathData="{d}"/>',
            ]
        )
    if group_scale != 1.0:
        lines.append("    </group>")
    lines.append("</vector>")
    out_path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def render_preview(
    fg_paths: list[tuple[str, str]],
    mono_paths: list[tuple[str, str]],
    out_path: Path,
) -> None:
    import numpy as np
    from PIL import Image, ImageDraw

    def rasterize(
        paths: list[tuple[str, str]],
        bg_rgba: tuple[int, int, int, int],
        size: int,
        scale: float = 1.0,
        tint: tuple[int, int, int, int] | None = None,
    ) -> Image.Image:
        ss = size * 2
        sc = ss / 108.0
        img = np.zeros((ss, ss, 4), dtype=np.uint8)
        img[:, :] = bg_rgba
        for fill, d in paths:
            col = tint
            if col is None:
                h = fill.lstrip("#")
                col = (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)
            parity = np.zeros((ss, ss), dtype=np.uint8)
            for seg in d.split("M"):
                seg = seg.strip()
                if not seg:
                    continue
                pts = []
                for token in seg.replace("Z", "").split("L"):
                    x_str, y_str = token.split(",")
                    nx = (54.0 + (float(x_str) - 54.0) * scale) * sc
                    ny = (54.0 + (float(y_str) - 54.0) * scale) * sc
                    pts.append((nx, ny))
                if len(pts) < 3:
                    continue
                m = Image.new("L", (ss, ss), 0)
                ImageDraw.Draw(m).polygon(pts, fill=1)
                parity ^= np.array(m, dtype=np.uint8)
            img[parity > 0] = col
        return Image.fromarray(img, "RGBA").resize((size, size), Image.Resampling.LANCZOS)

    def mask_tile(img: Image.Image, kind: str) -> Image.Image:
        s = img.width
        m = Image.new("L", (s, s), 0)
        d = ImageDraw.Draw(m)
        if kind == "circle":
            d.ellipse((0, 0, s - 1, s - 1), fill=255)
        elif kind == "rounded":
            d.rounded_rectangle((0, 0, s - 1, s - 1), radius=int(s * 0.22), fill=255)
        elif kind == "squircle":
            pts = []
            for i in range(360):
                t = 2 * math.pi * i / 360.0
                ct, st = math.cos(t), math.sin(t)
                x = (abs(ct) ** 0.5) * (1 if ct >= 0 else -1)
                y = (abs(st) ** 0.5) * (1 if st >= 0 else -1)
                pts.append((s / 2 + x * (s / 2 - 1), s / 2 + y * (s / 2 - 1)))
            d.polygon(pts, fill=255)
        out = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        out.paste(img, (0, 0), m)
        return out

    sheet = Image.new("RGBA", (1120, 560), (242, 244, 248, 255))
    draw = ImageDraw.Draw(sheet)

    bg_rgba = (13, 15, 28, 255)
    full_360 = rasterize(fg_paths, bg_rgba, 360)
    off = 60
    vp = full_360.crop((off, off, 360 - off, 360 - off))

    sheet.alpha_composite(mask_tile(vp, "circle"), (30, 35))
    draw.text((90, 285), "Circle", fill=(20, 20, 30, 255))
    sheet.alpha_composite(mask_tile(vp, "squircle"), (300, 35))
    draw.text((365, 285), "Squircle", fill=(20, 20, 30, 255))
    sheet.alpha_composite(mask_tile(vp, "rounded"), (570, 35))
    draw.text((625, 285), "Rounded Sq", fill=(20, 20, 30, 255))

    sp = rasterize(fg_paths, bg_rgba, 360, scale=SPLASH_SCALE).crop((off, off, 360 - off, 360 - off))
    sheet.alpha_composite(mask_tile(sp, "circle"), (840, 35))
    draw.text((880, 285), f"Splash ({SPLASH_SCALE}x)", fill=(20, 20, 30, 255))

    mono_dark = rasterize(mono_paths, (32, 34, 58, 255), 360, tint=(220, 224, 255, 255)).crop(
        (off, off, 360 - off, 360 - off)
    )
    sheet.alpha_composite(mask_tile(mono_dark, "circle").resize((190, 190)), (45, 330))
    draw.text((75, 530), "Mono (Dark)", fill=(20, 20, 30, 255))

    mono_light = rasterize(mono_paths, (216, 220, 255, 255), 360, tint=(28, 30, 52, 255)).crop(
        (off, off, 360 - off, 360 - off)
    )
    sheet.alpha_composite(mask_tile(mono_light, "circle").resize((190, 190)), (285, 330))
    draw.text((315, 530), "Mono (Light)", fill=(20, 20, 30, 255))

    sheet.save(out_path)


def main() -> None:
    fg_paths = load_svg_paths(DESIGN_DIR / "ic_launcher_foreground.svg")
    mono_paths = load_svg_paths(DESIGN_DIR / "ic_launcher_monochrome.svg")

    gen_note = "Generated by design/icon/generate_assets.py from design/icon/*.svg."
    write_vector(
        APP_DRAWABLES / "ic_launcher_foreground.xml",
        fg_paths,
        f"Enclave cybernetic hippo adaptive icon foreground (108dp canvas, 66dp safe zone). {gen_note}",
    )
    write_vector(
        APP_DRAWABLES / "ic_launcher_monochrome.xml",
        mono_paths,
        f"Enclave cybernetic hippo adaptive icon monochrome layer for Android 13+/34+ themed icons. {gen_note}",
    )
    write_vector(
        APP_DRAWABLES / "ic_splash_foreground.xml",
        fg_paths,
        f"Enclave cybernetic hippo splash screen foreground (108dp canvas, {SPLASH_SCALE}x group scale for Android 12+ 72dp circle mask). {gen_note}",
        group_scale=SPLASH_SCALE,
    )

    all_pts = [pt for _, d in mono_paths for pt in parse_points(d)]
    min_x = min(p[0] for p in all_pts)
    max_x = max(p[0] for p in all_pts)
    min_y = min(p[1] for p in all_pts)
    max_y = max(p[1] for p in all_pts)
    cx_bb = (min_x + max_x) / 2.0
    cy_bb = (min_y + max_y) / 2.0
    scale = ENCLAVE_ICON_TARGET_WIDTH / (max_x - min_x)
    tight_mono_d = transform_path(mono_paths[0][1], scale, -cx_bb, -cy_bb)
    write_vector(
        CHAT_DRAWABLES / "enclave_icon.xml",
        [("#FFFFFF", tight_mono_d)],
        f"Enclave cybernetic hippo single-color in-app mark (tight-fit inside 108x108 viewport). {gen_note}",
    )

    render_preview(fg_paths, mono_paths, DESIGN_DIR / "preview.png")


if __name__ == "__main__":
    main()
