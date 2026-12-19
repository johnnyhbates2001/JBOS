#!/usr/bin/env python3
"""Generates the placeholder JBOS TV banner and launcher icons (requires Pillow).

Run from the android/ directory:  python3 tools/generate_branding.py
Replace the generated PNGs with real artwork whenever you like; keep the sizes.
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

RES = Path(__file__).resolve().parent.parent / "app/src/main/res"
FONT_CANDIDATES = [
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/Library/Fonts/Arial Bold.ttf",
    "C:/Windows/Fonts/arialbd.ttf",
]
BG_TOP, BG_BOTTOM = (16, 18, 32), (42, 48, 92)
ACCENT = (110, 140, 255)


def font(size):
    for path in FONT_CANDIDATES:
        if Path(path).exists():
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def gradient(w, h):
    img = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(img)
    for y in range(h):
        t = y / max(1, h - 1)
        d.line([(0, y), (w, y)], fill=tuple(int(a + (b - a) * t) for a, b in zip(BG_TOP, BG_BOTTOM)))
    return img


def wordmark(img, text, size_ratio, accent=True):
    w, h = img.size
    d = ImageDraw.Draw(img)
    f = font(int(h * size_ratio))
    box = d.textbbox((0, 0), text, font=f)
    tw, th = box[2] - box[0], box[3] - box[1]
    x, y = (w - tw) / 2 - box[0], (h - th) / 2 - box[1] - (h * 0.04 if accent else 0)
    d.text((x, y), text, font=f, fill=(255, 255, 255))
    if accent:
        bar_w, bar_h = tw * 0.35, max(2, h * 0.025)
        by = y + box[3] + h * 0.06
        d.rounded_rectangle([(w - bar_w) / 2, by, (w + bar_w) / 2, by + bar_h], radius=bar_h / 2, fill=ACCENT)
    return img


def main():
    # TV banner: 320x180 dp; xhdpi = 2x.
    banner_dir = RES / "drawable-xhdpi"
    banner_dir.mkdir(parents=True, exist_ok=True)
    wordmark(gradient(640, 360), "JBOS", 0.36).save(banner_dir / "banner.png")

    # Launcher icon: 48 dp at each density.
    for name, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
        d = RES / f"mipmap-{name}"
        d.mkdir(parents=True, exist_ok=True)
        big = wordmark(gradient(px * 4, px * 4), "JB", 0.42, accent=False)
        mask = Image.new("L", big.size, 0)
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, big.size[0] - 1, big.size[1] - 1], radius=big.size[0] * 0.18, fill=255)
        out = Image.new("RGBA", big.size, (0, 0, 0, 0))
        out.paste(big, (0, 0), mask)
        out.resize((px, px), Image.LANCZOS).save(d / "ic_launcher.png")


if __name__ == "__main__":
    main()
