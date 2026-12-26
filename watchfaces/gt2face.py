"""Read and write Amazfit GTR 2 / GTR 2e watch face files (.bin, the "UIHH" version 2 container).

Layout, all numbers little-endian:

    0   88-byte header: "UIHH" 02 00, device id u16 at 16, body length (file length - 40) u32 at 32,
        a 01 marker at 75, largest parameter block u32 at 76, parameter-index length u32 at 80
    88  parameter index: {1: {1: parameters length, 2: image count + 1}, key: {1: offset, 2: length}, ...}
        then the parameter blocks (3 background, 4 time, 5 system, 10 always-on screen)
    ..  image table: one u32 offset per image, then an FF byte and the images ("BM" bitmaps); offsets count from
        the FF byte, so the first is 1

Parameters are protobuf-like: a varint descriptor (key << 3, | 0x02 when a block of children follows, | 0x05 for
a float32) and a varint value. Image references in parameters count from 1.

Sources: the layout as Nadeflore's watchface-js (UIHH_GT2) reads it, SashaCX75's GTR 2 editor for the field
names, and fathahnoor's T-Rex Pro notes for what the watch itself checks (device id, image ids from 1, pixels
stored B,G,R,A). Checked against a real GTR 2e face from twinko's xdrip-watchface-collection: unpacking and
packing it again gives the same bytes (tests in test_gt2face.py).
"""

import struct

import quicklz

HEADER_SIZE = 88
DEVICE_GTR2 = 59  # what GTR 2 and GTR 2e faces carry at offset 16 (the GTR 2e takes GTR 2 faces)

# The header of a working GTR 2e face (xdrip-watchface-collection, 05-WF-GTR2e-default_small_gray). Bytes 12-15
# and 18-25 differ between real faces and no reader uses them; they are kept as found.
HEADER_TEMPLATE = bytes.fromhex(
    "5549484802 00ffffffffff01 4ada0000 3b00 40f70000 18720d00 ffffffffffff 00000000".replace(" ", "")
) + b"\xff" * 39 + b"\x01" + bytes(8) + bytes.fromhex("30000000")  # 48 in every face seen
assert len(HEADER_TEMPLATE) == HEADER_SIZE


# ---- varints and parameter blocks ----------------------------------------------------------------------------

def read_varint(buf, at):
    value = shift = 0
    while True:
        b = buf[at]
        at += 1
        value |= (b & 0x7F) << shift
        shift += 7
        if not b & 0x80:
            break
    if value >= 1 << 63:
        value -= 1 << 64
    return value, at


def write_varint(value):
    value &= (1 << 64) - 1
    out = bytearray()
    while True:
        b = value & 0x7F
        value >>= 7
        if value:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def decode_params(buf):
    """A parameter block as {key: value}; a key that repeats becomes a list. Children are dicts, floats floats."""
    out, at = {}, 0
    while at < len(buf):
        desc, at = read_varint(buf, at)
        key = desc >> 3
        if desc & 0x05:
            value = struct.unpack_from("<f", buf, at)[0]
            at += 4
        else:
            value, at = read_varint(buf, at)
        if desc & 0x02:
            value, at = decode_params(buf[at:at + value]), at + value
        if key in out:
            if not isinstance(out[key], list):
                out[key] = [out[key]]
            out[key].append(value)
        else:
            out[key] = value
    return out


def encode_params(params):
    out = bytearray()
    for key, values in params.items():
        for value in values if isinstance(values, list) else [values]:
            key = int(key)
            if isinstance(value, dict):
                child = encode_params(value)
                out += write_varint(key << 3 | 0x02) + write_varint(len(child)) + child
            elif isinstance(value, float):
                out += write_varint(key << 3 | 0x05) + struct.pack("<f", value)
            else:
                out += write_varint(key << 3) + write_varint(int(value))
    return bytes(out)


# ---- images ---------------------------------------------------------------------------------------------------

def encode_image(rgba, width, height):
    """32-bit image (format FFFF): 24-byte header, then pixels as B,G,R,A, alpha 255 = opaque."""
    px = bytearray(rgba)
    px[0::4], px[2::4] = px[2::4], px[0::4]
    return b"BM" + struct.pack("<HIIIIHH", 0xFFFF, width, height, 32, 24, 1, 0) + bytes(px)


def encode_image16(rgba, width, height):
    """16-bit image: the same header with 16 for the bits, then R5 G6 B5, low byte first. Half the size, no transparency;
    the GTR 2e draws it right (photo, 2026-12-24)."""
    px = b"".join(struct.pack("<H", rgba[i] >> 3 << 11 | rgba[i + 1] >> 2 << 5 | rgba[i + 2] >> 3) for i in range(0, 4 * width * height, 4))
    return b"BM" + struct.pack("<HIIIIHH", 0xFFFF, width, height, 16, 24, 1, 0) + px


def encode_image_indexed(rgba, width, height):
    """8-bit palette image (format 64) for opaque art with at most 256 colours. The GTR 2e takes it but
    draws its bytes as 32-bit colour (photo, 2026-12-24): stripes. Don't send it."""
    colours, index = {}, bytearray(width * height)
    for i in range(width * height):
        c = bytes(rgba[i * 4:i * 4 + 3])
        if c not in colours:
            if len(colours) == 256:
                raise ValueError("more than 256 colours")
            colours[c] = len(colours)
        index[i] = colours[c]
    palette = bytearray(256 * 4)
    for c, n in colours.items():
        palette[n * 4:n * 4 + 3] = c
    return b"BM" + struct.pack("<HHHHHHH", 0x64, width, height, width, 8, 256, 0) + bytes(palette) + bytes(index)


def image_info(blob):
    """(format, width, height, length in bytes) of an image blob."""
    assert blob[:2] == b"BM", "not a BM image"
    fmt = struct.unpack_from("<H", blob, 2)[0]
    if fmt == 0xFFFF:
        w, h = struct.unpack_from("<II", blob, 4)
        return fmt, w, h, 24 + struct.unpack_from("<I", blob, 12)[0] // 8 * w * h
    w, h, row, bpp, pal = struct.unpack_from("<HHHHH", blob, 4)
    if fmt == 0x65:
        return fmt, w, h, 16 + struct.unpack_from("<I", blob, 12)[0]
    return fmt, w, h, 16 + pal * 4 + row * h


def decode_image(blob):
    """(width, height, RGBA bytes) for the formats this tool writes (FFFF, 64) and 16/24-bit ones."""
    fmt, w, h, _ = image_info(blob)
    if fmt == 0xFFFF and struct.unpack_from("<I", blob, 12)[0] == 16:
        out = bytearray()
        for (v,) in struct.iter_unpack("<H", blob[24:24 + 2 * w * h]):
            r, gr, b = v >> 11, v >> 5 & 63, v & 31
            out += bytes((r << 3 | r >> 2, gr << 2 | gr >> 4, b << 3 | b >> 2, 255))
        return w, h, bytes(out)
    if fmt == 0xFFFF:
        px = bytearray(blob[24:24 + 4 * w * h])
        px[0::4], px[2::4] = px[2::4], px[0::4]
        return w, h, bytes(px)
    _, _, row, bpp, pal, transparent = struct.unpack_from("<HHHHHH", blob, 4)
    out = bytearray(4 * w * h)
    if pal:
        colours = [blob[16 + i * 4:16 + i * 4 + 3] for i in range(pal)]
        base = 16 + pal * 4
        for y in range(h):
            for x in range(w):
                if bpp == 8:
                    n = blob[base + y * row + x]
                else:
                    per = 8 // bpp
                    n = blob[base + y * row + x // per] >> (8 - (x % per + 1) * bpp) & ((1 << bpp) - 1)
                a = 0 if transparent and n == transparent - 1 else 255
                out[(y * w + x) * 4:(y * w + x) * 4 + 4] = bytes(colours[n]) + bytes([a])
        return w, h, bytes(out)
    step = bpp // 8
    for y in range(h):
        for x in range(w):
            p = 16 + y * row + x * step
            if step == 4:
                r, g, b, a = blob[p:p + 4]
            else:
                a = 255 - blob[p] if step == 3 else 255
                v = struct.unpack_from(">H" if step == 3 else "<H", blob, p + (1 if step == 3 else 0))[0]
                hi, mid, lo = (v & 0xF800) >> 8, (v & 0x07E0) >> 3, (v & 0x1F) << 3
                r, g, b = (hi, mid, lo) if fmt in (0x1C, 0x09) else (lo, mid, hi)
            out[(y * w + x) * 4:(y * w + x) * 4 + 4] = bytes((r, g, b, a))
    return w, h, bytes(out)


# ---- the container -----------------------------------------------------------------------------------------------

def unpack(data):
    """(parameters {key: dict}, [image blobs], header bytes) of a face, compressed or not."""
    assert data[:6] == b"UIHH\x02\x00", "not a GTR 2 face"
    data = quicklz.decompress_face(data)
    info_len = struct.unpack_from("<I", data, 80)[0]
    index = decode_params(data[HEADER_SIZE:HEADER_SIZE + info_len])
    params_len, stored = index[1][1], index[1][2]
    at = HEADER_SIZE + info_len
    params = {k: decode_params(data[at + v.get(1, 0):at + v.get(1, 0) + v[2]]) for k, v in index.items() if k != 1}
    at += params_len
    count = stored - 1
    table = struct.unpack_from("<%dI" % count, data, at)
    at += 4 * count
    images = [data[at + off:at + off + image_info(data[at + off:])[3]] for off in table]
    return params, images, data[:HEADER_SIZE]


def pack(params, images, device_id=DEVICE_GTR2, header=HEADER_TEMPLATE, compress=False):
    """A face file from parameter blocks ({3: {...}, 4: {...}, ...}) and image blobs (referenced from 1).

    compress=True gives the file to send: the watch refuses an uncompressed face once it has it all (10 d6 56)."""
    blocks, index = [], {1: {1: 0, 2: len(images) + 1}}
    at = 0
    for key in sorted(params):
        block = encode_params(params[key])
        index[key] = {1: at, 2: len(block)}
        blocks.append(block)
        at += len(block)
    index[1][1] = at
    index_blob = encode_params(index)
    # Real faces put one FF byte before the first image and count the offsets from it.
    table, off = bytearray(), 1
    for blob in images:
        table += struct.pack("<I", off)
        off += len(blob)
    head = bytearray(header)
    struct.pack_into("<H", head, 16, device_id)
    struct.pack_into("<I", head, 76, max(len(b) for b in blocks))
    struct.pack_into("<I", head, 80, len(index_blob))
    body = index_blob + b"".join(blocks) + bytes(table) + bytes([0xFF]) + b"".join(images)
    struct.pack_into("<I", head, 32, HEADER_SIZE + len(body) - 40)  # stays the uncompressed length
    plain = bytes(head) + body
    return quicklz.compress_face(plain) if compress else plain
