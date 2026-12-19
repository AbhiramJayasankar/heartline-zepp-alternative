"""Build the Vortex watch faces for the Amazfit GTR 2e.

    python build.py            # every face into out/ (.bin) and previews/ (.png)
    python build.py rose       # only faces whose name contains "rose"

Each face is one .bin for Heartline's "Install a watch face" (or Gadgetbridge / AmazFaces), and a 454 x 454 PNG
of how it should look at 10:08:36, for checking the art without the watch.
"""

import json
import math
import sys
from pathlib import Path

from PIL import Image

import design as D
import pixel as P
import telemetry as T
import gt2face
import quicklz

HERE = Path(__file__).parent
OUT, PREVIEWS = HERE / "out", HERE / "previews"
APP_ASSETS = HERE.parent / "android" / "app" / "src" / "main" / "assets" / "faces"  # the faces Heartline ships
ALL = 0xFFFFFFFF
LANG_ALL = 2  # "All languages" in localized image ranges

# name, palette, kind, face id (bytes 18-21 of the header: the id the watch lists the face under; one per face so
# they can sit side by side on the watch)
FACES = [
    ("vortex-rose", "rose", "analog", 61001),
    ("vortex-fern", "fern", "analog", 61002),
    ("vortex-iris", "iris", "analog", 61003),
    ("vortex-tide", "tide", "analog", 61004),
    ("vortex-rose-digital", "rose", "pixel", 61011),
    ("vortex-ember-digital", "ember", "pixel", 61012),
    ("telemetry-cyborg", "cyborg", "telemetry", 61021),
    ("telemetry-lime", "lime", "telemetry", 61022),
    ("telemetry-coral", "coral", "telemetry", 61023),
]

PREVIEW_TIME = (10, 8, 36)
PREVIEW_DATA = {"heart": "72", "steps": "6420", "battery": "84", "day": "09", "month": "12", "calories": "1500",
                "sunrise": "18:32", "temperature": "28°", "weekday": "WED"}
DATE_SIZE = 30  # system font size of the day number in the chip
DATA_SIZE = 22  # system font size of the numbers in the complication discs
LIVE = 360  # pixel size of the face's live copy on Heartline's Watch page (assets/faces/live/<name>/)
HEART, STEPS, BATTERY = 4, 2, 1  # data types (SashaCX75's GTR 2 editor; wfjs lists the same)
CALORIES, WEATHER, SUNRISE = 3, 8, 12  # also from them: Heartline sends weather, sunrise and sunset
FONT = "C:/Windows/Fonts/segoeuib.ttf"  # only to draw the watch's text in the previews


def rgba(img):
    return img.convert("RGBA").tobytes()


class Images:
    """Collects image blobs; ids count from 1 as the watch reads them."""

    def __init__(self):
        self.blobs = []

    def add(self, img):
        img = img.convert("RGBA")
        self.blobs.append(gt2face.encode_image(img.tobytes(), img.width, img.height))
        return len(self.blobs)


def argb(rgb):
    return 0xFF000000 | rgb[0] << 16 | rgb[1] << 8 | rgb[2]


def pointer(image_id, pivot):
    return {1: int(D.C), 2: int(D.C), 4: {1: {1: pivot[0], 2: pivot[1]}, 2: image_id}, 6: 0.0, 7: 360.0}


def text(x, baseline, size, colour):
    """Text in the watch's own font. The watch takes y as the baseline (photo of the watch, 2026-12-09) and only
    left-aligns, so x is the left edge."""
    return {2: {2: {1: int(x), 2: int(baseline)}, 3: 0, 4: size, 5: argb(colour), 6: 0}, 4: 0, 5: 0, 6: 0}


def curved_text(radius, start_deg, size, colour):
    """Text in the watch's font along a circle round the centre, from `start_deg` (0 at 12 o'clock, clockwise, as
    the watch measures it: photo of the watch, 2026-12-09). The watch runs it clockwise with the tops outward, so it
    reads well only on the top half. Layout from a face made with SashaCX75's editor (`2: {1: circle}`)."""
    return {2: {1: {1: int(D.C), 2: int(D.C), 3: int(radius), 4: 0}, 3: int(start_deg), 4: size,
                5: argb(colour), 6: 0}, 4: 0, 5: 0, 6: 0}


def turned_text(x, baseline, size, colour, turn_deg):
    """Straight text turned by `turn_deg` clockwise round its start (field 3 of the system font; a guess that it
    turns straight text the way it places curved text)."""
    t = text(x, baseline, size, colour)
    t[2][3] = int(turn_deg)
    return t


def circle_scale(cx, cy, r, a0, a1, width, colour):
    """A progress ring the watch fills itself, from a0 to a1 (0 at 12 o'clock, clockwise: photo of the watch)."""
    return {1: {1: int(cx), 2: int(cy), 3: float(a0), 4: float(a1), 5: float(r)}, 4: argb(colour),
            5: int(width), 6: 0}


def preview_turned(img, value, x, baseline, size, colour, turn_deg):
    from PIL import ImageDraw, ImageFont
    font = ImageFont.truetype(FONT, size)
    w = int(font.getlength(value)) + 4
    pad = w + size
    layer = Image.new("RGBA", (2 * pad, 2 * pad), (0, 0, 0, 0))
    ImageDraw.Draw(layer).text((pad, pad), value, font=font, fill=colour, anchor="ls")
    layer = layer.rotate(-turn_deg, center=(pad, pad), resample=Image.BICUBIC)
    img.alpha_composite(layer, (int(x - pad), int(baseline - pad)))


def preview_curved(img, value, radius, start_deg, size, colour, inward=False):
    from PIL import ImageDraw, ImageFont
    font = ImageFont.truetype(FONT, size)
    deg = start_deg
    sign = -1 if inward else 1
    for ch in value:
        w = font.getlength(ch)
        glyph = Image.new("RGBA", (int(w) + 4, size + 8), (0, 0, 0, 0))
        ImageDraw.Draw(glyph).text((2, size + 2), ch, font=font, fill=colour, anchor="ls")
        mid = deg + sign * math.degrees(w / 2 / radius)
        rot = glyph.rotate(-(mid - 180) if inward else -mid, expand=True, resample=Image.BICUBIC)
        a = math.radians(mid - 90)
        rr = radius - size * 0.3 if inward else radius + size * 0.3
        x, y = D.C + rr * math.cos(a), D.C + rr * math.sin(a)
        img.alpha_composite(rot, (int(x - rot.width / 2), int(y - rot.height / 2)))
        deg += sign * math.degrees(w / radius)


def data_field(kind, x, baseline, size, colour):
    return {1: kind, 5: {2: 1, 3: text(x, baseline, size, colour)}}


def day_number(cx, cy, colour):
    width = DATE_SIZE * 1.1  # two digits, zero padded, so the width is fixed
    t = text(cx - width / 2, cy + DATE_SIZE * 0.35, DATE_SIZE, colour)
    t[5] = 1
    return {1: [{1: 2, 2: 1, 3: t}]}


def preview_text(img, x, baseline, size, value, colour):
    from PIL import ImageDraw, ImageFont
    ImageDraw.Draw(img).text((x, baseline), value, font=ImageFont.truetype(FONT, size), fill=colour, anchor="ls")


def complication(bg, look_texts, kind, cx, cy, r, pal, value_kind, digits):
    """A disc with an icon and a live number under it. The number starts `digits` characters' width left of the
    centre, as the watch can't centre text."""
    bg = D.disc(bg, cx, cy, r, pal["ring"])
    bg = D.icon(bg, kind, cx, cy - r * 0.3, 26, D.mix(pal["light"], (255, 255, 255), 0.3))
    x = cx - digits * DATA_SIZE * 0.29
    look_texts.append((x, cy + r * 0.52, DATA_SIZE, PREVIEW_DATA[kind], pal["light"], kind))
    return bg, data_field(value_kind, x, cy + r * 0.52, DATA_SIZE, pal["light"])


def analog_face(palette):
    pal = D.PALETTES[palette]
    accent, light = pal["accent"], pal["light"]
    # darker in the middle, so the hands read clearly over the dashes
    bg = D.background(pal, shade=lambda x, y: 0.55 * math.exp(-((x - D.C) ** 2 + (y - D.C) ** 2) / 95.0 ** 2))
    texts, fields = [], []
    for kind, cx, value_kind, digits in (("heart", 102, HEART, 2), ("steps", 352, STEPS, 4)):
        bg, field = complication(bg, texts, kind, cx, D.C, 40, pal, value_kind, digits)
        fields.append(field)
    cx, cy, cr = D.CHIP
    bg = D.disc(bg, cx, cy, cr, pal["ring"])
    texts.append((cx - DATE_SIZE * 0.55, cy + DATE_SIZE * 0.35, DATE_SIZE, PREVIEW_DATA["day"], (255, 255, 255), "day"))
    hour = D.outline_hand(118, 22, 4, (236, 236, 242, 255))
    minute = D.outline_hand(178, 18, 4, light + (255,))
    second = D.seconds_hand(196, 34, accent + (255,))
    hour_aod = D.outline_hand(118, 22, 3, (150, 150, 156, 255))
    minute_aod = D.outline_hand(178, 18, 3, D.scale(light, 0.7) + (255,))

    h, m, s = PREVIEW_TIME
    look = bg.convert("RGBA")
    for t in texts:
        preview_text(look, *t[:5])
    D.place_hand(look, hour, (h % 12 + m / 60) * 30)
    D.place_hand(look, minute, (m + s / 60) * 6)
    D.place_hand(look, second, s * 6)

    im = Images()
    bg_id = im.add(bg)
    ids = [im.add(x[0]) for x in (hour, minute, second, hour_aod, minute_aod)]
    preview_id = im.add(look.resize((306, 306), Image.LANCZOS))
    params = {
        3: {1: {1: LANG_ALL, 2: {1: preview_id, 2: 1}}, 2: bg_id},  # no colour (3): with one, only it showed
        4: {2: {1: pointer(ids[0], hour[1:]), 2: pointer(ids[1], minute[1:]), 3: pointer(ids[2], second[1:])}},
        5: {2: day_number(cx, cy, (255, 255, 255)), 3: fields},
        10: {1: {2: {1: pointer(ids[3], hour_aod[1:]), 2: pointer(ids[4], minute_aod[1:])}}},
    }
    layers = {}
    for key, hand in (("hour", hour), ("minute", minute), ("second", second)):
        layers[key] = Image.new("RGBA", (D.SIZE, D.SIZE), (0, 0, 0, 0))
        D.place_hand(layers[key], hand, 0)
    live = {"dial": bg, "layers": layers, "spec": {"kind": "analog", "accent": hexc(accent), "texts": live_texts(texts)}}
    return params, im.blobs, look, live


DIGIT_H, DIGIT_STROKE, GLOW = 116, 23, 5
DIGIT_GAP = -16  # px between digit images: negative, as each image carries its lean and glow on both sides
HOURS = (D.C + 30, 92)    # centre x and top of the hours row: up and to the right
MINUTES = (D.C - 30, 226)  # minutes: down and to the left, as on the reference face
DISCS = ((100, 150, "heart", HEART, 2), (354, 296, "steps", STEPS, 4))


def digital_face(palette):
    pal = D.PALETTES[palette]
    digits = [D.bold_digit(str(n), DIGIT_H, DIGIT_STROKE, pal["digits"], pal["light"], GLOW) for n in range(10)]
    hollow = [D.hollow_digit(str(n), DIGIT_H, DIGIT_STROKE, D.scale(pal["digits"], 0.8), glow=GLOW)
              for n in range(10)]
    # all digits one width, so a row can be placed by its left edge (the watch only left-aligns)
    w = max(d.width for d in digits)
    digits = [pad_to(d, w) for d in digits]
    hollow = [pad_to(d, w) for d in hollow]
    row_w = 2 * w + DIGIT_GAP
    rows = [(int(cx - row_w / 2), top) for cx, top in (HOURS, MINUTES)]

    # a soft shadow behind each row, so the digits stand clear of the dashes
    from PIL import ImageFilter
    shadow = Image.new("L", (D.SIZE, D.SIZE), 0)
    for x, top in rows:
        for k in range(2):
            shape = digits[8].getchannel("A").point(lambda v: 255 if v > 40 else 0)
            shadow.paste(255, (x + k * (w + DIGIT_GAP), top), shape)
    shadow = shadow.filter(ImageFilter.MaxFilter(17)).filter(ImageFilter.GaussianBlur(10)).point(lambda v: min(255, int(v * 1.4)))
    sh = shadow.load()

    bg = D.background(pal, shade=lambda x, y: 0.92 * sh[min(D.SIZE - 1, int(x)), min(D.SIZE - 1, int(y))] / 255)
    texts, fields = [], []
    for cx, cy, kind, value_kind, n in DISCS:
        bg, field = complication(bg, texts, kind, cx, cy, 42, pal, value_kind, n)
        fields.append(field)
    bx, by = 112, 376
    bg = D.icon(bg, "battery", bx, by - 6, 26, (130, 240, 210))
    texts.append((bx + 12, by, 18, PREVIEW_DATA["battery"], (200, 250, 236), "battery"))
    fields.append(data_field(BATTERY, bx + 12, by, 18, (200, 250, 236)))

    h, m, _ = PREVIEW_TIME
    look = bg.convert("RGBA")
    for t in texts:
        preview_text(look, *t[:5])
    for (x, top), value in zip(rows, (h, m)):
        for k, ch in enumerate("%02d" % value):
            look.alpha_composite(digits[int(ch)], (x + k * (w + DIGIT_GAP), top))

    im = Images()
    bg_id = im.add(bg)
    first = [im.add(d) for d in digits][0]
    first_aod = [im.add(d) for d in hollow][0]
    preview_id = im.add(look.resize((306, 306), Image.LANCZOS))

    def numbers(first_id):
        def line(kind, x, y):
            return {1: kind, 2: 1, 3: {1: {1: x, 2: y, 4: {1: LANG_ALL, 2: {1: first_id, 2: 10}}}, 4: DIGIT_GAP, 5: 1}}
        return {1: [line(0, *rows[0]), line(1, *rows[1])]}

    params = {
        3: {1: {1: LANG_ALL, 2: {1: preview_id, 2: 1}}, 2: bg_id},  # no colour (3): with one, only it showed
        4: {1: numbers(first)},
        5: {3: fields},
        10: {1: {1: numbers(first_aod)}},
    }
    live = {"dial": bg, "layers": {str(n): d for n, d in enumerate(digits)},
            "spec": {"kind": "digital", "accent": hexc(pal["accent"]), "rows": rows, "step": w + DIGIT_GAP,
                     "texts": live_texts(texts)}}
    return params, im.blobs, look, live


# ---- the Pixel-style digital faces (see pixel.py): two circles the wearer can change and tap ----------------------

STRESS, PAI = 16, 5
# what each circle can show, in the order the watch's edit screen steps through them; the first is the default.
# Tapping a circle opens the watch's own app for it (heart rate, activity, and so on).
SLOT_CHOICES = (
    (("heart", HEART), ("run", STEPS), ("flame", CALORIES), ("stress", STRESS), ("weather", WEATHER)),
    (("run", STEPS), ("heart", HEART), ("flame", CALORIES), ("stress", STRESS), ("weather", WEATHER)),
)
ICON = 52      # px, an icon's image
SLOT_PAD = 7   # px between a circle and the edit screen's ring round it


def pixel_face(palette):
    pal = P.PALETTES[palette]
    digits = [P.digit(str(n), pal) for n in range(10)]
    hollow = [P.hollow_digit(str(n), pal) for n in range(10)]
    w = max(d.width for d in digits)
    digits = [pad_to(d, w) for d in digits]
    hollow = [pad_to(d, w) for d in hollow]
    gap = P.DIGIT_GAP - 2 * P.DIGIT_PAD          # the watch's gap between digit images, which carry their glow
    step = w + gap
    left = int(round(D.C - (2 * (w - 2 * P.DIGIT_PAD) + P.DIGIT_GAP) / 2)) - P.DIGIT_PAD
    rows = [(left, P.HOURS_TOP - P.DIGIT_PAD), (left, P.MINUTES_TOP - P.DIGIT_PAD)]

    bg = P.background(pal, shade=P.shadow_mask(rows, w, step))
    for cx, cy in P.DISCS:
        bg = P.disc(bg, cx, cy, pal)

    icons = {kind: P.icon_image(kind, ICON, pal["icon"]) for kind in P.ICON_KINDS}
    im = Images()
    bg_id = im.add(bg)
    icon_ids = {kind: im.add(img) for kind, img in icons.items()}

    def box(cx, cy, r):
        return {1: {1: int(cx - r), 2: int(cy - r), 3: int(2 * r), 4: int(2 * r)}}

    def ring(size, width, colour):
        from PIL import ImageDraw
        img = Image.new("RGBA", (size * D.SS, size * D.SS), (0, 0, 0, 0))
        o = width * D.SS / 2
        ImageDraw.Draw(img).ellipse((o, o, size * D.SS - 1 - o, size * D.SS - 1 - o), outline=colour,
                                    width=int(width * D.SS))
        return D.downsample(img)

    side = 2 * (P.DISC_R + SLOT_PAD)
    active = im.add(ring(side, 4, (255, 255, 255, 255)))
    inactive = im.add(ring(side, 2, pal["icon"] + (120,)))

    look = bg.convert("RGBA")
    widgets = []
    for (cx, cy), choices in zip(P.DISCS, SLOT_CHOICES):
        x0, y0 = cx - side // 2, cy - side // 2
        options = []
        for kind, data in choices:
            # what the edit screen shows for this choice: the circle with its icon, cut from the face itself
            pv = bg.convert("RGBA").crop((x0, y0, x0 + side, y0 + side))
            pv.alpha_composite(icons[kind], (side // 2 - ICON // 2, side // 2 - ICON // 2))
            activity = {1: data, 6: box(cx, cy, P.DISC_R),
                        7: {1: {1: cx - ICON // 2, 2: cy - ICON // 2}, 2: icon_ids[kind]}}
            options.append({1: [{1: LANG_ALL, 2: {1: im.add(pv), 2: 1}}], 3: [activity]})
        widgets.append({1: x0, 2: y0, 3: side, 4: side, 5: options, 6: active, 7: inactive})
        look.alpha_composite(icons[choices[0][0]], (cx - ICON // 2, cy - ICON // 2))
    dial = look.copy()  # the Watch page's live copy: the circles with their default icons

    h, m, _ = PREVIEW_TIME
    for (x, top), value in zip(rows, (h, m)):
        for k, ch in enumerate("%02d" % value):
            look.alpha_composite(digits[int(ch)], (x + k * step, top))

    first = [im.add(d) for d in digits][0]
    first_aod = [im.add(d) for d in hollow][0]
    preview_id = im.add(look.resize((306, 306), Image.LANCZOS))

    def numbers(first_id):
        def line(kind, x, y):
            return {1: kind, 2: 1, 3: {1: {1: x, 2: y, 4: {1: LANG_ALL, 2: {1: first_id, 2: 10}}}, 4: gap, 5: 1}}
        return {1: [line(0, *rows[0]), line(1, *rows[1])]}

    params = {
        3: {1: {1: LANG_ALL, 2: {1: preview_id, 2: 1}}, 2: bg_id},
        4: {1: numbers(first)},
        6: {1: widgets, 4: 1},  # 4: keep showing the time while the circles are being changed
        10: {1: {1: numbers(first_aod)}},
    }
    live = {"dial": dial.convert("RGB"), "layers": {str(n): d for n, d in enumerate(digits)},
            "spec": {"kind": "digital", "accent": hexc(pal["digits"]), "rows": rows, "step": step, "texts": []}}
    return params, im.blobs, look, live


def telemetry_face(palette):
    """A dense digital face after the Pixel Watch's: see telemetry.py."""
    pal = T.PALETTES[palette]
    cv = T.Canvas()
    T.ring(cv, pal)
    cyan = pal["digits"]

    # the time: HH:MM in wide monoline digits, the colon on the dial
    digits = [T.mono(str(n), T.TIME_H, T.TIME_STROKE, cyan, wide=T.TIME_WIDE) for n in range(10)]
    w = max(d.width for d in digits)
    digits = [pad_to(d, w) for d in digits]
    gap, colon = 2, 20
    total = 4 * w + 2 * gap + colon
    hx = int(D.C - total / 2)
    mx = hx + 2 * w + gap + colon
    rows = [(hx, T.TIME_TOP), (mx, T.TIME_TOP)]
    k = (T.TIME_H - T.TIME_STROKE) / T.GRID_H
    colon_x = hx + 2 * w + gap / 2 + colon / 2
    for gy in (3.0, 8.6):
        cv.dot(colon_x, T.TIME_TOP + 2 + T.TIME_STROKE / 2 + gy * k, T.TIME_STROKE * 0.62, cyan + (255,))

    # chips: weekday | DIGITAL MODE | month day, joined by thin lines out to the inner circle
    texts, fields = [], []
    chips = ((60, 120), (136, 304), (320, 396))
    line = D.scale(pal["line"], 0.6) + (255,)
    edges = [D.C - 184] + [x for c in chips for x in c] + [D.C + 184]
    for x0, x1 in zip(edges[0::2], edges[1::2]):
        cv.line(x0 + 1, T.CHIP_Y, x1 - 1, T.CHIP_Y, 1.6, line)
    T.chip(cv, *chips[0], pal)
    T.chip(cv, *chips[1], pal, "DIGITAL MODE")
    T.chip(cv, *chips[2], pal)
    week = T.word_images(T.WEEKDAYS, pal)
    day_digits = [T.mono(str(n), T.CHIP_TEXT, 2.0, pal["ink"]) for n in range(10)]
    dw = max(d.width for d in day_digits)
    day_digits = [pad_to(d, dw) for d in day_digits]
    top = int(T.CHIP_Y - week[0].height / 2)
    wx = int((chips[0][0] + chips[0][1]) / 2 - week[0].width / 2)
    # the date as day.month in digit images: the watch draws any image set like digits, so month names can't be
    # shown (twelve month words came out as FEB and MAR for December: photo of the watch, 2026-12-09)
    day_gap, dot_w = -1, 7
    date_w = 4 * dw + 2 * day_gap + dot_w
    dyx = int((chips[2][0] + chips[2][1]) / 2 - date_w / 2)
    mox = dyx + 2 * dw + day_gap + dot_w
    cv.dot(dyx + 2 * dw + day_gap + dot_w / 2, top + 2 + T.CHIP_TEXT - 1.5, 1.4, pal["ink"] + (255,))

    # two rings the watch fills (heart rate, steps), the icon in the gap at the bottom, the value in the middle
    cv.line(D.C, T.CHIP_Y + 24, D.C, 396, 1.6, line)
    track = D.scale(pal["line"], 0.34) + (255,)
    for cx, cy, kind, data in T.RINGS:
        cv.arc(cx, cy, T.RING_R, T.RING_A0, T.RING_A1, T.RING_W, track)
        n, size = (2, 26) if kind == "heart" else (4, 24)
        x = cx - n * size * 0.29
        texts.append((x, cy + 9, size, PREVIEW_DATA[kind], cyan, kind))
        f = data_field(data, x, cy + 9, size, cyan)
        f[3] = circle_scale(cx, cy, T.RING_R, T.RING_A0, T.RING_A1, T.RING_W, pal["line"])
        fields.append(f)

    # along the rim: sunrise or sunset and temperature at the top, calories and battery at the bottom
    rim = 190
    T.rim_icon(cv, "sun", 299, rim + 7, cyan + (255,))
    T.rim_icon(cv, "temp", 34, rim + 7, cyan + (255,))
    T.rim_icon(cv, "flame", 204, rim + 7, cyan + (255,), inward=True)
    T.rim_icon(cv, "battery", 156, rim + 7, cyan + (255,), inward=True)
    # calories also get a short progress arc along the left rim, as on the reference
    # it stops short of the marker dots beside 9 o'clock (at 259 degrees), with its own small knob at the top
    # centred in the band between the inner circle (184) and the ticks (212), on the marker dots' radius
    cal_arc, cal_r = (231, 251), 198
    cv.arc(D.C, D.C, cal_r, *cal_arc, 2.4, track)
    cv.dot(*cv.polar(cal_r, cal_arc[1]), 3.2, D.scale(pal["line"], 0.6) + (255,))
    curved = [(SUNRISE, "sunrise", 305), (WEATHER, "temperature", 40)]
    for data, kind, deg in curved:
        fields.append({1: data, 5: {2: 1, 3: curved_text(rim, deg, 17, cyan)}})
    # the bottom readings: curved text there would be upside down, so straight text turned to follow the ring,
    # tops toward the centre (calories reads down to the right from 7 o'clock, battery up to the right from 5)
    turned = []
    for data, kind, start, mid in ((CALORIES, "calories", 226, 219), (BATTERY, "battery", 148, 142)):
        x, y = cv.polar(rim + 12, start)
        turned.append((kind, x, y, mid - 180))
        f = {1: data, 5: {2: 1, 3: turned_text(x, y, 17, cyan, mid - 180)}}
        if kind == "calories":
            f[3] = circle_scale(D.C, D.C, cal_r, *cal_arc, 2.4, pal["line"])
        fields.append(f)

    bg = cv.done().convert("RGB")
    for cx, cy, kind, _ in T.RINGS:
        bg = D.icon(bg, kind, cx, cy + T.RING_R - 6, 22, cyan)

    # always-on: the ring and the time dimmed
    acv = T.Canvas()
    T.ring(acv, pal, dim=0.45)
    for gy in (3.0, 8.6):
        acv.dot(colon_x, T.TIME_TOP + 2 + T.TIME_STROKE / 2 + gy * k, T.TIME_STROKE * 0.62, D.scale(cyan, 0.6) + (255,))
    aod_bg = acv.done().convert("RGB")
    aod_digits = [pad_to(T.mono(str(n), T.TIME_H, T.TIME_STROKE, D.scale(cyan, 0.6), wide=T.TIME_WIDE), w)
                  for n in range(10)]

    h, m, _ = PREVIEW_TIME
    look = bg.convert("RGBA")
    preview_rings(look, pal)
    for t in texts:
        preview_text(look, *t[:5])
    look.alpha_composite(week[2], (wx, top))
    for x0, value in ((dyx, PREVIEW_DATA["day"]), (mox, PREVIEW_DATA["month"])):
        for i, ch in enumerate(value):
            look.alpha_composite(day_digits[int(ch)], (x0 + i * (dw + day_gap), top))
    for data, kind, deg in curved:
        preview_curved(look, PREVIEW_DATA[kind], rim, deg, 17, cyan)
    for kind, x, y, turn in turned:
        preview_turned(look, PREVIEW_DATA[kind], x, y, 17, cyan, turn)
    for (x, top_), value in zip(rows, (h, m)):
        for i, ch in enumerate("%02d" % value):
            look.alpha_composite(digits[int(ch)], (x + i * (w + gap), top_))

    im = Images()
    bg_id = im.add(bg)
    first = [im.add(d) for d in digits][0]
    first_aod = [im.add(d) for d in aod_digits][0]
    week_first = [im.add(d) for d in week][0]
    day_first = [im.add(d) for d in day_digits][0]
    aod_id = im.add(aod_bg)
    preview_id = im.add(look.resize((306, 306), Image.LANCZOS))

    def images(x, y, first_id, count, spacing=0, pad=0):
        return {1: {1: x, 2: y, 4: {1: LANG_ALL, 2: {1: first_id, 2: count}}}, 4: spacing, 5: pad}

    date = {1: [{1: 2, 2: 1, 3: images(dyx, top, day_first, 10, day_gap, 1)},
                {1: 1, 2: 1, 3: images(mox, top, day_first, 10, day_gap, 1)}],
            2: {2: 1, 3: {1: {1: wx, 2: top, 4: {1: LANG_ALL, 2: {1: week_first, 2: 7}}}, 5: 0, 6: 1}}}

    def numbers(first_id):
        def line_(kind, x, y):
            return {1: kind, 2: 1, 3: {1: {1: x, 2: y, 4: {1: LANG_ALL, 2: {1: first_id, 2: 10}}}, 4: gap, 5: 1}}
        return {1: [line_(0, *rows[0]), line_(1, *rows[1])]}

    params = {
        3: {1: {1: LANG_ALL, 2: {1: preview_id, 2: 1}}, 2: bg_id},
        4: {1: numbers(first)},
        5: {2: date, 3: fields},
        10: {1: {1: numbers(first_aod)}, 4: aod_id},
    }
    live_t = live_texts(texts) + [
        {"value": "weekday", "x": wx, "baseline": top + T.CHIP_TEXT + 2, "size": 15, "colour": hexc(pal["ink"])},
        {"value": "daymonth", "x": dyx, "baseline": top + T.CHIP_TEXT + 2, "size": 15, "colour": hexc(pal["ink"])}]
    live = {"dial": bg, "layers": {str(n): d for n, d in enumerate(digits)},
            "spec": {"kind": "digital", "accent": hexc(pal["line"]), "rows": rows, "step": w + gap, "texts": live_t}}
    return params, im.blobs, look, live


def preview_rings(look, pal):
    """Sample progress on the two rings, only for the preview (the watch fills them itself)."""
    from PIL import ImageDraw
    d = ImageDraw.Draw(look)
    for (cx, cy, kind, _), part in zip(T.RINGS, (0.55, 0.62)):
        r = T.RING_R
        d.arc((cx - r, cy - r, cx + r, cy + r), T.RING_A0 - 90, T.RING_A0 - 90 + (T.RING_A1 - T.RING_A0) * part,
              fill=pal["line"], width=T.RING_W)


def hexc(rgb):
    return "#%02x%02x%02x" % tuple(rgb)


def live_texts(texts):
    """The live numbers' places, for the Watch page to fill in: x, baseline and size in 454-pixel units."""
    return [{"value": kind, "x": round(x), "baseline": round(y), "size": size, "colour": "#%02x%02x%02x" % colour}
            for x, y, size, _, colour, kind in texts]


def save_live(name, live):
    """A smaller copy of the face in layers, so Heartline's Watch page can show it with the time moving: the dial
    with its discs and icons, the hands (drawn at 12 o'clock on the whole dial) or the ten digits, and face.json."""
    out = APP_ASSETS / "live" / name
    out.mkdir(parents=True, exist_ok=True)
    k = LIVE / D.SIZE
    def small(img):
        return img.resize((max(1, round(img.width * k)), max(1, round(img.height * k))), Image.LANCZOS)
    small(live["dial"].convert("RGB")).save(out / "dial.jpg", quality=88)
    for key, img in live["layers"].items():
        small(img).save(out / f"{key}.png", optimize=True)
    (out / "face.json").write_text(json.dumps({"size": D.SIZE, **live["spec"]}), encoding="utf-8")


def pad_to(img, width):
    out = Image.new("RGBA", (width, img.height), (0, 0, 0, 0))
    out.alpha_composite(img, ((width - img.width) // 2, 0))
    return out


def main(only=""):
    OUT.mkdir(exist_ok=True)
    PREVIEWS.mkdir(exist_ok=True)
    for name, palette, kind, face_id in FACES:
        if only not in name:
            continue
        params, blobs, look, live = {"analog": analog_face, "digital": digital_face, "pixel": pixel_face, "telemetry": telemetry_face}[kind](palette)
        header = bytearray(gt2face.HEADER_TEMPLATE)
        header[18:22] = face_id.to_bytes(4, "little")
        plain = gt2face.pack(params, blobs, header=bytes(header))
        again, _, _ = gt2face.unpack(plain)  # it must read back as it was written
        assert again == gt2face.unpack(gt2face.pack(again, blobs, header=bytes(header)))[0]
        data = quicklz.compress_face(plain)
        assert quicklz.decompress_face(data) == plain
        (OUT / f"{name}.bin").write_bytes(data)
        look.save(PREVIEWS / f"{name}.png")
        APP_ASSETS.mkdir(parents=True, exist_ok=True)
        if kind == "telemetry":  # the only faces the app sends as files (Cyber's palettes, WatchFaces.kt); the rest live in out/
            (APP_ASSETS / f"{name}.bin").write_bytes(data)
        save_live(name, live)  # the app draws the face from these layers; it has no use for a flat preview
        print(f"{name}: {len(data) / 1024:.0f} KB ({len(plain) / 1024:.0f} KB unpacked), {len(blobs)} images, face id {face_id}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "")
