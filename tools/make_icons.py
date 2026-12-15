#!/usr/bin/env python3
"""从 docs/icon.png 生成各密度的启动器图标与 splash 图标。

源图是 1024×1024 的圆角方形（四角透明），所以只需等比缩放到各密度，
不再自己画圆角或底色：改动图标只要换 docs/icon.png 再跑一遍本脚本。
"""
import os

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SOURCE = os.path.join(ROOT, "docs/icon.png")
DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

if __name__ == "__main__":
    src = Image.open(SOURCE).convert("RGBA")
    for density, px in DENSITIES.items():
        icon = src.resize((px, px), Image.LANCZOS)
        for name in ("ic_launcher", "ic_splash"):
            path = os.path.join(ROOT, f"app/src/main/res/mipmap-{density}/{name}.png")
            icon.save(path, optimize=True)
    print("ok")
