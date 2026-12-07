#!/usr/bin/env python3
"""把 box 图标里的蓝色底换成黑底，白色图形与抗锯齿边缘保持不变。

做法：按「白度」t 做线性映射
    原像素 = t*白 + (1-t)*蓝
    新像素 = t*白 + (1-t)*黑
对每个像素解出 t（最小二乘，取白蓝连线上的投影），再按新两点重新合成。
这样边缘过渡像素自然从「蓝→白」变成「黑→白」，不会出现脏边。
"""
import os
import subprocess
import numpy as np
from PIL import Image

BASE_COMMIT = "653f3c9"          # 蓝色版图标所在的提交
BG = np.array([0x10, 0x10, 0x14], float)   # 与应用内深色底一致的近黑
WHITE = np.array([255.0, 255.0, 255.0])
BLUE = np.array([23.0, 136.0, 250.0])

RES = "/workspace/box/app/src/main/res"
DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def recolor(img):
    a = np.array(img.convert("RGBA")).astype(float)
    rgb, alpha = a[:, :, :3], a[:, :, 3:4] / 255.0
    d = WHITE - BLUE
    t = np.clip(((rgb - BLUE) @ d) / (d @ d), 0.0, 1.0)[:, :, None]
    new = t * WHITE + (1 - t) * BG
    out = np.concatenate([new, alpha * 255.0], axis=2)
    return Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), "RGBA")


def original(path_in_commit):
    data = subprocess.check_output(
        ["git", "-C", "/workspace/box", "show", f"{BASE_COMMIT}:{path_in_commit}"])
    import io
    return Image.open(io.BytesIO(data))


if __name__ == "__main__":
    for name in DENSITIES:
        for res in ("ic_launcher", "ic_splash"):
            rel = f"app/src/main/res/mipmap-{name}/{res}.png"
            src = original(rel)
            dst = recolor(src)
            assert dst.size == (DENSITIES[name], DENSITIES[name]), (rel, dst.size)
            dst.save(os.path.join("/workspace/box", rel))
    print("ok")