# -*- coding: utf-8 -*-
"""生成「音乐湖」Android 图标：渐变底 + 湖面波纹 + 音符"""
import math
import os

from PIL import Image, ImageDraw, ImageFilter

OUT = r"D:\ai工程\音乐湖-Android\app\src\main\res"
S = 1024          # 母版尺寸
SS = 4            # 超采样倍数

C1 = (77, 124, 255)      # #4D7CFF
C2 = (139, 92, 246)      # #8B5CF6


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def gradient(size, c1, c2, angle=135):
    """对角渐变"""
    w = h = size
    img = Image.new("RGB", (w, h))
    px = img.load()
    rad = math.radians(angle)
    dx, dy = math.cos(rad), math.sin(rad)
    denom = abs(dx) * w + abs(dy) * h
    for y in range(h):
        for x in range(w):
            t = ((x * dx + y * dy) + (abs(dx) * w if dx < 0 else 0)
                 + (abs(dy) * h if dy < 0 else 0)) / denom
            px[x, y] = lerp(c1, c2, max(0.0, min(1.0, t)))
    return img


def rounded_mask(size, radius):
    m = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(m)
    d.rounded_rectangle([0, 0, size - 1, size - 1], radius=radius, fill=255)
    return m


def draw_note(d, size, color=(255, 255, 255, 255)):
    """双音符（♫）"""
    cx, cy = size * 0.5, size * 0.55
    # 两个音符头
    r = size * 0.105
    heads = [(cx - size * 0.17, cy + size * 0.19), (cx + size * 0.13, cy + size * 0.13)]
    for hx, hy in heads:
        d.ellipse([hx - r, hy - r * 0.86, hx + r, hy + r * 0.86], fill=color)
    # 竖杆
    w = size * 0.052
    top1 = cy - size * 0.24
    top2 = cy - size * 0.30
    d.rounded_rectangle([heads[0][0] + r * 0.62, top1, heads[0][0] + r * 0.62 + w, heads[0][1]],
                        radius=w * 0.5, fill=color)
    d.rounded_rectangle([heads[1][0] + r * 0.62, top2, heads[1][0] + r * 0.62 + w, heads[1][1]],
                        radius=w * 0.5, fill=color)
    # 横梁
    x1 = heads[0][0] + r * 0.62 + w
    x2 = heads[1][0] + r * 0.62 + w
    beam_h = size * 0.052
    d.polygon([(x1 - w, top1), (x2, top2), (x2, top2 + beam_h), (x1 - w, top1 + beam_h)],
              fill=color)


def draw_ripples(d, size, color):
    """底部两道湖面波纹"""
    w = size
    for i, (yy, alpha, lw) in enumerate(Object_ripples):
        pts = []
        amp = size * 0.022
        for x in range(0, w + 1, 4):
            y = yy + amp * math.sin((x / w) * math.pi * 2 + i * 1.6)
            pts.append((x, y))
        d.line(pts, fill=color + (alpha,), width=lw, joint="curve")


Object_ripples = [
    (0.80, 90, 10),
    (0.865, 55, 8),
]


def make_icon(size):
    big = size * SS
    base = gradient(big, C1, C2, angle=135)

    # 光晕
    glow = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse([big * 0.10, big * 0.02, big * 0.90, big * 0.82], fill=(255, 255, 255, 20))
    glow = glow.filter(ImageFilter.GaussianBlur(big * 0.06))
    base = Image.alpha_composite(base.convert("RGBA"), glow)

    layer = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    draw_ripples(d, big, (255, 255, 255))
    draw_note(d, big)
    base = Image.alpha_composite(base, layer)

    base = base.resize((size, size), Image.LANCZOS)
    return base


def save_densities():
    # 常规图标（圆角方形）
    for name, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        folder = os.path.join(OUT, f"mipmap-{name}")
        os.makedirs(folder, exist_ok=True)
        ico = make_icon(px)
        mask = rounded_mask(px, int(px * 0.23))
        ico.putalpha(mask)
        ico.save(os.path.join(folder, "ic_launcher.png"))
        ico.save(os.path.join(folder, "ic_launcher_round.png"))
        print(f"  mipmap-{name}: {px}px")

    # 自适应图标前景（108dp 画布，音符在中间安全区）
    fg_master = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg_master)
    # 画布缩到 72% 作为安全区
    inner = S * 0.62
    off = (S - inner) / 2 * 1.25
    draw_note_inner = Image.new("RGBA", (int(inner), int(inner)), (0, 0, 0, 0))
    draw_note(ImageDraw.Draw(draw_note_inner), int(inner))
    fg_master.alpha_composite(draw_note_inner, (int(off), int(off)))
    for name, px in (("mdpi", 108), ("hdpi", 162), ("xhdpi", 216),
                     ("xxhdpi", 324), ("xxxhdpi", 432)):
        folder = os.path.join(OUT, f"mipmap-{name}")
        fg_master.resize((px, px), Image.LANCZOS).save(
            os.path.join(folder, "ic_launcher_foreground.png"))
    print("  自适应前景已生成")


save_densities()
print("图标生成完成")
