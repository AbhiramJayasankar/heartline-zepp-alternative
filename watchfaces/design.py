"""The art for the "Vortex" faces: a field of short dashes swirling around the centre, outline hands, a round
date chip, and big stacked digits for the digital variant. Everything is drawn here from code (no fonts, no
outside images) at 4x and scaled down, for the GTR 2e's 454 x 454 round screen.
"""

import math
import random

from PIL import Image, ImageChops, ImageDraw, ImageFilter

SIZE = 454
C = SIZE / 2
SS = 4  # supersampling factor

# Accent colours: (name, dash colour, light tint used for the minute hand and highlights)
PALETTES = {
    "rose": ((255, 92, 160), (255, 196, 222)),
    "fern": ((150, 214, 72), (214, 240, 170)),
    "iris": ((150, 112, 255), (212, 200, 255)),
    "tide": ((64, 180, 255), (186, 228, 255)),
    "ember": ((255, 140, 56), (255, 212, 170)),
}

CHIP = (C, 352, 36)  # centre x, centre y, radius of the date chip


def mix(a, b, t):
    return tuple(int(round(x + (y - x) * t)) for x, y in zip(a, b))


def scale(c, k):
    return tuple(int(round(v * k)) for v in c)


def capsule(draw, x0, y0, x1, y1, width, fill):
    """A line with round ends (PIL's lines have square ends)."""
    draw.line((x0, y0, x1, y1), fill=fill, width=int(round(width)))
    r = width / 2
    for x, y in ((x0, y0), (x1, y1)):
        draw.ellipse((x - r, y - r, x + r, y + r), fill=fill)


def downsample(img):
    return img.resize((img.width // SS, img.height // SS), Image.LANCZOS)


# ---- the swirl --------------------------------------------------------------------------------------------------

def twist(r):
    """How far (radians) a point at radius r is turned: strong near the middle, fading out to the rim."""
    return 1.7 * math.exp(-r / 110.0) + 0.25 * math.exp(-((r - 160.0) / 70.0) ** 2)


def warp(x, y):
    r = math.hypot(x, y)
    a = twist(r)
    ca, sa = math.cos(a), math.sin(a)
    return x * ca - y * sa, x * sa + y * ca


def background(accent, light, seed=7, chip=True):
    """The dash field: a square grid of dashes, each turned by twist(radius), so the rows bend into a vortex.

    Brightness rises toward the middle and along one diagonal (a soft sheen that suggests light catching the
    strokes), and dashes shrink and dim toward the rim so the field melts into the black bezel.
    """
    rnd = random.Random(seed)
    big = Image.new("RGB", (SIZE * SS, SIZE * SS), (0, 0, 0))
    d = ImageDraw.Draw(big)
    step, across = 17.0, 11.0  # spacing along a row and between rows
    n = int(C * 1.7 / across)
    for i in range(-n, n + 1):
        for j in range(-n, n + 1):
            gx, gy = i * step + (step / 2 if j % 2 else 0), j * across
            x, y = warp(gx, gy)
            r = math.hypot(x, y)
            if r > C - 9:
                continue
            # dash direction: where the grid row through this point goes after the warp
            x2, y2 = warp(gx + 0.5, gy)
            dx, dy = x2 - x, y2 - y
            k = math.hypot(dx, dy) or 1.0
            dx, dy = dx / k, dy / k
            rim = min(1.0, (C - 9 - r) / 70.0)                     # fade out over the last 70 px
            core = 0.55 + 0.45 * math.exp(-((r - 95.0) / 85.0) ** 2)  # brightest in a ring around the middle
            ang = math.atan2(y, x)
            sheen = 0.5 + 0.5 * math.cos(ang + math.pi / 4)         # light from the upper right
            b = rim * core * (0.6 + 0.4 * sheen) * (0.9 + 0.2 * rnd.random())
            if chip:
                cx, cy, cr = CHIP
                gap = math.hypot(x + C - cx, y + C - cy) - (cr + 10)
                if gap < 0:
                    continue
                b *= min(1.0, 0.35 + gap / 30.0)
            if b < 0.06:
                continue
            length = step * (0.28 + 0.22 * core) * (0.6 + 0.4 * rim)
            width = 2.8 + 0.8 * core
            col = mix(scale(accent, min(1.0, 0.25 + 0.95 * b)), light, max(0.0, b - 0.72) * 1.6)
            px, py = (x + C) * SS, (y + C) * SS
            hx, hy = dx * length / 2 * SS, dy * length / 2 * SS
            capsule(d, px - hx, py - hy, px + hx, py + hy, width * SS, col)
    if chip:
        cx, cy, cr = CHIP
        ring = scale(accent, 0.55)
        d.ellipse(((cx - cr) * SS, (cy - cr) * SS, (cx + cr) * SS, (cy + cr) * SS), fill=(22, 22, 26))
        w = 2.5 * SS
        d.ellipse(((cx - cr) * SS + w, (cy - cr) * SS + w, (cx + cr) * SS - w, (cy + cr) * SS - w), outline=ring,
                  width=int(w))
    img = downsample(big)
    return circle_mask(img)


def circle_mask(img):
    mask = Image.new("L", (SIZE * SS, SIZE * SS), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, SIZE * SS - 1, SIZE * SS - 1), fill=255)
    out = Image.new("RGB", img.size, (0, 0, 0))
    out.paste(img, (0, 0), downsample(mask))
    return out


# ---- hands -------------------------------------------------------------------------------------------------------

def outline_hand(length, width, stroke, colour, start=16, stem=3.0, stem_colour=None):
    """A hollow rounded bar from `start` to `length` px from the pivot, joined to the pivot by a thin stem.

    Returns (RGBA image pointing at 12, pivot x, pivot y) for the watch, which turns it about the pivot.
    """
    pad = 4
    w = int(width + 2 * pad)
    h = int(length + width / 2 + pad + 8)
    px, py = w / 2, h - 8  # pivot near the bottom; 8 px below it for the stem's round end
    big = Image.new("RGBA", (w * SS, h * SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    top, bottom = py - length + width / 2, py - start - width / 2
    capsule(d, px * SS, py * SS, px * SS, (bottom + width / 2) * SS, stem * SS, stem_colour or colour)
    capsule(d, px * SS, top * SS, px * SS, bottom * SS, width * SS, colour)
    capsule(d, px * SS, top * SS, px * SS, bottom * SS, (width - 2 * stroke) * SS, (0, 0, 0, 0))
    return downsample(big), int(round(px)), int(round(py))


def seconds_hand(length, tail, colour):
    w = 14
    h = length + tail + 8
    px, py = w / 2, length + 4
    big = Image.new("RGBA", (w * SS, h * SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    capsule(d, px * SS, 4 * SS, px * SS, (py + tail) * SS, 2.6 * SS, colour)
    # the centre dot rides on the seconds hand, so it is drawn above both other hands
    r = 5.5 * SS
    d.ellipse((px * SS - r, py * SS - r, px * SS + r, py * SS + r), fill=colour)
    r = 2.2 * SS
    d.ellipse((px * SS - r, py * SS - r, px * SS + r, py * SS + r), fill=(0, 0, 0, 255))
    return downsample(big), int(round(px)), int(round(py))


def cap(colour, ring=None):
    s = 26
    big = Image.new("RGBA", (s * SS, s * SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    m = s * SS / 2
    if ring:
        d.ellipse((m - 9 * SS, m - 9 * SS, m + 9 * SS, m + 9 * SS), fill=(0, 0, 0, 255))
        d.ellipse((m - 7 * SS, m - 7 * SS, m + 7 * SS, m + 7 * SS), outline=ring, width=int(2.2 * SS))
    d.ellipse((m - 4 * SS, m - 4 * SS, m + 4 * SS, m + 4 * SS), fill=colour)
    return downsample(big), s // 2, s // 2


# ---- digits ------------------------------------------------------------------------------------------------------

# Each digit as strokes on a 60 x 100 box: ("l", x0, y0, x1, y1) lines and ("a", cx, cy, rx, ry, start, end) arcs
# (degrees, clockwise from 3 o'clock as PIL draws them). A rounded, condensed design of our own.
GLYPHS = {
    "0": [("a", 30, 30, 30, 30, 180, 360), ("a", 30, 70, 30, 30, 0, 180), ("l", 0, 30, 0, 70), ("l", 60, 30, 60, 70)],
    "1": [("l", 34, 0, 34, 100), ("l", 34, 0, 14, 18)],
    "2": [("a", 30, 30, 30, 30, 180, 360), ("a", 30, 30, 30, 30, 0, 40), ("l", 53, 49, 0, 100), ("l", 0, 100, 60, 100)],
    "3": [("a", 30, 27, 28, 27, 200, 450), ("a", 30, 73, 30, 27, 270, 520)],
    "4": [("l", 44, 0, 0, 68), ("l", 0, 68, 60, 68), ("l", 44, 0, 44, 100)],
    "5": [("l", 56, 0, 6, 0), ("l", 6, 0, 2, 44), ("a", 30, 66, 30, 34, 205, 520)],
    "6": [("a", 30, 70, 30, 30, 0, 360), ("l", 2, 64, 36, 0)],
    "7": [("l", 0, 0, 60, 0), ("l", 60, 0, 20, 100)],
    "8": [("a", 30, 25, 25, 25, 0, 360), ("a", 30, 73, 30, 27, 0, 360)],
    "9": [("a", 30, 30, 30, 30, 0, 360), ("l", 58, 36, 24, 100)],
}


def digit_mask(ch, height, stroke):
    """The digit's shape (L mode, 255 inside) at 4x, `height` px tall once scaled down."""
    k = (height - stroke) / 100.0
    w = int(60 * k + stroke) + 4
    big = Image.new("L", (w * SS, (height + 4) * SS), 0)
    d = ImageDraw.Draw(big)
    o = (stroke / 2 + 2) * SS
    r = stroke * SS / 2
    for s in GLYPHS[ch]:
        if s[0] == "l":
            _, x0, y0, x1, y1 = s
            capsule(d, o + x0 * k * SS, o + y0 * k * SS, o + x1 * k * SS, o + y1 * k * SS, stroke * SS, 255)
        else:
            _, cx, cy, rx, ry, a0, a1 = s
            # an arc as a chain of short round-ended segments: even width and round ends
            steps = max(8, int(abs(a1 - a0) / 4))
            pts = [(o + (cx + rx * math.cos(math.radians(a0 + (a1 - a0) * t / steps))) * k * SS,
                    o + (cy + ry * math.sin(math.radians(a0 + (a1 - a0) * t / steps))) * k * SS) for t in range(steps + 1)]
            for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
                capsule(d, x0, y0, x1, y1, stroke * SS, 255)
    return big


def digit(ch, height, stroke, colour, fill=True, outline=3):
    """A digit image: solid, or (fill=False) a hollow outline `outline` px wide, for the always-on screen."""
    mask = digit_mask(ch, height, stroke)
    if not fill:
        inner = mask.filter(ImageFilter.MinFilter(2 * outline * SS + 1))
        mask = ImageChops.subtract(mask, inner)
    alpha = downsample(mask)
    out = Image.new("RGBA", alpha.size, colour[:3] + (0,))
    out.putalpha(alpha)
    return out


def dashed_digit(ch, height, stroke, accent, light, seed):
    """A digit filled with short slanted dashes (the swirl's strokes, laid straight) inside a light rim."""
    mask = digit_mask(ch, height, stroke)
    w, h = mask.size
    tex = Image.new("RGB", (w, h), scale(accent, 0.42))
    d = ImageDraw.Draw(tex)
    rnd = random.Random(seed)
    gx, gy = 10 * SS, 7 * SS
    for y in range(-2, h // gy + 3):
        for x in range(-2, w // gx + 3):
            px, py = x * gx + (gx // 2 if y % 2 else 0), y * gy
            col = mix(scale(accent, 0.8 + 0.2 * rnd.random()), light, 0.3 * rnd.random())
            capsule(d, px - 3.2 * SS, py + 1.6 * SS, px + 3.2 * SS, py - 1.6 * SS, 2.8 * SS, col)
    inner = mask.filter(ImageFilter.MinFilter(2 * 3 * SS + 1))
    rim = ImageChops.subtract(mask, inner)
    tex.paste(light, (0, 0, w, h), rim)
    out = downsample(tex).convert("RGBA")
    out.putalpha(downsample(mask))
    return out


# ---- previews ----------------------------------------------------------------------------------------------------

def place_hand(canvas, hand, angle_deg):
    img, px, py = hand
    # pad so the pivot is the image centre, turn about it, then centre on the dial
    r = int(math.hypot(max(px, img.width - px), max(py, img.height - py))) + 2
    sq = Image.new("RGBA", (2 * r, 2 * r), (0, 0, 0, 0))
    sq.paste(img, (r - px, r - py))
    sq = sq.rotate(-angle_deg, resample=Image.BICUBIC)
    canvas.alpha_composite(sq, (int(C - r), int(C - r)))


def text_size(px):
    return px
