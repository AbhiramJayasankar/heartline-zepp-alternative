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
- **Live numbers can be pictures** (2026-12-10, photo of the watch): a data field's text `3` can be an image range
  (`{1: {1: x, 2: y, 4: {1: language, 2: {1: first digit image, 2: 10}}}, 4: spacing, 5: zero padding}`) instead of
  the system font (`{2: ...}`). Heart rate and steps showed live in Google Sans Flex digits, and a `circle_scale` ring
  on the same field filled live. Text field 3 is the alignment (0 left, 1 centre, 2 right; watchface-js
  `UIHH_GT2.json` and `parametersParser.js`). It aligns the number inside a box that starts at x and is as wide as
  the longest value (3 digits for heart rate, 5 for steps): with x at the circle's middle, 1 put "77" ~11 px right
  of it and 2 ~25 px. With all ten digit pictures one width and x half a box left of the middle, 1 centres any
  value in its circle (photo of the watch, 22:11 IST: "77" and "1415" both centred).
- **Complications built on the phone** (2026-12-10): a template with `complications` in its face.json (Ripple rose,
  local build) is the bare face plus white masks (icons, digit and unit strips, weekdays). `FaceComplications` draws
  the circles into the background and adds the live fields with `FaceContainer` (a port of gt2face.py, tested
  byte-for-byte against it). Untried on the watch at first: the decimal point (5), unit suffix (6) and delimiter or
  minus (7) pictures of an image number, types 6/9/11, and the date block built this way.
- **Weave rose** (61013, 2026-12-11, photo): six complications from the face designer, the "%", "°" and "bpm"
  suffix pictures (6) and the date block all show. The temperature's centring box is three digits (with two,
  "18°" sat ~9 px right). A "1" centred on its outline looks right of centre ("11"): the glyph strips move it half
  way to centring its stem. That was not enough ("11" still looked right, 2026-12-11): it is now placed by its ink's
  centre of mass, which lands within half a pixel of the cell's middle at every size.
- **Weave tide** (61013, 2026-12-11): the same layout in the Pixel's "orange digits on cyan" (digits #ff5a1f,
  complications #8fe6ff, dashes cyan with 1.7x brightness: the pink's levels look dim in cyan).
- **A time's colon** (sunrise and sunset, type 12, 2026-12-11, photos): in field 7 the watch showed "630" for 6:30;
  in 5 (the decimal point) the colon shows. With it in both, one colon showed but the number sat ~4.5 px right, as
  if room were kept for a second. Use 5 only. The watch drops the hour's leading zero ("6:30").
- **The "1"** still looked right of centre when centred by its ink's centre of mass: in the photo both stems of
  "11" stood ~2 px right of the ring's middle while the outline was centred. The flag is thin, the eye reads the
  stem, so the glyph strips put the stem on the cell's middle. The same source lists data types 6 distance, 9 UV index, 10 air quality, 11 humidity, and image text
  fields 3 no-data image, 5 decimal point, 6 suffix (a unit such as °), 7 delimiter.

## Tap areas and circles the wearer can change (2026-12-09)

From SashaCX75's GTR 2 editor (its tables decoded from main.exe):

- **Tap area**: an Activity's field 6, `{1: {1: x, 2: y, 3: width, 4: height}}`. A tap there opens the watch's own app
  for that activity's type, for example heart rate for type 4.
- **Editable slots**: top-level field 6, `{1: [widget, ...], 4: 1}`, where 4 = 1 keeps the time on screen while
  editing. A widget is `{1: x, 2: y, 3: w, 4: h, 5: [option, ...], 6: active ring image, 7: inactive ring image}`.
  Each option is `{1: [{1: 2, 2: {1: preview image, 2: 1}}], 3: [activity, ...]}`. The activities use whole-screen
  coordinates, and the first option is the default.
- An icon-only activity is `{1: type, 6: tap area, 7: {1: {1: x, 2: y}, 2: image}}`, with no number (field 5).

The watch accepted faces with both (the Ripple faces, ids 61011 and 61012), and its edit screen showed each option's
preview picture. **But on the face itself it drew none of the slots' contents** (photos of the watch, 2026-12-10): no
icon and no number, with the activities' coordinates either whole-screen or measured from the slot's corner. The
backgrounds, digits and everything outside the slots drew as designed. So Heartline's faces draw their circles'
icons into the background and show numbers as live data fields (`5: System {3: Data}`), which do draw.

## Faces built on the phone (2026-12-11)

The Watch faces page offers three faces, each with one place on the watch (its id), so editing and sending again
replaces it there: Weave 61013, Weave analogue 61001, Cyber 61021. Cyber's three palettes are the Telemetry files
with bytes 18-21 (the id, outside the compressed part) set to 61021.

Weave and Weave analogue are built by `FaceTemplate` from `assets/faces/custom/<face>/`, written on the PC by
`watchfaces/rebuild_swirl.local.py weave-templates`:

- `face.bin`: the face without complications; the phone writes the background, digit or second-hand colour and the
  preview into it, then adds each complication's live fields (`FaceComplications.addFields`).
- `light.png`: the light under the dashes with no complication anywhere, halved. `dashes.png`: which dash covers
  each pixel (R + 256 G, 0 none); `face.json` has each dash's middle.
- So any arrangement is shaded on the phone: a dash whose middle is within 2 px (arrangement scale) of a
  complication is left out, and the light round complications is multiplied by `1 - k exp(-d / reach)`, d the
  distance to the nearest one. Checked against the full PC render of the tide layout: mean difference 0.27 of 255.
- Pictures shared by both faces (icons, digit strips in sizes 16-27, weekday words) are in `custom/parts/`.
- Places: Weave sides 2 (z 1, bigger) or 4 (z 0.75); pills below and, with two, above (z 0.75). Weave analogue
  1 bottom, 2 left and right, 3 adds bottom, 4 all round, all z 1.
- Weave analogue's hands follow the Pixel Weave analogue: hollow capsules (5 px #AAB4C5 outline, black inside),
  hour 18-155 px, minute 19-202 px, and a 209 px second line with a ring at the pivot, tinted by the phone.

### The always-on screen (2026-12-11, not yet seen on the watch)

Block 10 of the face file is the always-on screen. The phone recolours the pictures already there: the outline digits
(or, for "Solid", the solid digits' shapes copied into the outline pictures) in the chosen colour at the chosen
brightness, and the analogue face's two outline hands. "Faint dashes" adds one more picture, the dashes at 0.22 of
their light with no complications, as a background in key 4 of block 10, the same way the Telemetry face's always-on
ring is placed (`watchfaces/build.py`). Faces with that key have been accepted by the watch, but no one has looked at
the always-on screen on the wrist yet. A side or pill count of 0 leaves the face with no complications.

The always-on block takes complications too (watchface-js `UIHH_GT2.json`, `IdleScreen`): a date (key 2) and data
fields (key 3, with a fill ring's CircleScale) shaped like the face's block 5, but no icon field. So "Shown, dimmed"
draws the circles and icons into the always-on background (key 4) at 0.7 of the always-on level and adds the numbers
and date as fields in their colours at that level. "Their own" gives the always-on screen its own count, places and
complications (`AodDesign.own`, `FaceDesign.aodView()`), edited with the same panel as the face's. Not yet seen on
the watch (2026-12-11).

## How many faces the watch keeps

A test face under a new id (61099) was refused at the size and id step with `10 39 03`, before any data was sent,
while the watch held four of Heartline's faces (61001, 61011, 61012, 61021). The same file under an id already on
the watch (61011) went through. So the watch keeps a limited number of added faces, four as far as seen, and a face
sent under an id it already holds replaces that one without taking a new place. The watch has no command to list its
faces, so Heartline keeps the ids it has put there (`WatchFaceList`, seeded from its event log), stops before a new
id when the watch is full, and lets the wearer mark one as deleted on the watch.

## Sources

- Gadgetbridge `AmazfitGTR2eFirmwareInfo` (a UIHH file with byte 4 = 1 or 2 is a watch face) and
  `UpdateFirmwareOperation2020` (the `39` command, the D-series transfer).
- WatchDrip (bigdigital) `WatchFaceGenerator`: compression on for T-Rex Pro and the "Verge 2" family (GTR 2, GTS 2).
