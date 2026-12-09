"""Build the Vortex watch faces for the Amazfit GTR 2e.

    python build.py            # every face into out/ (.bin) and previews/ (.png)
    python build.py rose       # only faces whose name contains "rose"

Each face is one .bin for Heartline's "Install a watch face" (or Gadgetbridge / AmazFaces), and a 454 x 454 PNG
of how it should look at 10:08:36, for checking the art without the watch.
"""

import math
import sys
from pathlib import Path

from PIL import Image

import design as D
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
    ("vortex-rose-digital", "rose", "digital", 61011),
    ("vortex-ember-digital", "ember", "digital", 61012),
]

PREVIEW_TIME = (10, 8, 36)
PREVIEW_DATA = {"heart": "72", "steps": "6420", "battery": "84", "day": "09"}
DATE_SIZE = 30  # system font size of the day number in the chip
DATA_SIZE = 22  # system font size of the numbers in the complication discs
HEART, STEPS, BATTERY = 4, 2, 1  # data types (SashaCX75's GTR 2 editor; wfjs lists the same)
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
    look_texts.append((x, cy + r * 0.52, DATA_SIZE, PREVIEW_DATA[kind], pal["light"]))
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
    texts.append((cx - DATE_SIZE * 0.55, cy + DATE_SIZE * 0.35, DATE_SIZE, PREVIEW_DATA["day"], (255, 255, 255)))
    hour = D.outline_hand(118, 22, 4, (236, 236, 242, 255))
    minute = D.outline_hand(178, 18, 4, light + (255,))
    second = D.seconds_hand(196, 34, accent + (255,))
    hour_aod = D.outline_hand(118, 22, 3, (150, 150, 156, 255))
    minute_aod = D.outline_hand(178, 18, 3, D.scale(light, 0.7) + (255,))

    h, m, s = PREVIEW_TIME
    look = bg.convert("RGBA")
    for t in texts:
        preview_text(look, *t)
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
    return params, im.blobs, look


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
    texts.append((bx + 12, by, 18, PREVIEW_DATA["battery"], (200, 250, 236)))
    fields.append(data_field(BATTERY, bx + 12, by, 18, (200, 250, 236)))

    h, m, _ = PREVIEW_TIME
    look = bg.convert("RGBA")
    for t in texts:
        preview_text(look, *t)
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
    return params, im.blobs, look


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
        params, blobs, look = (analog_face if kind == "analog" else digital_face)(palette)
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
        (APP_ASSETS / f"{name}.bin").write_bytes(data)
        look.convert("RGB").resize((240, 240), Image.LANCZOS).save(APP_ASSETS / f"{name}.png", optimize=True)
        print(f"{name}: {len(data) / 1024:.0f} KB ({len(plain) / 1024:.0f} KB unpacked), {len(blobs)} images, face id {face_id}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "")
