"""The art for the "Vortex" faces: rows of rounded dashes flowing round a soft swirl, shading from one hue to a
warmer one, with outline hands or big leaning digits, and dark complication discs with a glowing ring. Everything is
drawn here from code (no fonts, no outside images) at 4x and scaled down, for the GTR 2e's 454 x 454 round screen.
"""

import math

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter
from skimage.measure import find_contours

SIZE = 454
C = SIZE / 2
SS = 4  # supersampling factor

# accent: the dashes at the upper left; warm: where they shade to at the lower right; light: highlights;
# digits: the time; ring: the glow round the complication circles
PALETTES = {
    "rose": dict(accent=(255, 46, 190), warm=(255, 140, 118), light=(255, 205, 240), digits=(255, 84, 216),
                 ring=(176, 84, 255)),
    "fern": dict(accent=(96, 210, 72), warm=(226, 228, 84), light=(214, 250, 190), digits=(150, 240, 96),
                 ring=(60, 200, 160)),
    "iris": dict(accent=(132, 88, 255), warm=(236, 104, 220), light=(222, 206, 255), digits=(172, 132, 255),
                 ring=(96, 140, 255)),
    "tide": dict(accent=(36, 160, 255), warm=(70, 226, 200), light=(200, 236, 255), digits=(80, 196, 255),
                 ring=(60, 120, 255)),
    "ember": dict(accent=(255, 92, 40), warm=(255, 196, 72), light=(255, 226, 188), digits=(255, 140, 60),
                  ring=(255, 80, 96)),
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


# ---- the flow field ------------------------------------------------------------------------------------------
#
# Rows of rounded dashes follow the level lines of a "flow": straight rows turned by a twist that is strongest in
# the middle (a smooth bump, so the centre has no kink) and rippled by a slow wave. Where the rows spread apart,
# extra rows are slipped in between so the field stays even to the rim. Dashes grow a little toward the top and
# where rows are wider apart, which reads as depth. Light comes from a few soft spots (a crest at the top, a warm glow
# low on the right), and the colour runs from the accent at the upper left to a second, warmer hue at the lower right.

def flow_field(A=1.1, R=160.0, base=0.35, wave=14.0, wl=70.0, centre=(C, 222.0)):
    ys, xs = np.mgrid[0:SIZE + 1, 0:SIZE + 1].astype(float)
    x, y = xs - centre[0], ys - centre[1]
    r = np.hypot(x, y)
    a = A * np.exp(-(r / R) ** 2) + base
    ca, sa = np.cos(a), np.sin(a)
    xr, yr = x * ca - y * sa, x * sa + y * ca
    return yr + wave * np.sin(xr / wl + 0.6) * np.exp(-(r / 320.0) ** 2)


def smoothstep(e0, e1, v):
    t = min(1.0, max(0.0, (v - e0) / (e1 - e0)))
    return t * t * (3 - 2 * t)


def light_at(x, y, lev):
    def blob(cx, cy, sx, sy):
        return math.exp(-(((x - cx) / sx) ** 2 + ((y - cy) / sy) ** 2))
    b = 0.74 + 0.42 * blob(250, 40, 170, 110) + 0.42 * blob(330, 400, 140, 110) + 0.18 * blob(60, 260, 110, 150)
    b *= 0.88 + 0.12 * math.sin(lev / 48.0 + 1.3)
    r = math.hypot(x - C, y - C) / C
    return b * (1 - 0.25 * smoothstep(0.78, 1.0, r))


def background(palette, shade=None, dim=1.0, row=14.5, period=26.0, dash=21.0, width=5.8):
    """The dash field for a palette, as an RGB image. `shade(x, y)` (0 to 1) darkens parts of it, such as the
    soft shadow behind the digits; `dim` scales it all."""
    accent, warm, light = palette["accent"], palette["warm"], palette["light"]
    psi = flow_field()
    gy, gx = np.gradient(psi)
    spacing = 1.0 / np.maximum(np.hypot(gx, gy), 1e-3)
    big = Image.new("RGB", (SIZE * SS, SIZE * SS), (0, 0, 0))
    d = ImageDraw.Draw(big)
    lo, hi = psi.min(), psi.max()
    for frac, need in ((0.0, 0.0), (0.5, 1.55), (0.25, 3.1), (0.75, 3.1)):
        for li, lev in enumerate(np.arange(lo + frac * row, hi, row)):
            for cont in find_contours(psi, lev):
                pts = cont[:, ::-1]
                s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(pts, axis=0).T))])
                t = ((li + frac * 2) * 0.5 % 1) * period
                while t < s[-1] - 2:
                    px, py = np.interp(t, s, pts[:, 0]), np.interp(t, s, pts[:, 1])
                    g = float(spacing[int(np.clip(py, 0, SIZE)), int(np.clip(px, 0, SIZE))])
                    persp = (1.0 + 0.18 * (C - py) / C) * float(np.clip(g, 0.8, 1.45)) ** 0.6
                    step, L = period * persp, dash * persp
                    if need and g < need:
                        t += step
                        continue
                    qx, qy = np.interp(t + L, s, pts[:, 0]), np.interp(t + L, s, pts[:, 1])
                    t += step
                    mx, my = (px + qx) / 2, (py + qy) / 2
                    if math.hypot(mx - C, my - C) > C * 0.99:
                        continue
                    b = light_at(mx, my, lev) * dim * (1 - shade(mx, my) if shade else 1)
                    if b < 0.04:
                        continue
                    k = (((mx - C) * 0.55 + (my - C) * 0.85) / C + 1) / 2
                    col = mix(accent, warm, smoothstep(0.3, 0.95, k))
                    col = mix((0, 0, 0), col, min(1.0, b))
                    col = mix(col, light, max(0.0, b - 0.9) * 2.2)
                    vx, vy = qx - px, qy - py
                    n = math.hypot(vx, vy) or 1.0
                    vx, vy = vx / n, vy / n
                    w = width * persp ** 0.8
                    h = (L - w) / 2
                    capsule(d, (mx - vx * h) * SS, (my - vy * h) * SS, (mx + vx * h) * SS, (my + vy * h) * SS,
                            w * SS, col)
    return circle_mask(downsample(big))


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


SLANT = 0.17  # how far the digits lean: x moves this much per px of height (about 10 degrees)


def slant(img, k=SLANT):
    """Leans an image to the right by k px per px of height, widening it to fit."""
    w, h = img.size
    extra = int(math.ceil(k * h))
    return img.transform((w + extra, h), Image.AFFINE, (1, k, -k * h, 0, 1, 0), resample=Image.BICUBIC)


def bold_digit(ch, height, stroke, colour, light, glow=5):
    """A solid, leaning digit with a lighter top and a soft glow of its own colour (the glow fits in `glow` px)."""
    mask = digit_mask(ch, height, stroke)
    pad = glow * SS
    w, h = mask.size
    m = Image.new("L", (w + 2 * pad, h + 2 * pad), 0)
    m.paste(mask, (pad, pad))
    m = slant(m)
    halo = m.filter(ImageFilter.GaussianBlur(glow * SS / 2.2)).point(lambda v: int(v * 0.5))
    shade = Image.linear_gradient("L").resize(m.size)  # 0 at the top, 255 at the bottom
    fill = Image.composite(Image.new("RGB", m.size, colour), Image.new("RGB", m.size, mix(colour, light, 0.45)), shade)
    out = Image.new("RGBA", m.size, colour + (0,))
    out.putalpha(halo)
    body = fill.convert("RGBA")
    body.putalpha(m)
    out.alpha_composite(body)
    return downsample(out)


def hollow_digit(ch, height, stroke, colour, outline=3, glow=5):
    """The always-on screen's digit: just the outline, leaning like the bold one and on the same canvas size."""
    mask = digit_mask(ch, height, stroke)
    inner = mask.filter(ImageFilter.MinFilter(2 * outline * SS + 1))
    mask = ImageChops.subtract(mask, inner)
    pad = glow * SS
    m = Image.new("L", (mask.width + 2 * pad, mask.height + 2 * pad), 0)
    m.paste(mask, (pad, pad))
    m = slant(m)
    out = Image.new("RGBA", m.size, colour + (0,))
    out.putalpha(m)
    return downsample(out)


# ---- complications: dark discs with a glowing ring, an icon on top, a number from the watch's font below ------

def disc(img, cx, cy, r, ring, fill=(14, 2, 18)):
    """Draws a complication disc on an RGB image: dark inside, a thin ring with a soft glow around it."""
    big = img.convert("RGBA").resize((SIZE * SS, SIZE * SS), Image.LANCZOS)
    glow = Image.new("L", big.size, 0)
    gd = ImageDraw.Draw(glow)
    gd.ellipse(((cx - r - 3) * SS, (cy - r - 3) * SS, (cx + r + 3) * SS, (cy + r + 3) * SS), outline=255,
               width=int(5 * SS))
    glow = glow.filter(ImageFilter.GaussianBlur(5 * SS)).point(lambda v: int(min(255, v * 1.6)))
    layer = Image.new("RGBA", big.size, ring + (0,))
    layer.putalpha(glow)
    big.alpha_composite(layer)
    d = ImageDraw.Draw(big)
    d.ellipse(((cx - r) * SS, (cy - r) * SS, (cx + r) * SS, (cy + r) * SS), fill=fill + (255,))
    d.ellipse(((cx - r) * SS, (cy - r) * SS, (cx + r) * SS, (cy + r) * SS), outline=mix(ring, (255, 255, 255), 0.25)
              + (255,), width=int(2.4 * SS))
    return downsample(big).convert("RGB")


def icon(img, kind, cx, cy, size, colour):
    """Small line icons drawn onto an RGB image: heart (pulse), steps (two footprints), battery."""
    big = img.convert("RGB").resize((SIZE * SS, SIZE * SS), Image.LANCZOS)
    d = ImageDraw.Draw(big)
    s = size * SS
    x, y = cx * SS, cy * SS
    if kind == "heart":
        r = s * 0.27
        d.ellipse((x - 2 * r, y - r * 1.4, x, y + r * 0.6), fill=colour)
        d.ellipse((x, y - r * 1.4, x + 2 * r, y + r * 0.6), fill=colour)
        d.polygon([(x - 1.93 * r, y - 0.1 * r), (x + 1.93 * r, y - 0.1 * r), (x, y + 2.0 * r)], fill=colour)
    elif kind == "steps":
        for dx, dy, k in ((-0.2, 0.12, 1), (0.2, -0.12, 1)):
            fx, fy = x + dx * s, y + dy * s
            d.ellipse((fx - 0.13 * s, fy - 0.32 * s, fx + 0.13 * s, fy + 0.12 * s), fill=colour)
            d.ellipse((fx - 0.09 * s, fy + 0.18 * s, fx + 0.09 * s, fy + 0.36 * s), fill=colour)
    elif kind == "battery":
        w, h = s * 0.62, s * 0.34
        d.rounded_rectangle((x - w / 2, y - h / 2, x + w / 2, y + h / 2), radius=h * 0.3, outline=colour,
                            width=int(1.6 * SS))
        d.rounded_rectangle((x + w / 2 + 0.6 * SS, y - h * 0.22, x + w / 2 + 2.2 * SS, y + h * 0.22), radius=SS,
                            fill=colour)
        d.rounded_rectangle((x - w / 2 + 2.6 * SS, y - h / 2 + 2.6 * SS, x + w * 0.12, y + h / 2 - 2.6 * SS),
                            radius=SS, fill=colour)
    return downsample(big)


# ---- previews ----------------------------------------------------------------------------------------------------

def place_hand(canvas, hand, angle_deg):
    img, px, py = hand
    # pad so the pivot is the image centre, turn about it, then centre on the dial
    r = int(math.hypot(max(px, img.width - px), max(py, img.height - py))) + 2
    sq = Image.new("RGBA", (2 * r, 2 * r), (0, 0, 0, 0))
    sq.paste(img, (r - px, r - py))
    sq = sq.rotate(-angle_deg, resample=Image.BICUBIC)
    canvas.alpha_composite(sq, (int(C - r), int(C - r)))

