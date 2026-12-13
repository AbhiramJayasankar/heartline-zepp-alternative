"""The "Telemetry" faces: a dense digital face after the Pixel Watch's data-heavy digital faces. A fine tick ring,
monoline digits, a row of chips (weekday, battery, date), two progress rings that the watch fills itself (heart rate
and steps), and small readings along the rim (sunrise or sunset, temperature, calories).

Everything is drawn from code: the letters and digits are a small monoline font defined below on a 6 x 10 grid, so
no font files are used. Positions are in the watch's 454-pixel screen.
"""
import math

from PIL import Image, ImageDraw

import design as D

SS = D.SS
C = D.C

PALETTES = {
    # line: rings, markers and progress; tick: the tick ring; digits: time, values and icons; chip / ink: the chips;
    # shade: the darker marker dots
    "cyborg": {"line": (200, 144, 255), "tick": (244, 208, 228), "digits": (152, 236, 255), "chip": (80, 52, 98),
               "ink": (228, 182, 242), "shade": (64, 44, 80)},
    "lime": {"line": (210, 242, 120), "tick": (232, 246, 206), "digits": (236, 255, 196), "chip": (58, 72, 30),
             "ink": (222, 244, 168), "shade": (52, 64, 32)},
    "coral": {"line": (255, 148, 126), "tick": (255, 218, 204), "digits": (255, 228, 206), "chip": (96, 44, 38),
              "ink": (255, 198, 182), "shade": (80, 40, 34)},
}

# A monoline font on a 6 x 10 grid: each glyph is a list of polylines (x, y), drawn with round ends and joins.
_O = [(1, 0), (5, 0), (6, 1), (6, 9), (5, 10), (1, 10), (0, 9), (0, 1), (1, 0)]
# Digits use arcs ("a", cx, cy, rx, ry, from, to; degrees, 0 at 3 o'clock, clockwise) for a rounder monospace look.
FONT = {
    "0": [("a", 3, 3, 3, 3, 180, 360), ("a", 3, 7, 3, 3, 0, 180), [(0, 3), (0, 7)], [(6, 3), (6, 7)],
          [(4.5, 2.4), (1.5, 7.6)]],
    "1": [[(0.8, 2.2), (3.2, 0), (3.2, 10)], [(0.6, 10), (5.8, 10)]],
    "2": [("a", 3, 3, 3, 3, 180, 380), [(5.82, 4.03), (0, 10), (6, 10)]],
    "3": [("a", 3, 2.7, 2.9, 2.7, 200, 450), ("a", 3, 7.3, 3, 2.7, 270, 520)],
    "4": [[(4.6, 10), (4.6, 0), (0, 7), (6, 7)]],
    "5": [[(5.6, 0), (0.6, 0), (0.3, 4.4)], ("a", 3, 6.6, 3, 3.4, 205, 520)],
    "6": [("a", 3, 7, 3, 3, 0, 360), [(0.15, 6.2), (3.8, 0)]],
    "7": [[(0, 0), (6, 0), (2, 10)]],
    "8": [("a", 3, 2.55, 2.55, 2.55, 0, 360), ("a", 3, 7.3, 3, 2.7, 0, 360)],
    "9": [("a", 3, 3, 3, 3, 0, 360), [(5.85, 3.8), (2.2, 10)]],
    "A": [[(0, 10), (0, 2), (2, 0), (4, 0), (6, 2), (6, 10)], [(0, 6), (6, 6)]],
    "B": [[(0, 0), (5, 0), (6, 1), (6, 4), (5, 5), (0, 5)], [(5, 5), (6, 6), (6, 9), (5, 10), (0, 10), (0, 0)]],
    "C": [[(6, 1), (5, 0), (1, 0), (0, 1), (0, 9), (1, 10), (5, 10), (6, 9)]],
    "D": [[(0, 0), (4, 0), (6, 2), (6, 8), (4, 10), (0, 10), (0, 0)]],
    "E": [[(6, 0), (0, 0), (0, 10), (6, 10)], [(0, 5), (4.5, 5)]],
    "F": [[(6, 0), (0, 0), (0, 10)], [(0, 5), (4.5, 5)]],
    "G": [[(6, 1), (5, 0), (1, 0), (0, 1), (0, 9), (1, 10), (5, 10), (6, 9), (6, 5.5), (3.5, 5.5)]],
    "J": [[(6, 0), (6, 9), (5, 10), (1, 10), (0, 9)]],
    "H": [[(0, 0), (0, 10)], [(6, 0), (6, 10)], [(0, 5), (6, 5)]],
    "I": [[(1, 0), (5, 0)], [(3, 0), (3, 10)], [(1, 10), (5, 10)]],
    "K": [[(0, 0), (0, 10)], [(6, 0), (0, 6)], [(2, 4.2), (6, 10)]],
    "L": [[(0, 0), (0, 10), (6, 10)]],
    "M": [[(0, 10), (0, 0), (3, 5), (6, 0), (6, 10)]],
    "N": [[(0, 10), (0, 0), (6, 10), (6, 0)]],
    "O": [_O],
    "P": [[(0, 10), (0, 0), (5, 0), (6, 1), (6, 4), (5, 5), (0, 5)]],
    "R": [[(0, 10), (0, 0), (5, 0), (6, 1), (6, 4), (5, 5), (0, 5)], [(3, 5), (6, 10)]],
    "S": [[(6, 1), (5, 0), (1, 0), (0, 1), (0, 4), (1, 5), (5, 5), (6, 6), (6, 9), (5, 10), (1, 10), (0, 9)]],
    "T": [[(0, 0), (6, 0)], [(3, 0), (3, 10)]],
    "U": [[(0, 0), (0, 9), (1, 10), (5, 10), (6, 9), (6, 0)]],
    "V": [[(0, 0), (3, 10), (6, 0)]],
    "W": [[(0, 0), (0, 10), (3, 6), (6, 10), (6, 0)]],
    "Y": [[(0, 0), (3, 5), (6, 0)], [(3, 5), (3, 10)]],
    ":": [[(3, 3), (3, 3)], [(3, 8.6), (3, 8.6)]],
    " ": [],
    ".": [[(3, 10), (3, 10)]],
    "%": [[(6, 0), (0, 10)], [(1, 1), (1, 1)], [(5, 9), (5, 9)]],
    "-": [[(1, 5), (5, 5)]],
}
GRID_W, GRID_H = 6, 10


def mono(text, height, stroke, colour, tracking=0.45, wide=1.0):
    """`text` in the monoline font, `height` px tall (cap height), as an RGBA image with a little margin. `wide`
    stretches the glyphs sideways (the time uses wider digits)."""
    k = (height - stroke) / GRID_H
    kx = k * wide
    adv = (GRID_W + GRID_W * tracking) * kx
    w = int(len(text) * adv - GRID_W * tracking * kx + stroke) + 4
    h = int(height) + 4
    big = Image.new("L", (w * SS, h * SS), 0)
    d = ImageDraw.Draw(big)
    o = (stroke / 2 + 2) * SS
    for i, ch in enumerate(text):
        for part in FONT.get(ch, []):
            if isinstance(part, tuple):
                _, cx, cy, rx, ry, a0, a1 = part
                n = max(8, int(abs(a1 - a0) / 5))
                line = [(cx + rx * math.cos(math.radians(a0 + (a1 - a0) * t / n)),
                         cy + ry * math.sin(math.radians(a0 + (a1 - a0) * t / n))) for t in range(n + 1)]
            else:
                line = part
            pts = [(o + (i * adv + x * kx) * SS, o + y * k * SS) for x, y in line]
            for (x0, y0), (x1, y1) in zip(pts, pts[1:]) if len(pts) > 1 else [(pts[0], pts[0])]:
                D.capsule(d, x0, y0, x1, y1, stroke * SS, 255)
    mask = big.resize((w, h), Image.LANCZOS)
    out = Image.new("RGBA", (w, h), colour + (0,))
    out.putalpha(mask)
    return out


class Canvas:
    """A 4x canvas for the dial's lines and shapes, scaled down at the end."""

    def __init__(self, clear=False):
        self.big = Image.new("RGBA", (D.SIZE * SS, D.SIZE * SS), (0, 0, 0, 0 if clear else 255))
        self.d = ImageDraw.Draw(self.big)

    def line(self, x0, y0, x1, y1, width, colour):
        D.capsule(self.d, x0 * SS, y0 * SS, x1 * SS, y1 * SS, width * SS, colour)

    def polar(self, r, deg):
        a = math.radians(deg - 90)  # 0 at 12 o'clock, clockwise
        return C + r * math.cos(a), C + r * math.sin(a)

    def arc(self, cx, cy, r, a0, a1, width, colour):
        steps = max(6, int(abs(a1 - a0) / 2))
        pts = []
        for t in range(steps + 1):
            a = math.radians(a0 + (a1 - a0) * t / steps - 90)
            pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
        for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
            self.line(x0, y0, x1, y1, width, colour)

    def dot(self, x, y, r, colour):
        self.d.ellipse(((x - r) * SS, (y - r) * SS, (x + r) * SS, (y + r) * SS), fill=colour)

    def rounded(self, x0, y0, x1, y1, radius, fill=None, outline=None, width=0):
        self.d.rounded_rectangle((x0 * SS, y0 * SS, x1 * SS, y1 * SS), radius=radius * SS, fill=fill, outline=outline,
                                 width=int(width * SS))

    def paste(self, img, x, y):
        """An RGBA image drawn at normal size, placed with its top-left at (x, y)."""
        big = img.resize((img.width * SS, img.height * SS), Image.LANCZOS)
        self.big.alpha_composite(big, (int(x * SS), int(y * SS)))

    def done(self):
        return self.big.resize((D.SIZE, D.SIZE), Image.LANCZOS)


def ring(cv, pal, dim=1.0):
    """The tick ring, the markers at 12, 3, 6 and 9 with darker dots beside them, and the inner circle."""
    tick = D.scale(pal["tick"], dim)
    soft = D.scale(pal["tick"], 0.78 * dim)
    for i in range(120):
        deg = i * 3
        major = i % 10 == 0
        (x0, y0), (x1, y1) = cv.polar(212 if major else 216, deg), cv.polar(223, deg)
        cv.line(x0, y0, x1, y1, 2.6 if major else 1.9, tick if major else soft)
    line = D.scale(pal["line"], dim)
    shade = D.scale(pal["shade"], dim)
    tx, ty = cv.polar(198, 0)
    cv.d.polygon([((tx - 8) * SS, (ty - 5) * SS), ((tx + 8) * SS, (ty - 5) * SS), (tx * SS, (ty + 7) * SS)],
                 fill=line)
    for deg in (90, 180, 270):
        cv.dot(*cv.polar(198, deg), 6, line)
    for deg in (0, 90, 180, 270):
        for side in (-11, 11):
            cv.dot(*cv.polar(198, deg + side), 6, shade)
    cv.arc(C, C, 184, 0, 360, 1.6, D.scale(pal["line"], 0.5 * dim))


TIME_H, TIME_STROKE, TIME_WIDE = 54, 5.0, 1.3
TIME_TOP = 112
CHIP_Y, CHIP_H = 227, 30
CHIP_TEXT = 13  # cap height of the chip letters
RINGS = ((C - 80, 307, "heart", 4), (C + 80, 307, "steps", 2))  # cx, cy, icon, data type
RING_R, RING_W = 56, 5
RING_A0, RING_A1 = 212, 508  # open at the bottom, where the icon sits (0 at 12 o'clock, clockwise)


def chip(cv, x0, x1, pal, label=None):
    cv.rounded(x0, CHIP_Y - CHIP_H / 2, x1, CHIP_Y + CHIP_H / 2, 6, fill=pal["chip"] + (255,))
    if label:
        img = mono(label, CHIP_TEXT, 2.0, pal["ink"])
        cv.paste(img, (x0 + x1) / 2 - img.width / 2, CHIP_Y - img.height / 2)


def word_images(words, pal):
    """Words for the chips (weekday, month), all padded to one width so they line up."""
    imgs = [mono(wd, CHIP_TEXT, 2.0, pal["ink"]) for wd in words]
    w = max(i.width for i in imgs)
    out = []
    for i in imgs:
        o = Image.new("RGBA", (w, i.height), (0, 0, 0, 0))
        o.alpha_composite(i, (0, 0))
        out.append(o)
    return out


WEEKDAYS = ("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
MONTHS = ("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")


def icon_line(cv, kind, cx, cy, colour, angle=0.0):
    """Small icons in the font's stroke: sunrise, thermometer, flame, battery."""
    if kind == "sun":
        cv.arc(cx, cy + 2, 5, 270, 450, 1.8, colour)
        cv.line(cx - 9, cy + 2, cx + 9, cy + 2, 1.8, colour)
        for deg in (-60, -30, 0, 30, 60):
            a = math.radians(deg - 90)
            cv.line(cx + 7.5 * math.cos(a), cy + 2 + 7.5 * math.sin(a), cx + 10 * math.cos(a), cy + 2 + 10 * math.sin(a),
                    1.6, colour)
    elif kind == "flame":
        cv.d.polygon([(cx * SS, (cy - 8) * SS), ((cx + 5.5) * SS, (cy + 1) * SS), ((cx + 4) * SS, (cy + 6) * SS),
                      ((cx - 4) * SS, (cy + 6) * SS), ((cx - 5.5) * SS, (cy + 1) * SS)], fill=colour)
    elif kind == "temp":
        cv.rounded(cx - 2.6, cy - 8, cx + 2.6, cy + 3, 2.6, outline=colour, width=1.7)
        cv.dot(cx, cy + 4.5, 4.4, colour)
    elif kind == "battery":
        cv.rounded(cx - 8, cy - 4.5, cx + 6, cy + 4.5, 2, outline=colour, width=1.7)
        cv.rounded(cx + 7, cy - 2, cx + 9, cy + 2, 1, fill=colour)
        cv.rounded(cx - 6, cy - 2.5, cx + 2, cy + 2.5, 1, fill=colour)


def rim_icon(cv, kind, deg, radius, colour, inward=False):
    """An icon on the rim at `deg` (0 at 12 o'clock, clockwise), turned to follow the ring like the text beside it:
    tops outward at the top of the dial, toward the centre at the bottom."""
    tmp = Canvas(clear=True)
    icon_line(tmp, kind, C, C, colour)
    turn = deg - 180 if inward else deg
    r = 16 * SS  # the icon fits in a 32-px square round the centre
    box = tmp.big.crop((int(C * SS - r), int(C * SS - r), int(C * SS + r), int(C * SS + r)))
    box = box.rotate(-turn, resample=Image.BICUBIC)
    x, y = cv.polar(radius, deg)
    cv.big.alpha_composite(box, (int(x * SS - r), int(y * SS - r)))
