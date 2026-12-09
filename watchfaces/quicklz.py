"""QuickLZ 1.5 level 3, the compression GTR 2-family watches expect in a face file.

A face goes to the watch as its first 40 bytes unchanged, then each full 4096-byte block of the rest compressed on
its own, then the last partial block unchanged (as WatchDrip/xDrip build GTR 2 faces). Sent uncompressed, the watch
took the whole file and then refused it at the unpacking step (10 d6 56, 2026-12-09).

Block: 9-byte header (4F = compressed level 3, 4E = stored; u32 block length including the header; u32 4096), then
groups of a u32 control word and up to 31 items. Bit i of the control word says whether item i is a match (1) or one
literal byte (0); bit 31 is always set. A match is a back reference of 3 to 255 bytes, offset 3 to 131071:
    xxxxxx00                      length 3, offset < 64
    xxxxxxxx xxxxxx01             length 3, offset < 16384
    oooooooo ooLLLL10             length 3..18, offset < 1024
    ooo...(17) LLLLL 11 (3 bytes) length 3..33, offset < 131072
    ooo...(17) LLLLLLLL 0000011   length 3..258 (4 bytes)
The last 4 bytes are always literals, and no match starts in the last 11 bytes: near the end the decoder copies
literals without looking at the control bits.
"""

import struct

BLOCK = 4096
HEAD = 40
_UNCOND, _END = 6, 4


def _match_code(length, offset):
    if length == 3 and offset < 64:
        return bytes([offset << 2])
    if length == 3 and offset < 16384:
        return struct.pack("<H", offset << 2 | 1)
    if length <= 18 and offset < 1024:
        return struct.pack("<H", (length - 3) << 2 | offset << 6 | 2)
    if length <= 33:
        return (((length - 2) << 2) | (offset << 7) | 3).to_bytes(3, "little")
    return ((length - 3) << 7 | offset << 15 | 3).to_bytes(4, "little")


def compress_block(src):
    """One block, QuickLZ level 3 (falls back to a stored block when that is no smaller)."""
    n = len(src)
    out = bytearray(9)
    words = []  # (control word position, bits) built as we go
    cword_at, bits, count = len(out), 0, 0
    out += bytes(4)
    chains = {}
    last_start = n - _UNCOND - _END - 1
    pos = 0

    def item(is_match, payload):
        nonlocal cword_at, bits, count
        if count == 31:
            struct.pack_into("<I", out, cword_at, bits | 0x80000000)
            cword_at, bits, count = len(out), 0, 0
            out.extend(bytes(4))
        if is_match:
            bits |= 1 << count
        count += 1
        out.extend(payload)

    def remember(p):
        key = src[p:p + 3]
        lst = chains.setdefault(key, [])
        lst.append(p)
        if len(lst) > 16:
            del lst[0]

    while pos < n:
        best, best_off = 0, 0
        if pos <= last_start:
            limit = min(255, n - _END - pos)
            for p in reversed(chains.get(src[pos:pos + 3], ())):
                off = pos - p
                if off < 3 or off >= 131072:
                    continue
                m = 3
                while m < limit and src[p + m] == src[pos + m]:
                    m += 1
                if m > best:
                    best, best_off = m, off
                    if m == limit:
                        break
        if best >= 3:
            for k in range(pos, pos + best):
                if k + 3 <= n:
                    remember(k)
            item(True, _match_code(best, best_off))
            pos += best
        else:
            if pos + 3 <= n:
                remember(pos)
            item(False, src[pos:pos + 1])
            pos += 1
    struct.pack_into("<I", out, cword_at, bits | 0x80000000)
    if len(out) >= n + 9:
        return struct.pack("<BII", 0x4E, n + 9, n) + bytes(src)
    struct.pack_into("<BII", out, 0, 0x4F, len(out), n)
    return bytes(out)


def decompress_block(blk):
    """Decodes one block the way the reference decoder does, including its copy in 4-byte steps that advance 2."""
    flag, total, size = struct.unpack_from("<BII", blk, 0)
    if flag == 0x4E:
        return bytes(blk[9:9 + size])
    assert flag == 0x4F, "not a QuickLZ level 3 block"
    dst = bytearray()
    src, cword = 9, 1
    last = size - 1
    while True:
        if cword == 1:
            cword = struct.unpack_from("<I", blk, src)[0] | 0x80000000
            src += 4
        if cword & 1:
            fetch = int.from_bytes(blk[src:src + 4].ljust(4, b"\0"), "little")
            cword >>= 1
            if fetch & 3 == 0:
                off, ln, src = (fetch & 0xFF) >> 2, 3, src + 1
            elif fetch & 2 == 0:
                off, ln, src = (fetch & 0xFFFF) >> 2, 3, src + 2
            elif fetch & 1 == 0:
                off, ln, src = (fetch & 0xFFFF) >> 6, ((fetch >> 2) & 15) + 3, src + 2
            elif fetch & 127 != 3:
                off, ln, src = (fetch >> 7) & 0x1FFFF, ((fetch >> 2) & 0x1F) + 2, src + 3
            else:
                off, ln, src = fetch >> 15, ((fetch >> 7) & 255) + 3, src + 4
            assert off >= 3 and off <= len(dst), "bad match offset"
            start = len(dst) - off
            for i in range(ln):
                dst.append(dst[start + i])
        else:
            if len(dst) < last - 10:
                dst.append(blk[src]); src += 1; cword >>= 1
            else:
                while len(dst) <= last:
                    if cword == 1:
                        src += 4
                        cword = 0x80000000
                    dst.append(blk[src]); src += 1; cword >>= 1
                assert src == total, "block length does not match its header"
                return bytes(dst)


def compress_face(data):
    out = bytearray(data[:HEAD])
    body = data[HEAD:]
    full = len(body) // BLOCK * BLOCK
    for at in range(0, full, BLOCK):
        out += compress_block(body[at:at + BLOCK])
    out += body[full:]
    return bytes(out)


def decompress_face(data):
    """The plain face from a compressed one (and a plain one unchanged)."""
    if data[HEAD] not in (0x4E, 0x4F):
        return bytes(data)
    expected = struct.unpack_from("<I", data, 32)[0]  # length of everything after byte 40, uncompressed
    out = bytearray(data[:HEAD])
    at = HEAD
    while len(out) - HEAD + BLOCK <= expected:
        flag, total, size = struct.unpack_from("<BII", data, at)
        assert flag in (0x4E, 0x4F) and size == BLOCK, "QuickLZ blocks must hold 4096 bytes"
        out += decompress_block(data[at:at + total])
        at += total
    out += data[at:]
    assert len(out) - HEAD == expected, "decompressed length differs from the header"
    return bytes(out)
