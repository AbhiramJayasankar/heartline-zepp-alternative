"""Test faces for two things a GTR 2e face can carry: boxes that open a watch app when tapped, and circles the wearer
can change on the watch. What the watch did with them is in android/docs/face-tap-and-edit.md.

    python tap_edit.py tap1 [folder]      a face file and a picture of it; the folder defaults to data/face-editing/out

All of them use face id 61031 (bytes 18-21), so each one replaces the last on the watch. They are plain on purpose:
every box has its number and name drawn on it, so the wearer can say what happened where.
"""

import json
import struct
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFont, ImageOps

import gt2face as g

FACE_ID = 61031
SIZE = 454
OUT = Path(__file__).resolve().parent.parent / "data" / "face-editing" / "out"
BOLD, PLAIN = "arialbd.ttf", "arial.ttf"

# The watch's data types (editor's Activity.Type): name on the box, digits in the longest value
KINDS = {1: ("BATTERY", 3), 2: ("STEPS", 5), 3: ("CALORIES", 4), 4: ("HEART", 3), 5: ("PAI", 3), 6: ("DISTANCE", 4),
         7: ("STAND", 2), 8: ("WEATHER", 3), 9: ("UV", 2), 10: ("AIR", 3), 11: ("HUMIDITY", 3), 12: ("SUNRISE", 4),
         13: ("WIND", 2), 14: ("ALTITUDE", 4), 15: ("PRESSURE", 4), 16: ("STRESS", 3)}
COLOURS = ["#ff6b81", "#ffd166", "#7bed9f", "#70a1ff", "#ff9f43", "#d2a8ff", "#9be7ff"]


class Face:
    """Parameter blocks and pictures being put together; add() gives the number a parameter refers to it by."""

    def __init__(self):
        self.params, self.images = {}, [None]

    def ground(self, img):
        """The background, always picture 1. With it as picture 22 the watch took the face, logged no error and showed
        nothing but black; the same face with it first drew (photos of the watch, 2026-12-24)."""
        n = self.add(img, True)
        self.images[0] = self.images.pop()
        assert n == len(self.images) + 1
        return 1

    def add(self, img, opaque=False):
        # Opaque pictures go as 16-bit, half the size. Never 8-bit with a palette (format 64): the watch draws those
        # as stripes (photos of the watch, 2026-12-24)
        encode = g.encode_image16 if opaque else g.encode_image
        self.images.append(encode(img.convert("RGBA").tobytes(), *img.size))
        return len(self.images)

    def strip(self, size, colour):
        """Ten digit pictures of one width: (first image, width, height)."""
        f = ImageFont.truetype(BOLD, size)
        w = max(round(f.getlength(str(d))) for d in range(10))
        h = round(size * 0.8)
        first = None
        for d in range(10):
            img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
            ImageDraw.Draw(img).text((w / 2, h / 2), str(d), font=f, fill=colour, anchor="mm")
            n = self.add(img)
            first = first or n
        return first, w, h

    def write(self, name, folder, look):
        head = bytearray(g.HEADER_TEMPLATE)
        struct.pack_into("<I", head, 18, FACE_ID)
        folder.mkdir(parents=True, exist_ok=True)
        plain = g.pack(self.params, self.images, header=bytes(head))
        data = g.pack(self.params, self.images, header=bytes(head), compress=True)
        assert g.unpack(data)[:2] == (self.params, self.images), "does not read back the same"
        (folder / f"{name}.bin").write_bytes(data)
        look.convert("RGB").save(folder / f"{name}.png")
        print(f"{name}: {len(self.images)} pictures, {len(plain)} bytes, {len(data)} compressed")


def pictures(first, count):
    return {1: 2, 2: {1: first, 2: count}}  # 2: every language


def number(strip, mid, y, digits):
    """A live number in picture digits, centred on mid in a box as wide as its longest value."""
    first, w, _ = strip
    box = digits * w + digits - 1
    return {2: 1, 3: {1: {1: round(mid - box / 2), 2: y, 4: pictures(first, 10)}, 3: 1, 4: 1, 5: 0}}


def shortcut(x, y, w, h, picture):
    """A tap box. Without a picture (2) the watch logs "bitmap check fail:id 0" and "data jump has error" for each box
    and leaves the whole face black (its own log and the wearer, 2026-12-24)."""
    return {1: {1: x, 2: y, 3: w, 4: h}, 2: picture}


def tag():
    """The tap box's picture: a small white triangle, so it shows whether and where the watch draws it."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    ImageDraw.Draw(img).polygon([(0, 0), (15, 0), (0, 15)], fill=(255, 255, 255, 255))
    return img


def clock(strip, y):
    """Hours and minutes side by side, a colon's room between them."""
    first, w, _ = strip
    def part(kind, x):
        return {1: kind, 2: 1, 3: {1: {1: x, 2: y, 4: pictures(first, 10)}, 4: 1, 5: 1}}
    return {1: {1: [part(0, 227 - 8 - 2 * w), part(1, 227 + 8)]}}


def text(d, x, y, s, size, colour="white", font=PLAIN):
    d.text((x, y), s, font=ImageFont.truetype(font, size), fill=colour, anchor="mm")


def background():
    img = Image.new("RGB", (SIZE, SIZE), "black")
    d = ImageDraw.Draw(img)
    d.ellipse([1, 1, 452, 452], outline="#303030", width=2)
    return img, d


GRID = [(77 + 155 * (i % 2), 95 + 100 * (i // 2), 145, 90) for i in range(6)]
SMALL = (157, 393, 140, 44)


def tap(name, folder, types, bare):
    """Six boxes with a live number each and one, [bare], that has only the tap box."""
    face = Face()
    img, d = background()
    ink = face.strip(34, "white")
    time = face.strip(44, "white")
    mark = face.add(tag())
    text(d, 227, 57, ":", 40, font=BOLD)
    fields = []
    for i, ((x, y, w, h), kind) in enumerate(zip(GRID, types)):
        d.rounded_rectangle([x, y, x + w - 1, y + h - 1], 14, outline=COLOURS[i], width=3, fill="#101418")
        text(d, x + w / 2, y + 22, f"{i + 1} {KINDS[kind][0]}", 20, COLOURS[i], BOLD)
        fields.append({1: kind, 5: number(ink, x + w / 2, y + 45, KINDS[kind][1]), 6: shortcut(x, y, w, h, mark)})
    x, y, w, h = SMALL
    d.rounded_rectangle([x, y, x + w - 1, y + h - 1], 14, outline=COLOURS[6], width=3, fill="#101418")
    text(d, x + w / 2, y + h / 2, f"7 {KINDS[bare][0]}", 20, COLOURS[6], BOLD)
    fields.append({1: bare, 6: shortcut(x, y, w, h, mark)})
    back, small = face.ground(img), face.add(img.resize((306, 306), Image.LANCZOS), True)
    face.params = {3: {1: pictures(small, 1), 2: back}, 4: clock(time, 40), 5: {3: fields},
                   10: {1: clock(time, 200)}}   # always on: the time alone
    face.write(name, folder, img)


# 100 px, and pictures shared between the slots, keep the face under the 2.9 MB (unpacked) the watch has already taken
SLOTS = [(87, 205, 100, 100), (267, 205, 100, 100)]
DESCRIPTION = (147, 398, 160, 34)
BOXES = [(92, 112, 132, 78), (230, 112, 132, 78), (92, 314, 132, 78), (230, 314, 132, 78)]


def option_art(kind, colour, w, h):
    """The still part of one choice: a ring and its name. The watch adds the number."""
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.ellipse([6, 6, w - 7, h - 7], outline=colour, width=5, fill="#101418")
    text(d, w / 2, 32, KINDS[kind][0], 12, colour, BOLD)
    return img


def border(w, h, colour, width):
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(img).ellipse([1, 1, w - 2, h - 2], outline=colour, width=width)
    return img


def mask(label, colour, y, alpha):
    """A dark sheet with the slots cut out, named so the wearer can say which one the edit screen shows."""
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, alpha))
    d = ImageDraw.Draw(img)
    for x, top, w, h in SLOTS:
        d.ellipse([x, top, x + w - 1, top + h - 1], fill=(0, 0, 0, 0))
    text(d, 227, y, label, 22, colour, BOLD)
    return img


def edit(name, folder, masks=True, description=True, live=True, plate_colour="#303840", boxes=()):
    """Two circles with three choices each. [live] adds one ordinary number above them, in block 5; [boxes] tap boxes
    for these types round them instead. [masks]: True for full-screen sheets, "tiny" for two clear 8 px pictures."""
    face = Face()
    img, d = background()
    ink, time = face.strip(34, "white"), face.strip(44, "white")
    mark = face.add(tag())
    text(d, 227, 57, ":", 40, font=BOLD)
    if live:
        text(d, 227, 105, "BATTERY", 16, "#888888", BOLD)
    fields = []
    for i, ((x, y, w, h), kind) in enumerate(zip(BOXES, boxes)):
        d.rounded_rectangle([x, y, x + w - 1, y + h - 1], 14, outline=COLOURS[i + 3], width=3, fill="#101418")
        text(d, x + w / 2, y + 20, KINDS[kind][0], 18, COLOURS[i + 3], BOLD)
        # The first two get a clear picture as big as the box, the others the small triangle: does its size matter?
        hold = face.add(Image.new("RGBA", (w, h), (0, 0, 0, 0))) if i < 2 else mark
        fields.append({1: kind, 5: number(ink, x + w / 2, y + 39, KINDS[kind][1]), 6: shortcut(x, y, w, h, hold)})
    for x, y, w, h in SLOTS:   # a faint square: if a slot stays empty, only this shows
        d.rectangle([x, y, x + w - 1, y + h - 1], outline="#404040")
    rings = face.add(border(w, h, "#ffffff", 6)), face.add(border(w, h, "#777777", 3))
    dx, dy, dw, dh = DESCRIPTION
    if description:
        plate = Image.new("RGBA", (dw, dh), (0, 0, 0, 0))
        ImageDraw.Draw(plate).rounded_rectangle([0, 0, dw - 1, dh - 1], dh // 2, fill=plate_colour)
        plate = face.add(plate)
    widgets = []
    look = img.copy()
    for (x, y, w, h), kinds in zip(SLOTS, ([4, 2, 1], [3, 16, 8])):
        options = []
        for n, kind in enumerate(kinds):
            art = option_art(kind, COLOURS[n], w, h)
            sample = art.copy()
            text(ImageDraw.Draw(sample), w / 2, 60, "72", 34, font=BOLD)
            if n == 0:
                look.paste(sample, (x, y), sample)
            still = face.add(art)
            preview = Image.new("RGB", (w, h), "black")   # what the edit screen shows: the circle with "72" in it
            preview.paste(sample, (0, 0), sample)
            preview = face.add(preview, True)
            options.append({1: pictures(preview, 1), 3: {
                1: kind, 5: number(ink, x + w / 2, y + 47, KINDS[kind][1]), 6: shortcut(x, y, w, h, mark),
                7: {1: {1: x, 2: y}, 2: still}}})
        widget = {1: x, 2: y, 3: w, 4: h, 5: options,
                  6: rings[0], 7: rings[1]}
        if description:
            widget[8] = {1: {1: dx, 2: dy}, 2: plate}
            widget[9] = dw - 20
        widgets.append(widget)
    block = {1: widgets}
    if masks == "tiny":
        clear = face.add(Image.new("RGBA", (8, 8), (0, 0, 0, 0)))
        block[2] = block[3] = clear
    elif masks:
        block[2] = face.add(mask("K2", "#ff6b81", 158, 110))
        block[3] = face.add(mask("K3", "#70a1ff", 184, 60))
    block[4] = 1
    small = face.add(look.resize((306, 306), Image.LANCZOS), True)
    face.params = {3: {1: pictures(small, 1), 2: face.ground(img)}, 4: clock(time, 40), 6: block,
                   10: {1: clock(time, 200)}}
    if live:
        face.params[5] = {3: {1: 1, 5: number(face.strip(24, "#cccccc"), 227, 118, 3)}}
    if fields:
        face.params[5] = {3: fields}
    face.params = dict(sorted(face.params.items()))
    face.write(name, folder, look)


def ring(cx, cy, r, colour, width):
    """A ring the watch fills as the value grows, as FaceComplications.addFields writes it."""
    return {1: {1: cx, 2: cy, 3: 220.0, 4: 500.0, 5: float(r)}, 4: 0xFF000000 | int(colour[1:], 16), 5: width, 6: 0}


def plain(name, folder, taps=False):
    """What Heartline would send: two circles, no tap boxes, clear 8 px masks. The choices are a number, a number in a
    ring that fills, and the date. [taps] adds the first GTR's block 16 with a box for each app it knows, two over the
    circles and two below."""
    face = Face()
    img, d = background()
    ink, time = face.strip(30, "white"), face.strip(44, "white")
    text(d, 227, 57, ":", 40, font=BOLD)
    first_word = None
    for word in ("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"):
        pic = Image.new("RGBA", (50, 18), (0, 0, 0, 0))
        text(ImageDraw.Draw(pic), 25, 9, word, 17, "#ffd166", BOLD)
        first_word = first_word or len(face.images) + 1
        face.add(pic)
    (x0, y0, w, h) = SLOTS[0]
    rings = face.add(border(w, h, "#ffffff", 6)), face.add(border(w, h, "#777777", 3))
    plate = Image.new("RGBA", DESCRIPTION[2:], (0, 0, 0, 0))
    ImageDraw.Draw(plate).rounded_rectangle([0, 0, DESCRIPTION[2] - 1, DESCRIPTION[3] - 1], 17, fill="#303840")
    plate, clear = face.add(plate), face.add(Image.new("RGBA", (8, 8), (0, 0, 0, 0)))
    look, widgets = img.copy(), []
    for (x, y, w, h), choices in zip(SLOTS, (("date", 4, "ring"), (3, "ring", "date"))):
        options = []
        for choice in choices:
            art = Image.new("RGBA", (w, h), (0, 0, 0, 0))
            ad = ImageDraw.Draw(art)
            ad.ellipse([6, 6, w - 7, h - 7], outline="#203038" if choice == "ring" else "#70a1ff", width=6, fill="#101418")
            sample = art.copy()
            sd = ImageDraw.Draw(sample)
            option = {}
            if choice == "date":
                text(sd, w / 2, 36, "THU", 17, "#ffd166", BOLD)
                text(sd, w / 2, 62, "24", 30, font=BOLD)
                wide = 2 * ink[1] + 1
                option[2] = {1: {1: 2, 2: 1, 3: {1: {1: round(x + w / 2 - wide / 2), 2: y + 50, 4: pictures(ink[0], 10)}, 4: 1, 5: 1}},
                             2: {2: 1, 3: {1: {1: x + w // 2 - 25, 2: y + 27, 4: pictures(first_word, 7)}, 5: 0, 6: 1}}}
            else:
                kind = 1 if choice == "ring" else choice
                for on in (ad, sd):
                    text(on, w / 2, 32, KINDS[kind][0], 12, "#70a1ff", BOLD)
                text(sd, w / 2, 60, "72", 30, font=BOLD)
                activity = {1: kind}
                if choice == "ring":
                    activity[3] = ring(x + w // 2, y + h // 2, 41, "#7bed9f", 6)
                activity[5] = number(ink, x + w / 2, y + 48, KINDS[kind][1])
                activity[7] = {1: {1: x, 2: y}, 2: face.add(art)}
                option[3] = activity
            shown = Image.new("RGB", (w, h), "black")
            shown.paste(sample, (0, 0), sample)
            options.append({1: pictures(face.add(shown, True), 1), **option})
            if choice == choices[0]:
                look.paste(sample, (x, y), sample)
        widgets.append({1: x, 2: y, 3: w, 4: h, 5: options, 6: rings[0], 7: rings[1],
                        8: {1: {1: DESCRIPTION[0], 2: DESCRIPTION[1]}, 2: plate}, 9: DESCRIPTION[2] - 20})
    old = {}
    if taps:
        places = {1: SLOTS[0], 2: SLOTS[1], 3: (92, 320, 130, 60), 4: (232, 320, 130, 60)}
        for (key, box), label in zip(places.items(), ("ACTIVITY", "HEART", "WEATHER", "BATTERY")):
            x, y, w, h = box
            old[key] = {1: {1: x, 2: y, 3: w, 4: h}}
            d.rectangle([x, y, x + w - 1, y + h - 1], outline="#505050")
            text(d, x + w / 2, y - 14 if key < 3 else y + h / 2, label, 15, "#bbbbbb", BOLD)
    small = face.add(look.resize((306, 306), Image.LANCZOS), True)
    face.params = {3: {1: pictures(small, 1), 2: face.ground(img)}, 4: clock(time, 40), 5: {},
                   6: {1: widgets, 2: clear, 3: clear, 4: 1}, 10: {1: clock(time, 200)}}
    if old:
        face.params[16] = old
        # A live field in block 5: with it empty the watch logs "malloc message fail!"
        face.params[5] = {3: {1: 1, 5: number(ink, 227, 110, 3)}}
    face.write(name, folder, look)


def pack_old(params, images, header=None, face_id=FACE_ID):
    """A face in the first GTR's layout, whose tap boxes (block 16) do open apps. The same container as gt2face.pack but
    pictures count from 0, the picture count is the real one, and three FF bytes come before the first picture.
    Rebuilding a face made with the editor author's GTR47ToGTR2 gives the same bytes."""
    index, blocks = {1: {1: 0, 2: len(images)}}, []
    at = 0
    for key in sorted(params):
        block = g.encode_params(params[key])
        index[key] = {1: at, 2: len(block)}
        blocks.append(block)
        at += len(block)
    index[1][1] = at
    index_blob = g.encode_params(index)
    table, off = b"", 3
    for blob in images:
        table += struct.pack("<I", off)
        off += len(blob)
    head = bytearray(header or g.HEADER_TEMPLATE)
    if header is None:
        head[12:16], head[22:26] = bytes.fromhex("76400000"), bytes.fromhex("28f50100")   # as the converter writes them
        # Byte 75 says which layout follows: 1 the GTR 2's, 0 the first GTR's. With 1 the watch logged "decode part
        # message fail" for blocks 3, 4 and 6, the ones that mean something else there (2026-12-24)
        head[75] = 0
    struct.pack_into("<I", head, 18, face_id)
    struct.pack_into("<I", head, 76, max(len(b) for b in blocks))
    struct.pack_into("<I", head, 80, len(index_blob))
    body = index_blob + b"".join(blocks) + table + b"\xff" * 3 + b"".join(images)
    struct.pack_into("<I", head, 32, g.HEADER_SIZE + len(body) - 40)
    return bytes(head) + body


CUSTOM = Path(__file__).resolve().parent.parent / "android" / "app" / "src" / "main" / "assets" / "faces" / "custom"


def tinted(mask, colour):
    out = Image.new("RGBA", mask.size, colour)
    out.putalpha(mask.convert("RGBA").getchannel("A"))
    return out


def weave_taps(name, folder, cyan="#19dcf5", soft="#9beaf5"):
    """Weave's dashes and digits in the older layout: four circles, each opening its app when tapped."""
    spec = json.loads((CUSTOM / "weave" / "face.json").read_text(encoding="utf8"))
    parts = spec["complications"]
    _, art, _ = g.unpack((CUSTOM / "weave" / "face.bin").read_bytes())
    # Weave's own background is lit in its default pink: keep how bright each pixel is, in the new colour
    w, h, px = g.decode_image(art[0])
    light = Image.frombytes("RGBA", (w, h), px).convert("RGB")
    level = ImageChops.lighter(ImageChops.lighter(*light.split()[:2]), light.split()[2]).point(lambda v: min(255, round(v * 1.35)))
    back = ImageOps.colorize(level, "black", cyan)
    d = ImageDraw.Draw(back)
    icons = Image.open(CUSTOM / "parts" / "icons.png").convert("RGBA")
    cell = parts["iconCell"]
    spots = {"heart": (78, 160), "steps": (376, 160), "cloud": (78, 294), "battery": (376, 294)}
    r, big = 46, 4
    ring = Image.new("L", (SIZE * big, SIZE * big), 0)
    hole = ring.copy()
    for cx, cy in spots.values():
        box = [(cx - r) * big, (cy - r) * big, (cx + r) * big, (cy + r) * big]
        ImageDraw.Draw(hole).ellipse([box[0] - 40, box[1] - 40, box[2] + 40, box[3] + 40], fill=255)
        ImageDraw.Draw(ring).ellipse(box, outline=255, width=5 * big)
    back.paste("black", (0, 0), hole.resize((SIZE, SIZE), Image.LANCZOS))
    back.paste("#0e7f92", (0, 0), ring.resize((SIZE, SIZE), Image.LANCZOS))
    for icon, (cx, cy) in spots.items():
        k = parts["icons"].index(icon)
        pic = icons.crop((k % 6 * cell, k // 6 * cell, k % 6 * cell + cell, k // 6 * cell + cell)).resize((28, 28), Image.LANCZOS)
        back.paste(soft, (cx - 14, cy - 33), pic.getchannel("A"))
    images = []

    def add(img):   # 32-bit throughout: what the face that is known to work uses
        images.append(g.encode_image(img.convert("RGBA").tobytes(), *img.size))
        return len(images) - 1

    look = back.copy()
    ground = add(back)
    big_digits = []
    for blob in art[1:11]:
        w, h, px = g.decode_image(blob)
        big_digits.append(tinted(Image.frombytes("RGBA", (w, h), px), cyan))
    time = [add(i) for i in big_digits][0]
    m = parts["numbers"]["20"]
    strip = Image.open(CUSTOM / "parts" / "glyphs-20.png")
    small = [tinted(strip.crop((n * m["digitW"], 0, (n + 1) * m["digitW"], m["h"])), "white") for n in range(10)]
    ink = [add(i) for i in small][0]
    def extra(ch):
        x, w = m["extras"][ch]
        return tinted(strip.crop((x, 0, x + w, m["h"])), "white")
    degree, minus = add(extra("\u00b0")), add(extra("-"))

    def value(spot, sample):
        """A number centred under the icon of [spot]; 72 is centred both ways."""
        cx, cy = spots[spot]
        glyphs = [small[int(c)] if c.isdigit() else extra(c) for c in sample]
        x = cx - (sum(i.width for i in glyphs) + len(glyphs) - 1) // 2
        for i in glyphs:
            look.paste(i, (x, cy + 4), i)
            x += i.width + 1
        return {1: cx - 40, 2: cy + 4, 3: cx + 40, 4: cy + 4 + m["h"], 5: 72, 6: 1, 7: ink, 8: 10}

    rows = {}
    for key, (x, y), digits in ((1, spec["rows"][0], "10"), (2, spec["rows"][1], "08")):
        rows[key] = {k + 1: {1: x + k * spec["step"], 2: y, 3: time, 4: 10} for k in (0, 1)}
        for k, c in enumerate(digits):
            look.paste(big_digits[int(c)], (x + k * spec["step"], y), big_digits[int(c)])
    params = {2: {1: {1: 0, 2: 0, 3: ground}},
              3: rows,
              4: {3: value("heart", "72"), 5: {1: value("steps", "6420")}},
              6: {2: {1: value("cloud", "26\u00b0"), 3: {1: 0, 2: minus, 3: degree, 4: minus}}},
              9: {1: value("battery", "64")},
              16: {n: {1: {1: spots[i][0] - 52, 2: spots[i][1] - 58, 3: 104, 4: 116}}
                   for n, i in ((1, "steps"), (2, "heart"), (3, "cloud"), (4, "battery"))}}
    params[2][3] = {1: 0, 2: 0, 3: add(look.resize((306, 306), Image.LANCZOS))}
    folder.mkdir(parents=True, exist_ok=True)
    plain = pack_old(params, images)
    data = g.quicklz.compress_face(plain)
    (folder / f"{name}.bin").write_bytes(data)
    look.save(folder / f"{name}.png")
    print(f"{name}: {len(images)} pictures, {len(plain)} bytes, {len(data)} compressed")



def old_parts(name, folder):
    """What else the older layout can draw: 16-bit background and list picture, two fill rings, the date, calories and
    distance. Each has its name beside it, so a photo tells which are missing."""
    images = []

    def add(img, opaque=False):
        images.append((g.encode_image16 if opaque else g.encode_image)(img.convert("RGBA").tobytes(), *img.size))
        return len(images) - 1

    def glyph(ch, size, w):
        img = Image.new("RGBA", (w, round(size * 0.9)), (0, 0, 0, 0))
        text(ImageDraw.Draw(img), w / 2, img.height / 2, ch, size, "white", BOLD)
        return img

    def value(cx, y, wide):
        return {1: cx - wide // 2, 2: y, 3: cx + wide // 2, 4: y + 27, 5: 72, 6: 1, 7: ink, 8: 10}

    def scale(cx, cy, r, colour):
        return {1: cx, 2: cy, 3: r, 4: r, 5: 0, 6: 360, 7: 8, 8: 0xFF000000 | int(colour[1:], 16), 9: 0}

    img, d = background()
    d.rectangle([140, 14, 314, 22], fill="#19dcf5")   # a known colour, to judge the 16-bit picture by
    for cx, label in ((130, "STEPS"), (324, "BATTERY")):
        d.ellipse([cx - 58, 142, cx + 58, 258], outline="#303840", width=8)
        text(d, cx, 178, label, 16, "#9beaf5", BOLD)
    for cx, label in ((130, "CALORIES"), (324, "DISTANCE")):
        text(d, cx, 290, label, 16, "#9beaf5", BOLD)
    text(d, 227, 362, "DATE", 16, "#9beaf5", BOLD)
    text(d, 227, 78, ":", 40, "white", BOLD)
    back = add(img, True)
    ink = [add(glyph(str(n), 30, 18)) for n in range(10)][0]
    big = [add(glyph(str(n), 50, 30)) for n in range(10)][0]
    point, km = add(glyph(".", 30, 9)), add(glyph("km", 20, 32))
    days = [add(glyph(w, 24, 56)) for w in ("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")][0]
    pair = lambda x: {1: {1: x, 2: 58, 3: big, 4: 10}, 2: {1: x + 31, 2: 58, 3: big, 4: 10}}
    params = {2: {1: {1: 0, 2: 0, 3: back}, 3: {1: 0, 2: 0, 3: add(img.resize((306, 306), Image.LANCZOS), True)}},
              3: {1: pair(155), 2: pair(238)},
              4: {2: value(130, 304, 90), 4: {1: value(324, 304, 110), 2: km, 3: point}, 5: {1: value(130, 194, 96)}},
              5: {1: {1: {3: value(262, 376, 40)}, 4: 1}, 2: {1: 176, 2: 378, 3: days, 4: 7}},
              7: {3: scale(130, 200, 54, "#7bed9f")},
              9: {1: value(324, 194, 60), 7: scale(324, 200, 54, "#ffd166")},
              16: {1: {1: {1: 72, 2: 142, 3: 116, 4: 116}}, 4: {1: {1: 266, 2: 142, 3: 116, 4: 116}}}}
    folder.mkdir(parents=True, exist_ok=True)
    plain = pack_old(params, images)
    data = g.quicklz.compress_face(plain)
    (folder / f"{name}.bin").write_bytes(data)
    img.save(folder / f"{name}.png")
    print(f"{name}: {len(images)} pictures, {len(plain)} bytes, {len(data)} compressed")



def old_hands(name, folder):
    """Hands in the older layout (block 10) over four tap circles, on a striped ground that shows whether the pictures'
    see-through edges are kept, with the battery's % and the temperature's degree sign."""
    images = []

    def add(img, opaque=False):
        images.append((g.encode_image16 if opaque else g.encode_image)(img.convert("RGBA").tobytes(), *img.size))
        return len(images) - 1

    def smooth(w, h, paint):
        """Drawn 4 times bigger and halved twice, so the edges are partly see-through."""
        img = Image.new("RGBA", (w * 4, h * 4), (0, 0, 0, 0))
        paint(ImageDraw.Draw(img))
        return img.resize((w, h), Image.LANCZOS)

    def glyph(ch, size, w):
        return smooth(w, round(size * 0.9), lambda d: text(d, w * 2, round(size * 0.9) * 2, ch, size * 4, "white", BOLD))

    img, d = background()
    for y in range(0, SIZE, 24):
        d.rectangle([0, y, SIZE, y + 11], fill="#143c44")
    spots = {"HEART": (227, 79), "STEPS": (375, 227), "WEATHER": (227, 375), "BATTERY": (79, 227)}
    for label, (cx, cy) in spots.items():
        d.ellipse([cx - 56, cy - 56, cx + 56, cy + 56], outline="#19dcf5", width=4)
        text(d, cx, cy - 26, label, 16, "white", BOLD)
    back = add(img, True)
    look = img.copy()
    small = [glyph(str(n), 30, 18) for n in range(10)]
    ink = [add(i) for i in small][0]
    percent, degree, minus = add(glyph("%", 26, 26)), add(glyph("\u00b0", 30, 13)), add(glyph("-", 30, 13))

    def value(label, wide):
        cx, cy = spots[label]
        return {1: cx - wide // 2, 2: cy + 2, 3: cx + wide // 2, 4: cy + 29, 5: 72, 6: 1, 7: ink, 8: 10}

    def hand(length, width, colour):
        """A capsule pointing up, turning about a point 18 px above its lower end."""
        w, h = width + 4, length + 18
        pic = smooth(w, h, lambda d: d.rounded_rectangle([8, 8, w * 4 - 9, h * 4 - 9], width * 2, outline=colour, width=20, fill="black"))
        look.paste(pic, (227 - w // 2, 227 - length), pic)
        return {1: 0, 2: 0, 3: {1: 0, 2: 0}, 4: {1: 0, 2: 0}, 5: {1: w // 2, 2: length, 3: add(pic)}}

    hours, minutes, seconds = hand(120, 20, "#aab4c5"), hand(190, 16, "#aab4c5"), hand(205, 4, "#19dcf5")
    params = {2: {1: {1: 0, 2: 0, 3: back}, 3: {1: 0, 2: 0, 3: add(img.resize((306, 306), Image.LANCZOS), True)}},
              4: {3: value("HEART", 80), 5: {1: value("STEPS", 100)}},
              6: {2: {1: value("WEATHER", 80), 3: {1: 0, 2: minus, 3: degree, 4: minus}}},
              9: {1: value("BATTERY", 60), 6: {1: spots["BATTERY"][0] + 22, 2: spots["BATTERY"][1] + 4, 3: percent}},
              10: {1: hours, 2: minutes, 3: seconds},
              16: {n: {1: {1: spots[i][0] - 56, 2: spots[i][1] - 56, 3: 112, 4: 112}}
                   for n, i in ((1, "STEPS"), (2, "HEART"), (3, "WEATHER"), (4, "BATTERY"))}}
    folder.mkdir(parents=True, exist_ok=True)
    plain = pack_old(params, images)
    data = g.quicklz.compress_face(plain)
    (folder / f"{name}.bin").write_bytes(data)
    look.save(folder / f"{name}.png")
    print(f"{name}: {len(images)} pictures, {len(plain)} bytes, {len(data)} compressed")


FACES = {
    "tap1": lambda name, folder: tap(name, folder, [4, 8, 2, 1, 16, 3], 4),
    "tap2": lambda name, folder: tap(name, folder, [5, 6, 7, 11, 9, 12], 13),
    "edit1": lambda name, folder: edit(name, folder, plate_colour="white"),   # the choice's name is white too: unreadable
    "edit2": lambda name, folder: edit(name, folder, masks=False),   # its edit page doesn't open
    "edit3": lambda name, folder: edit(name, folder, masks="tiny", live=False, boxes=(8, 2, 5, 11)),
    "edit4": plain,
    "weavetaps": weave_taps,
    "oldparts": old_parts,
    "oldhands": old_hands,
    "both": lambda name, folder: plain(name, folder, taps=True),
}

if __name__ == "__main__":
    folder = Path(sys.argv[2]) if len(sys.argv) > 2 else OUT
    for name in FACES if sys.argv[1] == "all" else [sys.argv[1]]:
        FACES[name](name, folder)
