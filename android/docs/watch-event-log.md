# The watch's event log ("statistics", fetch type 0x2C)

The watch keeps a log of its own events and hands it over as the statistics fetch. Its buffer empties on transfer.
Code: `core/protocol/.../WatchStatistics.kt`.

## Format

Frames of `fe ef | u16 length | protobuf`, back to back. The protobuf is what the Zepp app calls
`Hmstatistics.EventsStatistics`: 1 serial, 2 device source, 3 device id, 4 version, 5 repeated events. Each event
(`EventHole`) has 1 id, 2 the time of the event, 3 the time the screen last came on (0 if it was dark), 4 reserved (never
present in 112,908 events), 5 repeated `{1 key, 2 value}` params. Both
times are the watch's local time counted as seconds since 1970: read as epochs they are 5:30 h late in IST, so
Heartline converts them with the phone's time zone. (Until 2026-11-04 field 3 was taken as a real epoch and the
`watch_workout` rows were stored 5:30 h late; the backfill re-reads them.) Zepp uploads the log without
reading it, so the ids have no names in the app.

Field 3 was called a session time until 23 December 2026. All 38,151 screen-off events carry 0, and of the 63,202 events with a time there, 99%
carry the second of a wake (`0x1800`), give or take one. A workout is started and ended by hand on a lit screen, so for those it is the
second the screen came on, a few seconds before the event itself: field 2 is the better time for them.

The param key follows the id for `0x13` to `0x1A`: `((id >> 8) - 4) * 16 + n`. So a key says which part of the watch an event belongs to.

## Identified ids

Matched against the saved workouts of 2026-11-02 (strength training 22:13–23:22, treadmill 23:22–23:40 IST):

| Id | Params | Meaning |
|---|---|---|
| `0x0801` | 80 = workout type code | Workout opened or started (also logged for a workout opened and not saved) |
| `0x0901` | 32 = workout type code | Workout ended |

Heartline stores these as `watch_workout` rows (start/end, type) and, with auto capture on, starts and stops a
capture from them. The statistics fetch runs in the 5-minute quick sync, but the watch hands the log over in blocks of
50 events (2026-11-04: three fetches in a row returned exactly 50, the newest ending 40 minutes before the fetch, and
the next fetch was empty). With an event every 30-40 s, a workout start reaches the phone up to about 30 minutes late,
so auto capture accepts starts up to an hour old. The sync keeps fetching until the log is empty.

## What the rest mean

Read on 22 and 23 December 2026 from 112,908 events of 4 November to 23 December (the older ones are kept as hex in the `statistics` rows of the
`health` table, `raw_fetches` starts on 9 December), matched against the Bluetooth log, the watch
lab's timed checks of 22 December and the watch's own debug log (see [watch-history-types.md](watch-history-types.md)).

| Id | Params | Meaning | How sure |
|---|---|---|---|
| `0x0001` | 1 = why; with 6 and 7 also 2 and 3 = addresses in the firmware, 4 = 1731, 5 = `0x481311` | The watch started. 6 and 7 are crashes (twice and three times; one of the 7s came a second after the alert mode that is known to reboot it), 8 a flat battery (twice, at 0 and 1%), 9 a restart. 4 and 5 are the versions: V1.7.3.1 and V0.72.19.17 | 8 of 8 |
| `0x0100` | 256 or 16 = face id | A watch face was chosen: 256 on the watch, 16 by `FE 00 00` | ids match |
| `0x0101` | 17 = count | A face was installed (63 of 63 in Heartline's log); the number is how many faces the watch holds: the usage counters (type `09`, field 67) say 14, as did the last install | matched |
| `0x0200`, `0x0300`, `0x0500`, `0x0B00` | 32 = 1 or 2 by hand, 5 by voice, 7 probably from a shortcut | An app was opened: `03` heart rate, `05` temperature, `0B` music, `02` PAI or another health page. Heart rate and music log 1 by hand, temperature and `02` log 2 | lab photos |
| `0x0601` | 48 = score | A stress measurement by hand gave this score: 57, the same as the stored one of the same second | 1 of 1 |
| `0x0602` | 49 = 0, 1 | The Stress page, seconds after live event `24 01`; what 0 and 1 mean is not known | 2 of 2 |
| `0x0802` | 82 = 30 | Once, 10 s before an outdoor run was started: probably a goal or alert set for it | guess |
| `0x0805` | 86, 87 = metres | A treadmill distance was corrected: measured 688 m, entered 638 m, which is what the workout was saved with | 1 of 1 |
| `0x1001` | 177 = 1 | A calendar reminder was shown | on the minute, 30 of 30 |
| `0x1300` | 240 = 1 | The music page was opened | 92% with `FE E0` |
| `0x1400`, `0x1401` | 1, 3; 1, 14 | Alexa was opened (1 by a long press) and answered | 86 to 90% |
| `0x1402` | 258 = kind | Alexa's reply was more than plain text: 1 an alarm was set, 2 a reminder, 3 a timer, 4 a list card, 6 a weather card, 7 "Not support this function at this moment!" | 36 of the 38 replies found in Heartline's log; 7 from the lab's photos |
| `0x1500` | 272 = 2 | The offline voice assistant started listening. Only seen while it was on (1 November and 22 December, 16:05 to 18:22) | dates |
| `0x1801` | 321 = seconds, 322 = why | The screen went off after that long: 0 timed out, 1 wrist lowered (91 of 91), 2 covered with a palm (17 of 17) | debug log |
| `0x1603` | 289 = mode | The do not disturb page: the mode when it is opened, and the new one if it was changed. The numbers follow the page from the top: probably 0 on, 1 timed, 2 smart; 3 off (certain). In mode 2 the watch logged no notification at all (0 of 377 that the phone sent, in 30 hours) | 5 visits on 23 December, matched to the second |
| `0x1710`, `0x1711` | 305 = 0; 306 = 0, 2, 3 | The always-on display was set, on leaving its page: 0 on, 3 off; 2 not known. The debug log prints the same number as `enablestatus` | 3 of 3 on 23 December |
| `0x1712` | 307 = 1 | "Light up the screen for notifications" was switched on, on leaving the Display page | once, 23 December; never in the 49 days before |
| `0x1800` | 320 = 0, 2, 3 | The screen was woken: 0 by the wrist, 2 by the side button, 3 by anything else (call, charger, reminder, move reminder, a touch) | debug log |
| `0x1A01`, `0x1A02` | 353, 354 = 1 | A notification arrived (96%), and it was shown. In a burst only the first is shown. 354 = 2 came 45 times, all before 27 November; how it differs is not known | 97%, Heartline's log |
| `0x1B00` | 14 = battery % | Put on or taken off the charger | battery reads |

The seconds in `0x1801` match the time since the screen came on to within 1 s in 36,010 of 37,334. The screen came on
about 770 times a day and was lit about 2 hours (the always-on face isn't counted).

`0x1A01` and `0x1A02` don't say whether the screen lit up: the lab's notifications that failed to light it have both.

**`0x1800` counts wakes, not times the screen lit.** 25,837 of the 60,287 with 320 = 0 came while the screen was already on (the watch asks again
while the wrist moves). Use `0x1801` to count how often the screen was lit. And while the always-on face is showing, only the
wrist is logged: in the debug log the side button (wake `300`), a touch (`301`) and the heart nudge (`212`) lit the screen from it with no `0x1800`.

**320 = 2, the side button:** pressed once on a dark screen on 23 December, and logged that second. In the 1,046 before, something was opened or chosen by hand within 30 s after
16%, and after 0.9% of the wakes by the wrist.

### Not known

| Id | Params | What is known |
|---|---|---|
| `0x1700` | 304 = 17 | 58 times in 49 days, by hand, half of them within 3 s of the screen coming on. 15 times the screen then went off after 70 s, the usual 10 and a minute more. Its key is in the family of the display settings (305 to 307) |
| `0x1600` | 288 = 0, 1 | 16 times by hand, strictly off, on, off, on. Its key is next to do not disturb |
| `0x1232` | 176 = 1 | 11 times. The watch lights a dark screen by itself. Its key is next to the calendar reminder's 177, so it is a reminder of some kind |

**Theatre mode leaves no event, only a silence.** While it is on, the wrist doesn't wake the screen although the watch is worn and moving, and it usually
begins and ends without any event of its own. **The pop-up when the phone is out of reach** has no id either.

Tried by hand on 23 December, and logging nothing: editing a watch face, theatre mode, power saving, keeping the screen on, brightness, screen lock, find phone, the flashlight, and
swiping to a card from the face.

## The watch's live events (characteristic `0010`)

- `03` is the hourly move reminder, not "steps goal reached" as Gadgetbridge has it: 249 of 292 came at 50 or 51 minutes past the
  hour, in hours with 12 steps so far (median) against 182 in the hours without one.
- `13 00` is the watch's answer to subscribing to `0010`: it came once for each of 114 connections, directly after that step. The
  second byte was always 0. It carries nothing to store.
- `24 01` means the Stress page was opened on the watch. All three on 22 December came about 5 s after the lab said "Open stress", and three of the
  seven from November and December came within seconds of the page's own events (`0x0602`).
