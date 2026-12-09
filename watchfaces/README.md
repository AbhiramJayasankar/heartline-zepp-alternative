# Vortex watch faces for the GTR 2e

Round faces for the Amazfit GTR 2e (454 × 454 AMOLED): a field of short dashes swirling around the centre in one
accent colour, with outline hands and a date chip, or big stacked hours and minutes. All the art is drawn from code in
`design.py`, with no fonts or outside images. The digits are our own rounded design.

| Face | Kind | Face id |
|---|---|---|
| `vortex-rose`, `vortex-fern`, `vortex-iris`, `vortex-tide` | hands, seconds, day of the month | 61001 to 61004 |
| `vortex-rose-digital`, `vortex-ember-digital` | stacked hours and minutes | 61011, 61012 |

`previews/` shows each one at 10:08:36.

## Build

```bash
python build.py          # all faces, compressed: out/*.bin, previews/*.png, and the copies Heartline
                         # ships in android/app/src/main/assets/faces/
python build.py rose     # only faces whose name contains "rose"
python -m pytest -q test_gt2face.py   # the container and the compression
```

Needs Python 3 and Pillow.

## Putting one on the watch

Heartline: **Hub → On your wrist → Watch faces**, pick one and send it, or choose any `.bin` file. The transfer
uses the watch's firmware-transfer service like A-GPS does, as type 08, after a `39 00 size id` command on the
config channel (see `WatchConnection.installWatchFace`). The watch saves the face and shows it. Hold the face on the
watch to switch between faces.

**The watch only takes compressed faces.** Sent uncompressed, a face goes through the whole transfer and is then
refused at the install step (`10 D6 56`). `quicklz.py` compresses it as the watch expects: QuickLZ level 3 on each
full 4096-byte block after the first 40 bytes, with the last partial block left as it is. That also makes the faces
about a quarter of their size (Vortex rose: 1258 KB to 344 KB, about 20 s to send). Heartline compresses any face
file you choose that isn't compressed yet. More in `android/docs/watch-faces.md`.

Gadgetbridge and AmazFaces can install the same `.bin` files.

## The file format

`gt2face.py` reads and writes the GTR 2-family face container ("UIHH" version 2): an 88-byte header, a
protobuf-like parameter index and parameter blocks, then a table of image offsets and 32-bit images (pixels stored
B, G, R, A). Unpacking a real GTR 2e face and packing it again gives the same bytes; `unpack` takes compressed files too. Things the watch checks, and how
this writer handles them:

- **Device id** at byte 16: 59, the GTR 2 id. GTR 2e faces carry it too, and the GTR 2e runs GTR 2 faces.
- **Face id** at bytes 18 to 21: the id the watch lists the face under. Sending a face with the same id replaces it.
- **Image references count from 1.** One `FF` byte comes before the first image, and the offsets count from it.
- **The always-on screen** (block 10) has its own hands or digits: dimmer outline versions on black.
- **Right alignment is ignored** by these watches (seen on the T-Rex Pro). The digits are all one width and left
  aligned, so two of them sit centred.

Sources: Nadeflore's watchface-js (`UIHH_GT2`) for the layout, SashaCX75's GTR 2 editor for field meanings and the
306 × 306 preview, fathahnoor's T-Rex Pro notes for what the firmware checks, a working GTR 2e face from twinko's
xdrip-watchface-collection as the byte-for-byte reference, Gadgetbridge for the transfer, and WatchDrip's face
generator for the compression (`quicklz.py` is our own implementation of QuickLZ 1.5, checked against its reference
decoder both ways).
