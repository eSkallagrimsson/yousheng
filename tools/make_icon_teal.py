# -*- coding: utf-8 -*-
"""由声启动图标：红色渐变 + 白色双音符（替换旧紫色/重影图标）"""
import os

import numpy as np
from PIL import Image, ImageDraw

OUT = r"D:\ai工程\由声-Android\app\src\main\res"
C1 = (47, 211, 198)
C2 = (14, 143, 135)


def grad(size):
    y = np.linspace(0, 1, size)[:, None]
    x = np.linspace(0, 1, size)[None, :]
    t = np.clip(x * 0.45 + y * 0.55, 0, 1)
    arr = np.zeros((size, size, 4), dtype=np.uint8)
    for i in range(3):
        arr[..., i] = (C1[i] * (1 - t) + C2[i] * t).astype(np.uint8)
    arr[..., 3] = 255
    return Image.fromarray(arr, "RGBA")


def note(size, color=(255, 255, 255, 255)):
    S = size
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    cx, cy = 0.5 * S, 0.55 * S
    r = 0.105 * S
    heads = [(cx - 0.17 * S, cy + 0.19 * S), (cx + 0.13 * S, cy + 0.13 * S)]
    for hx, hy in heads:
        d.ellipse([hx - r, hy - r * 0.86, hx + r, hy + r * 0.86], fill=color)
    w = 0.052 * S
    top1, top2 = cy - 0.24 * S, cy - 0.30 * S
    d.rounded_rectangle([heads[0][0] + r * 0.62, top1, heads[0][0] + r * 0.62 + w, heads[0][1]],
                        radius=w * 0.5, fill=color)
    d.rounded_rectangle([heads[1][0] + r * 0.62, top2, heads[1][0] + r * 0.62 + w, heads[1][1]],
                        radius=w * 0.5, fill=color)
    x1 = heads[0][0] + r * 0.62 + w
    x2 = heads[1][0] + r * 0.62 + w
    beam = 0.052 * S
    d.polygon([(x1 - w, top1), (x2, top2), (x2, top2 + beam), (x1 - w, top1 + beam)], fill=color)
    return img


def make(size, round_icon=False):
    SS = 4
    big = size * SS
    base = grad(big)
    base = Image.alpha_composite(base, note(big))
    img = base.resize((size, size), Image.LANCZOS)
    mask = Image.new("L", (size, size), 0)
    md = ImageDraw.Draw(mask)
    if round_icon:
        md.ellipse([0, 0, size - 1, size - 1], fill=255)
    else:
        md.rounded_rectangle([0, 0, size - 1, size - 1], radius=int(size * 0.23), fill=255)
    img.putalpha(mask)
    return img


for name, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
    folder = os.path.join(OUT, f"mipmap-{name}")
    os.makedirs(folder, exist_ok=True)
    make(px).save(os.path.join(folder, "ic_launcher.png"))
    make(px, True).save(os.path.join(folder, "ic_launcher_round.png"))

for name, px in (("mdpi", 108), ("hdpi", 162), ("xhdpi", 216),
                 ("xxhdpi", 324), ("xxxhdpi", 432)):
    folder = os.path.join(OUT, f"mipmap-{name}")
    S = px * 4
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    inner = int(S * 0.55)
    fg.alpha_composite(note(inner), ((S - inner) // 2, (S - inner) // 2))
    fg.resize((px, px), Image.LANCZOS).save(os.path.join(folder, "ic_launcher_foreground.png"))

print("icons regenerated: red gradient + white note")
