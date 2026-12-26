# Tapping and editing a watch face on the watch

Two things a GTR 2e face file might do, tried on the watch on 24 December 2026 (firmware V1.7.3.1, face id 61031) with the
faces `watchfaces/tap_edit.py` builds: circles the wearer can change on the watch itself, and boxes that open a watch app
when tapped. The names come from SashaCX75's GTR 2 editor; the numbers are the keys in the file (`watchfaces/gt2face.py`).

- **Edit works.** The circles draw, the edit page changes them, and the choice survives sending the face again.
- **Tap works only in the older face layout**, which has four tap boxes: heart rate, activity, weather and power saving. In the layout Heartline
  writes, the watch recognises a tap and logs its type but opened nothing for any of the eight types tapped.
- **Not both in one face**, as far as found.

What was seen comes from the wearer, from phone photos of the watch, and from the watch's own log (history type `07`).

## Two things that turn the whole face black

In both the watch accepts and saves the file and its face list shows the preview.

1. **The background must be picture 1.** With it as picture 22 the face was black and the log had no error. The same
   face with only the picture order changed drew. Every face that worked before had it first by habit.
2. **A tap box needs a picture** (key 2 beside the box). Without it the watch logs `bitmap check fail:id 0` and
   `data jump has error` once for each box. Any valid picture clears the error; it isn't drawn. That face had the first
   fault too, so whether this one alone blackens a face isn't known.

The December faces (61011 and 61012) had a tap box without a picture in every slot, which is the likely reason their slots
stayed empty. It wasn't tested on its own.

## Editable circles: the format

Block 6, whole-screen pixels throughout:

    6: {1: [slot, ...], 2: mask picture, 3: mask picture, 4: 1}
    slot:   {1: x, 2: y, 3: width, 4: height, 5: [choice, ...], 6: ring when selected, 7: ring when not,
             8: {1: {1: x, 2: y}, 2: picture behind the choice's name}, 9: widest the name may be}
    choice: {1: {1: 2, 2: {1: preview picture, 2: 1}}, 3: activity}      or 2: date in place of 3

An activity is an entry of block 5's key 3 (type 1, fill ring 3, number 5, icon 7). A date is block 5's key 2. Seen drawing live inside
a slot: numbers of types 1, 2, 3, 4, 8 and 16, a fill ring (battery, 41%), and the weekday with the day. Block 5 may be empty: `edit4` drew
with an empty one, though the watch logged `[WATCHFACE] malloc message fail!` each time it loaded, as no other face here did.

- **On the face** a slot draws its chosen activity or date, nothing else. A date has no icon field, so a circle round it has to
  be in the background.
- **The edit page** (hold the face, then edit) draws the background, a sample time (10:09), the masks over it, each slot's
  preview picture, and ring 6 on the selected slot, 7 on the others. Numbers from block 5 are left out.
- **The masks (2, 3) are needed for the edit page, not for the face.** Without them it fails with
  `component cover is error!`. Full-screen see-through sheets with the slots cut out dim the rest of the face, and both are
  drawn, but they cost 1.6 MB unpacked. One clear 8 px picture for both keys works and dims nothing.
- **The name's picture (8)** should be dark: on a white one the name couldn't be read.
- **The choice is kept** in `/res/dial/<id>.config` and outlives sending the face again under the same id. It goes by position:
  with different choices sent, the second slot still showed its second one. So keep the slots and their order the same, or
  the wearer gets another choice than the one they made.

| Face | Pieces | Unpacked | Saving |
|---|---|---|---|
| `edit1` | full-screen masks, 6 choices | 2.8 MB | 28 s |
| `edit2` | no masks | 1.1 MB | 11 s; edit page fails |
| `edit3` | clear 8 px masks, 4 tap boxes | 1.2 MB | 12 s |
| `edit4` | clear 8 px masks, no tap boxes, date and ring among the choices | 1.1 MB | 11 s |

Not tested: `edit4`'s own edit page (`edit3`'s, built the same way, works), leaving out 8 and 9, more than two slots or three choices,
slots on the always-on screen. (Six slots and five choices load; see the end.)

## Tap boxes in the layout Heartline writes: they open nothing

An activity's key 6, beside its number: `6: {1: {1: x, 2: y, 3: width, 4: height}, 2: picture}`.

A tap inside the box gives `BoxClicked line:118 type:4` in the log, with the activity's type. No page (`setCurrentScreen`) ever
followed:

| Type | Tapped off the wrist | On the wrist, unlocked | Opened |
|---|---|---|---|
| 1 battery | yes | | nothing |
| 2 steps | yes | yes | nothing |
| 3 calories | yes | | nothing |
| 4 heart rate | yes | yes | nothing |
| 5 PAI | yes | yes | nothing |
| 8 weather | yes | yes | nothing |
| 11 humidity | yes | yes | nothing |
| 16 stress | yes | | nothing |

It isn't the type, the lock, the box's place (block 5 or a slot) or the size of its picture (box-sized and 16 px).
The watch's own face 241, tapped all over, logged no box tap at all, so it has none to copy from; it is editable and nothing opened there either.
Not tried: types 6, 7, 9, 10, 12 to 15, 17 and 18, a box without a number, and a slow tap on the wrist (the logged ones there were
about 0.2 s apart; slow ones were off the wrist).

## Tap boxes in the older layout: they work

The GTR 2 editor's author also released `GTR47ToGTR2`, which packs faces of the first Amazfit GTR for the GTR 2, and names
["only working shortcuts"](https://github.com/SashaCX75/AmazFit_Watchface_Editor_2/releases) among their advantages. A GTR 2e face made
with it, `linux_terminal-320215-de9f0164e7_packed.bin` from
[Medinaallan/Esfera-Amazfit-gtr2e](https://github.com/Medinaallan/Esfera-Amazfit-gtr2e) (127,780 bytes, 1.9 MB unpacked, no licence given, so it
is only for testing), was sent as 61031 with nothing but its id changed. Saved in 19.7 s, no error, and the wearer's taps in the watch's log:

| Key in block 16 | Box | Page opened | Taps |
|---|---|---|---|
| 1 | activity | `20900` | 2 of 2 |
| 2 | heart rate | `20a01`, on our own face below (no tap landed in its box here) | 1 of 1 |
| 3 | weather | `20c00` | 2 of 2 |
| 4 | power saving (the editor's EnergySaving) | `31800` | 3 of 3 |

The page came about 0.2 s after the tap, with no `BoxClicked` line.

- **The container is almost the one we write**: `UIHH 02 00`, device id 59, 88-byte header, QuickLZ from byte 40. Three differences: byte
  75, below; the picture count is the real one (ours is one more); three `FF` bytes come before the first picture, not one.
- **Byte 75 says which layout follows**: 0 the first GTR's, 1 the GTR 2's. An older-layout face with 1 there gave `decode part message fail`
  for each of blocks 3, 4 and 6, the ones that mean something else in the newer layout. With 0 the errors were gone.
- **The blocks are the first GTR's**, as watchface-js lists them in `HMDIAL_GT.json`: 2 background, 3 time, 4 activity (calories, heart rate,
  distance, steps), 5 date, 6 weather, 7 steps progress, 8 status, 9 battery, 10 hands, 11 animation, 15 date hands, 16 shortcuts. Each digit of the
  time has its own place. Pictures count from 0, and 32-bit ones (`FFFF`) are what this face uses.
- **Block 16** is `{1: box, 2: box, 3: box, 4: box}`, a box being `{1: {1: x, 2: y, 3: width, 4: height}}`, with no picture.
- **What it can't show**, by that list: stress, PAI, humidity, UV and sunrise. It has no editable circles and no always-on block.

**Block 16 does nothing in the newer layout.** `both` in `tap_edit.py` is a face with two editable circles plus block 16. It loaded without an
error, and taps inside all four boxes opened nothing. The two layouts give the same block numbers different meanings (3 is the background in
one and the time in the other; 6 is the slots or the weather), and byte 75 picks one for the whole file, so a face has to be one or the other.

**A face of our own in it:** `weavetaps` in `tap_edit.py`, Weave's dashes and digits with four circles (heart rate, steps, weather, battery), each a
tap box. `pack_old` writes the file; rebuilding the terminal face with it gives the same 1,902,256 bytes. 1.6 MB unpacked, saved in 17.7 s with no error.
The wearer tapped each circle once on 24 December, about 17:20 IST, and each opened its page: `20a01` heart rate, `20900` activity, `20c00`
weather, `31800` power saving, all within 0.2 s. It draws as designed, with all four live numbers (photo).

**What else the older layout draws** (photos of the watch, 24 December 2026; `old_parts` and `old_hands` in `tap_edit.py`):

- Calories, distance ("0.23km"), the temperature with its degree sign, and a ring that fills with the steps (block 7, key 3).
- The weekday and day, as long as key 3 of the date (a two-digit month) is 1, with or without a month. Without both, neither showed.
- The battery's number alone, or with one of a row of pictures picked by level (key 2). With a "%" picture (6) or a ring (7) the number went too.
- Clock hands (block 10), 16-bit backgrounds, see-through edges, and numbers centred in a box (alignment 72).
- **No always-on screen of its own:** the watch shows a plain one instead, with the time, weekday, date and steps.

## In Heartline (2026-12-24)

Weave and Weave analogue send every place, circle or pill, as a slot (`FaceComplications.addSlots`), when the
face's page says Editable (`FaceDesign.touch`). Tap boxes are left out: in this layout they open nothing and can blacken a face.

- The circle, ring track or pill stays in the background with its icon left out (`drawStill`, `open`). A choice brings its icon (key
  7), number and fill. A date brings the weekday and the day.
- **Five choices a place, by style** (`FaceComplications.choices`), six when the app's pick is from outside the set. The pick comes
  first and trades places with the one it replaces, so the watch's saved number keeps meaning the same for the others.
- The edit page's picture of a choice holds only its icon, number and fill, see-through elsewhere (32-bit). It was first drawn over
  the face's own background, 16-bit; the wearer saw that square of background move with the circle while scrolling. The name's plate is dark, below or above the
  digits, or on their foot when there are pills in both places.
- Block 5 gets one clear 8 px icon when it would be empty: the watch then logged no `malloc message fail`.
- The face's background and list picture go as 16-bit too (dithered), 0.6 MB less, which pays for the slots.

| Face, sent as 61031 | Slots | Pictures | Unpacked |
|---|---|---|---|
| Weave, two circles, the wearer's design with an always-on picture | 2 | 63 | 2.9 MB, saved in 27.7 s |
| Weave, four circles and two pills | 6 | 106 | 2.3 MB |
| Weave analogue, four circles | 4 | 62 | 1.9 MB |

All three loaded with no error in the watch's log. The wearer changed circles on the two-circle one and found the edit page good once the
pictures were see-through (24 December). Not yet seen: a photo of them, or the edit pages of the other two. The always-on
screen and the app's preview keep showing the first choice, as the app can't read which one was picked on the watch.

### Tappable, the other choice

"Tappable" beside the Send button sends the same design, under the same id, in the older layout (`FaceTemplate.buildTappable`,
`FaceTaps`, `OldFace.pack` in core/protocol; byte for byte what `pack_old` writes). Each version replaces the other.

- `FaceTaps.layout` leaves out what the layout can't show: stress, PAI, humidity, UV and sunrise, and a value's second place. The
  page's preview draws the same layout, and the picker offers only what fits.
- Steps get the activity box, then calories, then distance if steps isn't on the face.
- The steps ring uses block 7's circle with the angles 220 to 500, the battery's ten pictures (9, key 2). A heart-rate ring becomes the
  ring with a dot. "%" and "bpm" are left out.
- Background and list picture are 16-bit. Weave with six places is 1.4 MB unpacked, the analogue with four 0.7 MB.

Seen on the watch, 24 December, 17:38 to 17:41 IST, as 61031: photos of Weave (heart rate, steps, battery, date, temperature,
distance, both rings) and of the analogue (hands, heart rate, steps ring, battery, temperature), all right, no error in the log. An
editable face sent over a tappable one loaded with `61031.config` still there, so the wearer's choices outlive the change. Not
tried: taps on these two faces, and taps under the hands.
