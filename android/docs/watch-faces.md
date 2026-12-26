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

**Fifty, besides the two it came with** (measured on the owner's watch, 26 December 2026). With only 1 and 2 left on it, number faces
of 78 KB unpacked (4.6 KB sent) went on one after another; the fifty-first was refused at the size and id step with `10 39 03`,
before any data, with 53 on the list (0, 1, 2 and the fifty). They came to 4 MB unpacked, where the owner's fifteen are 33 MB, so
it was the count and not the space. The firmware (1.7.3.1, `addNewDial`, file offset 0x47d00) has both rules: it refuses when 50 are
added already (`cmp r1, #0x32`), or when less than 10 MB (`0xa00000`) would be free once the file sent has its place. A refusal
deletes only the new face's file.

**Space**: the watch logs its free megabytes each time a face comes (`vl:fz[0:16M]` in its debug log). With 14 added faces of 32 MB
unpacked in all it had 16 MB free; a copy of Glass (0.9 MB sent, 3.5 MB unpacked) took it to 13, so a face takes its unpacked size.
That leaves about 6 MB before the 10 MB rule, or roughly 38 MB of faces altogether. The space is shared with whatever else the
watch keeps, so it moves. Store faces unpack to 0.7 to 5.5 MB, 2.4 on average for the owner's eleven: space runs out long before
fifty. `FaceLimitReceiver --es step room` measures it.

**Weave is one face with two looks** since 26 December 2026 (id 61013; the hands had 61001 before). `WatchFaceSender.LOOK_KEY` has the look.
A face sent under an id already there replaces it and takes no new place. `FaceLimitReceiver` (debug) backs the faces up,
clears, fills, and puts them back in the old order.

An earlier note here said four. That was one refusal of 61099 on 2026-12-09 with four of Heartline's on the watch; 61099 was a
very small test face, which can jam its own id into the same answer (see "Very small faces jam the watch").

**The watch lists its faces** (26 December 2026). `FF 03 00 00 00` on CONFIG (0003), Zepp 10.11.4's generic command 3, answers
in pieces `80 module flags sequence` + data; the last has 0x80 in its flags. The data: the command again, `01`, a zero byte, then
every id as 32 bits, in the watch's order. It takes a quarter of a second. The owner's had 18: 0 (not in Zepp's store; unknown),
1 and 2 (came with the watch), eleven from Zepp's store and Heartline's four. `WatchConnection.watchFaces`, `FaceProbeReceiver --es list 1`.

**Removing one**: `3F count id32...` on CONFIG, answered `10 3F 01`. Store face 405 went on and came off again.
`WatchConnection.removeWatchFace`. The faces the watch came with are never offered for removal: they can't be sent back.

## Zepp's face store (26 December 2026)

`https://<api host>/market/devices/209/watch/...` with the account's `userid` and `apptoken`, as for A-GPS. 209 is the GTR 2e
outside China (`MILI_HAMBURG_W`; 206 is the Chinese one). The country has to be given (`user_country`, `user_region`, `country`):
without it the store says it has 202 faces and leaves out the sold ones and some of the account's own; with India, 3,526.
`homepage?list_new_ids=` has the categories and the newest, `category-apps/<id>` (100 a page), `search?keyword=` (10 a page),
`favorites`, `purchased-apps`, and `builtin?builtin_ids=1,2,...` names and pictures for faces on the watch. `ranking/total` and
`ranking/week` rank only 206 free faces, then send empty pages while claiming 36. Each face has `metas.builtin_id`, its id on the
watch, and `download_url`, a `.bin` in exactly the form the watch takes. `FaceStore.kt`
keeps it only for faces that are free or bought; the others can only be looked at, with their price. They are bought in Zepp.

## Pictures, texts and the phone's screen as a face (2026-12-24)

"Send to watch" builds a face that is one picture (`pictureFace` in core/protocol, `PictureFaces` in the app), id 61031.
The live time, when wanted, is ten 32-bit digit pictures shared by blocks 4 and 10. Blocks 4 and 10 can be left out.

The watch saves a face at a pace set by its unpacked size, so the size is what to bring down. One face with the battery
number drawn in nine formats (`data/face-editing/formats.py`, photo of the watch, 2026-12-24) showed what it reads:

- **32-bit** (`FFFF`, bits 32): right, with transparency.
- **16-bit** (`FFFF`, bits 16, the same 24-byte header, then R5 G6 B5 low byte first): right, half the size.
- `FFFF` with bits 24: nothing drawn. With bits 8 and a palette: noise.
- Short headers (`0x64` palette, `0x08`, `0x09`, `0x13`, `0x1B`, `0x1C`): the watch accepts the face, takes width and
  height, then reads the bytes as 32-bit colour and runs on into whatever follows. A palette picture shows as stripes.

**A data field with only an icon** (`{1: type, 7: {1: {1: x, 2: y}, 2: image}}`) draws that picture where it says, and
the same type can repeat (twelve seen). So a picture without the live time goes as its most common colour for the ground
and at most twelve pieces cut to what isn't that colour (`Indexed.pieces`). With the time the picture is one background,
as it isn't known whether icons would cover the digits.

**The ground colour** (block 3, field 3) is a 16-bit colour too, R5 G6 B5 in the low 16 bits: `0xFFFF0000` came out black
and `0xFFECEEF8` pale yellow (photos, 2026-12-24).

**The list preview** (block 3, field 1) is drawn as it is from the top left of its circle, not fitted: a 96 px one sits
small in the corner (photo). Pictures and texts carry a 306 px one. The phone's screen has none: the field points at one of its pieces.

Timed on the watch, 2026-12-24; "whole" is from `D3` to `10 D6 01`, saving is from `D6`:

| Face | Sent | Unpacked | Saving | Whole |
|---|---|---|---|---|
| Photo, 32-bit, with the time | 52 KB | 0.9 MB | 9.1 s | 11.2 s |
| Text, 32-bit | 40 KB | 0.9 MB | 8.4 s | 9.8 s |
| Photo, 16-bit background, 96 px preview | 178 KB | 0.43 MB | 3.3 s | 9.1 s |
| Photo, 16-bit bands, 96 px preview | 177 KB | 0.38 MB | 5.9 s | 11.3 s |
| Text, 16-bit bands, 96 px preview | 19 KB | 0.15 MB | 0.9 s | 1.4 s |
| Phone screen, 16-bit bands, 64 colours (2) | 54, 57 KB | 0.38 MB | 2.2 s | 3.8, 4.3 s |
| Weave (12 sends, November and December) | 319 to 378 KB | 1.7 MB | 2.8 to 30.9 s, mostly over 20 | |

One send each unless it says so, and saving varies: the photo's bands took longer than the bigger background. Sending
runs at about 33 KB a second. Later the same day, off the wrist, with the app's own code (three sample screens, 64 colours, top part):

| Version | Sent | Transfer | Saving | Whole, from `D0` |
|---|---|---|---|---|
| Bands on black, small preview | 54 KB | 1.3 s | 4.1 s | 5.9 s (3 sends) |
| Pieces out to the rim, no preview | 45 to 54 KB | 1.1 to 1.4 s | 3.2 to 3.7 s | 4.9 to 5.4 s (6 sends) |
| Pieces, the last 2 px at the rim left out | 34 to 52 KB | 0.8 to 1.2 s | 1.2 to 1.8 s | 2.3 to 3.3 s (3 sends) |

The same file saved about twice as slowly in this session as earlier in the day (54 KB: 4.1 s against 2.2; a text: 1.7
against 0.9); the cause isn't known. The link's speed isn't it: 15 ms and 120 ms intervals during the save gave the same
time (3 sends each).

**The transfer** was held back by the Bluetooth log, which formatted each packet as text before the next could go: 178 KB
took 5.5 s, and 3.8 s once that moved to the log's own thread. The app now hands over 16 KB in 0.1 s and the watch
acknowledges it 0.2 s later. Asking for the 2M radio returned status 6 and changed nothing, and neither did asking again
for a high connection priority.

### What sets the saving time (made-up faces, 2026-12-24)

- **Unpacked size only.** 80, 159 and 320 KB of one flat colour saved in 0.95, 1.76 and 3.4 to 3.5 s: 10.5 ms a KB. The
  same 320 KB as one picture or as twelve took the same, and white the same as black. Waiting 20 or 45 s between sends
  changed nothing.
- **Two speeds.** The watch's own log (`open:/res/dial/<id>.bin ... close`) shows either about 10 or about 5 ms a KB. The
  fast one came for about 1.5 MB of writing at a time, three times, some 10 MB apart, so it looks tied to where in its
  storage the watch is writing. That is a guess from three stretches; the phone can't choose the place.
- **16-bit is the smallest picture format.** With the bits field at 8, 4 or 1, with palettes in five layouts, the watch
  drew the bytes as 32-bit colour.
- **48 draws show right** (photo). More pieces cover less: 319 KB of a sample screen with 12 pieces, 238 KB with 28.
- **Plain areas of a second colour** (cards, black bars) go as one tile drawn 3 by 3 times, with only what differs on top
  (`Indexed.plan`). The whole phone screen went from 188 to 117 KB, a dark page's top part from 202 to 125.
- **Packing:** `QuickLz.packBlock` picks the cheapest matches instead of the longest. On sample screens 8 to 13% smaller.
- Keeping the two notification channels open between screens saves about 0.15 s a screen.

### Leave the watch 2 s after each face (2026-12-24)

The size command (`39 00`) of the next face makes the watch close the file of the one it shows (`image_size = ...`, then
`close:` in its own log). It has a face loaded 0.3 to 0.7 s after saving it (`dialpage load setupRemaining`). The same
face of 44 draws, 60 times in a row:

| Pause after `10 D6 01` | Loaded | `parse dial error` |
|---|---|---|
| none | 1 of 60 | 2 |
| 1.5 s (30 of them another face, 23 draws) | 60 of 60 | 0 |
| 2 s (120 sends, three screens, 16 to 48 draws) | 120 of 120 | 0 |

Without a pause the watch also **restarted** once, at 13:22:52 IST, right after closing and reopening the shown face's
file. That was not seen again in the 60 without a pause above, so the pause is the likely cure, not a proven one.
With the 2 s, a new screen came every 4.1 to 5.5 s (three sample screens, 40 sends each), and about every 8 s in the
wearer's own use (17 real screens, mostly 65 to 90 KB sent, 15:19 to 15:21 IST).
`WatchConnection.installWatchFace` waits (`FACE_SETTLE_MS`), whoever sends.

**The green update screen can't be skipped**, as far as known. The watch opens it for every face. The byte after the chunk
size in `D2`, noted as "foreground" before, was tried at 1 on 2026-12-24: refused with `10 D2 02` before any data, and the
picture on the watch stayed. Only switching to a face already there (`FE 00 00 id32`) shows no such screen.

**Very small faces jam the watch.** A 10 KB face (unpacked) logged `create link map failed 17` all 7 times it was saved; the eighth
was refused (`10 D6 56`), its file stayed locked, and every send of that id was then answered `10 39 03`, "no room", until
the watch was restarted by hand. Faces of 80 KB and more never did this, so `pictureFace` fills smaller ones up.

## Sources

- Gadgetbridge `AmazfitGTR2eFirmwareInfo` (a UIHH file with byte 4 = 1 or 2 is a watch face) and
  `UpdateFirmwareOperation2020` (the `39` command, the D-series transfer).
- WatchDrip (bigdigital) `WatchFaceGenerator`: compression on for T-Rex Pro and the "Verge 2" family (GTR 2, GTS 2).

## Moving pictures (25 December 2026)

Tried with small coloured faces, seen by the wearer and in photos of the watch (`data/moving-faces/move_test*.py`):

- **There is no animation in this firmware.** 1.7.3.1 reads faces with nanopb, whose field tables list every key it takes (15
  bytes a field from 0x25b0d6 in the `.fw`: key, type, offsets, sizes, sub-table). The older layout's top table has blocks 1 to
  10, 15 and 16 and no 11, so the animation block is skipped. The newer one has 1 to 8 and 10; the code never reads 7 and 8.
  None of the time, hand or data tables has a frame count, a speed or a delay. On the watch, a seven-picture loop stood still.
- 4PDA's GTR 2 thread says the same (seen in search results only): no official animation, seconds as pictures at best.
- **The older layout needs both hours and minutes** (required fields). A test face without them drew only its background.
- **Time as rings (key 3 of block 4) is unfinished.** Hours, minutes and seconds can each be a ring. All three drew as a dot at their
  start angle and never filled, alone, with digits or with hands.
- **The newer layout can change a picture once a second:** the seconds as pictures (`4: {1: {1: [{1: 2, ...}]}}`), where the
  ten "digits" are any ten opaque pictures of one size. That gives a ten-second loop at one picture a second, no faster.
- **The seconds always draw both digits.** To show only the ones, start the line one picture width left of its place, so the
  tens fall off the screen; a negative x works.
- **The gap between digits is one signed byte.** -200 was drawn as +56. Keep it from -128 to 127.
- The seconds hand ticks once a second; it does not glide.
- **The digital time takes three parts at most.** Hours and minutes drawn twice (four parts) gave a black face and
  `time_message count is error :4`, so tens and ones can't have separate pictures in this layout.
- **In the older layout a seconds hand stands still beside digits.** It is right when the screen wakes and then doesn't move, also
  with clear hour and minute hands and clear seconds digits. In the newer layout it moves beside digits.

`data/moving-faces/glass_face.py seconds` builds the sunset sea with a glass time this way: 2.8 MB unpacked, 1.1 MB sent, 54 s
from start to saved. Its always-on time has not been looked at.

## What else a face can hold (25 December 2026)

From the firmware's field tables and tiny faces photographed on the watch (`data/moving-faces/cap_test.py`), newer layout:

- **The watch's log names most mistakes** (`[WATCHFACE]`, `[DECODE]`), such as a whole number where an angle must be a decimal.
- **Data types** (key 1 of a data field), with what each showed as text: 1 battery "22%", 2 steps, 3 calories, 4 heart rate "79bpm",
  5 PAI, 6 distance "2.11km", 7 hours stood, 8 temperature, 9 UV, 10 air quality, 11 humidity "41%", 12 next sunrise or sunset "18:09",
  13 wind, 15 air pressure "1008KPA", 17 steps again (the activity goal), 18 "0" (fat burning by the editor's list), 20 "--" (unknown).
  14, 16 (stress), 19 and 21 to 30 stayed empty; stress has shown elsewhere, so empty can mean no reading. 5, 7, 13 and 18 are named by
  SashaCX75's list, not checked against the watch.
- **A ring can be filled with a picture** (ring key 3, a picture number, in place of the colour in key 4): the ring uncovers it, so it can be a
  gradient. Key 6 is the shape of its ends: 0 round, 180 square.
- **Text can be tilted**: angle 330 in key 3 of the system font turned it 30 degrees to the left.
- **A needle** (data field key 2) turns between two angles with the value. **A level picture** (key 4) shows one of a row of
  pictures by the value, each at its own place.
- **Status pictures** (block 5 key 1: Bluetooth, do not disturb, lock, alarm) were accepted and none showed. They probably show only while
  that state is on. The always-on block's table has a place for them too (key 5). Neither is tested.
- **What is drawn over what**: background, icons of data fields, digits, then hands and their caps. A hand with angles 0 to 0 still
  turns.
- **A picture in front of the digits** is the cap (key 5: place and picture) of an hour hand whose own picture is clear: it stays put, so
  a hill can cover the digits' feet (`hill_face.py`, photo of the watch, 15:39 IST). 2.5 MB unpacked, 0.8 MB sent.

## Model scores for the store's faces

The wearer gives faces 0 to 5 stars in the store (meta `face_store_scores`). Every face can also have a score made by a model,
shown apart from the wearer's own. These are made on a computer and put in the app's folder as `files/face-guesses.json`
(`[{id, name, picture, price?, maker?, about?, shelves: [Zepp's category names], stars}]`), read again when a shelf is opened and
the file is new. For you and Best design go by it.
