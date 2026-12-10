"""MorningBrief 二期品牌标识生成脚本（T08746）。

同一套几何参数同时输出矢量 SVG 与位图 PNG，保证两种格式严格一致。
运行（仓库根目录）：
    python apps/android/branding/v2/gen-logo-v2.py
依赖：Pillow（仅设计机依赖，不进 APK）。

三套方案：
  primary   主方案「晨光声页」——品牌蓝圆角底 + 晨光 + 页面上扬的展开书页
  alt-m     备选「M 晨光」——Book/M 字母标，晨光落在字母凹口
  alt-light 备选「亮底版」——无底色，用于浅色纸张/文档场景
"""
from __future__ import annotations

import math
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

# ---------------------------------------------------------------- 品牌色
BLUE = (63, 108, 143, 255)      # #3F6C8F 品牌蓝
BLUE_DEEP = (36, 72, 95, 255)   # #24485F 品牌深色
GOLD = (245, 193, 108, 255)     # #F5C16C 晨光
WHITE = (255, 255, 255, 255)
INK = (31, 60, 82, 255)         # #1F3C52 标题深蓝
PAPER = (247, 245, 240, 255)    # #F7F5F0 品牌画布
GREY_BG = (237, 237, 237, 255)  # #EDEDED 浅灰

HERE = os.path.dirname(os.path.abspath(__file__))
SVG_DIR = os.path.join(HERE, "svg")
PNG_DIR = os.path.join(HERE, "png")
ANDROID_DIR = os.path.join(PNG_DIR, "android")
PREVIEW_DIR = os.path.join(HERE, "preview")
RENDER_DIR = os.path.join(HERE, "3d")

FONT_DIR = os.path.join(os.environ.get("WINDIR", "C:\\Windows"), "Fonts")
FONT_BOLD = os.path.join(FONT_DIR, "msyhbd.ttc")
FONT_REG = os.path.join(FONT_DIR, "msyh.ttc")
FONT_LATIN = os.path.join(FONT_DIR, "segoeuib.ttf")

# ---------------------------------------------------------------- 几何（512 画布）
SUN_A = {"cx": 256, "cy": 200, "r": 56}
RAYS_A = {"r1": 70, "r2": 88, "w": 9, "angles": (-150, -120, -90, -60, -30)}

LEFT_PAGE = [
    ("M", 252, 308),
    ("C", 208, 292, 144, 288, 104, 282),
    ("L", 104, 344),
    ("C", 158, 358, 212, 378, 252, 396),
    ("Z",),
]
RIGHT_PAGE = [
    ("M", 260, 308),
    ("C", 304, 292, 368, 288, 408, 282),
    ("L", 408, 344),
    ("C", 354, 358, 300, 378, 260, 396),
    ("Z",),
]
# 页面上的「简报行」：仅在 ≥96px 时绘制，48px 自动简化
TEXT_LINES = [((124, 324), (212, 322)), ((124, 344), (184, 342))]

SUN_B = {"cx": 256, "cy": 182, "r": 38}
RAYS_B = {"r1": 50, "r2": 66, "w": 9, "angles": (-135, -90, -45)}
M_PATH = [(140, 380), (140, 206), (256, 330), (372, 206), (372, 380)]
M_STROKE = 60


# ---------------------------------------------------------------- 基础工具
def _cubic(p0, p1, p2, p3, t):
    u = 1 - t
    return (
        u * u * u * p0[0] + 3 * u * u * t * p1[0] + 3 * u * t * t * p2[0] + t * t * t * p3[0],
        u * u * u * p0[1] + 3 * u * u * t * p1[1] + 3 * u * t * t * p2[1] + t * t * t * p3[1],
    )


def flatten(commands, steps=48):
    """把 M/L/C/Z 命令展平为点列，供 Pillow 填充。"""
    pts, cur = [], (0.0, 0.0)
    for cmd in commands:
        op = cmd[0]
        if op == "M":
            cur = (cmd[1], cmd[2])
            pts.append(cur)
        elif op == "L":
            cur = (cmd[1], cmd[2])
            pts.append(cur)
        elif op == "C":
            p1, p2, p3 = (cmd[1], cmd[2]), (cmd[3], cmd[4]), (cmd[5], cmd[6])
            for i in range(1, steps + 1):
                pts.append(_cubic(cur, p1, p2, p3, i / steps))
            cur = p3
    return pts


def path_d(commands):
    out = []
    for cmd in commands:
        if cmd[0] == "M":
            out.append("M%s,%s" % (cmd[1], cmd[2]))
        elif cmd[0] == "C":
            out.append("C%s,%s %s,%s %s,%s" % cmd[1:])
        elif cmd[0] == "L":
            out.append("L%s,%s" % (cmd[1], cmd[2]))
        elif cmd[0] == "Z":
            out.append("Z")
    return " ".join(out).replace("M ", "M").replace("L ", "L").replace("C ", "C")


def ray_segments(spec):
    segs = []
    for deg in spec["angles"]:
        rad = math.radians(deg)
        segs.append((
            (256 + math.cos(rad) * spec["r1"], spec["cy"] + math.sin(rad) * spec["r1"]),
            (256 + math.cos(rad) * spec["r2"], spec["cy"] + math.sin(rad) * spec["r2"]),
        ))
    return segs


def ray_segments_at(cx, cy, spec):
    segs = []
    for deg in spec["angles"]:
        rad = math.radians(deg)
        segs.append((
            (cx + math.cos(rad) * spec["r1"], cy + math.sin(rad) * spec["r1"]),
            (cx + math.cos(rad) * spec["r2"], cy + math.sin(rad) * spec["r2"]),
        ))
    return segs


def scaled(pts, s):
    return [(x * s, y * s) for x, y in pts]


# ---------------------------------------------------------------- 位图绘制
def draw_tile(draw, size, radius=112, color=BLUE):
    s = size / 512
    draw.rounded_rectangle([0, 0, size - 1, size - 1], radius=max(1, int(radius * s)), fill=color)


def draw_sun(draw, size, sun, rays):
    s = size / 512
    cx, cy, r = sun["cx"] * s, sun["cy"] * s, sun["r"] * s
    draw.ellipse([cx - r, cy - r, cx + r, cy + r], fill=GOLD)
    w = max(1, int(round(rays["w"] * s)))
    scaled_rays = {"angles": rays["angles"], "r1": rays["r1"] * s, "r2": rays["r2"] * s}
    for (x1, y1), (x2, y2) in ray_segments_at(cx, cy, scaled_rays):
        draw.line([(x1, y1), (x2, y2)], fill=GOLD, width=w)
        if w > 2:  # 圆头端点
            for px, py in ((x1, y1), (x2, y2)):
                draw.ellipse([px - w / 2, py - w / 2, px + w / 2, py + w / 2], fill=GOLD)


def draw_book(draw, size, color, lines=False, line_color=BLUE):
    s = size / 512
    draw.polygon(scaled(flatten(LEFT_PAGE), s), fill=color)
    draw.polygon(scaled(flatten(RIGHT_PAGE), s), fill=color)
    if not lines:
        return
    w = max(1, int(round(7 * s)))
    for (x1, y1), (x2, y2) in TEXT_LINES:
        draw.line([(x1 * s, y1 * s), (x2 * s, y2 * s)], fill=line_color, width=w)
        mx, my = 512 - x2, y2
        nx, ny = 512 - x1, y1
        draw.line([(mx * s, my * s), (nx * s, ny * s)], fill=line_color, width=w)


def draw_m(draw, size):
    s = size / 512
    pts = scaled(M_PATH, s)
    draw.line(pts, fill=WHITE, width=max(1, int(M_STROKE * s)), joint="curve")
    for p in (pts[0], pts[-1]):
        r = M_STROKE * s / 2
        draw.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=WHITE)


def render(variant: str, size: int, ss: int = 4) -> Image.Image:
    canvas = size * ss
    img = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    if variant == "primary":
        draw_tile(d, canvas)
        draw_sun(d, canvas, SUN_A, RAYS_A)
        draw_book(d, canvas, WHITE, lines=size >= 96)
    elif variant == "alt-m":
        draw_tile(d, canvas)
        draw_m(d, canvas)
        draw_sun(d, canvas, SUN_B, RAYS_B)
    elif variant == "alt-light":
        draw_sun(d, canvas, SUN_A, RAYS_A)
        draw_book(d, canvas, BLUE)
    elif variant == "primary-mark":
        draw_sun(d, canvas, SUN_A, RAYS_A)
        draw_book(d, canvas, WHITE)
    else:
        raise ValueError(variant)
    return img.resize((size, size), Image.LANCZOS)


# ---------------------------------------------------------------- SVG 输出
def svg_rays(sun, rays):
    lines = []
    for (x1, y1), (x2, y2) in ray_segments_at(sun["cx"], sun["cy"], rays):
        lines.append(
            '  <line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" />' % (x1, y1, x2, y2)
        )
    return "\n".join(lines)


def svg_doc(variant: str) -> str:
    head = (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512">\n'
        "  <!-- MorningBrief 二期品牌标识 · 生成脚本 apps/android/branding/v2/gen-logo-v2.py -->\n"
    )
    if variant == "primary":
        body = (
            '  <rect width="512" height="512" rx="112" fill="#3F6C8F"/>\n'
            '  <g fill="#F5C16C" stroke="#F5C16C" stroke-width="9" stroke-linecap="round">\n'
            '  <circle cx="256" cy="200" r="56" stroke="none"/>\n'
            + svg_rays(SUN_A, RAYS_A) + "\n  </g>\n"
            '  <path d="%s" fill="#FFFFFF"/>\n'
            '  <path d="%s" fill="#FFFFFF"/>\n' % (path_d(LEFT_PAGE), path_d(RIGHT_PAGE))
            + '  <g stroke="#3F6C8F" stroke-width="7" stroke-linecap="round">\n'
            '    <line x1="124" y1="324" x2="212" y2="322"/>\n'
            '    <line x1="124" y1="344" x2="184" y2="342"/>\n'
            '    <line x1="388" y1="324" x2="300" y2="322"/>\n'
            '    <line x1="388" y1="344" x2="328" y2="342"/>\n'
            '  </g>\n'
        )
    elif variant == "alt-m":
        body = (
            '  <rect width="512" height="512" rx="112" fill="#3F6C8F"/>\n'
            '  <path d="M140,380 L140,206 L256,330 L372,206 L372,380" fill="none" stroke="#FFFFFF" '
            'stroke-width="60" stroke-linecap="round" stroke-linejoin="round"/>\n'
            '  <g fill="#F5C16C" stroke="#F5C16C" stroke-width="9" stroke-linecap="round">\n'
            '  <circle cx="256" cy="182" r="38" stroke="none"/>\n'
            + svg_rays(SUN_B, RAYS_B) + "\n  </g>\n"
        )
    elif variant == "alt-light":
        body = (
            '  <g fill="#F5C16C" stroke="#F5C16C" stroke-width="9" stroke-linecap="round">\n'
            '  <circle cx="256" cy="200" r="56" stroke="none"/>\n'
            + svg_rays(SUN_A, RAYS_A) + "\n  </g>\n"
            '  <path d="%s" fill="#3F6C8F"/>\n'
            '  <path d="%s" fill="#3F6C8F"/>\n' % (path_d(LEFT_PAGE), path_d(RIGHT_PAGE))
        )
    else:
        raise ValueError(variant)
    return head + body + "</svg>\n"


# ---------------------------------------------------------------- 版面与预览
def _font(path, size):
    return ImageFont.truetype(path, size)


def _soft_shadow(img, box, radius, blur=18, alpha=26):
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    x0, y0, x1, y1 = box
    d.rounded_rectangle([x0, y0 + 8, x1, y1 + 8], radius=radius, fill=(31, 60, 82, alpha))
    layer = layer.filter(ImageFilter.GaussianBlur(blur))
    img.alpha_composite(layer)


def board() -> Image.Image:
    w, h = 1600, 1560
    img = Image.new("RGBA", (w, h), PAPER)
    d = ImageDraw.Draw(img)
    d.text((80, 54), "MorningBrief 二期 Logo 方案", font=_font(FONT_BOLD, 54), fill=INK)
    d.text((80, 128), "清晨 · 简报 · 声波 —— 从「读」到「听」的品牌进化", font=_font(FONT_REG, 28), fill=(74, 99, 120))

    cards = [
        ("primary", "主方案 A｜晨光声页", ["保留「晨光 + 展开书页」的识别资产", "书页上扬、内页简报行，呼应信息聚合", "商务蓝底 · 高对比，适配应用图标"]),
        ("alt-m", "备选 B｜M 晨光", ["书页折成 M 形字母标", "晨光落在字母凹口，形成日出示意", "结构最简，48px 仍清晰"]),
        ("alt-light", "备选 C｜亮底版", ["同一图形的无底色版本", "用于浅色纸张、文档、印刷场景", "不改变主辅色关系"]),
    ]
    for i, (variant, title, desc) in enumerate(cards):
        x = 80 + i * 488
        y = 208
        box = (x, y, x + 440, y + 630)
        _soft_shadow(img, box, 28)
        d.rounded_rectangle(box, radius=28, fill=WHITE, outline=(231, 231, 231, 255), width=2)
        icon = render(variant, 288)
        img.alpha_composite(icon, (x + 76, y + 54))
        d.text((x + 40, y + 380), title, font=_font(FONT_BOLD, 34), fill=INK)
        for j, line in enumerate(desc):
            d.text((x + 40, y + 440 + j * 44), line, font=_font(FONT_REG, 23), fill=(74, 99, 120))

    # 尺寸预览：两行（浅底 / 深底），图标底对齐，单行 240 高
    d.text((80, 880), "尺寸预览（实际像素）", font=_font(FONT_BOLD, 30), fill=INK)
    sizes = (48, 72, 96, 144, 192)
    for row, bg, ink in (
        (930, (247, 245, 240, 255), (107, 107, 107)),
        (1186, (21, 23, 24, 255), (154, 159, 163)),
    ):
        d.rounded_rectangle([80, row, 1520, row + 236], radius=20, fill=bg)
        bottom = row + 200
        xx = 128
        for px in sizes:
            icon = render("primary", px)
            img.alpha_composite(icon, (xx, bottom - px))
            d.text((xx, bottom + 10), "%d×%d" % (px, px), font=_font(FONT_REG, 18), fill=ink)
            xx += 260

    # 配色
    d.text((80, 1452), "配色", font=_font(FONT_BOLD, 24), fill=INK)
    chips = [("#3F6C8F 品牌蓝", BLUE), ("#F5C16C 晨光", GOLD), ("#FFFFFF 书页白", WHITE), ("#24485F 品牌深色", BLUE_DEEP)]
    x = 210
    for label, color in chips:
        d.rounded_rectangle([x, 1446, x + 34, 1480], radius=8, fill=color, outline=(220, 220, 220, 255))
        d.text((x + 46, 1450), label, font=_font(FONT_REG, 20), fill=(74, 99, 120))
        x += 330
    return img.convert("RGB")


def grid_sheet() -> Image.Image:
    scale = 2
    size = 512 * scale
    pad, cap = 60, 96
    img = Image.new("RGBA", (size + pad * 2, size + pad * 2 + cap), PAPER)
    icon = render("primary", 512)
    icon = icon.resize((size, size), Image.LANCZOS)
    img.alpha_composite(icon, (pad, pad))
    d = ImageDraw.Draw(img)
    # 8px 网格（放大 2 倍后 16px）
    for i in range(0, 513, 8):
        p = pad + i * scale
        color = (63, 108, 143, 22) if i % 64 else (63, 108, 143, 46)
        d.line([(p, pad), (p, pad + size)], fill=color, width=1)
        d.line([(pad, p), (pad + size, p)], fill=color, width=1)
    # 安全区 20%~80%
    s0, s1 = pad + 102 * scale, pad + 410 * scale
    d.rectangle([s0, s0, s1, s1], outline=(198, 40, 40, 200), width=2)
    d.text((s0 + 8, s0 + 6), "安全区 20%–80%", font=_font(FONT_REG, 18), fill=(198, 40, 40, 230))
    d.text((pad, pad + size + 22), "512×512 画布 · 8px 网格 · 圆角 112（22%）· 主体不出安全区", font=_font(FONT_REG, 22), fill=(74, 99, 120))
    return img.convert("RGB")


def main():
    for path in (SVG_DIR, PNG_DIR, ANDROID_DIR, PREVIEW_DIR, RENDER_DIR):
        os.makedirs(path, exist_ok=True)

    # 矢量源文件
    for variant, name in (("primary", "primary"), ("alt-m", "alt-m"), ("alt-light", "alt-light")):
        with open(os.path.join(SVG_DIR, "morningbrief-logo-v2-%s.svg" % name), "w", encoding="utf-8") as f:
            f.write(svg_doc(variant))

    # 位图
    for variant in ("primary", "alt-m", "alt-light"):
        for px in (48, 192, 512):
            render(variant, px).save(os.path.join(PNG_DIR, "%s-%d.png" % (variant, px)))
    for px in (48, 72, 96, 144, 192):
        render("primary", px).save(os.path.join(ANDROID_DIR, "ic_launcher_%d.png" % px))
    render("primary", 512).save(os.path.join(PNG_DIR, "primary-store-512.png"))

    # 3D 参考素材：透明主标 + 浅灰背景参考图
    mark = render("primary-mark", 512)
    mark.save(os.path.join(PNG_DIR, "primary-mark-512.png"))
    ref = Image.new("RGBA", (1024, 1024), GREY_BG)
    m = render("primary-mark", 560)
    ref.alpha_composite(m, ((1024 - 560) // 2, (1024 - 560) // 2 - 30))
    ref.convert("RGB").save(os.path.join(RENDER_DIR, "primary-mark-reference-1024.png"))

    board().save(os.path.join(PREVIEW_DIR, "logo-v2-board.png"))
    grid_sheet().save(os.path.join(PREVIEW_DIR, "primary-grid.png"))

    # 3D 大幅面稿：由原生 1536 渲染重采样，可重复执行（不入库，见 .gitignore）
    native = os.path.join(RENDER_DIR, "fur-render-primary-1536.png")
    if os.path.exists(native):
        src = Image.open(native).convert("RGB")
        big = src.resize((src.width * 2, src.height * 2), Image.LANCZOS)
        big = big.filter(ImageFilter.UnsharpMask(radius=2.2, percent=55, threshold=2))
        big.save(os.path.join(RENDER_DIR, "fur-render-primary-3072.png"))
        print("3d upscale:", big.size)
    print("done:", HERE)


if __name__ == "__main__":
    main()
