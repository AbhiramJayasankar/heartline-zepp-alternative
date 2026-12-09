"""Build the Vortex watch faces for the Amazfit GTR 2e.

    python build.py            # every face into out/ (.bin) and previews/ (.png)
    python build.py rose       # only faces whose name contains "rose"

Each face is one .bin for Heartline's "Install a watch face" (or Gadgetbridge / AmazFaces), and a 454 x 454 PNG
of how it should look at 10:08:36, for checking the art without the watch.
"""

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
DATE_SIZE = 30  # system font size of the day number in the chip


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


def pointer(image_id, pivot):
    return {1: int(D.C), 2: int(D.C), 4: {1: {1: pivot[0], 2: pivot[1]}, 2: image_id}, 6: 0.0, 7: 360.0}


def day_number():
    # Day of the month in the watch's own font, centred in the chip (two digits, zero padded, so the width is fixed)
    cx, cy, _ = D.CHIP
    width = int(DATE_SIZE * 1.1)
    # The watch takes y as the text's baseline: at y = top of the digits the day sat ~28 px above the chip's centre
    # (photo of the watch, 2026-12-09), so put the baseline half a digit (about 0.35 of the size) below the centre.
    return {1: [{1: 2, 2: 1, 3: {2: {2: {1: int(cx - width / 2), 2: int(cy + DATE_SIZE * 0.35)}, 3: 0, 4: DATE_SIZE,
                                       5: ALL, 6: 0}, 4: 0, 5: 1, 6: 0}}]}  # 6 = show unit: 2 put a "." after the day


def analog_face(palette):
    accent, light = D.PALETTES[palette]
    bg = D.background(accent, light)
    hour = D.outline_hand(118, 22, 4, (232, 232, 238, 255))
    minute = D.outline_hand(178, 18, 4, light + (255,))
    second = D.seconds_hand(196, 34, accent + (255,))
    hour_aod = D.outline_hand(118, 22, 3, (150, 150, 156, 255))
    minute_aod = D.outline_hand(178, 18, 3, D.scale(light, 0.7) + (255,))

    h, m, s = PREVIEW_TIME
    look = bg.convert("RGBA")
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
        5: {2: day_number()},
        10: {1: {2: {1: pointer(ids[3], hour_aod[1:]), 2: pointer(ids[4], minute_aod[1:])}}},
    }
    return params, im.blobs, look


DIGIT_H, DIGIT_STROKE, DIGIT_GAP = 140, 24, 12
HOURS_Y, MINUTES_Y = 70, 238


def digital_face(palette):
    accent, light = D.PALETTES[palette]
    bg = D.background(D.scale(accent, 0.55), D.scale(light, 0.6), chip=False)
    digits = [D.dashed_digit(str(n), DIGIT_H, DIGIT_STROKE, accent, light, seed=n) for n in range(10)]
    hollow = [D.digit(str(n), DIGIT_H, DIGIT_STROKE, D.scale(light, 0.8) + (255,), fill=False) for n in range(10)]
    # Digits are drawn at one width so two of them can be centred with left alignment (the watch ignores right
    # alignment, per the T-Rex Pro notes)
    w = max(d.width for d in digits)
    digits = [pad_to(d, w) for d in digits]
    hollow = [pad_to(d, w) for d in hollow]
    x = int(D.C - (2 * w + DIGIT_GAP) / 2)

    h, m, _ = PREVIEW_TIME
    look = bg.convert("RGBA")
    for row, value in ((HOURS_Y, h), (MINUTES_Y, m)):
        for k, ch in enumerate("%02d" % value):
            look.alpha_composite(digits[int(ch)], (x + k * (w + DIGIT_GAP), row))

    im = Images()
    bg_id = im.add(bg)
    first = [im.add(d) for d in digits][0]
    first_aod = [im.add(d) for d in hollow][0]
    preview_id = im.add(look.resize((306, 306), Image.LANCZOS))

    def numbers(first_id):
        def line(kind, y):
            return {1: kind, 2: 1, 3: {1: {1: x, 2: y, 4: {1: LANG_ALL, 2: {1: first_id, 2: 10}}}, 4: DIGIT_GAP, 5: 1}}
        return {1: [line(0, HOURS_Y), line(1, MINUTES_Y)]}

    params = {
        3: {1: {1: LANG_ALL, 2: {1: preview_id, 2: 1}}, 2: bg_id},  # no colour (3): with one, only it showed
        4: {1: numbers(first)},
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
