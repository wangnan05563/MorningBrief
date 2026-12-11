#!/usr/bin/env python3
"""从毛发 3D 渲染图生成 Android 全套品牌图标。

输入：3d/fur-render-primary-1536.png（原生 1536，缺失时回退 3072 版）
输出：
  app/src/main/res/mipmap-*/ic_launcher.png          传统方形图标 48–192
  app/src/main/res/mipmap-*/ic_launcher_round.png    传统圆形图标 48–192
  app/src/main/res/mipmap-*/ic_launcher_fur.png      自适应图标底层 108–432
  core/designsystem/src/main/res/drawable-nodpi/brand_mark_fur.png  应用内左上角品牌标
  docs/store/android/assets/icon-512.png             Play 商店 512 图标
  preview/launcher-fur-preview.png                   验收预览板

用法：python gen-fur-icons.py
依赖：Pillow
"""

from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

HERE = Path(__file__).resolve().parent
ANDROID = HERE.parents[1]          # apps/android
REPO = HERE.parents[3]             # 仓库根
RES = ANDROID / "app/src/main/res"
DS_RES = ANDROID / "core/designsystem/src/main/res"
STORE = REPO / "docs/store/android/assets"

# 居中裁掉 7% 边，主体约占画面 86%，是方形/圆形图标的统一母版
MASTER_CROP = 0.86
# 自适应图标：主体缩到 108dp 画布的 63%，完整落在 72dp 可视安全区内
ADAPTIVE_INNER = 0.73
# 应用内 40–48dp 小尺寸，主体放大到约 78% 更易辨认
MARK_CROP = 0.78

LEGACY_SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
ADAPTIVE_SIZES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}


def load_source() -> Image.Image:
    for name in ("fur-render-primary-1536.png", "fur-render-primary-3072.png"):
        path = HERE / "3d" / name
        if path.exists():
            return Image.open(path).convert("RGB")
    raise SystemExit("未找到 3d/fur-render-primary-1536.png")


def crop_ratio(im: Image.Image, ratio: float) -> Image.Image:
    w, h = im.size
    box = (
        round(w * (1 - ratio) / 2),
        round(h * (1 - ratio) / 2),
        round(w * (1 + ratio) / 2),
        round(h * (1 + ratio) / 2),
    )
    return im.crop(box)


def enhance(im: Image.Image) -> Image.Image:
    im = ImageEnhance.Contrast(im).enhance(1.04)
    return ImageEnhance.Color(im).enhance(1.06)


def circular(im: Image.Image) -> Image.Image:
    size = im.size[0]
    im = im.convert("RGBA")
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
    im.putalpha(mask)
    return im


def stretched_canvas(im: Image.Image, size: int, inner_ratio: float) -> Image.Image:
    """把方形图缩到画布中央，四周用边缘像素延展补齐，避免出现接缝或重影。"""
    inner = round(size * inner_ratio)
    offset = (size - inner) // 2
    body = im.resize((inner, inner), Image.LANCZOS)

    canvas = Image.new("RGB", (size, size))
    canvas.paste(body, (offset, offset))
    canvas.paste(body.crop((0, 0, 1, inner)).resize((offset, inner)), (0, offset))
    right = size - offset - inner
    canvas.paste(body.crop((inner - 1, 0, inner, inner)).resize((right, inner)), (offset + inner, offset))
    canvas.paste(canvas.crop((0, offset, size, offset + 1)).resize((size, offset)), (0, 0))
    canvas.paste(canvas.crop((0, offset + inner - 1, size, offset + inner)).resize((size, right)), (0, offset + inner))

    # 内图边缘羽化后叠回，隐藏细微的色阶差
    feather = max(8, round(inner * 0.10))
    mask = Image.new("L", (inner, inner), 255)
    draw = ImageDraw.Draw(mask)
    for i in range(feather):
        draw.rectangle((i, i, inner - 1 - i, inner - 1 - i), outline=round(255 * i / feather))
    mask = mask.filter(ImageFilter.GaussianBlur(feather * 0.35))
    canvas.paste(body, (offset, offset), mask)
    return canvas


def save_png(im: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    im.save(path, format="PNG", optimize=True)
    print(f"  {path.relative_to(REPO)}  {im.size[0]}x{im.size[1]}")


def main() -> None:
    src = load_source()
    master = enhance(crop_ratio(src, MASTER_CROP))
    mark = enhance(crop_ratio(src, MARK_CROP))

    print("传统方形 / 圆形图标")
    for density, size in LEGACY_SIZES.items():
        square = master.resize((size, size), Image.LANCZOS)
        save_png(square, RES / f"mipmap-{density}/ic_launcher.png")
        save_png(circular(square), RES / f"mipmap-{density}/ic_launcher_round.png")

    print("自适应图标底层")
    for density, size in ADAPTIVE_SIZES.items():
        canvas = stretched_canvas(master, size, ADAPTIVE_INNER)
        save_png(canvas, RES / f"mipmap-{density}/ic_launcher_fur.png")

    print("应用内品牌标 / 商店图标")
    save_png(mark.resize((256, 256), Image.LANCZOS), DS_RES / "drawable-nodpi/brand_mark_fur.png")
    save_png(master.resize((512, 512), Image.LANCZOS), STORE / "icon-512.png")

    print("验收预览")
    board = Image.new("RGB", (760, 280), (247, 245, 240))
    draw = ImageDraw.Draw(board)
    round_192 = circular(master.resize((192, 192), Image.LANCZOS))
    adaptive_192 = stretched_canvas(master, 192, ADAPTIVE_INNER).resize((192, 192), Image.LANCZOS)
    adaptive_mask = Image.new("L", (192, 192), 0)
    ImageDraw.Draw(adaptive_mask).ellipse((0, 0, 191, 191), fill=255)
    adaptive_192 = adaptive_192.convert("RGBA")
    adaptive_192.putalpha(adaptive_mask)

    tiles = [
        ("legacy 192", master.resize((192, 192), Image.LANCZOS)),
        ("round 192", round_192),
        ("adaptive 192", adaptive_192),
        ("48px actual", master.resize((48, 48), Image.LANCZOS)),
    ]
    x = 24
    for label, tile in tiles:
        board.paste(tile, (x, 30), tile if tile.mode == "RGBA" else None)
        draw.text((x, 240), label, fill=(90, 90, 90))
        x += 180
    save_png(board, HERE / "preview/launcher-fur-preview.png")


if __name__ == "__main__":
    main()
