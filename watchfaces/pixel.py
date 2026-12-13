"""The "Ripple" faces: a digital face after the Pixel Watch's dash-field face (photo of a Pixel Watch, 9 Dec 2026).

Big upright condensed digits, hours over minutes in the middle; two dark circles with a softly glowing ring at mid
height, each showing an icon; and a field of small rounded dashes in rows that arch over the top and sag at the
bottom, bunching toward the sides like lines on a curved surface, with bands of light running across them. The
dashes shade from coral at the top to magenta at the bottom, fade before the rim, and darken round the digits and
the circles so those stand clear.

Measured on the photo against the watch's glass and scaled to the GTR 2e's 454-pixel screen: digit rows 131 px tall
at x 156 to 289 (hours from y 74, minutes from 213), circles of radius 55 centred at y 210, 135 px either side of
the middle, dashes about 21 x 6.5 px, rows about 15 px apart in the middle.

Everything is drawn here from code (no fonts, no outside images), at 4x and scaled down.
"""
import math

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter
from skimage.measure import find_contours

import design as D

SIZE, C, SS = D.SIZE, D.C, D.SS

# top / bottom: the dashes at the top and the bottom; light: highlights; digits / rim: the time and its edge;
# ring_top / ring_bottom: the circles' glow; icon: the icons in them
PALETTES = {
    "rose": dict(top=(240, 120, 106), bottom=(232, 104, 212), light=(255, 206, 226), digits=(246, 116, 228),
                 rim=(232, 52, 96), ring_top=(118, 70, 214), ring_bottom=(206, 40, 76), icon=(255, 226, 246)),
    "ember": dict(top=(255, 176, 74), bottom=(255, 92, 54), light=(255, 228, 190), digits=(255, 150, 64),
                  rim=(220, 60, 24), ring_top=(214, 96, 40), ring_bottom=(214, 30, 40), icon=(255, 238, 214)),
}

# Sizes from the Pixel's own digits (cut from its picture, 10 Dec 2026): rows 136 px tall, 12 px apart, 131 px wide.
# The two rows together are centred on the screen's middle, as are the circles either side.
DIGIT_H, DIGIT_STROKE = 136, 21     # px: a digit's height and stroke
DIGIT_PAD = 5                       # px round each digit image for its glow
DIGIT_GAP = 7                       # px between the two digits of a row
HOURS_TOP = int(C) - (2 * DIGIT_H + 12) // 2   # 85: the block runs 85 to 369, its middle on 227
MINUTES_TOP = HOURS_TOP + DIGIT_H + 12
DISC_R = 55
DISCS = ((int(C) - 142, int(C)), (int(C) + 142, int(C)))  # left and right circle centres, as on the Pixel


# ---- the dash field ------------------------------------------------------------------------------------------------

def zigzag(x, y):
    """Where the dashes join into zigzag strings, low on the right of the reference: 1 at its heart, 0 away."""
    return np.exp(-(((x - 335) / 85) ** 2 + ((y - 318) / 62) ** 2))


def rows_field():
    """Rows of the dash field as level lines. Straight rows are bent so they sag at the top and bulge at the bottom
    (closing up toward the middle, opening toward the sides). Then the whole pattern is turned 14 degrees
    counter-clockwise, and up to 57 degrees more near the centre, so most rows rise to the right as on the reference.
    A slow wave runs across the rows, and a fine ripple low on the right turns the dashes there into a zigzag.

    The turn, twist and bend were fitted to the dash angles measured on the photo (structure tensor, 289 samples
    away from the digits and circles): the angle error fell from 0.23 to 0.10 (1 - cos of the doubled angle)."""
    ys, xs = np.mgrid[0:SIZE + 1, 0:SIZE + 1].astype(float)
    dx, dy = (xs - C) / C, (ys - C + 7.9) / C
    a = math.radians(-13.9) + math.radians(-57.3) * np.exp(-(np.hypot(dx, dy) / 0.307) ** 2)
    xr = dx * np.cos(a) + dy * np.sin(a)
    yr = -dx * np.sin(a) + dy * np.cos(a)
    f = C * yr / (1 + 0.887 * xr ** 2)
    f += 6.0 * np.sin(xs / 46.0 + 0.4) * np.exp(-((ys - 300) / 180) ** 2)
    f += 4.0 * np.sin(xs / 7.0) * zigzag(xs, ys)  # one wave per two dashes: neighbours tilt opposite ways
    return f


def brightness(x, y, lev):
    """How lit a dash is: bright at the upper left and along the bottom, dim at the upper and middle right, with
    bands of light crossing the rows (the shimmer on the reference), and dark toward the rim."""
    def blob(cx, cy, sx, sy):
        return math.exp(-(((x - cx) / sx) ** 2 + ((y - cy) / sy) ** 2))
    b = 0.55 + 0.9 * blob(140, 150, 150, 120) + 0.8 * blob(230, 400, 210, 90) + 0.6 * blob(340, 330, 110, 90)
    b -= 0.45 * blob(395, 170, 90, 110)
    u = 0.55 * x - 0.85 * y + 9.0 * math.sin(x / 37.0)
    b *= 0.35 + 0.75 * (0.5 + 0.5 * math.sin(u / 23.0 + lev / 31.0)) ** 1.4
    r = math.hypot(x - C, y - C) / C
    return max(0.0, b) * (1 - D.smoothstep(0.84, 0.97, r))


def background(pal, shade=None, row=15.0, period=28.0, dash=21.0, width=6.5):
    """The dash field as an RGB image; shade(x, y) from 0 to 1 darkens parts of it."""
    psi = rows_field()
    gy, gx = np.gradient(psi)
    spacing = 1.0 / np.maximum(np.hypot(gx, gy), 1e-3)
    big = Image.new("RGB", (SIZE * SS, SIZE * SS), (0, 0, 0))
    d = ImageDraw.Draw(big)
    lo, hi = psi.min(), psi.max()
    rng = np.random.default_rng(7)  # dash to dash variety, the same on every build
    for li, lev in enumerate(np.arange(lo, hi, row)):
        for cont in find_contours(psi, lev):
            pts = cont[:, ::-1]
            if len(pts) < 3:
                continue
            s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(pts, axis=0).T))])
            t = (li % 2) * period / 2  # every other row half a step along, like bricks
            while t < s[-1] - 2:
                px, py = np.interp(t, s, pts[:, 0]), np.interp(t, s, pts[:, 1])
                g = float(spacing[int(np.clip(py, 0, SIZE)), int(np.clip(px, 0, SIZE))])
                k = float(np.clip(g, 0.55, 1.2)) ** 0.7  # rows closer together: smaller dashes, as in perspective
                z = float(zigzag(px, py))
                L = dash * k * (0.85 + 0.3 * rng.random() * (1 - z))
                step = period * k * (1 - z) + L * 1.02 * z  # in the zigzag the dashes touch end to end
                qx, qy = np.interp(t + L, s, pts[:, 0]), np.interp(t + L, s, pts[:, 1])
                t += step
                mx, my = (px + qx) / 2, (py + qy) / 2
                if math.hypot(mx - C, my - C) > C * 0.97:
                    continue
                b = brightness(mx, my, lev) * (0.8 + 0.4 * rng.random()) * (1 - shade(mx, my) if shade else 1)
                if b < 0.05:
                    continue
                col = D.mix(pal["top"], pal["bottom"], D.smoothstep(0.2, 0.8, my / SIZE))
                col = D.mix((0, 0, 0), col, min(1.0, b))
                col = D.mix(col, pal["light"], max(0.0, b - 0.85) * 1.6)
                vx, vy = qx - px, qy - py
                n = math.hypot(vx, vy) or 1.0
                vx, vy = vx / n, vy / n
                w = width * k ** 0.6
                h = max(0.0, (L - w) / 2)
                D.capsule(d, (mx - vx * h) * SS, (my - vy * h) * SS, (mx + vx * h) * SS, (my + vy * h) * SS, w * SS, col)
    return D.circle_mask(D.downsample(big))


# ---- digits: upright and condensed, round-ended strokes on a 40 x 100 box --------------------------------------------

GLYPHS = {
    "0": [("a", 20, 20, 20, 20, 180, 360), ("a", 20, 80, 20, 20, 0, 180), ("l", 0, 20, 0, 80), ("l", 40, 20, 40, 80)],
    "1": [("l", 26, 0, 26, 100), ("l", 26, 0, 6, 16)],
    "2": [("a", 20, 20, 20, 20, 180, 375), ("l", 39.3, 25.2, 0, 100), ("l", 0, 100, 40, 100)],
    "3": [("l", 2, 0, 38, 0), ("l", 38, 0, 14, 38), ("a", 20, 70, 20, 30, 240, 500)],
    "4": [("l", 30, 0, 0, 70), ("l", 0, 70, 40, 70), ("l", 30, 0, 30, 100)],
    "5": [("l", 38, 0, 3, 0), ("l", 3, 0, 1, 46), ("a", 20, 70, 20, 30, 212, 515)],
    "6": [("a", 20, 76, 20, 24, 0, 360), ("l", 0, 76, 0, 26), ("a", 20, 22, 20, 22, 180, 320)],
    "7": [("l", 0, 0, 40, 0), ("l", 40, 0, 12, 100)],
    "8": [("a", 20, 23, 17, 23, 0, 360), ("a", 20, 75, 20, 25, 0, 360)],
    "9": [("a", 20, 24, 20, 24, 0, 360), ("l", 40, 24, 40, 74), ("a", 20, 78, 20, 22, 0, 140)],
}


# The digits' typeface: Google Sans Flex (SIL Open Font License, fonts/OFL.txt), the Pixel Watch's family. Its axes
# were fitted to the Pixel's own digits on 10 Dec 2026 (overlap 0.935 of the four glyphs of "10" "09"): narrow,
# semi-bold, fully round stroke ends.
FONT = __import__("pathlib").Path(__file__).parent / "fonts" / "GoogleSansFlex.ttf"
FONT_AXES = {"Optical Size": 144, "Width": 44.3, "Weight": 575, "Roundness": 100, "Slant": 0}
ONE_SHIFT = -5 / 136   # the Pixel sets its "1" 5 px left of the middle of its place (its flag reaches left)


def _font(size):
    from PIL import ImageFont
    f = ImageFont.truetype(str(FONT), size)
    f.set_variation_by_axes([FONT_AXES[a["name"].decode()] for a in f.get_variation_axes()])
    return f


@__import__("functools").lru_cache(maxsize=None)
def _ink(ch, size):
    im = Image.new("L", (size * 2, size * 2), 0)
    ImageDraw.Draw(im).text((size // 2, size // 4), ch, font=_font(size), fill=255)
    return im.crop(im.getbbox())


@__import__("functools").lru_cache(maxsize=None)
def _digit_mask(ch, height, stroke):
    return _digit_mask_uncached(ch, height, stroke)


def digit_mask(ch, height=DIGIT_H, stroke=DIGIT_STROKE):
    return _digit_mask(ch, height, stroke).copy()


def _digit_mask_uncached(ch, height=DIGIT_H, stroke=DIGIT_STROKE):
    """The digit's shape at 4x (L mode, 255 inside), in a place as wide as the widest digit (the watch only
    left-aligns, so every digit gets the same width), padded by DIGIT_PAD."""
    if FONT.exists():
        probe = 400
        size = round(probe * height * SS / _ink("0", probe).height)  # ink of a digit exactly `height` tall
        glyphs = {c: _ink(c, size) for c in "0123456789"}
        place = max(g.width for c, g in glyphs.items() if c != "1")
        g = glyphs[ch]
        w, h = place + 2 * DIGIT_PAD * SS, height * SS + 2 * DIGIT_PAD * SS
        big = Image.new("L", (w, h), 0)
        x = (w - g.width) // 2 + (round(ONE_SHIFT * height * SS) if ch == "1" else 0)
        big.paste(g, (x, DIGIT_PAD * SS + (height * SS - g.height) // 2))
        return big
    # without the font: the digits drawn from strokes
    k = (height - stroke) / 100.0
    w = int(round(40 * k + stroke)) + 2 * DIGIT_PAD
    h = height + 2 * DIGIT_PAD
    big = Image.new("L", (w * SS, h * SS), 0)
    d = ImageDraw.Draw(big)
    o = (stroke / 2 + DIGIT_PAD) * SS
    for s in GLYPHS[ch]:
        if s[0] == "l":
            _, x0, y0, x1, y1 = s
            D.capsule(d, o + x0 * k * SS, o + y0 * k * SS, o + x1 * k * SS, o + y1 * k * SS, stroke * SS, 255)
        else:
            _, cx, cy, rx, ry, a0, a1 = s
            steps = max(8, int(abs(a1 - a0) / 4))
            pts = [(o + (cx + rx * math.cos(math.radians(a0 + (a1 - a0) * t / steps))) * k * SS,
                    o + (cy + ry * math.sin(math.radians(a0 + (a1 - a0) * t / steps))) * k * SS) for t in range(steps + 1)]
            for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
                D.capsule(d, x0, y0, x1, y1, stroke * SS, 255)
    return big


def digit(ch, pal):
    """A digit in one flat colour, edges smoothed, no rim or glow (the Pixel's digits are flat; an earlier reference
    picture made them look rimmed)."""
    out = Image.new("RGBA", digit_mask(ch).size, pal["digits"] + (0,))
    out.putalpha(digit_mask(ch))
    return D.downsample(out)


def hollow_digit(ch, pal, outline=3):
    """The always-on screen's digit: the outline only, dimmer, on the same canvas size."""
    m = digit_mask(ch)
    inner = m.filter(ImageFilter.MinFilter(2 * outline * SS + 1))
    ring = ImageChops.subtract(m, inner)
    out = Image.new("RGBA", m.size, D.scale(pal["digits"], 0.8) + (0,))
    out.putalpha(ring)
    return D.downsample(out)


# ---- the circles and their icons -----------------------------------------------------------------------------------

def disc(img, cx, cy, pal, r=DISC_R):
    """A dark circle with a soft ring that glows purple at the top and crimson at the bottom, onto an RGB image."""
    big = img.convert("RGBA").resize((SIZE * SS, SIZE * SS), Image.LANCZOS)
    d = ImageDraw.Draw(big)
    d.ellipse(((cx - r) * SS, (cy - r) * SS, (cx + r) * SS, (cy + r) * SS), fill=(6, 3, 9, 255))
    ring = Image.new("RGBA", big.size, (0, 0, 0, 0))
    rd = ImageDraw.Draw(ring)
    for i in range(180):
        a0, a1 = i * 2 - 90, i * 2 - 88          # PIL's degrees: 0 at 3 o'clock, clockwise
        mid = math.radians(a0 + 1)
        t = D.smoothstep(-0.6, 0.9, math.sin(mid))  # 0 at the top, 1 at the bottom
        col = D.mix(pal["ring_top"], pal["ring_bottom"], t)
        a = int(150 + 105 * t)                     # brighter low down, as on the reference
        rd.arc(((cx - r + 2) * SS, (cy - r + 2) * SS, (cx + r - 2) * SS, (cy + r - 2) * SS), a0, a1 + 1,
               fill=col + (a,), width=int(4.0 * SS))
    soft = ring.filter(ImageFilter.GaussianBlur(4.0 * SS))
    big.alpha_composite(soft)
    big.alpha_composite(soft)
    big.alpha_composite(ring.filter(ImageFilter.GaussianBlur(0.8 * SS)))
    return D.downsample(big).convert("RGB")


ICON_KINDS = ("heart", "run", "flame", "stress", "weather")


def icon_image(kind, size, colour):
    """An icon as an RGBA image `size` px square, with a soft glow of its own colour."""
    S = size * SS
    m = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(m)
    c = S / 2
    if kind == "heart":
        r = S * 0.2
        d.ellipse((c - 2 * r, c - r * 1.55, c, c + r * 0.45), fill=255)
        d.ellipse((c, c - r * 1.55, c + 2 * r, c + r * 0.45), fill=255)
        d.polygon([(c - 1.93 * r, c - 0.25 * r), (c + 1.93 * r, c - 0.25 * r), (c, c + 2.1 * r)], fill=255)
    elif kind == "run":
        # a runner leaning forward, after the Pixel's exercise icon
        w = S * 0.12
        def seg(p, q):
            D.capsule(d, p[0] * S, p[1] * S, q[0] * S, q[1] * S, w, 255)
        d.ellipse((0.58 * S - 0.095 * S, 0.15 * S - 0.095 * S, 0.58 * S + 0.095 * S, 0.15 * S + 0.095 * S), fill=255)
        hip, neck = (0.44, 0.56), (0.52, 0.32)
        seg(neck, hip)
        seg(neck, (0.36, 0.40)); seg((0.36, 0.40), (0.27, 0.50))   # back arm
        seg(neck, (0.63, 0.45)); seg((0.63, 0.45), (0.74, 0.40))   # front arm
        seg(hip, (0.60, 0.68)); seg((0.60, 0.68), (0.58, 0.85))    # front leg
        seg(hip, (0.34, 0.70)); seg((0.34, 0.70), (0.20, 0.72))    # back leg
    elif kind == "flame":
        pts = []
        for i in range(60):
            t = i / 59 * 2 * math.pi
            x = 0.5 + 0.22 * math.sin(t) * (1 - 0.35 * math.cos(t))
            y = 0.62 - 0.22 * math.cos(t) - 0.16 * (1 + math.cos(t)) ** 2 * 0.5
            pts.append((x * S, y * S))
        d.polygon(pts, fill=255)
        d.ellipse((0.43 * S, 0.58 * S, 0.57 * S, 0.80 * S), fill=0)
    elif kind == "stress":
        w = S * 0.07
        pts = [(0.18, 0.52), (0.32, 0.52), (0.40, 0.34), (0.50, 0.70), (0.59, 0.42), (0.66, 0.52), (0.82, 0.52)]
        for p, q in zip(pts, pts[1:]):
            D.capsule(d, p[0] * S, p[1] * S, q[0] * S, q[1] * S, w, 255)
    elif kind == "weather":
        d.ellipse((0.40 * S, 0.20 * S, 0.74 * S, 0.54 * S), outline=255, width=int(0.07 * S))
        for k in range(8):
            a = k * math.pi / 4
            D.capsule(d, (0.57 + 0.24 * math.cos(a)) * S, (0.37 + 0.24 * math.sin(a)) * S,
                      (0.57 + 0.30 * math.cos(a)) * S, (0.37 + 0.30 * math.sin(a)) * S, 0.05 * S, 255)
        cloud = Image.new("L", (S, S), 0)
        cd = ImageDraw.Draw(cloud)
        for bx, by, br in ((0.34, 0.62, 0.14), (0.50, 0.55, 0.17), (0.64, 0.64, 0.12)):
            cd.ellipse(((bx - br) * S, (by - br) * S, (bx + br) * S, (by + br) * S), fill=255)
        cd.rectangle((0.22 * S, 0.62 * S, 0.74 * S, 0.76 * S), fill=255)
        m = ImageChops.subtract(m, cloud.filter(ImageFilter.MaxFilter(int(0.06 * S) * 2 + 1)))
        m = ImageChops.lighter(m, cloud)
    glow = m.filter(ImageFilter.GaussianBlur(S * 0.05)).point(lambda v: int(v * 0.6))
    out = Image.new("RGBA", (S, S), colour + (0,))
    out.putalpha(glow)
    body = Image.new("RGBA", (S, S), colour + (0,))
    body.putalpha(m)
    out.alpha_composite(body)
    return D.downsample(out)


def shadow_mask(rows, digit_w, step):
    """Where the dashes darken: round the two rows of digits and the two circles, softly."""
    sh = Image.new("L", (SIZE, SIZE), 0)
    d = ImageDraw.Draw(sh)
    for x, top in rows:
        d.rounded_rectangle((x - 4, top - 2, x + step + digit_w + 4, top + DIGIT_H + 2 * DIGIT_PAD + 2), radius=26, fill=255)
    for cx, cy in DISCS:
        d.ellipse((cx - DISC_R - 10, cy - DISC_R - 10, cx + DISC_R + 10, cy + DISC_R + 10), fill=255)
    sh = sh.filter(ImageFilter.MaxFilter(9)).filter(ImageFilter.GaussianBlur(13))
    px = sh.load()
    return lambda x, y: 0.97 * px[min(SIZE - 1, max(0, int(x))), min(SIZE - 1, max(0, int(y)))] / 255
