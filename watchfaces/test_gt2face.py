"""Checks for the face file writer. The layout was first checked against a real GTR 2e face (see gt2face.py):
unpacking it and packing it again gave the same 26,812 bytes. These tests keep that behaviour without shipping
someone else's face."""

import struct

import gt2face as g


def test_varints_round_trip():
    for v in (0, 1, 127, 128, 300, 2**32 - 1, -1, -91):
        assert g.read_varint(g.write_varint(v), 0) == (v, len(g.write_varint(v)))


def test_params_round_trip_with_lists_floats_and_children():
    p = {1: [{1: 0, 2: 1}, {1: 1}], 3: {1: {1: 227, 2: 227, 3: 271.0}, 4: 0xFFFFFFFF}, 6: -1}
    assert g.decode_params(g.encode_params(p)) == p


def test_real_face_index_bytes():
    # The parameter index of the real face, as it is in the file: {1: {1: 765, 2: 11}, 3: {1: 0, 2: 16}, ...}
    raw = bytes.fromhex("0a0508fd05100b1a04080010102204081010452a050855109e03")
    assert g.decode_params(raw) == {1: {1: 765, 2: 11}, 3: {1: 0, 2: 16}, 4: {1: 16, 2: 69}, 5: {1: 85, 2: 414}}
    assert g.encode_params(g.decode_params(raw)) == raw


def test_image_round_trip_keeps_pixels_and_stores_bgra():
    px = bytes([10, 20, 30, 255, 200, 100, 50, 0, 1, 2, 3, 128, 4, 5, 6, 255])
    blob = g.encode_image(px, 2, 2)
    assert blob[:4] == b"BM\xff\xff" and struct.unpack_from("<II", blob, 4) == (2, 2)
    assert blob[24:28] == bytes([30, 20, 10, 255])  # blue first
    assert g.decode_image(blob) == (2, 2, px)
    assert g.image_info(blob) == (0xFFFF, 2, 2, len(blob))


def test_pack_layout():
    imgs = [g.encode_image(bytes(4 * 9), 3, 3), g.encode_image(bytes(4), 1, 1)]
    params = {3: {2: 1}, 4: {2: {1: {1: 227, 2: 227, 4: {1: {1: 1, 2: 2}, 2: 2}, 6: 0.0, 7: 360.0}}}}
    data = g.pack(params, imgs)
    assert data[:6] == b"UIHH\x02\x00" and data[16] == 59 and data[75] == 1
    assert struct.unpack_from("<I", data, 32)[0] == len(data) - 40
    again, images, header = g.unpack(data)
    assert again == params and images == imgs
    # offsets count from the FF byte before the first image
    table_at = len(data) - sum(map(len, imgs)) - 1 - 4 * len(imgs)
    assert struct.unpack_from("<2I", data, table_at) == (1, 1 + len(imgs[0]))
    assert data[table_at + 8] == 0xFF
    assert g.pack(again, images, header=header) == data


def test_quicklz_round_trip():
    import os
    import random

    import quicklz
    random.seed(3)
    samples = [bytes(4096), os.urandom(4096), bytes(random.choice(b"ab") for _ in range(4096)),
               (bytes(range(256)) * 16), bytes(random.choice(b"\x00\x00\x00\xff\x10") for _ in range(4096))]
    for block in samples:
        packed = quicklz.compress_block(block)
        assert struct.unpack_from("<I", packed, 1)[0] == len(packed)
        assert struct.unpack_from("<I", packed, 5)[0] == 4096
        assert quicklz.decompress_block(packed) == block
    face = b"UIHH\x02\x00" + bytes(34) + bytes(random.choice(b"\x00\x01\xff") for _ in range(3 * 4096 + 777))
    face = face[:32] + struct.pack("<I", len(face) - 40) + face[36:]
    packed = quicklz.compress_face(face)
    assert packed[:40] == face[:40] and packed[-777:] == face[-777:] and len(packed) < len(face)
    assert quicklz.decompress_face(packed) == face
