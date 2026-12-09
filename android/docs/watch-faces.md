# Watch faces on the GTR 2e

How Heartline puts a face on the watch (0.16.0). The faces themselves are built by `watchfaces/build.py`; the file
format is described in `watchfaces/gt2face.py` and `watchfaces/README.md`.

## Sending one

The same file transfer as GPS assist (`WatchConnection.sendFile`), with type 08 and one extra step:

| Step | Write | Answer |
|---|---|---|
| Chunk size | `D0` on CONTROL | `10 D0 01 ...` |
| Size and id | `39 00 size32 faceId32` on CONFIG (`faceId` = bytes 18-21 of the file) | `10 39 01` on CONFIG |
| Description | `D2 08 size32 crc32 ...` on CONTROL | `10 D2 01` |
| Start | `D3 01` | `10 D3 01` |
| Data | chunks on the data characteristic, `D4` acks with the offset | |
| End | `D5` | `10 D5 01` |
| Install | `D6` | `10 D6 01` once the watch has unpacked and saved it, 5 to 10 s later |

The watch switches to the face as soon as it is saved. Sending a face whose id is already on the watch replaces it.

## It must be compressed

On 2026-12-09 the watch took an uncompressed 1.26 MB face through every step up to `D5` and then answered the install
with `10 D6 56`. The same face compressed (344 KB) was accepted and shown. The compression is QuickLZ 1.5 level 3,
the same as WatchDrip uses for GTR 2 faces:

- bytes 0-39 of the file go unchanged (byte 32 still holds the uncompressed length of everything after byte 40),
- each full 4096-byte block after that is compressed on its own (a 9-byte block header: `4F` or `4E` for a stored
  block, the block's length, then 4096),
- the last partial block goes unchanged.

Face files from editors and download sites are usually uncompressed, so the app compresses any face that isn't
(`QuickLz.compressFace`) before sending it. `QuickLz.kt` and `watchfaces/quicklz.py` give identical output; the
Python one was checked against the reference QuickLZ decoder in both directions.

## What the watch draws (photos of the watch, 2026-12-09)

- **Background image or colour, not both.** With `3: Background {2: image, 3: colour}` the watch showed only the
  colour (black) and none of the image. Leaving the colour out shows the full 454 × 454 32-bit image (824 KB
  uncompressed) without trouble.
- **32-bit images** (format `FFFF`, pixels B, G, R, A, alpha 255 = opaque) draw as designed, transparency included:
  outline hands over the background, digits with a light rim.
- **System font text sits higher than its y.** A day number placed with y at the top of its digits sat about 28 px
  too high, as if y were the baseline; 0.16.0 places it that way (not yet seen on the watch).
- **The date's show-unit field** (6 in the font settings) at 2 puts a "." after the day; 0 shows the number alone.
- Hands rotate about the pointer's X, Y (227, 227) with the image's own pivot; image digits (a 10-image range) step
  correctly for hours and minutes.

- **Live data fields** (`5: System {3: Data [...]}`, each `{1: type, 5: {2: 1, 3: Text}}`): type 1 battery, 2 steps
  and 4 heart rate show the live value in the watch's font (0.17.0, photo of the watch).
- **Negative spacing between digit images** (-16) is honoured, so leaning digits with a glow can sit close.

## Sources

- Gadgetbridge `AmazfitGTR2eFirmwareInfo` (a UIHH file with byte 4 = 1 or 2 is a watch face) and
  `UpdateFirmwareOperation2020` (the `39` command, the D-series transfer).
- WatchDrip (bigdigital) `WatchFaceGenerator`: compression on for T-Rex Pro and the "Verge 2" family (GTR 2, GTS 2).
