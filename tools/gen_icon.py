#!/usr/bin/env python3
"""生成 box 图标的位图回退版本，并输出各形态预览。

字形（自绘字标）：
  b = 圆头竖干 + 碗；o = 描边圆环；x = 两笔交叉，端头圆角。
所有圆按像素等比绘制（不做非等比缩放），整体按墨迹边界缩放进安全区。
几何定义与 drawable/ic_launcher_foreground.xml 保持同一套数字。
"""
import os
from PIL import Image, ImageDraw

BG = (0x10, 0x10, 0x14, 255)
FG = (255, 255, 255, 255)

SS = 8
INK_FRACTION = 0.58       # 墨迹宽度占 108dp 画布比例

# 设计单位：x 向右，y 向下；小写高度 H
W, H = 19.9, 10.0
STEM, GAP = 2.4, 0.55      # 字干宽、字母间距
ARC_Y, R_OUT, R_IN = 6.6, 3.4, 1.6
SW = 2.0                  # x 笔画宽


def draw_glyph(n):
    """n 为方形画布边长；按 W 宽等比绘制（字形本身撑满宽度）。"""
    img = Image.new("L", (n, n), 0)
    d = ImageDraw.Draw(img)
    u = n / W

    def P(x, y):
        return (x * u, y * u)

    # b 竖干
    d.rounded_rectangle([*P(0, 0), *P(STEM, H)], radius=STEM / 2 * u, fill=255)
    # b 碗：与 o 同规的描边环右半，圆心压在字干上
    cx, cy = P(STEM - 0.85, ARC_Y)
    d.pieslice([cx - R_OUT * u, cy - R_OUT * u, cx + R_OUT * u, cy + R_OUT * u],
               start=-90, end=90, fill=255)
    d.pieslice([cx - R_IN * u, cy - R_IN * u, cx + R_IN * u, cy + R_IN * u],
               start=-90, end=90, fill=0)
    # o 描边圆环
    ox = STEM - 0.4 + R_OUT + GAP + R_OUT
    ocx, _ = P(ox, ARC_Y)
    d.ellipse([ocx - R_OUT * u, cy - R_OUT * u, ocx + R_OUT * u, cy + R_OUT * u], fill=255)
    d.ellipse([ocx - R_IN * u, cy - R_IN * u, ocx + R_IN * u, cy + R_IN * u], fill=0)
    # x 两笔
    # x 两笔：端头留出半笔宽内缩，圆头收笔
    x0 = ox + R_OUT + GAP
    x1 = x0 + 2 * R_OUT
    e = SW / 2 / 1.0 + 0.05   # 端头内缩：半笔宽 + 余量
    for ax, bx in ((x0 + e, x1 - e), (x1 - e, x0 + e)):
        p1, p2 = P(ax, e), P(bx, H - e)
        d.line([p1, p2], fill=255, width=int(SW * u))
        for p in (p1, p2):
            r = SW / 2 * u
            d.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=255)
    return img


def glyph_mask(px, fraction):
    """方形蒙版内含等比字形；w 为字形墨迹宽度。"""
    w = int(round(px * fraction))
    h = int(round(w * H / W))
    big = draw_glyph(w * SS).resize((w, w), Image.LANCZOS)   # 保留方画布，不做非等比压缩
    m = Image.new("L", (px, px), 0)
    m.paste(big, ((px - w) // 2, (px - h) // 2))
    return m


def compose(px, fraction, bg=BG):
    img = Image.new("RGBA", (px, px), bg)
    m = glyph_mask(px, fraction)
    img.paste(Image.new("RGBA", (px, px), FG), (0, 0), m)
    return img


def rounded(img, ratio=None, circle=False):
    size = img.size[0]
    n = size * 4
    mask = Image.new("L", (n, n), 0)
    d = ImageDraw.Draw(mask)
    if circle:
        d.ellipse([0, 0, n - 1, n - 1], fill=255)
    else:
        d.rounded_rectangle([0, 0, n - 1, n - 1], radius=n * ratio, fill=255)
    mask = mask.resize((size, size), Image.LANCZOS)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out


if __name__ == "__main__":
    res = "/workspace/box/app/src/main/res"
    for name, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
        os.makedirs(f"{res}/mipmap-{name}", exist_ok=True)
        rounded(compose(px * 3, INK_FRACTION), ratio=0.208).resize((px, px), Image.LANCZOS).save(
            f"{res}/mipmap-{name}/ic_launcher.png")
        compose(px, INK_FRACTION, bg=(16, 16, 20, 0)).save(f"{res}/mipmap-{name}/ic_splash.png")

    full = compose(384, INK_FRACTION)
    tiles = [full, rounded(full, ratio=0.208), rounded(full, circle=True)]
    pad = 24
    canvas = Image.new("RGBA", (len(tiles) * (384 + pad) + pad, 384 + pad * 2), (70, 70, 78, 255))
    for i, im in enumerate(tiles):
        canvas.paste(im, (pad + i * (384 + pad), pad), im)
    canvas.convert("RGB").save("/data/local/tmp/eta/box_icon_preview.png")
    print("ok")