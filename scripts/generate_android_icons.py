#!/usr/bin/env python3
"""Generate Android launcher, adaptive, notification, and Play Store icons.

Requires Pillow: python3 -m pip install Pillow
Run from a repository root with:
  python3 scripts/generate_android_icons.py
or pass --source /path/to/source-artwork and --repo-root /path/to/repo.
"""
from __future__ import annotations

import argparse
from pathlib import Path

from collections import deque

from PIL import Image, ImageDraw, ImageFilter

DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}
ADAPTIVE_SIZES = {
    "mdpi": 108,
    "hdpi": 162,
    "xhdpi": 216,
    "xxhdpi": 324,
    "xxxhdpi": 432,
}
STAT_SIZES = {
    "mdpi": 24,
    "hdpi": 24,
    "xhdpi": 32,
    "xxhdpi": 48,
    "xxxhdpi": 64,
}
BG_SAMPLE = (80, 110)  # upper-left interior of the navy field, inside the rounded matte
SUBJECT_CROP = (35, 35, 990, 835)  # ends above the baked-in Find Train lettering
SAFE_ZONE_FRACTION = 0.66


def color_mask(image: Image.Image, predicate) -> Image.Image:
    """Return an L image with 255 for pixels satisfying predicate(R,G,B)."""
    rgb = image.convert("RGB")
    values = bytearray(rgb.width * rgb.height)
    pixels = rgb.load()
    offset = 0
    for y in range(rgb.height):
        for x in range(rgb.width):
            values[offset] = 255 if predicate(*pixels[x, y]) else 0
            offset += 1
    return Image.frombytes("L", rgb.size, bytes(values))


def flood_edge_components(mask: Image.Image, fill_value: int = 2) -> Image.Image:
    """Mark mask==1 components touching any image edge as fill_value (2)."""
    result = mask.copy()
    w, h = result.size
    seeds = [(x, 0) for x in range(w)]
    seeds += [(x, h - 1) for x in range(w)]
    seeds += [(0, y) for y in range(h)]
    seeds += [(w - 1, y) for y in range(h)]
    for point in seeds:
        if result.getpixel(point) == 1:
            ImageDraw.floodfill(result, point, fill_value, thresh=0)
    return result


def sample_background(source: Image.Image) -> tuple[int, int, int]:
    """Sample the actual navy field at an interior upper-left corner pixel."""
    return source.convert("RGB").getpixel(BG_SAMPLE)


def make_full_bleed_composition(source: Image.Image, background: tuple[int, int, int]) -> Image.Image:
    """Extend the sampled navy through the source's baked rounded-corner matte.

    The supplied artwork has a rounded-square white outside matte. A supersampled
    rounded rectangle matching that artwork is used only as a compositing mask;
    the resulting bitmap itself is full-bleed square navy, without a rounded mask.
    """
    source_rgba = source.convert("RGBA")
    w, h = source_rgba.size
    scale = 4
    mask_hi = Image.new("L", (w * scale, h * scale), 0)
    draw = ImageDraw.Draw(mask_hi)
    radius = round(min(w, h) * 0.166) * scale
    draw.rounded_rectangle((0, 0, w * scale - 1, h * scale - 1), radius=radius, fill=255)
    mask = mask_hi.resize((w, h), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (w, h), (*background, 255))
    canvas.paste(source_rgba, (0, 0), mask)
    return canvas



def remove_small_alpha_components(alpha: Image.Image, min_area: int = 42) -> Image.Image:
    """Drop isolated edge specks from the cutout while retaining fine details."""
    alpha = alpha.convert("L")
    w, h = alpha.size
    pixels = alpha.load()
    visited = bytearray(w * h)
    neighbors = ((-1, -1), (0, -1), (1, -1), (-1, 0), (1, 0), (-1, 1), (0, 1), (1, 1))
    for y in range(h):
        for x in range(w):
            idx = y * w + x
            if visited[idx] or pixels[x, y] < 32:
                continue
            queue = deque([(x, y)])
            visited[idx] = 1
            component = []
            while queue:
                cx, cy = queue.popleft()
                component.append((cx, cy))
                for dx, dy in neighbors:
                    nx, ny = cx + dx, cy + dy
                    if nx < 0 or ny < 0 or nx >= w or ny >= h:
                        continue
                    nidx = ny * w + nx
                    if not visited[nidx] and pixels[nx, ny] >= 32:
                        visited[nidx] = 1
                        queue.append((nx, ny))
            if len(component) < min_area:
                for cx, cy in component:
                    pixels[cx, cy] = 0
    return alpha

def make_adaptive_foreground(source: Image.Image, background: tuple[int, int, int]) -> Image.Image:
    """Isolate train/arc/compass while removing navy field and bottom text."""
    rgb = source.convert("RGB")
    w, h = rgb.size

    # These two protected subject regions preserve dark train windows/livery and
    # the dark compass face, without retaining the navy backdrop inside the arc.
    keep = Image.new("L", rgb.size, 0)
    keep_draw = ImageDraw.Draw(keep)
    train_silhouette = [
        (205, 452), (302, 419), (422, 378), (508, 344), (575, 327),
        (644, 336), (700, 366), (752, 421), (799, 500), (842, 615),
        (834, 686), (810, 736), (766, 767), (665, 780), (574, 764),
        (493, 735), (398, 702), (311, 662), (234, 617), (205, 566),
    ]
    keep_draw.polygon(train_silhouette, fill=255)
    keep_draw.ellipse((690, 95, 940, 335), fill=255)

    br, bg, bb = background
    blue_candidates = color_mask(
        rgb,
        lambda r, g, b: (
            (abs(r - br) <= 58 and abs(g - bg) <= 68 and abs(b - bb) <= 82)
            or (r < 78 and g < 165 and b < 215 and b > g * 1.04 and b > r * 1.18)
        ),
    )
    # The exterior white corner matte is also background, but the white train
    # body is not removed unless it touches the outer canvas edge.
    white_candidates = color_mask(
        rgb,
        lambda r, g, b: min(r, g, b) >= 218 and max(r, g, b) - min(r, g, b) <= 72,
    )
    white_marker = white_candidates.point(lambda p: 1 if p else 0)
    white_edge = flood_edge_components(white_marker)

    keep_px = keep.load()
    blue_px = blue_candidates.load()
    white_edge_px = white_edge.load()
    alpha = Image.new("L", rgb.size, 255)
    alpha_px = alpha.load()
    for y in range(h):
        for x in range(w):
            # All dark-blue background-like pixels are removed except within
            # the actual train and compass silhouettes.
            if blue_px[x, y] and keep_px[x, y] == 0:
                alpha_px[x, y] = 0
            # Remove white matte connected to the image perimeter.
            elif white_edge_px[x, y] == 2:
                alpha_px[x, y] = 0

    # Constrain the region so the baked-in words at the bottom can never enter.
    crop = SUBJECT_CROP
    src_crop = rgb.crop(crop).convert("RGBA")
    alpha_crop = alpha.crop(crop).filter(ImageFilter.GaussianBlur(radius=0.85))
    alpha_crop = remove_small_alpha_components(alpha_crop, min_area=42)
    src_crop.putalpha(alpha_crop)

    # Trim empty margin, then fit the whole subject inside the central 66% safe
    # zone with an additional 1% cushion for antialiasing.
    bbox = src_crop.getchannel("A").getbbox()
    if bbox is None:
        raise RuntimeError("No adaptive foreground pixels were detected")
    subject = src_crop.crop(bbox)
    canvas_size = 1024
    max_dimension = int(canvas_size * (SAFE_ZONE_FRACTION - 0.02))
    scale = min(max_dimension / subject.width, max_dimension / subject.height)
    new_size = (max(1, round(subject.width * scale)), max(1, round(subject.height * scale)))
    subject = subject.resize(new_size, Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (canvas_size, canvas_size), (0, 0, 0, 0))
    x = (canvas_size - subject.width) // 2
    y = (canvas_size - subject.height) // 2
    canvas.alpha_composite(subject, (x, y))
    return canvas


def make_notification_train_icon(size: int) -> Image.Image:
    """Draw a simple white train silhouette inspired by the source artwork."""
    scale = 4
    side = 96
    hi = Image.new("RGBA", (side * scale, side * scale), (0, 0, 0, 0))
    d = ImageDraw.Draw(hi)

    def p(points):
        return [(int(x * scale), int(y * scale)) for x, y in points]

    white = (255, 255, 255, 255)
    transparent = (0, 0, 0, 0)
    # Integrated side/front train body and cab.
    d.polygon(p([(8, 45), (15, 36), (55, 24), (69, 24), (85, 39), (90, 54), (90, 70), (7, 70)]), fill=white)
    d.polygon(p([(54, 24), (70, 24), (85, 39), (90, 54), (59, 54)]), fill=white)
    # Windows and front windscreen are transparent to keep the glyph legible.
    d.rounded_rectangle((18*scale, 40*scale, 36*scale, 53*scale), radius=2*scale, fill=transparent)
    d.rounded_rectangle((39*scale, 34*scale, 53*scale, 52*scale), radius=2*scale, fill=transparent)
    d.polygon(p([(62, 30), (70, 30), (82, 42), (84, 52), (63, 52)]), fill=transparent)
    # Lower chassis and wheel notches.
    d.rectangle((8*scale, 66*scale, 90*scale, 72*scale), fill=white)
    for cx in (27, 68):
        d.ellipse(((cx-7)*scale, 67*scale, (cx+7)*scale, 81*scale), fill=white)
        d.ellipse(((cx-2.5)*scale, 71*scale, (cx+2.5)*scale, 76*scale), fill=transparent)
    # Coupler / track hint kept within the 24dp footprint.
    d.rectangle((3*scale, 56*scale, 8*scale, 60*scale), fill=white)

    hi = hi.resize((size, size), Image.Resampling.LANCZOS)
    return hi


def save_png(image: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    image.convert("RGBA").save(path, format="PNG", optimize=True)


def write_adaptive_xml(res_dir: Path) -> list[Path]:
    xml_dir = res_dir / "mipmap-anydpi-v26"
    xml_dir.mkdir(parents=True, exist_ok=True)
    body = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@mipmap/ic_launcher_background" />\n'
        '    <foreground android:drawable="@mipmap/ic_launcher_foreground" />\n'
        '</adaptive-icon>\n'
    )
    paths = []
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        path = xml_dir / name
        path.write_text(body, encoding="utf-8")
        paths.append(path)
    return paths


def generate(source_path: Path, repo_root: Path) -> list[Path]:
    source = Image.open(source_path).convert("RGB")
    if source.size != (1024, 1024):
        raise ValueError(f"Source must be 1024x1024; got {source.size}")
    background = sample_background(source)
    res_dir = repo_root / "android/app/src/main/res"
    generated: list[Path] = []

    full = make_full_bleed_composition(source, background)
    foreground = make_adaptive_foreground(source, background)

    for density, legacy_size in DENSITIES.items():
        mipmap = res_dir / f"mipmap-{density}"
        launcher = full.resize((legacy_size, legacy_size), Image.Resampling.LANCZOS)
        save_png(launcher, mipmap / "ic_launcher.png")
        save_png(launcher, mipmap / "ic_launcher_round.png")
        generated.extend([mipmap / "ic_launcher.png", mipmap / "ic_launcher_round.png"])

    for density, size in ADAPTIVE_SIZES.items():
        mipmap = res_dir / f"mipmap-{density}"
        bg = Image.new("RGBA", (size, size), (*background, 255))
        fg = foreground.resize((size, size), Image.Resampling.LANCZOS)
        save_png(bg, mipmap / "ic_launcher_background.png")
        save_png(fg, mipmap / "ic_launcher_foreground.png")
        generated.extend([mipmap / "ic_launcher_background.png", mipmap / "ic_launcher_foreground.png"])

    generated.extend(write_adaptive_xml(res_dir))

    drawable_sizes = STAT_SIZES
    for density, size in drawable_sizes.items():
        path = res_dir / f"drawable-{density}" / "ic_stat_train.png"
        save_png(make_notification_train_icon(size), path)
        generated.append(path)

    play_path = repo_root / "android/app/src/main/play/ic_launcher-512.png"
    save_png(full.resize((512, 512), Image.Resampling.LANCZOS), play_path)
    generated.append(play_path)
    return generated


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=Path("branding/find-your-train-source.webp"))
    parser.add_argument("--repo-root", type=Path, default=Path.cwd())
    args = parser.parse_args()
    source = args.source if args.source.is_absolute() else args.repo_root / args.source
    generated = generate(source, args.repo_root)
    print(f"Background sample at {BG_SAMPLE}: #{''.join(f'{c:02X}' for c in sample_background(Image.open(source)))}")
    print(f"Generated {len(generated)} files:")
    for path in generated:
        print(path.relative_to(args.repo_root))


if __name__ == "__main__":
    main()
