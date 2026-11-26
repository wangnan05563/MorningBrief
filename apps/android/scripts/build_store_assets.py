#!/usr/bin/env python3
"""生成 MorningBrief Android 商店素材（图标 / 特色图）。

运行：python apps/android/scripts/build_store_assets.py
输出：docs/release/android/assets/icon-512.png
      docs/release/android/assets/feature-graphic-1024x500.png
"""
from __future__ import annotations

import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / "docs" / "store" / "android" / "assets"
OUT.mkdir(parents=True, exist_ok=True)

BLUE = (63, 108, 143)
DARK = (28, 50, 68)
GOLD = (245, 193, 108)
WHITE = (255, 255, 255)
MUTED = (214, 228, 239)

FONT_BOLD = Path("C:/Windows/Fonts/msyhbd.ttc")
FONT_REGULAR = Path("C:/Windows/Fonts/msyh.ttc")


def font(size: int, bold: bool = False):
    path = FONT_BOLD if bold else FONT_REGULAR
    if path.exists():
        return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


def draw_mark(draw: ImageDraw.ImageDraw, cx: float, cy: float, scale: float) -> None:
    """按 launcher 矢量图标比例绘制旭日与打开的书。"""
    r = 11.4 * scale
    sun_y = cy - 7 * scale
    draw.ellipse((cx - r, sun_y - r, cx + r, sun_y + r), fill=GOLD)
    for angle in (-150, -120, -90, -60, -30, 0):
        a = math.radians(angle - 90)
        x1 = cx + math.cos(a) * 13.5 * scale
        y1 = sun_y + math.sin(a) * 13.5 * scale
        x2 = cx + math.cos(a) * 19.5 * scale
        y2 = sun_y + math.sin(a) * 19.5 * scale
        draw.line((x1, y1, x2, y2), fill=GOLD, width=max(2, int(1.7 * scale)))
    book_y = cy + 17 * scale
    left = [
        (cx - 30.4 * scale, book_y - 1.0 * scale),
        (cx - 19.0 * scale, book_y - 6.2 * scale),
        (cx, book_y),
    ]
    right = [
        (cx + 30.4 * scale, book_y - 1.0 * scale),
        (cx + 19.0 * scale, book_y - 6.2 * scale),
        (cx, book_y),
    ]
    draw.polygon(left + [(cx, book_y + 9.3 * scale), (cx - 30.4 * scale, book_y + 10.6 * scale)], fill=WHITE)
    draw.polygon(right + [(cx, book_y + 9.3 * scale), (cx + 30.4 * scale, book_y + 10.6 * scale)], fill=WHITE)
    draw.line((cx, book_y, cx, book_y + 9.3 * scale), fill=BLUE, width=max(2, int(1.3 * scale)))


def make_icon() -> None:
    size = 2048
    img = Image.new("RGB", (size, size), BLUE)
    draw = ImageDraw.Draw(img)
    # 轻微中心提亮，避免纯色扁平。
    for i in range(40, 0, -1):
        alpha = int(10 * (1 - i / 40))
        draw.ellipse(
            (size / 2 - i * 18, size / 2 - i * 18, size / 2 + i * 18, size / 2 + i * 18),
            fill=tuple(min(255, c + alpha) for c in BLUE),
        )
    draw_mark(draw, size / 2, size / 2, size / 108)
    img.resize((512, 512), Image.LANCZOS).save(OUT / "icon-512.png", optimize=True)


def make_feature() -> None:
    w, h = 1024, 500
    img = Image.new("RGB", (w, h), DARK)
    draw = ImageDraw.Draw(img)
    for y in range(h):
        t = y / h
        color = tuple(int(DARK[i] * (1 - t) + BLUE[i] * t) for i in range(3))
        draw.line((0, y, w, y), fill=color)
    # 右侧柔光圆
    overlay = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    od = ImageDraw.Draw(overlay)
    od.ellipse((700, -180, 1180, 300), fill=(245, 193, 108, 24))
    img = Image.alpha_composite(img.convert("RGBA"), overlay).convert("RGB")
    draw = ImageDraw.Draw(img)

    icon = Image.open(OUT / "icon-512.png").convert("RGB").resize((260, 260), Image.LANCZOS)
    img.paste(icon, (76, 120))

    draw.text((376, 132), "MorningBrief", font=font(66, True), fill=WHITE)
    draw.text((378, 220), "每天早上，听见世界", font=font(48, True), fill=WHITE)
    draw.text((380, 292), "AI 晨间音频简报 · 每天三分钟", font=font(28), fill=MUTED)
    draw.text((380, 344), "离线可听 · 进度同步 · 无广告", font=font(26), fill=GOLD)
    img.save(OUT / "feature-graphic-1024x500.png", optimize=True)


if __name__ == "__main__":
    make_icon()
    make_feature()
    print("generated", OUT / "icon-512.png")
    print("generated", OUT / "feature-graphic-1024x500.png")
